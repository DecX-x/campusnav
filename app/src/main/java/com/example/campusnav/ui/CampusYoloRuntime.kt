package com.example.campusnav.ui

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.AspectRatio
import androidx.camera.core.ImageProxy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.example.campusnav.depth.*
import com.example.campusnav.BuildConfig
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
    private val visualExecutor = Executors.newSingleThreadExecutor {
        Thread(it, "CampusNav-visual-reference").apply { priority = Thread.MIN_PRIORITY }
    }
    private val visualGate = VisualWorkGate()
    private val main = ContextCompat.getMainExecutor(context)
    private val disposed = AtomicBoolean(false)
    private val enabled = AtomicBoolean(true)
    private val config = AtomicReference(CameraConfig(null, 60.0, false, 0))
    private val heading = CameraHeading(context)
    private val roomSides = runCatching {
        val labels = context.assets.open("object_depth/room_side_labels.json").bufferedReader().use { it.readText() }
        val bundledMap = context.assets.open("object_depth/map.json").bufferedReader().use { it.readText() }
        RoomSideLabels.parse(labels, bundledMap)
    }.getOrNull()
    private val navigator = MetricVoiceNavigator(tts, roomSides)
    private var detector: YoloDetector? = null
    private var visualLocalizer: VisualReferenceLocalizer? = null
    private var visualInitAttempted = false
    private var visualInitError: String? = null
    private var session: DepthSession? = null
    private val objectTracker = DetectionTracker()
    private val detectionLock = DetectionLock()
    private val positionLock = PositionLock()
    private val candidateLock = CandidateLock()
    private var processedConfig: CameraConfig? = null
    private var lastFrameMs = 0L
    private var observationMs = 0L
    private var detectionMs = 0L
    private var photoDemoActive = false
    private var routeHeading: Double? = null
    private val b5OrbMap = runCatching {
        MetricMap.parse(context.assets.open("b5_review/metric_orb_localization_draft.json").bufferedReader().use { it.readText() })
    }.getOrNull()
    private val b5PreviewMap = runCatching {
        MetricMap.parse(context.assets.open("b5_review/metric_access_graph_draft.json").bufferedReader().use { it.readText() })
    }.getOrNull()

    var map by mutableStateOf<MetricMap?>(null)
        private set
    val profiles = runCatching { DepthSession.profiles(context.assets.open("object_depth/range_profiles.json").bufferedReader().use { it.readText() }) }.getOrDefault(emptyList())
    var frame by mutableStateOf<DetectionFrame?>(null)
        private set
    var lockedDetection by mutableStateOf<LockedDetection?>(null)
        private set
    var lockedPosition by mutableStateOf<LockedPosition?>(null)
        private set
    var pose by mutableStateOf<PoseEstimate?>(null)
        private set
    var positionCandidates by mutableStateOf<CandidatePositions?>(null)
        private set
    var lockedCandidates by mutableStateOf<CandidatePositions?>(null)
        private set
    var route by mutableStateOf<MetricRoute?>(null)
        private set
    // A static picture for inspection, never an active route or an arrival signal.
    var b5Preview by mutableStateOf<MetricRoute?>(null)
        private set
    private var b5PreviewDestinationId: String? = null
    private var b5SpokenOrigin: PoseEstimate? = null
    private var b5SpokenCandidateOrigin: CandidatePositions? = null
    private var b5Steps: B5TimedSequence? = null
    private var stepTotal = 0L
    private var stepEpoch = 0L
    private var hardwareStepsReady = false
    var b5StepStatus by mutableStateOf<String?>(null)
        private set
    var b5PreviewUsesCandidate by mutableStateOf(false)
        private set
    var destination by mutableStateOf<MetricItem?>(null)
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
            map = if (imported.isFile) MetricMap.parse(imported.readText()) else requireNotNull(b5OrbMap) { "Denah B5 ORB tidak tersedia" }
        }.onFailure { status = "Denah gagal dimuat: ${it.message}" }
        config.set(CameraConfig(landmarkId, fovText.toDoubleOrNull() ?: Double.NaN, experimental, 0))
        executor.execute {
            val loadStart = SystemClock.elapsedRealtime()
            try { detector = YoloDetector(context); if (BuildConfig.DEBUG) Log.i("CampusNavLoad", "yoloLoadMs=${SystemClock.elapsedRealtime() - loadStart}") }
            catch (e: LinkageError) { publishError("Runtime YOLO tidak kompatibel: ${e.message}") }
            catch (e: Exception) { publishError("Model YOLO gagal dimuat: ${e.message}") }
        }
        // Load references independently of the first camera observation. A single
        // worker owns the localizer and closes it after any queued work completes.
        visualExecutor.execute {
            visualInitAttempted = true
            val loadStart = SystemClock.elapsedRealtime()
            try { visualLocalizer = VisualReferenceLocalizer(context); if (BuildConfig.DEBUG) Log.i("CampusNavLoad", "orbLoadMs=${SystemClock.elapsedRealtime() - loadStart}") }
            catch (e: LinkageError) { visualInitError = e.message }
            catch (e: Exception) { visualInitError = e.message }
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
        visualGate.invalidate()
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
        clearDetectionAndPositionLocks()
        map = checked; landmarkId = null; navigator.reset(); destination = null; heading.close(); heading.start(); invalidate()
        preferences.edit().remove("landmark").apply()
        executor.execute { session = null; processedConfig = null }
        status = "Denah ${checked.name} dimuat (${if (checked.ready) "terkonfirmasi" else "DRAFT"}). Kalibrasikan arah kamera."
    }
    fun handleVoice(text: String): NavigationDecision {
        if (BuildConfigV2.reviewOnly) {
            val command = text.lowercase(java.util.Locale.ROOT).trim()
            val activeSteps = b5Steps
            if (activeSteps?.active == true && Regex("^(ya|iya|lanjut|lanjutkan|ya lanjut)$").matches(command)) {
                // Timer mode: "lanjut" skips the remaining time of the current instruction.
                val event = activeSteps.skip()
                if (event != null) publishStepEvent(event)
                return NavigationDecision(null, instruction)
            }
            if (activeSteps?.active == true && Regex("\\b(ulangi|ulang)\\b").containsMatchIn(command)) {
                activeSteps.restartCurrent()
                instruction = activeSteps.instruction; tts.speak(instruction)
                return NavigationDecision(null, instruction)
            }
            b5Steps = null; b5StepStatus = null
            b5SpokenOrigin = null; b5SpokenCandidateOrigin = null; b5PreviewUsesCandidate = false
            navigator.reset(); destination = null; route = null
            val normalized = text.lowercase(java.util.Locale.ROOT)
            val cancel = Regex("\\b(batal|batalkan|berhenti|stop)\\b").containsMatchIn(normalized)
            val negative = Regex("\\b(jangan|bukan|tidak|gak|nggak|atau|maupun)\\b").containsMatchIn(normalized)
            val repeat = Regex("\\b(ulangi|ulang|lanjut)\\b").containsMatchIn(normalized)
            val graph = b5PreviewMap
            val target = if (repeat) graph?.items?.singleOrNull { it.id == b5PreviewDestinationId && it.type == "room" }
                else graph?.destinationForVoice(text)
            val now = SystemClock.elapsedRealtime()
            val snapshot = latestPreviewSnapshot(lockedCandidates, lockedPosition, now)
            val message = when {
                cancel -> { b5Preview = null; b5PreviewDestinationId = null; "Simulasi rute dibatalkan." }
                negative -> { b5Preview = null; b5PreviewDestinationId = null; "Perintah negatif atau ambigu tidak memulai simulasi." }
                graph == null || map != b5OrbMap -> { b5Preview = null; b5PreviewDestinationId = null; "Peta B5 eksperimen tidak aktif. Simulasi rute tidak tersedia." }
                target == null -> { b5Preview = null; if (!repeat) b5PreviewDestinationId = null; "Tujuan tidak dikenali atau belum ditempatkan pada denah B5." }
                snapshot == null -> {
                    b5PreviewDestinationId = target.id
                    b5Preview = null; "Posisi sudah kedaluwarsa atau belum tersedia. Arahkan kamera, lalu sebutkan tujuan lagi."
                }
                else -> {
                    b5PreviewDestinationId = target.id
                    b5Preview = B5RoutePreview.planSnapshot(graph, snapshot, target, now)
                    if (b5Preview == null) "Simulasi rute tidak dapat dihitung dari posisi ini."
                    else {
                        b5PreviewUsesCandidate = true
                        val preview = b5Preview!!
                        val legs = preview.walkingLegs(graph.strideM)
                        if (legs.isEmpty()) "Titik pada denah dekat tujuan; lokasi sebenarnya belum dipastikan."
                        else {
                            val directions = PhotoRouteGuidance.instructions(preview, snapshot.referenceHeadingDegrees, graph.strideM)
                            val sequence = B5TimedSequence(directions, legs.map { it.steps })
                            b5Steps = sequence
                            if (BuildConfig.DEBUG) Log.i("CampusNavSteps", "timed sequence start target=${sequence.target} durationMs=${sequence.durationMs}")
                            b5StepStatus = timedStatus(sequence)
                            sequence.instruction
                        }
                    }
                }
            }
            instruction = message; tts.speakPaced(message)
            return NavigationDecision(null, message, pacedSpeech = true)
        }
        val currentHeading: Double? = null // The reference heading is never a measured walking direction.
        val decision = navigator.handle(map, text, pose, SystemClock.elapsedRealtime(), currentHeading, experimental, lockedPosition)
        destination = map?.items?.singleOrNull { it.id == navigator.destinationId && it.type == "room" }
        route = decision.activeWalkingRoute(); instruction = decision.message
        routeHeading = if (route != null) currentHeading else null
        return decision
    }
    fun cameraError(message: String) { invalidate(); status = message; instruction = message }
    /** Clear historical display snapshots without using them for live navigation. */
    fun clearDetectionAndPositionLocks() {
        visualGate.invalidate()
        detectionLock.clear(); lockedDetection = null
        positionLock.clear(); lockedPosition = null
        candidateLock.clear(); lockedCandidates = null
        positionCandidates = null
        if (route != null || b5Preview != null) tts.stop()
        b5Preview = null; b5PreviewDestinationId = null; b5SpokenOrigin = null
        b5SpokenCandidateOrigin = null; b5PreviewUsesCandidate = false; b5Steps = null; b5StepStatus = null
        pose = null; route = null; routeHeading = null; observationMs = 0L; inferredLandmarkId = null
        status = "Memulai ulang deteksi visual. Arahkan kamera dan tunggu pengamatan baru."
        instruction = "Dapatkan posisi baru sebelum meminta arahan."
        if (BuildConfig.DEBUG) Log.i("CampusNavORB", "manual_retry")
        executor.execute { session?.reset() }
    }
    fun tick() {
        if (photoDemoActive) return
        updateStepSequence()
        positionCandidates = freshCandidatePositions(positionCandidates, SystemClock.elapsedRealtime())
        checkB5SpokenPosition(pose)
        if (detectionMs > 0 && SystemClock.elapsedRealtime() - detectionMs > 1800) {
            frame = null; detectionMs = 0
        }
        if (observationMs > 0 && SystemClock.elapsedRealtime() - observationMs > 1800) {
            if (route != null) { tts.stop(); instruction = "Arahan kedaluwarsa. Dapatkan posisi baru lalu ucapkan ulangi instruksi." }
            pose = null; route = null; observationMs = 0
            status = if (lockedPosition != null) "Posisi live belum tersedia; posisi terkunci tersimpan untuk simulasi." else "Pengamatan kedaluwarsa; koordinat lama tidak dipakai."
        }
    }
    /** Main thread: consume the existing Android hardware step-sensor session. */
    fun updateStepSensor(total: Long, epoch: Long, ready: Boolean) {
        if (BuildConfig.DEBUG && (total != stepTotal || epoch != stepEpoch || ready != hardwareStepsReady)) {
            Log.i("CampusNavSteps", "runtime total=$total epoch=$epoch ready=$ready sequence=${b5Steps != null}")
        }
        stepTotal = total; stepEpoch = epoch; hardwareStepsReady = ready
        updateStepSequence()
    }
    fun stopStepSimulationForSpeechError() {
        if (b5Steps == null) return
        b5Steps = null; b5StepStatus = null; b5PreviewUsesCandidate = false
        instruction = "Suara tidak tersedia. Simulasi langkah dihentikan."
        tts.stop()
    }
    private fun updateStepSequence() {
        val sequence = b5Steps ?: return
        val event = sequence.update(SystemClock.elapsedRealtime(), tts.isSpeaking())
        if (BuildConfig.DEBUG && event != null) Log.i("CampusNavSteps", "timed event=${event.javaClass.simpleName} index=${sequence.index}")
        if (event != null) publishStepEvent(event)
        if (sequence.active) b5StepStatus = timedStatus(sequence)
    }
    private fun timedStatus(sequence: B5TimedSequence): String {
        val time = if (sequence.started) "sisa %.1f detik".format(java.util.Locale.US, sequence.remainingMs / 1000.0)
            else "menunggu suara selesai"
        return "Simulasi waktu · ${sequence.target} langkah · $time · arah dan posisi belum dipastikan"
    }
    private fun publishStepEvent(event: B5TimedSequence.Event) {
        val message = when (event) {
            is B5TimedSequence.Event.Next -> event.instruction
            B5TimedSequence.Event.Finished -> "Anda telah sampai di tujuan."
        }
        if (event is B5TimedSequence.Event.Finished) {
            b5Steps = null; b5StepStatus = null; b5PreviewUsesCandidate = false
        }
        instruction = message; tts.speak(message)
    }
    private fun checkB5SpokenPosition(latest: PoseEstimate?) {
        val now = SystemClock.elapsedRealtime()
        val changedPose = b5SpokenOrigin?.let { !B5SpokenPreview.isCurrent(it, latest, now) } ?: false
        val changedCandidate = b5SpokenCandidateOrigin?.let { B5SpokenPreview.snapshotConflicts(it, positionCandidates, latest, now) } ?: false
        if (changedPose || changedCandidate) {
            b5SpokenOrigin = null; b5SpokenCandidateOrigin = null; b5Preview = null; b5PreviewUsesCandidate = false; tts.stop()
            instruction = "Posisi atau arah berubah / tidak tersedia. Arahkan kamera dan ucapkan ulangi instruksi."
        }
    }
    private fun invalidate() {
        visualGate.invalidate()
        config.set(CameraConfig(landmarkId, fovText.toDoubleOrNull() ?: Double.NaN, experimental, config.get().revision + 1))
        // Stale walking guidance must stop, but do not cut an unrelated response
        // such as "destination saved, waiting for position".
        if (route != null || b5SpokenOrigin != null || b5SpokenCandidateOrigin != null || b5Steps != null) tts.stop()
        b5Steps = null; b5StepStatus = null
        b5SpokenOrigin = null; b5SpokenCandidateOrigin = null; b5PreviewUsesCandidate = false
        pose = null; positionCandidates = null; route = null; routeHeading = null; observationMs = 0; inferredLandmarkId = null
        instruction = "Pengamatan/konfigurasi berubah. Dapatkan posisi baru sebelum meminta arahan."
    }
    /** Pin a successful single-photo result on the normal Home UI for demo evidence. */
    fun applyPhotoDemo(photoFrame: DetectionFrame, photoPose: PoseEstimate, photoRoute: MetricRoute?, spokenText: String) {
        photoDemoActive = true
        b5Steps = null; b5StepStatus = null
        b5SpokenOrigin = null; b5SpokenCandidateOrigin = null; b5PreviewUsesCandidate = false
        visualGate.invalidate()
        enabled.set(false); heading.close(); session?.reset(); navigator.reset(); destination = null
        frame = photoFrame; pose = photoPose; route = photoRoute
        inferredLandmarkId = photoPose.landmarkId
        status = (if (photoPose.method == "visual_reference") "Foto input · posisi eksperimen tanpa sensor · arah referensi adalah asumsi" else "Foto input · estimasi satu foto · arah ${"%.1f".format(java.util.Locale.US, photoPose.headingDegrees)}°") +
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
        session?.reset(); navigator.reset(); destination = null; tts.stop()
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
            if (processedConfig != snapshot) {
                session = metricMap?.let { DepthSession(it, profiles) }
                objectTracker.reset()
                processedConfig = snapshot
            }
            engine.withUprightBitmap(image) { bitmap ->
                val raw = engine.detect(bitmap)
                if (BuildConfig.DEBUG) Log.i("CampusNavLoad", "yoloMs=${raw.inferenceMs}")
                val detected = raw.copy(boxes = objectTracker.update(raw.boxes, now))
                // Publish detection immediately. ORB is optional and never blocks YOLO.
                main.execute {
                    if (!disposed.get() && enabled.get() && config.get() == snapshot && SystemClock.elapsedRealtime() - now <= 1800) {
                        frame = detected; detectionMs = now
                        lockedDetection = detectionLock.observe(detected.boxes, now)
                        if (status == "Memuat model YOLO…") status = "YOLO aktif; menunggu posisi visual."
                    }
                }
                if (metricMap == null || detected.boxes.none { it.fresh }) {
                    visualGate.invalidate()
                    session?.reset()
                    publishVisualResult(snapshot, null, now, LiveVisualResult(
                        DepthResult(null, if (metricMap == null) "Denah belum tersedia." else "Objek belum terdeteksi; posisi belum tersedia."), null))
                } else {
                    queueVisualMatch(bitmap, metricMap, detected, snapshot, now)
                }
            }
        } catch (e: LinkageError) { publishError("Runtime YOLO gagal: ${e.message}") }
        catch (e: Exception) { publishError("Inferensi YOLO gagal: ${e.message}") }
    }

    private fun queueVisualMatch(bitmap: Bitmap, metricMap: MetricMap, detected: DetectionFrame, snapshot: CameraConfig, now: Long) {
        val classFilter = if (metricMap == b5OrbMap) {
            // Class only: several landmarks may share a class (kursi1, kursib); ORB picks the instance.
            val association = LandmarkAssociation.resolveClass(metricMap, profiles, detected.boxes)
            val label = association.id
            if (label == null) {
                visualGate.invalidate(); session?.reset()
                publishVisualResult(snapshot, null, now, LiveVisualResult(DepthResult(null, association.message), null))
                return
            }
            label
        } else null
        val token = visualGate.tryStart(now) ?: return
        val copy = try { bitmap.copy(Bitmap.Config.ARGB_8888, false) }
        catch (_: Exception) { visualGate.finish(); return }
        if (copy == null) { visualGate.finish(); return }
        try {
            visualExecutor.execute {
                var handedOff = false
                try {
                    if (!visualInitAttempted) {
                        visualInitAttempted = true
                        try { visualLocalizer = VisualReferenceLocalizer(context) }
                        catch (e: LinkageError) { visualInitError = e.message }
                        catch (e: Exception) { visualInitError = e.message }
                    }
                    val orbStarted = SystemClock.elapsedRealtime()
                    val direction = try {
                        visualLocalizer?.match(copy, metricMap, classFilter)
                            ?: VisualDirection(null, "Pencocokan visual tidak tersedia: ${visualInitError.orEmpty()}")
                    } catch (e: LinkageError) { VisualDirection(null, "Pencocokan visual gagal: ${e.message}") }
                    catch (e: Exception) { VisualDirection(null, "Pencocokan visual gagal: ${e.message}") }
                    val orbMs = SystemClock.elapsedRealtime() - orbStarted
                    if (!disposed.get() && enabled.get() && visualGate.isCurrent(token)) {
                        try {
                            executor.execute {
                                try {
                                  if (!disposed.get() && enabled.get() && config.get() == snapshot && visualGate.isCurrent(token)) {
                                    val live = try {
                                        if (SystemClock.elapsedRealtime() - now > 1800) {
                                            session?.reset()
                                            LiveVisualResult(DepthResult(null, "Pemrosesan visual terlalu lambat; posisi ditolak."), null)
                                        } else if (session != null) LiveVisualPipeline.evaluate(session!!, metricMap, profiles, detected, direction, now, requireBoundReference = metricMap == b5OrbMap)
                                        else LiveVisualResult(DepthResult(null, "Denah belum tersedia."), null)
                                    } catch (e: Exception) {
                                        session?.reset()
                                        LiveVisualResult(DepthResult(null, "Posisi visual gagal: ${e.message}"), null)
                                    }
                                    if (BuildConfig.DEBUG) Log.i("CampusNavORB", "orbMs=$orbMs frameAgeMs=${SystemClock.elapsedRealtime() - now} matched=${direction.referenceId?.substringBefore('/') ?: "none"} detection=${detected.boxes.filter { it.fresh }.joinToString { it.label }} pose=${live.observation.pose != null} reason=${live.observation.message}")
                                    publishVisualResult(snapshot, token, now, live)
                                  }
                                } finally {
                                    visualGate.finish()
                                }
                            }
                            handedOff = true
                        } catch (_: java.util.concurrent.RejectedExecutionException) { /* Closing. */ }
                    }
                } finally { copy.recycle(); if (!handedOff) visualGate.finish() }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) { copy.recycle(); visualGate.finish() }
    }

    private fun publishVisualResult(snapshot: CameraConfig, token: Long?, now: Long, live: LiveVisualResult) {
            val result = live.observation
            main.execute {
                if (!disposed.get() && enabled.get() && config.get() == snapshot &&
                    (token == null || visualGate.isCurrent(token))) {
                    // Never publish a pose after its source frame expires on the main queue.
                    val freshResult = freshVisualResult(result, now, SystemClock.elapsedRealtime())
                    positionCandidates = freshResult.candidates.takeIf { it.isNotEmpty() }?.let { CandidatePositions(it, now, live.referenceHeadingDegrees, live.landmarkId) }
                    lockedCandidates = candidateLock.observe(positionCandidates, SystemClock.elapsedRealtime())
                    checkB5SpokenPosition(freshResult.pose)
                    pose = freshResult.pose; status = freshResult.message
                    // Failure messages are diagnostic, not expiring observations.
                    // Keep the actual reason visible until a newer result arrives.
                    observationMs = if (freshResult.pose != null) now else 0L
                    lockedPosition = positionLock.observe(freshResult.pose, SystemClock.elapsedRealtime())
                    inferredLandmarkId = live.landmarkId
                    val currentHeading: Double? = null // A reference direction is never walking guidance.
                    if (freshResult.pose == null && route != null) { tts.stop(); route = null; routeHeading = null; instruction = "Posisi belum tersedia. Arahan dihentikan sampai pengamatan baru." }
                    val active = route
                    val fix = freshResult.pose
                    val metricMap = map
                    if (active != null && fix != null && metricMap != null &&
                        (active.points.firstOrNull()?.distance(fix.position)?.let { it >= .5 } == true ||
                            (fix.method != "visual_reference" && (currentHeading == null || routeHeading == null ||
                                abs(DepthMath.normalize(currentHeading - routeHeading!!)) >= 30)))) {
                        val refreshed = navigator.refreshActive(metricMap, fix, SystemClock.elapsedRealtime(), currentHeading, snapshot.experiment)
                        if (refreshed != null) {
                            // Never continue speaking an instruction based on an old pose.
                            tts.stop()
                            route = refreshed.activeWalkingRoute()
                            routeHeading = if (route != null) currentHeading else null
                            instruction = if (route == null) refreshed.message else refreshed.message + " Ucapkan ulangi instruksi untuk mendengar rute terbaru."
                        }
                    }
                    val pending = navigator.onPose(metricMap, fix, SystemClock.elapsedRealtime(), currentHeading, snapshot.experiment)
                    if (pending != null) { route = pending.activeWalkingRoute(); routeHeading = if (route != null) currentHeading else null; instruction = pending.message }
                }
            }
    }
    private fun publishError(message: String) {
        session?.reset()
        main.execute { if (!disposed.get()) {
            if (route != null || b5SpokenOrigin != null || b5SpokenCandidateOrigin != null || b5Steps != null) {
                tts.stop(); instruction = "Posisi tidak tersedia. Arahkan kamera dan ucapkan ulangi instruksi."
            }
            b5SpokenOrigin = null; b5SpokenCandidateOrigin = null; b5PreviewUsesCandidate = false; b5Preview = null; b5Steps = null; b5StepStatus = null
            pose = null; positionCandidates = null; route = null; status = message; instruction = message
        } }
    }
    override fun close() {
        if (!disposed.compareAndSet(false, true)) return
        enabled.set(false); visualGate.invalidate(); heading.close()
        visualExecutor.execute { visualLocalizer?.close(); visualLocalizer = null }; visualExecutor.shutdown()
        executor.execute { detector?.close(); detector = null }; executor.shutdown()
    }
}
