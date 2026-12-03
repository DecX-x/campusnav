package com.example.campusnav.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Paint
import android.hardware.Sensor
import android.os.Build
import android.os.SystemClock
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import com.example.campusnav.BuildConfig
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.AspectRatio
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.Preview as CameraPreviewUseCase
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.campusnav.asr.AsrUiState
import com.example.campusnav.asr.AndroidSpeechAsr
import com.example.campusnav.navigation.NavigationService
import com.example.campusnav.speech.AndroidTtsEngine
import com.example.campusnav.sensors.LiveEnvironmentMonitor
import com.example.campusnav.sensors.LiveEnvironmentSnapshot
import com.example.campusnav.sensors.DestinationStepSession
import com.example.campusnav.ui.theme.CampusNavTheme
import com.example.campusnav.depth.DetectionFrame
import com.example.campusnav.depth.MetricMap
import com.example.campusnav.depth.MetricPoint
import com.example.campusnav.depth.MetricRoute
import com.example.campusnav.depth.coordinateTranslation
import com.example.campusnav.depth.PoseEstimate
import com.example.campusnav.depth.PhotoNavigationResult
import com.example.campusnav.depth.PhotoRouteGuidance
import com.example.campusnav.depth.TestImage
import com.example.campusnav.depth.positionForDisplay
import com.example.campusnav.depth.freshCandidatePositions
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@Composable
fun CampusNavScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    var isMenuOpen by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var photoDemoRequest by remember { mutableStateOf(false) }
    var homePhotoDemo by remember { mutableStateOf<TestImage?>(null) }
    val settingsVisible = rememberUpdatedState(showSettings || homePhotoDemo != null)
    var asrState by remember { mutableStateOf(AsrUiState()) }
    var micLevel by remember { mutableStateOf(0f) }
    var resultHoldUntilMs by remember { mutableStateOf(0L) }
    var hasFineLocation by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED)
    }
    var hasCoarseLocation by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED)
    }
    var hasActivityRecognition by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
        )
    }
    var liveEnvironment by remember { mutableStateOf(LiveEnvironmentSnapshot()) }
    val stepSession = remember { DestinationStepSession() }
    var destinationSteps by remember { mutableStateOf<Long?>(null) }
    var stepInterrupted by remember { mutableStateOf(false) }
    var ttsReady by remember { mutableStateOf(false) }
    var ttsError by remember { mutableStateOf<String?>(null) }
    val ttsEngine = remember(context) { AndroidTtsEngine(context, onReady = { ttsReady = it }) }
    val depth = remember(context, ttsEngine) { CampusYoloRuntime(context, ttsEngine) }
    val lifecycle = LocalLifecycleOwner.current
    val liveEnvironmentMonitor = remember(context) {
        LiveEnvironmentMonitor(context) { snapshot ->
            mainExecutor.execute {
                liveEnvironment = snapshot
                val hardwareStepSensor = snapshot.sensors.any {
                    it.registered && (it.type == Sensor.TYPE_STEP_DETECTOR || it.type == Sensor.TYPE_STEP_COUNTER)
                }
                depth.updateStepSensor(snapshot.steps, snapshot.stepEpoch, snapshot.stepsReady && hardwareStepSensor)
                // Preserve sensor/step telemetry. Never treat counted steps as
                // proof of a metric-map coordinate or arrival at a room.
            }
        }
    }
    val livePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
        onResult = { grants ->
            hasFineLocation = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            hasCoarseLocation = grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            hasActivityRecognition = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                grants[Manifest.permission.ACTIVITY_RECOGNITION] == true ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
        }
    )

    fun enableLiveEnvironment() {
        val requested = buildList {
            if (!hasFineLocation && !hasCoarseLocation) {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !hasActivityRecognition) {
                add(Manifest.permission.ACTIVITY_RECOGNITION)
            }
        }
        if (requested.isEmpty()) liveEnvironmentMonitor.start(hasActivityRecognition)
        else livePermissionLauncher.launch(requested.toTypedArray())
    }

    LaunchedEffect(hasFineLocation, hasCoarseLocation, hasActivityRecognition, liveEnvironmentMonitor) {
        // Re-register when permissions change; start() alone is a no-op while running.
        liveEnvironmentMonitor.close()
        if (hasFineLocation || hasCoarseLocation || hasActivityRecognition) {
            liveEnvironmentMonitor.start(hasActivityRecognition)
        }
    }
    DisposableEffect(liveEnvironmentMonitor) {
        onDispose { liveEnvironmentMonitor.close() }
    }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { isGranted ->
            hasAudioPermission = isGranted
            if (!isGranted) {
                asrState = asrState.copy(
                    isListening = false,
                    errorMessage = "Izin mikrofon ditolak",
                    instruction = "Berikan izin mikrofon agar sistem dapat menerima perintah suara."
                )
            }
        }
    )

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { }
    )

    val asrEngine = remember(context) {
        AndroidSpeechAsr(
            context = context,
            onPartial = { partial ->
                if (SystemClock.elapsedRealtime() >= resultHoldUntilMs) {
                    asrState = asrState.copy(
                        transcript = "Mendengarkan",
                        instruction = "Mencocokkan perintah suara dengan daftar lokasi kampus.",
                        isListening = true,
                        errorMessage = null
                    )
                }
            },
            onFinal = { raw ->
                if (!settingsVisible.value) {
                    resultHoldUntilMs = SystemClock.elapsedRealtime() + RESULT_HOLD_MS
                    val decision = depth.handleVoice(raw)
                    asrState = asrState.copy(transcript = raw, instruction = decision.message,
                        isListening = true, errorMessage = null)
                }
            },
            onVolume = { level ->
                val adjustedLevel = (level * 2.4f).coerceIn(0f, 1f)
                if (kotlin.math.abs(adjustedLevel - micLevel) >= 0.035f) {
                    micLevel = adjustedLevel
                }
            },
            onSpeechStart = {
                // Recognition is paused during our own speech; no acoustic barge-in.
            },
            onError = { error ->
                asrState = asrState.copy(
                    isListening = false,
                    errorMessage = error.message,
                    instruction = error.message ?: "ASR offline belum dapat dijalankan."
                )
            }
        )
    }

    DisposableEffect(ttsEngine, asrEngine) {
        ttsEngine.onPlaybackChanged = { playing ->
            if (playing) ttsError = null
            asrEngine.setSpeechPlayback(playing)
        }
        ttsEngine.onSpeechError = { ttsError = it; depth.stopStepSimulationForSpeechError() }
        onDispose { ttsEngine.onPlaybackChanged = null; ttsEngine.onSpeechError = null }
    }

    DisposableEffect(context) {
        onDispose { ttsEngine.release() }
    }

    LaunchedEffect(Unit) {
        if (!hasAudioPermission) {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        NavigationService.start(context)
    }

    DisposableEffect(context) {
        onDispose { NavigationService.stop(context) }
    }

    LaunchedEffect(Unit) {
        ttsEngine.init { ready ->
            ttsReady = ready
            if (!ready) {
                asrState = asrState.copy(
                    instruction = "Text-to-Speech belum siap. Instruksi suara tidak dapat dibacakan."
                )
            }
        }
    }

    LaunchedEffect(hasAudioPermission, showSettings, homePhotoDemo != null) {
        if (hasAudioPermission && !showSettings && homePhotoDemo == null) {
            asrState = asrState.copy(
                isListening = true,
                instruction = "Memulai pengenal suara Android Bahasa Indonesia."
            )
            asrEngine.start()
        } else asrEngine.stop()
    }

    DisposableEffect(asrEngine) {
        onDispose { asrEngine.release() }
    }

    DisposableEffect(depth, lifecycle, asrEngine) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    depth.resume(settingsVisible.value)
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED && !settingsVisible.value) asrEngine.start()
                }
                Lifecycle.Event.ON_PAUSE -> { depth.pause(); asrEngine.stop() }
                else -> Unit
            }
        }
        lifecycle.lifecycle.addObserver(observer)
        if (lifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) depth.resume(settingsVisible.value)
        onDispose { lifecycle.lifecycle.removeObserver(observer); depth.close() }
    }
    LaunchedEffect(depth) { while (true) { delay(250); depth.tick() } }
    LaunchedEffect(depth.destination?.id) {
        if (depth.destination == null) {
            destinationSteps = null; stepInterrupted = false
        } else {
            stepSession.start(liveEnvironment)
            destinationSteps = stepSession.steps; stepInterrupted = stepSession.interrupted
        }
    }
    LaunchedEffect(liveEnvironment, depth.destination?.id) {
        if (depth.destination != null) {
            stepSession.observe(liveEnvironment)
            destinationSteps = stepSession.steps; stepInterrupted = stepSession.interrupted
        }
    }

    fun clearPhotoDemo() {
        homePhotoDemo?.bitmap?.takeUnless { it.isRecycled }?.recycle()
        homePhotoDemo = null
        depth.clearPhotoDemo()
        asrState = asrState.copy(transcript = "Mendengarkan", isListening = true, errorMessage = null)
    }
    fun openSettings() {
        if (homePhotoDemo != null) clearPhotoDemo()
        isMenuOpen = false; micLevel = 0f; asrEngine.stop(); depth.openSettings(); showSettings = true
    }
    fun openPhotoDemo() {
        if (homePhotoDemo != null) clearPhotoDemo()
        photoDemoRequest = true
        openSettings()
    }
    fun applyPhotoToHome(image: TestImage, frame: DetectionFrame, result: PhotoNavigationResult, spoken: String) {
        val pose = result.observation.pose ?: return
        homePhotoDemo?.bitmap?.takeUnless { it.isRecycled }?.recycle()
        homePhotoDemo = image
        depth.applyPhotoDemo(frame, pose, result.navigation.route, spoken)
        asrEngine.stop(); micLevel = 0f
        asrState = asrState.copy(transcript = "HASIL FOTO", instruction = spoken, isListening = false, errorMessage = null)
        showSettings = false; photoDemoRequest = false; isMenuOpen = false
    }

    if (showSettings) {
        CampusNavSettings(depth, onClose = {
            showSettings = false; photoDemoRequest = false; depth.closeSettings()
        }, startPhotoTest = photoDemoRequest, onApplyPhotoToHome = ::applyPhotoToHome)
    } else {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(NavBlack)
        ) {
        if (homePhotoDemo == null) {
            key(depth.captureAspect) {
                CameraBackground(onFrame = depth::analyze, analysisExecutor = depth.executor, aspectRatio = depth.captureAspect, onCameraError = depth::cameraError)
            }
        } else {
            Image(
                bitmap = homePhotoDemo!!.bitmap.asImageBitmap(),
                contentDescription = "Foto demo dengan hasil deteksi YOLO",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
        YoloBoxOverlay(depth.frame)
        if (homePhotoDemo == null) CameraOverlay()

        TopControls(
            isMenuOpen = isMenuOpen,
            onMenuClick = { isMenuOpen = !isMenuOpen },
            onSettingsClick = ::openSettings,
            modifier = Modifier.align(Alignment.TopCenter)
        )

        NavigationMenu(
            isOpen = isMenuOpen,
            onRepeat = { depth.handleVoice("ulangi instruksi") },
            onCancel = { depth.handleVoice("batalkan navigasi") },
            onOpenSamples = ::openSettings,
            onEnableLiveEnvironment = ::enableLiveEnvironment,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 16.dp, top = 82.dp, end = 16.dp)
        )

        if (homePhotoDemo == null) {
            OrbPositionStatus(
                depth = depth,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 96.dp)
            )
        }

        if (homePhotoDemo == null) {
            VoicePanel(
                transcript = asrState.transcript,
                instruction = when {
                    asrState.errorMessage != null -> asrState.instruction
                    ttsError != null -> ttsError!!
                    !ttsReady -> "Menyiapkan Text-to-Speech Bahasa Indonesia. Tunggu sebelum meminta arahan suara."
                    else -> depth.instruction
                },
                micLevel = micLevel,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        } else {
            PhotoHomeResultPanel(
                map = depth.map,
                pose = depth.pose,
                route = depth.route,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 18.dp, bottom = 28.dp)
                .size(44.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = .72f))
                .border(1.dp, Hairline, CircleShape)
                .clickable { if (homePhotoDemo == null) openPhotoDemo() else clearPhotoDemo() }
                .semantics { contentDescription = if (homePhotoDemo == null) "Upload foto untuk demo" else "Kembali ke kamera live" },
            contentAlignment = Alignment.Center
        ) {
            Text(if (homePhotoDemo == null) "↑" else "↻", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        }
        }
    }
}

