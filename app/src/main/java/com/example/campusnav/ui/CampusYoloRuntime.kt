package com.example.campusnav.ui

import android.content.Context
import android.os.SystemClock
import androidx.camera.core.AspectRatio
import androidx.camera.core.ImageProxy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.example.campusnav.depth.*
import com.example.campusnav.speech.TtsEngine
import java.io.Closeable
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

private data class CameraConfig(val landmark: String?, val fov: Double, val experiment: Boolean, val revision: Long)

/** YOLO backend for the ORIGINAL CampusNav screen; it owns no ASR or TTS engine. */
class CampusYoloRuntime(private val context: Context, private val tts: TtsEngine) : Closeable {
    private val preferences = context.getSharedPreferences("campusnav_yolo_settings", Context.MODE_PRIVATE)
    val executor = Executors.newSingleThreadExecutor { Thread(it, "CampusNav-YOLO") }
    private val main = ContextCompat.getMainExecutor(context)
    private val disposed = AtomicBoolean(false)
    private val enabled = AtomicBoolean(true)
    private val config = AtomicReference(CameraConfig(null, 60.0, false, 0))
    private val heading = CameraHeading(context)
    private val navigator = MetricVoiceNavigator(tts)
    private var detector: YoloDetector? = null
    private var session: DepthSession? = null
    private var processedConfig: CameraConfig? = null
    private var lastFrameMs = 0L
    private var observationMs = 0L

    var map by mutableStateOf<MetricMap?>(null)
        private set
    val profiles = runCatching { DepthSession.profiles(context.assets.open("object_depth/range_profiles.json").bufferedReader().use { it.readText() }) }.getOrDefault(emptyList())
    var frame by mutableStateOf<DetectionFrame?>(null)
        private set
    var pose by mutableStateOf<PoseEstimate?>(null)
        private set
    var route by mutableStateOf<MetricRoute?>(null)
        private set
    var status by mutableStateOf("Memuat model YOLO…")
        private set
    var instruction by mutableStateOf("Ucapkan tujuan. YOLO akan mendeteksi landmark; atur denah dan kalibrasi melalui Pengaturan.")
        private set
    var landmarkId by mutableStateOf(preferences.getString("landmark", null))
        private set
    var inferredLandmarkId by mutableStateOf<String?>(null)
        private set
    var fovText by mutableStateOf(preferences.getString("fov", "60") ?: "60")
        private set
    var experimental by mutableStateOf(preferences.getBoolean("experiment_accepted", false))
        private set

    val captureAspect: Int get() {
        val item = map?.items?.find { it.id == (landmarkId ?: inferredLandmarkId) }
        val p = profiles.find { it.label == item?.detectorClass || (item?.detectorClass.isNullOrBlank() && it.label == item?.id) }
        return if (p?.sourceAspectRatio?.let { abs(it - 9.0 / 16) < .02 } == true) AspectRatio.RATIO_16_9 else AspectRatio.RATIO_4_3
    }

    init {
        runCatching {
            val imported = File(context.filesDir, "object_depth_map.json")
            map = MetricMap.parse(if (imported.isFile) imported.readText() else context.assets.open("object_depth/map.json").bufferedReader().use { it.readText() })
        }.onFailure { status = "Denah gagal dimuat: ${it.message}" }
        config.set(CameraConfig(landmarkId, fovText.toDoubleOrNull() ?: Double.NaN, experimental, 0))
        executor.execute {
            try { detector = YoloDetector(context) }
            catch (e: LinkageError) { publishError("Runtime YOLO tidak kompatibel: ${e.message}") }
            catch (e: Exception) { publishError("Model YOLO gagal dimuat: ${e.message}") }
        }
    }

