package com.example.campusnav.ui

import android.graphics.Paint
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.campusnav.depth.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

private fun meters(value: Double) = "%.2f".format(Locale.US, value)
private data class PhotoCalculation(val result: PhotoNavigationResult?, val report: String?, val error: String?)

@Composable
fun ObjectDepthTestScreen(
    map: MetricMap, profiles: List<RangeProfile>, onBack: () -> Unit,
    initialLandmarkId: String? = null, initialFov: String = "60", initialExperimental: Boolean = true,
    startingImage: TestImage? = null, initialPhotoHeading: String = "", demoMode: Boolean = false,
    autoOpenPicker: Boolean = false,
    onApplyToHome: ((TestImage, DetectionFrame, PhotoNavigationResult, String) -> Unit)? = null
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    val modelSha = remember { runCatching { JSONObject(context.assets.open("object_depth/manifest.json").bufferedReader().use { it.readText() }).getJSONObject("files").getString("detector.tflite") }.getOrNull() }
    var image by remember { mutableStateOf(startingImage) }
    var detected by remember { mutableStateOf<DetectionFrame?>(null) }
    var landmark by remember { mutableStateOf(initialLandmarkId) }
    var destination by remember { mutableStateOf<String?>(null) }
    var heading by remember { mutableStateOf(initialPhotoHeading) }
    val initialHeading = initialPhotoHeading.toDoubleOrNull()?.takeIf { it.isFinite() }
    var baseHeading by remember { mutableStateOf(initialHeading?.let { initial -> listOf(0.0, 90.0, 180.0, -90.0).minBy { abs(DepthMath.normalize(it - initial)) } }) }
    var cameraYawOffset by remember { mutableDoubleStateOf(0.0) }
    var fov by remember { mutableStateOf(initialFov) }
    var experimental by remember { mutableStateOf(initialExperimental) }
    var automaticGeometry by remember { mutableStateOf(true) }
    var assumptionsOpen by remember { mutableStateOf(false) }
    var trueX by remember { mutableStateOf("") }; var trueY by remember { mutableStateOf("") }
    var parametersOpen by remember { mutableStateOf(false) }
    var truthOpen by remember { mutableStateOf(false) }
    var routeRequested by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("Pilih gambar lalu deteksi. Koordinat dihitung otomatis; tujuan dipilih sesudahnya.") }
    var pendingExport by remember { mutableStateOf<String?>(null) }
    fun invalidate() { routeRequested = false; revision++ }

    // Pose is independent of destination. Parameter edits re-evaluate geometry,
    // not YOLO, and never require pressing a second coordinate button.
    // Geometry is cheap and synchronous. Derived state cannot get cleared while
    // a LaunchedEffect with unchanged keys fails to restart (e.g. reselect Auto).
    val calculation = remember(map, profiles, detected, image?.sha256, landmark, heading, fov,
         experimental, automaticGeometry, trueX, trueY, destination, routeRequested, revision, cameraYawOffset, demoMode) {
        val calculateRoute = routeRequested || (demoMode && destination != null)
        val frame = detected
        if (frame == null) PhotoCalculation(null, null, null) else try {
            val x = trueX.toDoubleOrNull(); val y = trueY.toDoubleOrNull()
            val truth = if (x != null && y != null && x.isFinite() && y.isFinite()) MetricPoint(x, y) else null
            val evaluated = PhotoNavigationTest.evaluate(map, profiles, frame.boxes, frame.width, frame.height,
                landmark, if (calculateRoute) destination else null, heading.toDoubleOrNull(),
                fov.toDoubleOrNull() ?: Double.NaN, experimental, truth, automaticGeometry,
                image?.focal35mm, image?.digitalZoom)
            val serialized = runCatching { photoReport(image, frame, map, modelSha, landmark, destination, heading.toDoubleOrNull(),
                fov.toDoubleOrNull(), experimental, truth, evaluated, calculateRoute, automaticGeometry, cameraYawOffset) }
            PhotoCalculation(evaluated, serialized.getOrNull(), serialized.exceptionOrNull()?.let { "Ekspor laporan gagal: ${it.message}" })
        } catch (e: Exception) { PhotoCalculation(null, null, "Perhitungan ditolak: ${e.message}") }
    }
    val result = calculation.result
    val report = calculation.report
    val chooseImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            if (image != null) {
                if (demoMode) {
                    cameraYawOffset = 0.0
                    baseHeading = null
                    heading = "" // A different photo has its own unknown capture direction.
                } else heading = "" // never silently reuse another photo's heading
            }
            trueX = ""; trueY = ""; invalidate(); image = null; detected = null; busy = true
            val version = revision
            scope.launch {
                try {
                    val loaded = withContext(Dispatchers.IO) { TestImageLoader.load(context, uri) }
                    if (version == revision) { image = loaded; message = "Gambar siap. Tekan Deteksi gambar dengan YOLO." }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { if (version == revision) message = "Gambar ditolak: ${e.message}" }
                finally { busy = false }
            }
        }
    }
    LaunchedEffect(autoOpenPicker) {
        if (autoOpenPicker && image == null) chooseImage.launch(arrayOf("image/*"))
    }
    val saveReport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val content = pendingExport
        if (uri != null && content != null) try {
            context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(content) } ?: error("File tidak dapat ditulis")
            message = "Laporan disimpan. Posisi live tidak diubah."
        } catch (e: Exception) { message = "Ekspor gagal: ${e.message}" }
        pendingExport = null
    }

    Column(Modifier.fillMaxSize().background(Color(0xfff0f6f3)).statusBarsPadding().navigationBarsPadding()
        .verticalScroll(scroll).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = onBack) { Text(if (demoMode) "← Kembali ke Home" else "← Kembali ke pengaturan") }
        Text(if (demoMode) "Demo lokasi dari foto" else "Pengaturan & pengujian", style = MaterialTheme.typography.headlineSmall)
        Text(if (demoMode) "Deteksi foto → suara → Home" else "1 · Deteksi → koordinat & denah", style = MaterialTheme.typography.titleLarge)
        Text(if (demoMode) "FOTO INPUT · koordinat dan rute adalah estimasi dari satu foto. Denah ${if (map.ready) "terkonfirmasi" else "DRAFT"}."
            else "SIMULASI FOTO · tidak menjadi posisi live atau izin navigasi nyata. Denah ${if (map.ready) "terkonfirmasi" else "DRAFT"}.",
            color = Color(0xff95531c), style = MaterialTheme.typography.labelLarge)
        Text(if (demoMode) "Pilih foto, arah saat foto diambil, dan tujuan. Setelah analisis berhasil, Apply at Home menampilkan koordinat serta seluruh langkah rute di layar utama."
            else "Pilih gambar + arah foto, lalu deteksi. Mode otomatis tidak membutuhkan FOV manual; posisi diproyeksikan ke garis tengah koridor.", style = MaterialTheme.typography.bodySmall)
        Text("Arah kamera saat FOTO diambil · sesuai sumbu DENAH, bukan atas gambar foto", style = MaterialTheme.typography.titleMedium)
        for (row in listOf(listOf("→ Kanan · 0°" to "0", "↑ Atas denah · 90°" to "90"), listOf("← Kiri · 180°" to "180", "↓ Bawah · −90°" to "-90"))) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { (label, degrees) -> OutlinedButton(enabled = !busy, modifier = Modifier.weight(1f), onClick = {
                    if (demoMode) {
                        baseHeading = degrees.toDouble()
                        heading = DepthMath.headingAfterCameraYaw(degrees.toDouble(), cameraYawOffset).toString()
                    } else heading = degrees
                    invalidate()
                }) { Text("${if ((if (demoMode) baseHeading else heading.toDoubleOrNull()) == degrees.toDouble()) "✓ " else ""}$label") } }
            }
        }
        if (demoMode) {
            Text("Sudut kamera relatif terhadap arah dasar", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Kiri · −15°" to -15.0, "Normal · 0°" to 0.0, "Kanan · +15°" to 15.0).forEach { (label, offset) ->
                    OutlinedButton(enabled = !busy && baseHeading != null, modifier = Modifier.weight(1f), onClick = {
                        cameraYawOffset = offset
                        // Map heading is CCW from +X; the user-facing yaw sign is right-positive.
                        heading = baseHeading?.let { DepthMath.headingAfterCameraYaw(it, cameraYawOffset) }?.toString() ?: ""
                        invalidate()
                    }) { Text("${if (baseHeading != null && cameraYawOffset == offset) "✓ " else ""}$label") }
                }
            }
            Text(heading.toDoubleOrNull()?.let { "Arah yang dipilih: ${"%.1f".format(Locale.US, it)}° pada denah. Offset hanya mengubah arah kamera, bukan memutar foto." }
                ?: "Arah foto belum diketahui. Pilih arah hanya jika diketahui; jangan menebak.", style = MaterialTheme.typography.bodySmall)
            Text("Tujuan perjalanan", style = MaterialTheme.typography.titleMedium)
            ItemPicker("Tujuan ruangan", map.items.filter { it.type == "room" && it.position != null && it.waypointNodeId != null }, destination, !busy) {
                destination = it
                invalidate()
            }
            Text("Pilih tujuan sebelum deteksi. Rute dihitung otomatis setelah posisi dari foto tersedia.", style = MaterialTheme.typography.bodySmall)
        }
        if (!demoMode) Text("Petunjuk Ruas 03: jika kamera berada di garis mendatar dan printer yang dipetakan di kiri menjadi sasaran, pilih ← Kiri · 180°. ↑ Atas · 90° artinya kamera menghadap vertikal pada denah dan hasilnya dapat jatuh di Ruas 02.", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = { parametersOpen = !parametersOpen }) { Text("Landmark, arah foto & parameter") }
        if (parametersOpen) Card { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ItemPicker("Landmark fisik", map.items.filter { it.type == "landmark" }, landmark, !busy, allowAutomatic = true) { landmark = it; invalidate() }
            if (!demoMode) OutlinedTextField(heading, { heading = it; invalidate() }, enabled = !busy, singleLine = true,
                label = { Text("Arah kamera PADA FOTO (derajat denah)") }, supportingText = { Text("0=kanan, 90=atas, 180=kiri, −90=bawah. Bukan arah HP sekarang.") })
            Row { Checkbox(automaticGeometry, { automaticGeometry = it; invalidate() }, enabled = !busy)
                Text("Otomatis: estimasi di garis tengah koridor (tanpa FOV manual)", Modifier.padding(top = 10.dp)) }
            if (!automaticGeometry) OutlinedTextField(fov, { fov = it; invalidate() }, enabled = !busy, singleLine = true,
                label = { Text("FOV horizontal foto") }, supportingText = { Text("60° hanya contoh. Harus sesuai kamera/lensa/FOV data pengukuran.") })
            Row { Checkbox(experimental, { experimental = it; invalidate() }, enabled = !busy)
                Text("Mode eksperimen: kelas unik pada denah diasumsikan objek fisik yang sama, dengan jarak horizontal. Tetap pastikan identitasnya.", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall) }
        } }
        Button(enabled = !busy, onClick = { chooseImage.launch(arrayOf("image/*")) }) { Text(if (demoMode) "Upload / ganti foto" else "Pilih / ganti gambar") }
        image?.let { selected ->
            PhotoBoxPreview(selected, detected)
            Button(enabled = !busy && (!demoMode || destination != null), modifier = Modifier.testTag("detect_photo"), onClick = {
                if (!busy) {
                    invalidate(); detected = null; busy = true; message = "Mendeteksi objek dan menghitung posisi…"
                    val version = revision
                    scope.launch {
                        try {
                            val frame = withContext(Dispatchers.Default) { YoloDetector(context).use { it.detect(selected.bitmap) } }
                            if (version == revision) { detected = frame; message = "${frame.boxes.size} objek · ${frame.inferenceMs} ms. Koordinat atau alasan penolakannya ada di bawah." }
                        } catch (e: CancellationException) { throw e }
                        catch (e: LinkageError) { if (version == revision) message = "Runtime YOLO gagal: ${e.message}" }
                        catch (e: Exception) { if (version == revision) message = "Deteksi gagal: ${e.message}" }
                        finally { busy = false }
                    }
                }
            }) { Text(if (demoMode) "Analisis foto & hitung rute" else "Deteksi gambar dengan YOLO") }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(message)

        detected?.let { frame ->
            val fix = result?.observation?.pose
            val association = LandmarkAssociation.resolve(map, profiles, frame.boxes, landmark, experimental)
            val blockers = PhotoInputDiagnostics.issues(map, profiles, frame.boxes, frame.width, frame.height,
                landmark, heading.toDoubleOrNull(), fov.toDoubleOrNull(), experimental, automaticGeometry)
            Card(Modifier.testTag("photo_coordinates")) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Koordinat kamera", style = MaterialTheme.typography.titleLarge)
                Text(if (fix != null) "X ${meters(fix.position.x)} m · Y ${meters(fix.position.y)} m" else "X — · Y — (belum dapat dihitung)", style = MaterialTheme.typography.titleMedium)
                if (fix != null) {
                    Text("ESTIMASI EKSPERIMEN · acuan ${map.items.find { it.id == fix.landmarkId }?.name ?: fix.landmarkId}")
                    Text("Jarak empiris ${meters(fix.empiricalDistanceM)} m. Bukan bukti akurasi posisi lapangan.", style = MaterialTheme.typography.bodySmall)
                    if (fix.rangeExtrapolated) Text("EKSTRAPOLASI · ukuran objek di luar rentang kalibrasi kelas; posisi ini lebih tidak pasti.",
                        color = Color(0xff95531c), style = MaterialTheme.typography.labelLarge)
                    if (fix.method == "corridor_centerline") {
                        Text("PROYEKSI GARIS TENGAH KORIDOR · bukan posisi 2D presisi bebas", color = Color(0xff95531c), style = MaterialTheme.typography.labelLarge)
                        Text("Jalur terpilih: Ruas ${map.segmentIdAt(fix.position) ?: "belum diketahui"}. Untuk koridor mendatar, arah foto kiri/kanan; arah atas/bawah memilih ruas tegak.", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = { assumptionsOpen = !assumptionsOpen }) { Text("Asumsi & penyesuaian otomatis") }
                        if (assumptionsOpen) fix.assumptions.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                    }
                } else {
                    Text(calculation.error ?: result?.observation?.message ?: "Perhitungan belum tersedia. Jalankan deteksi ulang.", Modifier.testTag("photo_coordinate_reason"))
                    blockers.filter { it != result?.observation?.message }.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                    OutlinedButton(onClick = { parametersOpen = true; scope.launch { scroll.animateScrollTo(0) } }) { Text("Lengkapi landmark / arah foto") }
                }
                if (association.automatic) Text(association.message, style = MaterialTheme.typography.bodySmall)
                Text("Ukuran foto: ${frame.width}×${frame.height} (${PhotoInputDiagnostics.ratioName(frame.width.toDouble() / frame.height)})", style = MaterialTheme.typography.bodySmall)
                frame.boxes.take(8).forEach { Text("${it.label} ${(it.confidence * 100).toInt()}%", style = MaterialTheme.typography.bodySmall) }
            } }
            // The map and blue marker do not depend on selecting a destination.
            MetricMapCanvas(map, fix, result?.navigation?.route, fix?.landmarkId ?: association.id)

            Card { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (demoMode) "Rute ke tujuan" else "2 · Tambahkan tujuan ruangan", style = MaterialTheme.typography.titleLarge)
                if (!demoMode) ItemPicker("Tujuan ruangan", map.items.filter { it.type == "room" && it.position != null && it.waypointNodeId != null }, destination, !busy) { destination = it; invalidate() }
                if (!demoMode) Button(enabled = !busy, modifier = Modifier.testTag("calculate_photo_steps"), onClick = { routeRequested = true }) { Text("Hitung langkah ke ruangan") }
                if (routeRequested || (demoMode && destination != null)) {
                    val route = result?.navigation?.route
                    if (route == null || fix == null) Text(calculation.error ?: result?.navigation?.message ?: "Rute belum dapat dihitung. Periksa data posisi.")
                    else {
                        val directions = PhotoRouteGuidance.instructions(route, fix.headingDegrees, map.strideM)
                        Text("Tujuan: ${route.destination.name}", style = MaterialTheme.typography.titleMedium)
                        Text("Koordinat saat ini: X ${meters(fix.position.x)} m · Y ${meters(fix.position.y)} m")
                        Text("Total perkiraan ${route.walkingLegs(map.strideM).sumOf { it.steps }} langkah", modifier = Modifier.testTag("photo_total_steps"), style = MaterialTheme.typography.titleLarge)
                        directions.forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
                        if (route.previewOnly || fix.experimental) {
                            Text("SIMULASI dari foto · panjang langkah belum dikalibrasi. Bukan panduan berjalan tervalidasi.",
                                color = Color(0xff95531c), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else if (demoMode) {
                    Text("Pilih tujuan untuk melihat instruksi rute setelah foto dianalisis.", style = MaterialTheme.typography.bodySmall)
                }
            } }
            if (!demoMode) {
                OutlinedButton(onClick = { truthOpen = !truthOpen }) { Text("Ground truth & laporan akurasi") }
                if (truthOpen) {
                    OutlinedTextField(trueX, { trueX = it; invalidate() }, label = { Text("X kamera sebenarnya (m)") }, singleLine = true)
                    OutlinedTextField(trueY, { trueY = it; invalidate() }, label = { Text("Y kamera sebenarnya (m)") }, singleLine = true)
                    Text(result?.groundTruthPositionErrorM?.let { "Galat satu sampel: ${meters(it)} m." } ?: "Galat belum diketahui. Isi X/Y ground truth yang valid; jangan gunakan koordinat objek sebagai posisi kamera.")
                }
                Button(enabled = report != null, onClick = { pendingExport = report; saveReport.launch("campusnav-photo-test.json") }) { Text("Simpan laporan JSON") }
            }
            if (demoMode && fix != null && image != null && result?.navigation?.route != null && onApplyToHome != null) {
                Button(
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().testTag("apply_photo_home"),
                    onClick = {
                        val route = result.navigation.route
                        val spoken = PhotoRouteGuidance.narration(map, fix, route)
                        image?.let { onApplyToHome.invoke(it, frame, result, spoken) }
                    }
                ) { Text("Apply at Home") }
            } else if (demoMode && detected != null && destination != null) {
                Text("Apply at Home muncul setelah posisi dan rute berhasil dihitung.", color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        Text(if (demoMode) "Foto diproses di perangkat. Hasil Home bersumber dari foto input; satu gambar tidak dianggap tiga pengamatan live."
            else "Foto tidak diunggah. Hasil foto tidak menjadi posisi Home. Satu gambar tidak dianggap tiga pengamatan live.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable private fun PhotoBoxPreview(image: TestImage, frame: DetectionFrame?) {
    Box(Modifier.fillMaxWidth().height(280.dp).background(Color.Black)) {
        Image(image.bitmap.asImageBitmap(), "Gambar pengujian", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        Canvas(Modifier.fillMaxSize()) {
            val f = frame ?: return@Canvas
            val scale = min(size.width / f.width, size.height / f.height)
            val ox = (size.width - f.width * scale) / 2; val oy = (size.height - f.height * scale) / 2
            val paint = Paint().apply { color = android.graphics.Color.GREEN; textSize = 26f; isAntiAlias = true }
            f.boxes.forEach { box ->
                val x = ox + (box.left * f.width * scale).toFloat(); val y = oy + (box.top * f.height * scale).toFloat()
                drawRect(Color.Green, Offset(x, y), Size((box.width * f.width * scale).toFloat(), (box.height * f.height * scale).toFloat()), style = Stroke(3f))
                drawContext.canvas.nativeCanvas.drawText("${box.label} ${(box.confidence * 100).toInt()}%", x, y.coerceAtLeast(28f), paint)
            }
        }
    }
}

@Composable private fun ItemPicker(title: String, items: List<MetricItem>, selected: String?, enabled: Boolean,
    allowAutomatic: Boolean = false, onSelect: (String?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
            Text("$title: ${items.find { it.id == selected }?.let { "${it.id} · ${it.name}" } ?: if (allowAutomatic) "Otomatis jika unik (eksperimen)" else "Pilih"}")
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            if (allowAutomatic) DropdownMenuItem(text = { Text("Otomatis jika unik (eksperimen)") }, onClick = { expanded = false; onSelect(null) })
            items.forEach { item -> DropdownMenuItem(text = { Text("${item.id} · ${item.name}${if (item.position == null) " (belum dipetakan)" else ""}") }, onClick = { expanded = false; onSelect(item.id) }) }
        }
    }
}

private fun photoReport(image: TestImage?, frame: DetectionFrame, map: MetricMap, modelSha: String?, landmark: String?, destination: String?, heading: Double?, fov: Double?, experimental: Boolean, truth: MetricPoint?, result: PhotoNavigationResult, routeRequested: Boolean, automaticGeometry: Boolean, cameraYawOffsetDegrees: Double): String {
    fun point(p: MetricPoint?) = p?.let { JSONObject().put("x", it.x).put("y", it.y) } ?: JSONObject.NULL
    val boxes = JSONArray(); frame.boxes.forEach { boxes.put(JSONObject().put("label", it.label).put("confidence", it.confidence.toDouble()).put("left", it.left).put("top", it.top).put("right", it.right).put("bottom", it.bottom)) }
    val path = JSONArray(); result.navigation.route?.points?.forEach { path.put(point(it)) }
    val legs = result.navigation.route?.walkingLegs(map.strideM)
    return JSONObject().put("schema", "campusnav.photo-diagnostic").put("schema_version", 1)
        .put("imageSha256", image?.sha256 ?: JSONObject.NULL).put("modelSha256", modelSha ?: JSONObject.NULL).put("mapSha256", map.sourceSha256 ?: JSONObject.NULL)
        .put("width", frame.width).put("height", frame.height).put("inferenceMs", frame.inferenceMs)
        .put("mapName", map.name).put("mapReady", map.ready).put("landmarkId", result.observation.pose?.landmarkId ?: landmark ?: JSONObject.NULL)
        .put("destinationId", destination ?: JSONObject.NULL).put("routeRequested", routeRequested)
        .put("photoHeadingDegrees", heading?.takeIf { it.isFinite() } ?: JSONObject.NULL).put("fovDegrees", fov?.takeIf { it.isFinite() } ?: JSONObject.NULL)
        .put("cameraYawOffsetDegrees", cameraYawOffsetDegrees)
        .put("experimental", experimental).put("temporalConfirmation", false).put("fieldAccuracyVerified", false)
        .put("localizationMethod", result.observation.pose?.method ?: JSONObject.NULL)
        .put("assumptions", JSONArray(result.observation.pose?.assumptions ?: emptyList<String>()))
        .put("imageFocal35mm", image?.focal35mm ?: JSONObject.NULL).put("imageDigitalZoom", image?.digitalZoom ?: JSONObject.NULL)
        .put("fovUsed", !(automaticGeometry && experimental)).put("automaticCorridorMode", automaticGeometry && experimental)
        .put("boxes", boxes).put("estimatedCameraPosition", point(result.observation.pose?.position)).put("groundTruthCameraPosition", point(truth))
        .put("rangeExtrapolated", result.observation.pose?.rangeExtrapolated ?: false)
        .put("positionErrorM", result.groundTruthPositionErrorM ?: JSONObject.NULL).put("empiricalDistanceM", result.observation.pose?.empiricalDistanceM ?: JSONObject.NULL)
        .put("observationMessage", result.observation.message).put("routeAvailable", result.navigation.route != null)
        .put("routeDistanceM", result.navigation.route?.distanceM ?: JSONObject.NULL).put("totalEstimatedSteps", legs?.sumOf { it.steps } ?: JSONObject.NULL)
        .put("projectedSegmentId", result.observation.pose?.position?.let(map::segmentIdAt) ?: JSONObject.NULL)
        .put("routePoints", path).put("message", result.navigation.message).toString(2)
}
