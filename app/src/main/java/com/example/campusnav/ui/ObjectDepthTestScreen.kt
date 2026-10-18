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
import androidx.compose.ui.unit.dp
import com.example.campusnav.depth.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.min

@Composable
fun ObjectDepthTestScreen(map: MetricMap, profiles: List<RangeProfile>, onBack: () -> Unit) {
    BackHandler(onBack=onBack)
    val context=LocalContext.current;val scope=rememberCoroutineScope()
    val modelSha=remember { runCatching { JSONObject(context.assets.open("object_depth/manifest.json").bufferedReader().use{it.readText()}).getJSONObject("files").getString("detector.tflite") }.getOrNull() }
    var image by remember { mutableStateOf<TestImage?>(null) }
    var detected by remember { mutableStateOf<DetectionFrame?>(null) }
    var result by remember { mutableStateOf<PhotoNavigationResult?>(null) }
    var landmark by remember { mutableStateOf<String?>(null) }
    var destination by remember { mutableStateOf<String?>(null) }
    var heading by remember { mutableStateOf("") }
    var fov by remember { mutableStateOf("60") }
    var trueX by remember { mutableStateOf("") };var trueY by remember { mutableStateOf("") }
    var experimental by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("Pilih gambar. Deteksi dan uji rute berjalan lokal; foto tidak diunggah.") }
    var report by remember { mutableStateOf<String?>(null) }
    var pendingExport by remember { mutableStateOf<String?>(null) }
    fun invalidate(){result=null;report=null;revision++;if(detected!=null)message="Input berubah. Jalankan Uji koordinat & rute lagi untuk memperbarui hasil."}
    val selectImage=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null){
            invalidate();image=null;detected=null;busy=true
            val version=revision
            scope.launch {
                try {
                    val loaded=withContext(Dispatchers.IO){TestImageLoader.load(context,uri)}
                    if(revision==version){image=loaded;message="Gambar dimuat ${loaded.bitmap.width}×${loaded.bitmap.height}. Tekan Deteksi gambar."}
                }catch(e:CancellationException){throw e}
                catch(e:Exception){if(revision==version)message="Gagal memuat: ${e.message}"}
                finally{busy=false}
            }
        }
    }
    val saveReport=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val content=pendingExport
        if(uri!=null && content!=null)try{
            context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(content) }?:error("File tidak dapat ditulis")
            message="Laporan diagnostik disimpan. Foto dan koordinat HP live tidak ikut diubah."
        }catch(e:Exception){message="Ekspor gagal: ${e.message}"}
        if(uri!=null && content==null)message="Laporan belum tersedia. Jalankan ulang pengujian sebelum menyimpan."
        pendingExport=null
    }
    Column(Modifier.fillMaxSize().background(Color(0xfff0f6f3)).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick=onBack){Text("← Kembali ke kamera live")}
        Text("Pengaturan & pengujian",style=MaterialTheme.typography.headlineSmall)
        Text("Uji gambar → estimasi koordinat → tujuan → rute",style=MaterialTheme.typography.titleMedium)
        Card(colors=CardDefaults.cardColors(containerColor=Color(0xffffedce))){Text(
            "DIAGNOSTIK FOTO, bukan navigasi live. Arah kamera saat foto diambil harus diisi sendiri; IMU HP sekarang tidak digunakan. Satu gambar tidak membuktikan kestabilan tiga frame. Denah ${if(map.ready)"terkonfirmasi" else "DRAFT"}.",Modifier.padding(14.dp))}
        Button(onClick={selectImage.launch(arrayOf("image/*"))},enabled=!busy){Text("Pilih / ganti gambar")}
        image?.let { selected ->
            Box(Modifier.fillMaxWidth().height(320.dp).background(Color.Black)) {
                Image(selected.bitmap.asImageBitmap(),"Gambar pengujian",modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                Canvas(Modifier.fillMaxSize()){
                    val frame=detected?:return@Canvas
                    val scale=min(size.width/frame.width,size.height/frame.height)
                    val ox=(size.width-frame.width*scale)/2;val oy=(size.height-frame.height*scale)/2
                    val paint=Paint().apply{color=android.graphics.Color.GREEN;textSize=26f;isAntiAlias=true}
                    frame.boxes.forEach { box ->
                        val x=ox+(box.left*frame.width*scale).toFloat();val y=oy+(box.top*frame.height*scale).toFloat()
                        drawRect(Color.Green,Offset(x,y),Size((box.width*frame.width*scale).toFloat(),(box.height*frame.height*scale).toFloat()),style=Stroke(3f))
                        drawContext.canvas.nativeCanvas.drawText("${box.label} ${(box.confidence*100).toInt()}%",x,y.coerceAtLeast(28f),paint)
                    }
                }
            }
            Button(enabled=!busy,onClick={
                if(!busy){
                invalidate();detected=null;busy=true;val version=revision
                scope.launch {
                    try{
                        val frame=withContext(Dispatchers.Default){YoloDetector(context).use { it.detect(selected.bitmap) }}
                        if(revision==version){detected=frame;message="Deteksi selesai: ${frame.boxes.size} objek, ${frame.inferenceMs} ms. Pilih landmark fisik dan tujuan."}
                    }catch(e:CancellationException){throw e}
                    catch(e:LinkageError){if(revision==version)message="Runtime LiteRT native tidak kompatibel: ${e.message}"}
                    catch(e:Exception){if(revision==version)message="Inferensi gagal: ${e.message}"}
                    finally{busy=false}
                }
                }
            }){Text("1 · Deteksi gambar dengan YOLO")}
        }
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(message)
        detected?.let { frame ->
            Text("Hasil YOLO · ${frame.width}×${frame.height}",style=MaterialTheme.typography.titleMedium)
            if(frame.boxes.isEmpty())Text("Tidak ada objek melewati confidence 0,35. Koordinat tidak akan ditebak.")
            frame.boxes.forEach { box ->
                val profile=profiles.find { it.label==box.label }
                val matching=profile!=null && kotlin.math.abs(frame.width.toDouble()/frame.height-profile.sourceAspectRatio)<.02
                val range=if(matching)profile?.estimate(box) else null
                Text("${box.label} ${(box.confidence*100).toInt()}% · ${range?.let{"jarak empiris ${"%.2f".format(java.util.Locale.US,it)} m"}?:"jarak ditolak (rasio/bbox/kalibrasi)"}")
            }
        }
        Card { Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            ItemPicker("Landmark fisik pada foto",map.items.filter { it.type=="landmark" },landmark,enabled=!busy){landmark=it;invalidate()}
            ItemPicker("Tujuan ruangan",map.items.filter { it.type=="room" },destination,enabled=!busy){destination=it;invalidate()}
            OutlinedTextField(value=heading,onValueChange={heading=it;invalidate()},enabled=!busy,label={Text("Arah kamera PADA FOTO (derajat denah)")},supportingText={Text("0=kanan, 90=atas, 180=kiri, −90=bawah. Jangan isi arah HP sekarang.")},singleLine=true)
            OutlinedTextField(value=fov,onValueChange={fov=it;invalidate()},enabled=!busy,label={Text("FOV horizontal saat pengambilan foto")},supportingText={Text("60° adalah contoh, bukan kalibrasi. Gunakan kamera/lensa/FOV yang sama dengan data ground truth.")},singleLine=true)
            Row { Checkbox(checked=experimental,onCheckedChange={experimental=it;invalidate()},enabled=!busy);Text("Izinkan SIMULASI EKSPERIMEN dengan identitas manual dan asumsi jarak horizontal (belum tervalidasi).",Modifier.padding(top=10.dp),style=MaterialTheme.typography.bodySmall) }
            Text("Ground truth opsional — ukur posisi kamera, bukan posisi objek",style=MaterialTheme.typography.titleSmall)
            OutlinedTextField(value=trueX,onValueChange={trueX=it;invalidate()},enabled=!busy,label={Text("X kamera sebenarnya (m)")},singleLine=true)
            OutlinedTextField(value=trueY,onValueChange={trueY=it;invalidate()},enabled=!busy,label={Text("Y kamera sebenarnya (m)")},singleLine=true)
            Button(enabled=detected!=null && !busy,onClick={
                try{
                    val frame=detected?:error("Deteksi gambar dahulu")
                    val truth=if(trueX.isBlank() && trueY.isBlank())null else MetricPoint(trueX.toDoubleOrNull()?:error("Ground truth X/Y harus diisi lengkap"),trueY.toDoubleOrNull()?:error("Ground truth X/Y harus diisi lengkap"))
                    val evaluated=PhotoNavigationTest.evaluate(map,profiles,frame.boxes,frame.width,frame.height,landmark,destination,heading.toDoubleOrNull(),fov.toDoubleOrNull()?:Double.NaN,experimental,truth)
                    result=evaluated
                    report=photoReport(image,frame,map,modelSha,landmark,destination,heading.toDoubleOrNull(),fov.toDoubleOrNull(),experimental,truth,evaluated)
                    message="Uji selesai. Mengganti input akan membatalkan hasil sebelumnya."
                }catch(e:Exception){result=null;report=null;message="Uji ditolak: ${e.message}"}
            }){Text("2 · Uji koordinat & rute ke tujuan")}
        } }
        result?.let { evaluated ->
            Card { Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(if(evaluated.navigation.route!=null)"BISA SIMULASI RUTE" else "BELUM BISA MEMBUAT RUTE",style=MaterialTheme.typography.titleLarge)
                Text(evaluated.navigation.message)
                evaluated.observation.pose?.let { Text("Estimasi kamera: X=${it.position.x}, Y=${it.position.y} meter · landmark ${it.landmarkId}") }
                Text(evaluated.groundTruthPositionErrorM?.let{"Galat terhadap ground truth yang Anda isi: ${"%.3f".format(java.util.Locale.US,it)} m (satu sampel, bukan akurasi keseluruhan)."}?:"Akurasi koordinat tidak diketahui: belum ada ground truth kamera untuk gambar ini.")
                if(evaluated.navigation.route!=null)MetricMapCanvas(map,evaluated.observation.pose,evaluated.navigation.route,landmark)
                Button(onClick={pendingExport=report;saveReport.launch("campusnav-photo-test.json")}){Text("Simpan laporan JSON")}
            } }
        }
        Text("Tidak ada hasil foto yang disuntikkan ke posisi kamera live atau dipakai sebagai izin navigasi nyata.",style=MaterialTheme.typography.bodySmall)
    }
}

