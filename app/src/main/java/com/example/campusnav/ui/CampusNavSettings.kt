package com.example.campusnav.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.campusnav.depth.DetectionFrame
import com.example.campusnav.depth.PhotoNavigationResult
import com.example.campusnav.depth.TestImage

/** Settings within CampusNav. ASR/TTS remain owned by CampusNavScreen. */
@Composable
internal fun CampusNavSettings(
    depth: CampusYoloRuntime,
    onClose: () -> Unit,
    startPhotoTest: Boolean = false,
    onApplyPhotoToHome: ((TestImage, DetectionFrame, PhotoNavigationResult, String) -> Unit)? = null,
) {
    val context = LocalContext.current
    var photoTest by remember(startPhotoTest) { mutableStateOf(startPhotoTest) }
    var reviewB5 by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    val importMap = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                val data = StringBuilder(); val buffer = CharArray(8192)
                while (true) { val n = reader.read(buffer); if (n < 0) break; data.append(buffer, 0, n); require(data.length <= 2_000_000) { "Denah terlalu besar" } }
                data.toString()
            } ?: error("File tidak dapat dibaca")
            depth.importMap(text); notice = depth.status
        } catch (e: Exception) { notice = "Import ditolak: ${e.message}" }
    }
    val map = depth.map
    if (reviewB5) {
        B5ReviewScreen(onBack = { reviewB5 = false }, preview = depth.b5Preview)
        return
    }
    if (photoTest && map != null) {
        ObjectDepthTestScreen(map, depth.profiles, onBack = { if (startPhotoTest) onClose() else photoTest = false },
            initialLandmarkId = null, initialFov = depth.fovText, initialExperimental = true,
            initialPhotoHeading = "", demoMode = startPhotoTest,
            autoOpenPicker = startPhotoTest && onApplyPhotoToHome != null,
            onApplyToHome = onApplyPhotoToHome)
        return
    }
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().background(Color(0xfff0f6f3)).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = onClose) { Text("← Kembali ke CampusNav") }
        Text("Pengaturan CampusNav v2", style = MaterialTheme.typography.headlineSmall)
        Text("DRAFT: ORB dan objek B5 dipakai untuk estimasi eksperimen. Rute hanya simulasi visual; navigasi dan arahan berjalan belum tersedia. Jika pernah mengimpor peta, periksa nama peta aktif di bawah.", color = MaterialTheme.colorScheme.error)
        Button(onClick = { reviewB5 = true }) { Text("Lihat denah B5 & titik pilihan") }
        Text("ASR Android & TTS tetap aktif pada alur utama. Visi: YOLO26n + denah metrik.")
        Button(enabled = map != null, onClick = { photoTest = true }) { Text("Uji gambar & tujuan") }
        OutlinedButton(onClick = { importMap.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) { Text("Import / perbarui denah JSON") }
        if (notice.isNotBlank()) Text(notice)
        Text("${map?.name ?: "Denah belum tersedia"} · ${if (map?.ready == true) "Terkonfirmasi" else "DRAFT"}", style = MaterialTheme.typography.titleMedium)
        if (map != null) MetricMapCanvas(map, null, null, depth.landmarkId)
        Card { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Landmark & kalibrasi", style = MaterialTheme.typography.titleMedium)
            Text("Pilih objek fisik yang benar-benar terlihat. Kelas meja/kursi saja belum membuktikan identitas landmark.")
            if(depth.unmappedDetectionClasses.isNotEmpty()) Text("Belum ada koordinat untuk: ${depth.unmappedDetectionClasses.joinToString()}. Tambahkan kelas ini di Denah Studio beserta ruas dan offset, lalu import ekspor JSON di bawah.",color=MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = { depth.selectLandmark(null) }, modifier = Modifier.fillMaxWidth()) { Text("${if (depth.landmarkId == null) "✓ " else ""}Otomatis jika satu landmark cocok (eksperimen)") }
            map?.items?.filter { it.type == "landmark" && it.position != null }?.forEach { item ->
                OutlinedButton(onClick = { depth.selectLandmark(item.id) }, modifier = Modifier.fillMaxWidth()) { Text("${if (depth.landmarkId == item.id) "✓ " else ""}${item.name}") }
            }
            Text("Arah berarti sumbu pada gambar denah, bukan atas foto/layar HP. Tahan HP potret tegak dan kamera sejajar lantai:")
            for (row in listOf(listOf("Kanan denah · 0°" to 0.0, "Atas denah · 90°" to 90.0), listOf("Kiri denah · 180°" to 180.0, "Bawah denah · −90°" to -90.0))) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { (name, angle) -> OutlinedButton(onClick = { depth.align(angle) }, modifier = Modifier.weight(1f)) { Text(name) } }
                }
            }
            Text("Contoh Ruas 03: jika berdiri di garis mendatar dan printer di denah berada di kiri, arah kamera = Kiri 180°. Atas 90° menunjuk ruas vertikal, sehingga solver dapat memilih Ruas 02.", style = MaterialTheme.typography.bodySmall)
            Text(depth.status)
            Text("Koordinat koridor dihitung otomatis setelah arah dikalibrasi. FOV manual tidak diperlukan; hasil merupakan perkiraan di garis tengah jalur.")
            Text("Mode navigasi suara tidak aktif pada build ini; hasil visual adalah eksperimen.")
        } }
        Card { Column(Modifier.padding(14.dp)) {
            Text("Ruangan pada denah", style = MaterialTheme.typography.titleMedium)
            map?.items?.filter { it.type == "room" }?.forEach { Text("${it.id} · ${it.name}${if (it.position == null) " — belum dipetakan" else ""}") }
        } }
        Text("Denah DRAFT tetap dibatasi. Uji gambar dan laporan XY tidak disuntikkan ke posisi live. Setelah kembali, tunggu pengamatan YOLO baru.", style = MaterialTheme.typography.bodySmall)
    }
}