@Composable
private fun PhotoHomeResultPanel(
    map: MetricMap?,
    pose: PoseEstimate?,
    route: MetricRoute?,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 84.dp)
    ) {
        val panelMaxHeight = (maxHeight * .48f).coerceAtLeast(200.dp)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = panelMaxHeight)
                .clip(RoundedCornerShape(22.dp))
                .background(Color.Black.copy(alpha = .88f))
                .border(1.dp, Hairline, RoundedCornerShape(22.dp))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Text("Foto input · estimasi", color = Color(0xffffc17a), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            if (pose == null) {
                Text("Koordinat saat ini belum tersedia.", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            } else {
                Text("Koordinat saat ini", color = Color.White.copy(alpha = .76f), fontSize = 13.sp)
                Text(
                    "X ${"%.2f".format(java.util.Locale.US, pose.position.x)}   ·   Y ${"%.2f".format(java.util.Locale.US, pose.position.y)}",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Acuan ${map?.items?.find { it.id == pose.landmarkId }?.name ?: pose.landmarkId}" +
                        (map?.segmentIdAt(pose.position)?.let { " · Ruas $it" } ?: ""),
                    color = Color.White.copy(alpha = .76f),
                    fontSize = 13.sp,
                )
            }
            if (route != null && map != null && pose != null) {
                val directions = if (pose.method == "visual_reference") listOf("Arah kamera tidak terukur; instruksi belok tidak tersedia.") else PhotoRouteGuidance.instructions(route, pose.headingDegrees, map.strideM)
                val totalSteps = route.walkingLegs(map.strideM).sumOf { it.steps }
                Text("Menuju ${route.destination.name}", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(
                    "$totalSteps langkah",
                    color = Color.White.copy(alpha = .88f),
                    fontSize = 14.sp,
                )
                directions.forEach { direction ->
                    Text(direction, color = Color.White, fontSize = 16.sp, lineHeight = 21.sp)
                }
                Text("Estimasi dari satu foto, bukan posisi live.", color = Color.White.copy(alpha = .68f), fontSize = 12.sp, lineHeight = 16.sp)
                if (pose.rangeExtrapolated) Text(
                    "Jarak di luar rentang kalibrasi kelas; hasil diekstrapolasi dan lebih tidak pasti.",
                    color = Color(0xffffc17a), fontSize = 12.sp, lineHeight = 16.sp,
                )
                Text("Panjang langkah belum dikalibrasi.", color = Color.White.copy(alpha = .68f), fontSize = 12.sp, lineHeight = 16.sp)
            } else {
                Text("Rute foto belum tersedia.", color = Color.White, fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun YoloBoxOverlay(frame: DetectionFrame?) {
    Canvas(Modifier.fillMaxSize()) {
        val current = frame ?: return@Canvas
        if (current.width <= 0 || current.height <= 0) return@Canvas
        val transform = CameraPreviewTransform.fillCenter(current.width, current.height, size.width, size.height)
            ?: return@Canvas
        val paint = Paint().apply { color = android.graphics.Color.GREEN; textSize = 28f; isAntiAlias = true }
        for (box in current.boxes) {
            val rect = transform.map(box)
            val boxColor = if (box.fresh) Color.Green else Color(0xffffbd55)
            paint.color = if (box.fresh) android.graphics.Color.GREEN else android.graphics.Color.rgb(255, 189, 85)
            drawRect(boxColor, Offset(rect.left, rect.top), androidx.compose.ui.geometry.Size(rect.width, rect.height), style = Stroke(3f))
            val track = box.trackId?.let { " #$it" }.orEmpty()
            val stale = if (box.fresh) "" else " · track"
            drawContext.canvas.nativeCanvas.drawText("${box.label} ${(box.confidence * 100).toInt()}%$track$stale", rect.left, rect.top.coerceAtLeast(30f), paint)
        }
    }
}

@Composable
private fun OrbPositionStatus(depth: CampusYoloRuntime, modifier: Modifier = Modifier) {
    var clock by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(depth) { while (true) { clock = SystemClock.elapsedRealtime(); delay(1000) } }
    val now = maxOf(clock, SystemClock.elapsedRealtime())
    val liveCandidates = freshCandidatePositions(depth.positionCandidates, now)
    val savedCandidates = depth.lockedCandidates?.takeIf { now >= it.timeMs && it.points.isNotEmpty() }
    val candidates = savedCandidates?.takeIf { it.timeMs > (depth.lockedPosition?.timeMs ?: -1L) }
    val display = if (candidates == null) positionForDisplay(depth.pose, depth.lockedPosition, now) else null
    // Before a position exists, show the loading/detection status; once X/Y exist, show only X and Y.
    val point = candidates?.points?.firstOrNull() ?: display?.position
    Column(modifier.background(Color.Black.copy(alpha = .8f), RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 12.dp)) {
        if (point == null) {
            Text(depth.status, color = Color.White, fontSize = 15.sp)
        } else {
            val fmt = { v: Double -> "%.1f".format(java.util.Locale.US, v) }
            Row(Modifier.fillMaxWidth().semantics { contentDescription = "Posisi X ${fmt(point.x)} meter, Y ${fmt(point.y)} meter" },
                horizontalArrangement = Arrangement.SpaceEvenly) {
                for ((axis, value) in listOf("X" to point.x, "Y" to point.y)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(axis, color = Color(0xffffd28b), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text(fmt(value), color = Color.White, fontSize = 56.sp, fontWeight = FontWeight.Bold)
                        Text("meter", color = Color.White.copy(alpha = .7f), fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun LocationBadge(
    depth: CampusYoloRuntime,
    destinationSteps: Long?,
    stepInterrupted: Boolean,
    stepSource: String,
    needsStepPermission: Boolean,
    onEnableSteps: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.66f))
            .border(1.dp, Hairline, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val live = depth.pose?.position
            fun displayed(point: MetricPoint?) = point?.takeIf { it.finite() }?.let {
                fun round(value: Double) = java.math.BigDecimal.valueOf(value).setScale(2, java.math.RoundingMode.HALF_UP).toDouble()
                MetricPoint(round(it.x), round(it.y))
            }
            val origin = displayed(live ?: depth.lockedPosition?.position)
            val destination = depth.destination
            val destinationPoint = displayed(destination?.position)
            fun pointText(point: MetricPoint?) = point?.let {
                "(${"%.2f".format(java.util.Locale.US, it.x)}, ${"%.2f".format(java.util.Locale.US, it.y)}) m"
            } ?: "(—, —)"
            Text("Koordinat asal (x₁, y₁)", color = Color.White.copy(alpha = .8f), fontSize = 14.sp)
            Text(pointText(origin), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            if (origin != null) Text(if (live != null) "Estimasi visual" else "Posisi tersimpan · bukan live",
                color = Color(0xffffd28b), fontSize = 12.sp)
            else Text(depth.status, color = Color.White.copy(alpha = .8f), fontSize = 12.sp, maxLines = 3)
            if (destination != null) {
                Text(if (stepInterrupted) "Hitungan terhenti; batalkan lalu pilih tujuan lagi"
                    else destinationSteps?.let { "Langkah sejak tujuan dipilih: $it" } ?: "Menunggu sensor langkah",
                    color = Color.White, fontSize = 14.sp)
                Text(stepSource, color = Color.White.copy(alpha = .75f), fontSize = 12.sp)
                if (needsStepPermission) Text("Aktifkan izin aktivitas", modifier = Modifier.clickable(onClick = onEnableSteps).padding(vertical = 6.dp),
                    color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text("Tujuan · ${destination.name} (x₂, y₂)", color = Color.White.copy(alpha = .8f), fontSize = 14.sp)
                Text(pointText(destinationPoint), color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                Text("Translasi (x₂−x₁, y₂−y₁)", color = Color.White.copy(alpha = .8f), fontSize = 14.sp)
                Text(pointText(coordinateTranslation(origin, destinationPoint)), color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                Text("Selisih koordinat, bukan jarak rute", color = Color.White.copy(alpha = .75f), fontSize = 12.sp)
            }
            if (depth.lockedDetection != null || depth.lockedPosition != null) {
                Text(
                    text = "Deteksi ulang",
                    modifier = Modifier.clickable { depth.clearDetectionAndPositionLocks() }
                        .semantics { contentDescription = "Lepas kunci dan deteksi ulang" }
                        .padding(vertical = 6.dp),
                    color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun CameraBackground(
    onFrame: (ImageProxy) -> Unit,
    analysisExecutor: java.util.concurrent.Executor,
    aspectRatio: Int,
    onCameraError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { isGranted -> hasCameraPermission = isGranted }
    )

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    if (hasCameraPermission) {
        CameraPreview(
            onFrame = onFrame,
            analysisExecutor = analysisExecutor,
            aspectRatio = aspectRatio,
            onCameraError = onCameraError,
            modifier = modifier.fillMaxSize()
        )
    } else {
        CameraPermissionFallback(modifier = modifier.fillMaxSize())
    }
}

@Composable
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
private fun CameraPreview(
    onFrame: (ImageProxy) -> Unit,
    analysisExecutor: java.util.concurrent.Executor,
    aspectRatio: Int,
    onCameraError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val cameraProviderFuture = remember { ProcessCameraProvider.getInstance(context) }
    val analysisUseCase = remember { AtomicReference<ImageAnalysis?>(null) }
    val previewUseCase = remember { AtomicReference<CameraPreviewUseCase?>(null) }
    val disposed = remember { AtomicBoolean(false) }

    DisposableEffect(analysisUseCase) {
        onDispose {
            disposed.set(true)
            val analysis = analysisUseCase.getAndSet(null)
            analysis?.clearAnalyzer()
            if (cameraProviderFuture.isDone) {
                val cases = listOfNotNull(previewUseCase.getAndSet(null), analysis)
                if (cases.isNotEmpty()) runCatching { cameraProviderFuture.get().unbind(*cases.toTypedArray()) }
            }
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { viewContext ->
            PreviewView(viewContext).apply {
                // Fill the phone viewport; the box overlay applies the same centered crop.
                scaleType = PreviewView.ScaleType.FILL_CENTER

                cameraProviderFuture.addListener(
                    {
                        if (disposed.get()) return@addListener
                        try {
                        val cameraProvider = cameraProviderFuture.get()
                        val resolution = ResolutionSelector.Builder()
                            .setAspectRatioStrategy(AspectRatioStrategy(aspectRatio, AspectRatioStrategy.FALLBACK_RULE_AUTO))
                            .setResolutionStrategy(ResolutionStrategy(if (aspectRatio == AspectRatio.RATIO_16_9) Size(640, 360) else Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                            .build()
                        // Display at high resolution; inference keeps the small 640 px analysis
                        // stream. Same aspect ratio keeps the same field of view, so the box
                        // overlay (normalized coordinates, FILL_CENTER crop) still lines up.
                        val previewResolution = ResolutionSelector.Builder()
                            .setAspectRatioStrategy(AspectRatioStrategy(aspectRatio, AspectRatioStrategy.FALLBACK_RULE_AUTO))
                            .setResolutionStrategy(ResolutionStrategy(if (aspectRatio == AspectRatio.RATIO_16_9) Size(1920, 1080) else Size(1440, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                            .build()
                        val preview = CameraPreviewUseCase.Builder()
                            .setResolutionSelector(previewResolution)
                            .build()
                            .also { it.surfaceProvider = surfaceProvider }
                        previewUseCase.set(preview)

                        val imageAnalysis = ImageAnalysis.Builder()
                            .setResolutionSelector(resolution)
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                            .build()
                            .also { useCase ->
                                analysisUseCase.set(useCase)
                                useCase.setAnalyzer(
                                    analysisExecutor
                                ) { imageProxy ->
                                    try {
                                        onFrame(imageProxy)
                                    } finally {
                                        imageProxy.close()
                                    }
                                }
                            }

                        // Prefer the phone's rear camera. Some Android environments,
                        // including Waydroid, expose only an external camera with no
                        // BACK lens facing; keep that camera usable rather than fail.
                        val useTestCamera = Build.PRODUCT.contains("waydroid", ignoreCase = true) && BuildConfig.TEST_CAMERA_ID.isNotEmpty()
                        // Fail closed if the explicitly requested camera is missing; do not
                        // silently treat frames from the physical webcam as test images.
                        val selector = if (useTestCamera) CameraSelector.Builder()
                            .addCameraFilter { cameras -> cameras.filter { Camera2CameraInfo.from(it).cameraId == BuildConfig.TEST_CAMERA_ID } }.build()
                            else if (cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA
                            else CameraSelector.Builder().addCameraFilter { cameras -> cameras.take(1) }.build()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            selector,
                            preview,
                            imageAnalysis
                        )
                        } catch (e: Exception) {
                            if (!disposed.get()) onCameraError("Kamera belum dapat digunakan: ${e.message}")
                        }
                    },
                    ContextCompat.getMainExecutor(viewContext)
                )
            }
        }
    )
}

@Composable
private fun CameraPermissionFallback(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "Izin kamera dibutuhkan untuk navigasi visual.",
            color = Color.White.copy(alpha = 0.72f),
            fontSize = 15.sp,
            lineHeight = 22.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 32.dp)
        )
    }
}

@Composable
private fun CameraOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.Black.copy(alpha = 0.46f),
                    Color.Black.copy(alpha = 0.08f),
                    Color.Black.copy(alpha = 0.10f),
                    Color.Black.copy(alpha = 0.94f)
                )
            )
        )
    }
}

@Composable
private fun TopControls(
    isMenuOpen: Boolean,
    onMenuClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        RoundIconButton(
            contentDescription = if (isMenuOpen) "Tutup menu" else "Buka menu",
            onClick = onMenuClick
        ) {
            MenuIcon()
        }

        RoundIconButton(
            contentDescription = "Pengaturan",
            onClick = onSettingsClick
        ) {
            SettingsIcon()
        }
    }
}

@Composable
private fun RoundIconButton(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .size(68.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.54f))
            .border(1.dp, Hairline, CircleShape)
            .clickable(onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun MenuIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(28.dp)) {
        val stroke = 2.2.dp.toPx()
        listOf(7.dp, 14.dp, 21.dp).forEach { yDp ->
            drawLine(
                color = Color.White,
                start = Offset(4.dp.toPx(), yDp.toPx()),
                end = Offset(24.dp.toPx(), yDp.toPx()),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun SettingsIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(29.dp)) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val stroke = 2.dp.toPx()
        drawCircle(Color.Transparent, radius = 8.dp.toPx(), center = center, style = Stroke(stroke))
        drawCircle(Color.White, radius = 3.3.dp.toPx(), center = center, style = Stroke(stroke))
        repeat(8) { index ->
            rotate(index * 45f, pivot = center) {
                drawLine(
                    color = Color.White,
                    start = Offset(center.x, 2.5.dp.toPx()),
                    end = Offset(center.x, 6.6.dp.toPx()),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
private fun NavigationMenu(
    isOpen: Boolean,
    onRepeat: () -> Unit,
    onCancel: () -> Unit,
    onOpenSamples: () -> Unit,
    onEnableLiveEnvironment: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = isOpen,
        modifier = modifier,
        enter = fadeIn(tween(160)) + slideInVertically(tween(160)) { -16 },
        exit = fadeOut(tween(140)) + slideOutVertically(tween(140)) { -16 }
    ) {
        Column(
            modifier = Modifier
                .width(320.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Color.Black.copy(alpha = 0.88f))
                .border(1.dp, Hairline, RoundedCornerShape(24.dp))
                .padding(8.dp)
        ) {
            MenuItem(title = "Denah & daftar ruangan", side = "POI", onClick = onOpenSamples)
            MenuItem(title = "Uji gambar & tujuan", side = "YOLO", onClick = onOpenSamples)
            MenuItem(title = "Aktifkan lokasi & sensor", side = "Live", onClick = onEnableLiveEnvironment)
            MenuItem(title = "Ulangi instruksi", side = "Voice", onClick = onRepeat)
            MenuItem(title = "Batalkan rute", side = "Stop", onClick = onCancel)
            MenuItem(title = "Kalibrasi YOLO & denah", side = "Settings", onClick = onOpenSamples)
        }
    }
}

@Composable
private fun MenuItem(
    title: String,
    side: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {}
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.3).sp
        )
        Text(
            text = side.uppercase(),
            color = Muted,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.9.sp
        )
    }
}

@Composable
private fun VoicePanel(
    transcript: String,
    instruction: String,
    micLevel: Float,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 22.dp)
    ) {
        val panelWidthModifier = if (maxWidth > 720.dp) {
            Modifier.width(560.dp)
        } else {
            Modifier.fillMaxWidth()
        }

        Column(
            modifier = panelWidthModifier.align(Alignment.BottomCenter),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            TranscriptCard(transcript = transcript, instruction = instruction, micLevel = micLevel)
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Voice-first navigation - Camera assisted",
                color = Color.White.copy(alpha = 0.38f),
                fontSize = 12.sp,
                letterSpacing = (-0.1).sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun TranscriptCard(
    transcript: String,
    instruction: String,
    micLevel: Float,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.10f),
                        Color.White.copy(alpha = 0.035f)
                    )
                )
            )
            .background(Color.Black.copy(alpha = 0.62f))
            .border(1.dp, Hairline, RoundedCornerShape(28.dp))
            .padding(start = 22.dp, top = 22.dp, end = 22.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Transcript".uppercase(),
            color = Color.White.copy(alpha = 0.56f),
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.9.sp,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = transcript,
            color = Color.White,
            fontSize = 42.sp,
            fontWeight = FontWeight.ExtraBold,
            lineHeight = 42.sp,
            letterSpacing = (-2.8).sp,
            textAlign = TextAlign.Center
        )
        Equalizer(micLevel = micLevel, modifier = Modifier.height(54.dp))
        Text(
            text = instruction,
            color = Color.White.copy(alpha = 0.58f),
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 22.sp,
            letterSpacing = (-0.3).sp,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun Equalizer(micLevel: Float, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val bars = 17
        repeat(bars) { index ->
            EqualizerBar(index = index, bars = bars, micLevel = micLevel)
            if (index != bars - 1) Spacer(modifier = Modifier.width(5.dp))
        }
    }
}

@Composable
private fun EqualizerBar(index: Int, bars: Int, micLevel: Float, modifier: Modifier = Modifier) {
    val center = (bars - 1) / 2f
    val distanceFromCenter = kotlin.math.abs(index - center) / center.coerceAtLeast(1f)
    val wave = 1f - distanceFromCenter
    val pattern = listOf(0.55f, 0.82f, 1f, 0.68f, 0.42f)[index % 5]
    val heightFraction = (0.14f + micLevel * (0.28f + wave * 0.72f) * pattern).coerceIn(0.14f, 1f)
    val alpha = (0.28f + micLevel * 0.72f).coerceIn(0.28f, 0.96f)

    Box(
        modifier = modifier
            .width(5.dp)
            .height(34.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .fillMaxHeight(heightFraction.coerceIn(0.28f, 1f))
                .clip(CircleShape)
                .background(Color.White.copy(alpha = alpha))
        )
    }
}

private val NavBlack = Color(0xFF000000)
private val Muted = Color.White.copy(alpha = 0.58f)
private val Hairline = Color.White.copy(alpha = 0.18f)
private const val RESULT_HOLD_MS = 2_500L

@Preview(showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun CampusNavScreenPreview() {
    CampusNavTheme {
        CampusNavScreen()
    }
}