@Composable private fun ItemPicker(title:String,items:List<MetricItem>,selected:String?,enabled:Boolean,onSelect:(String)->Unit){
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick={expanded=true},enabled=enabled,modifier=Modifier.fillMaxWidth()){Text("$title: ${items.find{it.id==selected}?.let{"${it.id} · ${it.name}"}?:"Pilih"}")}
        DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}){
            items.forEach { item -> DropdownMenuItem(text={Text("${item.id} · ${item.name}${if(item.position==null)" (belum dipetakan)" else ""}")},onClick={expanded=false;onSelect(item.id)}) }
        }
    }
}

private fun photoReport(image:TestImage?,frame:DetectionFrame,map:MetricMap,modelSha:String?,landmark:String?,destination:String?,heading:Double?,fov:Double?,experimental:Boolean,truth:MetricPoint?,result:PhotoNavigationResult):String {
    fun point(p:MetricPoint?)=p?.let{JSONObject().put("x",it.x).put("y",it.y)}?:JSONObject.NULL
    val boxes=JSONArray();frame.boxes.forEach{boxes.put(JSONObject().put("label",it.label).put("confidence",it.confidence.toDouble()).put("left",it.left).put("top",it.top).put("right",it.right).put("bottom",it.bottom))}
    val path=JSONArray();result.navigation.route?.points?.forEach { path.put(point(it)) }
    return JSONObject().put("schema","campusnav.photo-diagnostic").put("schema_version",1)
        .put("imageSha256",image?.sha256?:JSONObject.NULL).put("width",frame.width).put("height",frame.height)
        .put("modelSha256",modelSha?:JSONObject.NULL).put("mapSha256",map.sourceSha256?:JSONObject.NULL).put("inferenceMs",frame.inferenceMs)
        .put("mapName",map.name).put("mapReady",map.ready).put("landmarkId",landmark?:JSONObject.NULL).put("destinationId",destination?:JSONObject.NULL)
        .put("photoHeadingDegrees",heading?.takeIf{it.isFinite()}?:JSONObject.NULL).put("fovDegrees",fov?.takeIf{it.isFinite()}?:JSONObject.NULL)
        .put("experimental",experimental).put("temporalConfirmation",false).put("fieldAccuracyVerified",false)
        .put("boxes",boxes).put("estimatedCameraPosition",point(result.observation.pose?.position)).put("groundTruthCameraPosition",point(truth))
        .put("positionErrorM",result.groundTruthPositionErrorM?:JSONObject.NULL).put("routeAvailable",result.navigation.route!=null)
        .put("empiricalDistanceM",result.observation.pose?.empiricalDistanceM?:JSONObject.NULL).put("observationMessage",result.observation.message)
        .put("routeDistanceM",result.navigation.route?.distanceM?:JSONObject.NULL).put("routePoints",path)
        .put("message",result.navigation.message).toString(2)
}
