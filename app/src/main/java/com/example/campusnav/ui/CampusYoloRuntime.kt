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
    private val objectTracker = DetectionTracker()
    private var processedConfig: CameraConfig? = null
    private var lastFrameMs = 0L
    private var observationMs = 0L
    private var photoDemoActive = false
    private var routeHeading: Double? = null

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
    val unmappedDetectionClasses: List<String> get() {
        val mapped=map?.items?.filter { it.type=="landmark" && it.position!=null }?.mapNotNull { item ->
            item.detectorClass.ifBlank { item.id.takeIf { id -> profiles.any { it.label==id } } }
        }?.toSet().orEmpty()
        return frame?.boxes?.filter { it.fresh }?.map { it.label }?.distinct()?.filter { it !in mapped }.orEmpty()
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

    fun resume(inSettings: Boolean = false) {
        if (!disposed.get()) {
            val runCamera = !inSettings && !photoDemoActive
            enabled.set(runCamera)
            if (runCamera) heading.start() else heading.close()
        }
    }
    fun pause() {
        enabled.set(false); heading.close()
        if (!photoDemoActive) { invalidate(); frame = null }
    }
    fun openSettings() { enabled.set(false); invalidate(); frame = null }
    fun closeSettings() {
        invalidate()
        val runCamera = !photoDemoActive
        enabled.set(runCamera)
        if (runCamera) heading.start() else heading.close()
    }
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
        val currentHeading = heading.heading()
        val decision = navigator.handle(map, text, pose, SystemClock.elapsedRealtime(), currentHeading, experimental)
        route = decision.route; instruction = decision.message
        routeHeading = if (route != null) currentHeading else null
        return decision
    }
    fun cameraError(message: String) { invalidate(); status = message; instruction = message }
    fun tick() {
        if (photoDemoActive) return
        if (observationMs > 0 && SystemClock.elapsedRealtime() - observationMs > 1800) {
            if (route != null) { tts.stop(); instruction = "Arahan kedaluwarsa. Dapatkan posisi baru lalu ucapkan ulangi instruksi." }
            pose = null; route = null; frame = null; observationMs = 0
            status = "Pengamatan kedaluwarsa; koordinat lama tidak dipakai."
        }
    }
    private fun invalidate() {
        config.set(CameraConfig(landmarkId, fovText.toDoubleOrNull() ?: Double.NaN, experimental, config.get().revision + 1))
        // Stale walking guidance must stop, but do not cut an unrelated response
        // such as "destination saved, waiting for position".
        if (route != null) tts.stop()
        pose = null; route = null; routeHeading = null; observationMs = 0; inferredLandmarkId = null
        instruction = "Pengamatan/konfigurasi berubah. Dapatkan posisi baru sebelum meminta arahan."
    }
    /** Pin a successful single-photo result on the normal Home UI for demo evidence. */
    fun applyPhotoDemo(photoFrame: DetectionFrame, photoPose: PoseEstimate, photoRoute: MetricRoute?, spokenText: String) {
        photoDemoActive = true
        enabled.set(false); heading.close(); session?.reset(); navigator.reset()
        frame = photoFrame; pose = photoPose; route = photoRoute
        inferredLandmarkId = photoPose.landmarkId
        status = "Foto input · estimasi satu foto · arah ${"%.1f".format(java.util.Locale.US, photoPose.headingDegrees)}°" +
            if (photoPose.rangeExtrapolated) " · jarak diekstrapolasi" else ""
        instruction = spokenText
        observationMs = 0L
        tts.stop()
        tts.speak(spokenText)
    }

    fun clearPhotoDemo() {
        if (!photoDemoActive) return
        photoDemoActive = false
        frame = null; pose = null; route = null; inferredLandmarkId = null; observationMs = 0L
        session?.reset(); navigator.reset(); tts.stop()
        status = "Kembali ke kamera live. Tunggu pengamatan baru."
        instruction = "Kamera live aktif. Dapatkan posisi baru sebelum meminta arahan."
        enabled.set(true); heading.start()
    }
    /** Called on the existing CameraX analysis executor. Caller closes the ImageProxy. */
    fun analyze(image: ImageProxy) {
        if (!enabled.get() || disposed.get()) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastFrameMs < 250) return
        val engine = detector ?: return
        lastFrameMs = now
        val snapshot = config.get(); val metricMap = map
        try {
            if (processedConfig != snapshot || session == null) {
                session = metricMap?.let { DepthSession(it, profiles) }
                objectTracker.reset()
                processedConfig = snapshot
            }
            val before = heading.heading()
            val raw = engine.detect(image)
            val detected = raw.copy(boxes = objectTracker.update(raw.boxes, now))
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
                    val currentHeading = heading.heading()
                    if (result.pose == null && route != null) { tts.stop(); route = null; routeHeading = null; instruction = "Posisi belum tersedia. Arahan dihentikan sampai pengamatan baru." }
                    val active = route
                    val fix = result.pose
                    if (active != null && fix != null && metricMap != null &&
                        (active.points.firstOrNull()?.distance(fix.position)?.let { it >= .5 } == true ||
                            currentHeading == null || routeHeading == null ||
                            abs(DepthMath.normalize(currentHeading - routeHeading!!)) >= 30)) {
                        val refreshed = navigator.refreshActive(metricMap, fix, SystemClock.elapsedRealtime(), currentHeading, snapshot.experiment)
                        if (refreshed != null) {
                            // Never continue speaking an instruction based on an old pose.
                            tts.stop()
                            route = refreshed.route
                            routeHeading = if (route != null) currentHeading else null
                            instruction = if (route == null) refreshed.message else refreshed.message + " Ucapkan ulangi instruksi untuk mendengar rute terbaru."
                        }
                    }
                    val pending = navigator.onPose(metricMap, fix, SystemClock.elapsedRealtime(), currentHeading, snapshot.experiment)
                    if (pending != null) { route = pending.route; routeHeading = currentHeading; instruction = pending.message }
                }
            }
        } catch (e: LinkageError) { publishError("Runtime YOLO gagal: ${e.message}") }
        catch (e: Exception) { publishError("Inferensi YOLO gagal: ${e.message}") }
    }
    private fun publishError(message: String) {
        session?.reset()
        main.execute { if (!disposed.get()) {
            if (route != null) tts.stop()
            pose = null; route = null; status = message; instruction = message
        } }
    }
    override fun close() {
        if (!disposed.compareAndSet(false, true)) return
        enabled.set(false); heading.close()
        executor.execute { detector?.close(); detector = null }; executor.shutdown()
    }
}