    fun resume(inSettings: Boolean = false) { if (!disposed.get()) { enabled.set(!inSettings); heading.start() } }
    fun pause() { enabled.set(false); heading.close(); invalidate(); frame = null }
    fun openSettings() { enabled.set(false); invalidate(); frame = null }
    fun closeSettings() { invalidate(); enabled.set(true); heading.start() }
    fun selectLandmark(id: String?) { landmarkId = id; preferences.edit().putString("landmark", id).apply(); invalidate() }
    fun setFov(text: String) { fovText = text; preferences.edit().putString("fov", text).apply(); invalidate() }
    fun updateExperimental(value: Boolean) { experimental = value; preferences.edit().putBoolean("experiment_accepted", value).apply(); invalidate() }
    fun align(degrees: Double) {
        invalidate()
        status = if (heading.align(degrees)) "Arah kamera diselaraskan ke $degrees° pada denah. Tunggu pengamatan baru."
        else "Sensor arah belum siap. Tahan HP tegak potret dengan kamera sejajar lantai."
    }
    fun importMap(text: String) {
        val checked = MetricMap.parse(text)
        File(context.filesDir, "object_depth_map.json").writeText(text)
        enabled.set(false)
        map = checked; landmarkId = null; navigator.reset(); heading.close(); heading.start(); invalidate()
        preferences.edit().remove("landmark").apply()
        executor.execute { session = null; processedConfig = null }
        status = "Denah ${checked.name} dimuat (${if (checked.ready) "terkonfirmasi" else "DRAFT"}). Kalibrasikan arah kamera."
    }
    fun handleVoice(text: String): NavigationDecision {
        val decision = navigator.handle(map, text, pose, SystemClock.elapsedRealtime(), heading.heading(), experimental)
        route = decision.route; instruction = decision.message
        return decision
    }
    fun cameraError(message: String) { invalidate(); status = message; instruction = message }
    fun tick() {
        if (observationMs > 0 && SystemClock.elapsedRealtime() - observationMs > 1800) {
            if (route != null) { tts.stop(); instruction = "Arahan kedaluwarsa. Dapatkan posisi baru lalu ucapkan ulangi instruksi." }
            pose = null; route = null; frame = null; observationMs = 0
            status = "Pengamatan kedaluwarsa; koordinat lama tidak dipakai."
        }
    }
    private fun invalidate() {
        config.set(CameraConfig(landmarkId, fovText.toDoubleOrNull() ?: Double.NaN, experimental, config.get().revision + 1))
        pose = null; route = null; observationMs = 0; inferredLandmarkId = null; tts.stop()
        instruction = "Pengamatan/konfigurasi berubah. Dapatkan posisi baru sebelum meminta arahan."
    }
    /** Called on the existing CameraX analysis executor. Caller closes the ImageProxy. */
    fun analyze(image: ImageProxy) {
        if (!enabled.get() || disposed.get()) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastFrameMs < 500) return
        val engine = detector ?: return
        lastFrameMs = now
        val snapshot = config.get(); val metricMap = map
        try {
            if (processedConfig != snapshot || session == null) { session = metricMap?.let { DepthSession(it, profiles) }; processedConfig = snapshot }
            val before = heading.heading()
            val detected = engine.detect(image)
            val after = heading.heading()
            val aligned = before?.takeIf { after != null && abs(DepthMath.normalize(after - it)) < 8 }
            // Automatic coordinate preview is separate from permission to speak
            // simulated walking guidance. Unverified poses remain experimental;
            // NavigationPlanner still rejects them when simulation is not enabled.
            val preview = snapshot.experiment || metricMap?.ready != true || profiles.any { !it.validated }
            val match = metricMap?.let { LandmarkAssociation.resolve(it, profiles, detected.boxes, snapshot.landmark, preview) }
            val result = if (match != null && match.id == null) { session?.reset(); DepthResult(null, match.message) } else session?.update(detected.boxes, match?.id, aligned, snapshot.fov, now, preview, width = detected.width, height = detected.height, automaticGeometry = preview)
                ?: DepthResult(null, "Denah belum tersedia. Import denah di Pengaturan.")
            main.execute {
                if (!disposed.get() && enabled.get() && config.get() == snapshot) {
                    frame = detected; pose = result.pose; status = result.message; observationMs = now
                    if (match?.automatic == true && match.id != null) inferredLandmarkId = match.id
                    if (result.pose == null && route != null) { tts.stop(); route = null; instruction = "Posisi belum tersedia. Arahan dihentikan sampai pengamatan baru." }
                }
            }
        } catch (e: LinkageError) { publishError("Runtime YOLO gagal: ${e.message}") }
        catch (e: Exception) { publishError("Inferensi YOLO gagal: ${e.message}") }
    }
    private fun publishError(message: String) {
        session?.reset()
        main.execute { if (!disposed.get()) { pose = null; route = null; status = message; instruction = message; tts.stop() } }
    }
    override fun close() {
        if (!disposed.compareAndSet(false, true)) return
        enabled.set(false); heading.close()
        executor.execute { detector?.close(); detector = null }; executor.shutdown()
    }
}
