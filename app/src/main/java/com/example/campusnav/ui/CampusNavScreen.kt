package com.example.campusnav.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview as CameraPreviewUseCase
import androidx.camera.lifecycle.ProcessCameraProvider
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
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
import com.example.campusnav.ui.theme.CampusNavTheme
import kotlinx.coroutines.delay

private data class DemoVoiceState(
    val transcript: String,
    val instruction: String
)

private val demoVoiceStates = listOf(
    DemoVoiceState(
        transcript = "Ucapkan tujuan",
        instruction = "Sistem mendengarkan otomatis. Katakan nama lokasi kampus."
    ),
    DemoVoiceState(
        transcript = "Ruang dosen",
        instruction = "Tujuan dikenali. Menyiapkan rute terdekat."
    ),
    DemoVoiceState(
        transcript = "Jalan lurus",
        instruction = "Lanjut 12 meter, lalu belok kiri di koridor utama."
    ),
    DemoVoiceState(
        transcript = "Belok kiri",
        instruction = "Ikuti suara panduan sampai titik berikutnya."
    )
)

@Composable
fun CampusNavScreen(modifier: Modifier = Modifier) {
    var isMenuOpen by remember { mutableStateOf(false) }
    var demoIndex by remember { mutableIntStateOf(0) }
    val currentState = demoVoiceStates[demoIndex]

    LaunchedEffect(Unit) {
        while (true) {
            delay(2_800)
            demoIndex = (demoIndex + 1) % demoVoiceStates.size
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(NavBlack)
    ) {
        CameraBackground()
        CameraOverlay()

        TopControls(
            isMenuOpen = isMenuOpen,
            onMenuClick = { isMenuOpen = !isMenuOpen },
            modifier = Modifier.align(Alignment.TopCenter)
        )

        NavigationMenu(
            isOpen = isMenuOpen,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 16.dp, top = 82.dp, end = 16.dp)
        )

        VoicePanel(
            transcript = currentState.transcript,
            instruction = currentState.instruction,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

@Composable
private fun CameraBackground(modifier: Modifier = Modifier) {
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
        CameraPreview(modifier = modifier.fillMaxSize())
    } else {
        CameraPermissionFallback(modifier = modifier.fillMaxSize())
    }
}

@Composable
private fun CameraPreview(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val cameraProviderFuture = remember { ProcessCameraProvider.getInstance(context) }

    AndroidView(
        modifier = modifier,
        factory = { viewContext ->
            PreviewView(viewContext).apply {
                scaleType = PreviewView.ScaleType.FILL_CENTER

                cameraProviderFuture.addListener(
                    {
                        val cameraProvider = cameraProviderFuture.get()
                        val preview = CameraPreviewUseCase.Builder()
                            .build()
                            .also { it.surfaceProvider = surfaceProvider }

                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview
                        )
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
            onClick = {}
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
private fun NavigationMenu(isOpen: Boolean, modifier: Modifier = Modifier) {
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
            MenuItem(title = "Daftar lokasi", side = "POI")
            MenuItem(title = "Ulangi instruksi", side = "Voice")
            MenuItem(title = "Batalkan rute", side = "Stop")
            MenuItem(title = "Kalibrasi", side = "Beta")
        }
    }
}

@Composable
private fun MenuItem(title: String, side: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable { }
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
            TranscriptCard(transcript = transcript, instruction = instruction)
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
        Equalizer(modifier = Modifier.height(54.dp))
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
private fun Equalizer(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(11) { index ->
            EqualizerBar(index = index)
            if (index != 10) Spacer(modifier = Modifier.width(6.dp))
        }
    }
}

@Composable
private fun EqualizerBar(index: Int, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "equalizer-$index")
    val heightFraction by transition.animateFloat(
        initialValue = 0.2f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_200, delayMillis = index * 90),
            repeatMode = RepeatMode.Reverse
        ),
        label = "equalizer-height-$index"
    )
    val alpha by transition.animateFloat(
        initialValue = 0.36f,
        targetValue = 0.94f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_200, delayMillis = index * 90),
            repeatMode = RepeatMode.Reverse
        ),
        label = "equalizer-alpha-$index"
    )

    Box(
        modifier = modifier
            .width(5.dp)
            .height(34.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(5.dp)
                .fillMaxHeight(heightFraction.coerceIn(0.28f, 1f))
                .clip(CircleShape)
                .background(Color.White.copy(alpha = alpha))
        )
    }
}

private val NavBlack = Color(0xFF000000)
private val Muted = Color.White.copy(alpha = 0.58f)
private val Hairline = Color.White.copy(alpha = 0.18f)

@Preview(showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun CampusNavScreenPreview() {
    CampusNavTheme {
        CampusNavScreen()
    }
}
