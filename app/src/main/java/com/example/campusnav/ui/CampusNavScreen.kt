package com.example.campusnav.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Paint
import android.os.Build
import android.os.SystemClock
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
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
import com.example.campusnav.ui.theme.CampusNavTheme
import com.example.campusnav.depth.DetectionFrame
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
    val settingsVisible = rememberUpdatedState(showSettings)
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
    var ttsReady by remember { mutableStateOf(false) }
    val ttsEngine = remember(context) { AndroidTtsEngine(context, onReady = { ttsReady = it }) }
    val depth = remember(context, ttsEngine) { CampusYoloRuntime(context, ttsEngine) }
    val lifecycle = LocalLifecycleOwner.current
    val liveEnvironmentMonitor = remember(context) {
        LiveEnvironmentMonitor(context) { snapshot ->
            mainExecutor.execute {
                liveEnvironment = snapshot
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
                if (ttsEngine.isSpeaking()) {
                    ttsEngine.stop()
                }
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

    LaunchedEffect(hasAudioPermission, showSettings) {
        if (hasAudioPermission && !showSettings) {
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
        if (lifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) depth.resume(showSettings)
        onDispose { lifecycle.lifecycle.removeObserver(observer); depth.close() }
    }
    LaunchedEffect(depth) { while (true) { delay(250); depth.tick() } }

    fun openSettings() { isMenuOpen = false; micLevel = 0f; asrEngine.stop(); depth.openSettings(); showSettings = true }

    if (showSettings) {
        CampusNavSettings(depth, onClose = { showSettings = false; depth.closeSettings() })
    } else {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(NavBlack)
        ) {
        key(depth.captureAspect) {
            CameraBackground(onFrame = depth::analyze, analysisExecutor = depth.executor, aspectRatio = depth.captureAspect, onCameraError = depth::cameraError)
        }
        YoloBoxOverlay(depth.frame)
        CameraOverlay()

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

        LocationBadge(
            depth = depth,
            liveEnvironment = liveEnvironment,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 96.dp)
        )

        depth.pose?.let { position -> depth.map?.let { map ->
            Box(Modifier.align(Alignment.CenterEnd).padding(end = 16.dp).width(210.dp)) {
                MetricMapCanvas(map, position, depth.route, position.landmarkId, compact = true)
            }
        } }

        VoicePanel(
            transcript = asrState.transcript,
            instruction = when {
                asrState.errorMessage != null -> asrState.instruction
                !ttsReady -> "Menyiapkan Text-to-Speech Bahasa Indonesia. Tunggu sebelum meminta arahan suara."
                else -> depth.instruction
            },
            micLevel = micLevel,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
        }
    }
}

@Composable
private fun YoloBoxOverlay(frame: DetectionFrame?) {
    Canvas(Modifier.fillMaxSize()) {
        val current = frame ?: return@Canvas
        if (current.width <= 0 || current.height <= 0) return@Canvas
        val scale = minOf(size.width / current.width, size.height / current.height)
        val ox = (size.width - current.width * scale) / 2
        val oy = (size.height - current.height * scale) / 2
        val paint = Paint().apply { color = android.graphics.Color.GREEN; textSize = 28f; isAntiAlias = true }
        for (box in current.boxes) {
            val x = ox + (box.left * current.width * scale).toFloat()
            val y = oy + (box.top * current.height * scale).toFloat()
            drawRect(Color.Green, Offset(x, y), androidx.compose.ui.geometry.Size((box.width * current.width * scale).toFloat(), (box.height * current.height * scale).toFloat()), style = Stroke(3f))
            drawContext.canvas.nativeCanvas.drawText("${box.label} ${(box.confidence * 100).toInt()}%", x, y.coerceAtLeast(30f), paint)
        }
    }
}

@Composable
private fun LocationBadge(
    depth: CampusYoloRuntime,
    liveEnvironment: LiveEnvironmentSnapshot,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.66f))
            .border(1.dp, Hairline, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = "Koordinat kamera · ${if (depth.pose?.experimental == true) "eksperimen" else "YOLO"}",
                color = Color.White.copy(alpha = 0.9f), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(text = depth.pose?.let { "X ${"%.2f".format(it.position.x)} m · Y ${"%.2f".format(it.position.y)} m" }
                ?: "X — · Y — · menunggu posisi yang valid", color = Color.White, fontSize = 13.sp)
            if (depth.pose?.method == "corridor_centerline") Text("Garis tengah · Ruas ${depth.map?.segmentIdAt(depth.pose!!.position) ?: "?"} · arah foto menentukan ruas", color = Color.White.copy(alpha = .8f), fontSize = 10.sp)
            Text(text = depth.status, color = Color.White.copy(alpha = 0.8f), fontSize = 10.sp, maxLines = 3)
            depth.frame?.let { frame ->
                Text(text = frame.boxes.take(4).joinToString(" · ") { "${it.label} ${(it.confidence * 100).toInt()}%" }.ifBlank { "Belum ada objek yang terdeteksi" },
                    color = Color.White.copy(alpha = 0.8f), fontSize = 10.sp)
            }
            Text(
                text = "Langkah sesi: ${liveEnvironment.steps} · ${liveEnvironment.stepSource}",
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 10.sp,
            )
            liveEnvironment.location?.let { fix ->
                val accuracy = if (fix.accuracyMeters.isFinite()) "±${fix.accuracyMeters.toInt()} m" else "akurasi n/a"
                Text(
                    text = "${fix.provider}: ${"%.5f".format(fix.latitude)}, ${"%.5f".format(fix.longitude)} · $accuracy",
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 10.sp,
                )
            }
            val registeredCount = liveEnvironment.sensors.count { it.registered }
            if (liveEnvironment.sensors.isNotEmpty()) {
                Text(
                    text = "Sensor live: $registeredCount/${liveEnvironment.sensors.size} terdaftar${liveEnvironment.message.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()}",
                    color = Color.White.copy(alpha = 0.68f),
                    fontSize = 9.sp,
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
                scaleType = PreviewView.ScaleType.FIT_CENTER

                cameraProviderFuture.addListener(
                    {
                        if (disposed.get()) return@addListener
                        try {
                        val cameraProvider = cameraProviderFuture.get()
                        val resolution = ResolutionSelector.Builder()
                            .setAspectRatioStrategy(AspectRatioStrategy(aspectRatio, AspectRatioStrategy.FALLBACK_RULE_AUTO))
                            .setResolutionStrategy(ResolutionStrategy(if (aspectRatio == AspectRatio.RATIO_16_9) Size(640, 360) else Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                            .build()
                        val preview = CameraPreviewUseCase.Builder()
                            .setResolutionSelector(resolution)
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

                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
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
