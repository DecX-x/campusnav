package com.example.campusnav.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Paint
import android.os.SystemClock
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.AspectRatio
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.campusnav.asr.AndroidSpeechAsr
import com.example.campusnav.depth.*
import com.example.campusnav.speech.AndroidTtsEngine
import kotlinx.coroutines.delay
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.Locale
import java.io.File
import kotlin.math.min

private data class DepthSettings(val landmarkId:String?,val experimental:Boolean,val fov:Double,val revision:Int=0)
private val Ink=Color(0xff143b35)
private val Mint=Color(0xff167f66)
private fun number(value:Double)="%.2f".format(Locale.US,value)

@Composable
fun ObjectDepthScreen() {
    val context=LocalContext.current;val lifecycle=LocalLifecycleOwner.current
    val main=remember { ContextCompat.getMainExecutor(context) }
    var mapRevision by remember { mutableIntStateOf(0) }
    val loaded=remember(mapRevision) { runCatching {
        val imported=File(context.filesDir,"object_depth_map.json")
        MetricMap.parse(if(imported.isFile)imported.readText() else context.assets.open("object_depth/map.json").bufferedReader().use { it.readText() })
    } }
    val map=loaded.getOrNull()
    val profiles=remember { runCatching { DepthSession.profiles(context.assets.open("object_depth/range_profiles.json").bufferedReader().use { it.readText() }) }.getOrDefault(emptyList()) }
    val heading=remember { CameraHeading(context) }
    val tts=remember { AndroidTtsEngine(context) }
    var alive by remember { mutableStateOf(true) }
    val active=remember { AtomicBoolean(true) }
    var status by remember { mutableStateOf("Memuat detector YOLO26n…") }
    var frame by remember { mutableStateOf<DetectionFrame?>(null) }
    var pose by remember { mutableStateOf<PoseEstimate?>(null) }
    var frameTime by remember { mutableLongStateOf(0L) }
    var selectedLandmark by remember { mutableStateOf<String?>(null) }
    var experimental by remember { mutableStateOf(false) }
    var fovText by remember { mutableStateOf("60") }
    var selectedRoom by remember { mutableStateOf<String?>(null) }
    var route by remember { mutableStateOf<MetricRoute?>(null) }
    var instruction by remember { mutableStateOf("Pilih tujuan atau ucapkan nama ruangan pada denah.") }
    var transcript by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(false) }
    val settingsVisible=rememberUpdatedState(showSettings)
    var observationRevision by remember { mutableIntStateOf(0) }
    val settings=remember { AtomicReference(DepthSettings(null,false,60.0)) }
    fun invalidateLive() {
        observationRevision++
        settings.set(DepthSettings(selectedLandmark,experimental,fovText.toDoubleOrNull()?:Double.NaN,observationRevision))
        pose=null;route=null;instruction="Konfigurasi/pengamatan berubah. Dapatkan posisi baru sebelum meminta arahan lagi.";tts.stop()
    }
    var cameraGranted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED) }
    var micGranted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED) }
    val cameraPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { cameraGranted=it }
    val micPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { micGranted=it }
    val importMap=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null)try {
            val text=context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                val data=StringBuilder();val buffer=CharArray(8192)
                while(true){val n=reader.read(buffer);if(n<0)break;data.append(buffer,0,n);require(data.length<=2_000_000){"Denah terlalu besar"}}
                data.toString()
            }?:error("Tidak dapat membaca file")
            val checked=MetricMap.parse(text)
            File(context.filesDir,"object_depth_map.json").writeText(text)
            selectedLandmark=null;selectedRoom=null;mapRevision++;invalidateLive()
            status="Denah ${checked.name} dimuat; status ${if(checked.ready)"terkonfirmasi" else "DRAFT"}. Kalibrasikan ulang arah kamera."
            heading.close();heading.start()
        } catch(e:Exception){status="Import denah ditolak: ${e.message}"}
    }
    SideEffect { settings.set(DepthSettings(selectedLandmark,experimental,fovText.toDoubleOrNull()?:Double.NaN,observationRevision)) }
    fun speakRoute(destination:MetricItem) {
        val decision=map?.let { NavigationPlanner.plan(it,pose,destination,SystemClock.elapsedRealtime(),heading.heading(),experimental) }
            ?:NavigationDecision(null,"Denah tidak tersedia.")
        selectedRoom=destination.id;route=decision.route;instruction=decision.message
        tts.speak(instruction)
    }
    val onVoice=rememberUpdatedState<(String)->Unit> { text ->
        transcript=text
        when {
            text.lowercase().contains("batal") -> { route=null;selectedRoom=null;instruction="Navigasi dibatalkan.";tts.speak(instruction) }
            text.lowercase().contains("ulangi") -> {
                val target=map?.items?.find { it.id==selectedRoom }
                if(target!=null)speakRoute(target) else tts.speak("Belum ada tujuan aktif. Pilih tujuan terlebih dahulu.")
            }
            else -> {
                val target=map?.destination(text)
                if(target==null){route=null;selectedRoom=null;instruction="Tujuan tidak cocok atau ambigu. Sebutkan nama lengkap, misalnya Lab Komputer Informatika, atau ruangan A.";tts.speak(instruction)}
                else speakRoute(target)
            }
        }
    }
    val asr=remember { AndroidSpeechAsr(context,onPartial={ transcript=it },onFinal={ onVoice.value(it) },onVolume={},onError={ instruction="VTT: ${it.message}. Anda tetap dapat memilih tujuan dengan tombol." }) }
    DisposableEffect(Unit) {
        tts.init { };asr.init()
        onDispose { active.set(false);alive=false;asr.release();tts.release();heading.close() }
    }
    DisposableEffect(lifecycle,heading) {
        val observer=LifecycleEventObserver { _,event ->
            when(event) {
                Lifecycle.Event.ON_RESUME -> { active.set(!settingsVisible.value);if(!settingsVisible.value)heading.start() }
                Lifecycle.Event.ON_PAUSE -> { active.set(false);heading.close();invalidateLive();frame=null;asr.stop() }
                else -> Unit
            }
        }
        lifecycle.lifecycle.addObserver(observer)
        if(lifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))heading.start()
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        while(alive) {
            delay(250)
            if(frameTime>0 && SystemClock.elapsedRealtime()-frameTime>1800) {
                if(route!=null){tts.stop();instruction="Arahan kedaluwarsa. Dapatkan posisi baru, lalu perbarui arahan."}
                pose=null;frame=null;route=null;status="Pengamatan kedaluwarsa. Koordinat lama tidak dipakai untuk navigasi."
            }
        }
    }
    if(showSettings && map!=null) {
        ObjectDepthTestScreen(map,profiles,onBack={showSettings=false;frame=null;frameTime=0;invalidateLive();active.set(true);heading.start();status="Kembali ke live. Kalibrasikan ulang arah kamera; hasil foto tidak dipakai sebagai posisi live."})
        return
    }
    Column(Modifier.fillMaxSize().background(Color(0xfff0f6f3)).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text("CAMPUSNAV · OBJECT DEPTH",style=MaterialTheme.typography.labelLarge,color=Mint)
        Text("Landmark → jarak → posisi",style=MaterialTheme.typography.headlineSmall,color=Ink)
        Text("YOLO26n · 5 kelas · seluruh inferensi visi di perangkat",color=Ink)
        OutlinedButton(enabled=map!=null,onClick={asr.stop();invalidateLive();active.set(false);heading.close();frame=null;frameTime=0;showSettings=true}){Text("Pengaturan → Uji gambar & tujuan")}
        OutlinedButton(onClick={ importMap.launch(arrayOf("application/json","text/plain","application/octet-stream")) }) { Text("Import / perbarui denah JSON") }
        if(map==null) Text("Denah gagal dimuat: ${loaded.exceptionOrNull()?.message}",color=Color.Red)
        if(map?.ready!=true) WarningCard("DENAH DRAFT", "Sumber JSON belum terkonfirmasi (${map?.warnings?.size?:0} catatan). Mode aman menolak koordinat/rute nyata; jangan menyamakan demo dengan uji akurasi.")
        if(cameraGranted && map!=null) {
            val selected=map.items.find { it.id==selectedLandmark }
            val selectedProfile=profiles.find { it.label==selected?.detectorClass || (selected?.detectorClass.isNullOrBlank() && it.label==selected?.id) }
            val captureAspect=if(selectedProfile?.sourceAspectRatio?.let { kotlin.math.abs(it-9.0/16)<.02 }==true)AspectRatio.RATIO_16_9 else AspectRatio.RATIO_4_3
            DepthCamera(map,profiles,heading,settings,active,captureAspect) { detected,result ->
                main.execute {
                    if(active.get()) { frame=detected;pose=result.pose;frameTime=result.pose?.timeMs?:SystemClock.elapsedRealtime();status=result.message;if(result.pose==null){if(route!=null){tts.stop();instruction="Arahan dihentikan: posisi belum tersedia. Dapatkan pengamatan baru."};route=null} }
                }
            }
        } else Button(onClick={ cameraPermission.launch(Manifest.permission.CAMERA) }) { Text("Aktifkan kamera") }
        Card { Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("Pengamatan live",style=MaterialTheme.typography.titleMedium)
            Text(status)
            frame?.let { Text("${it.width}×${it.height} · ${it.inferenceMs} ms / frame · ${it.boxes.size} objek",style=MaterialTheme.typography.bodySmall) }
            pose?.let { Text("${if(it.experimental)"EKSPERIMEN" else "Estimasi"} X ${number(it.position.x)} m · Y ${number(it.position.y)} m",style=MaterialTheme.typography.titleMedium,color=Mint) }
            frame?.boxes?.take(8)?.forEach { box ->
                val currentFrame=frame
                val range=profiles.find { it.label==box.label && currentFrame!=null && currentFrame.height>0 && kotlin.math.abs(currentFrame.width.toDouble()/currentFrame.height-it.sourceAspectRatio)<.02 }?.estimate(box)
                Text("${box.label} ${(box.confidence*100).toInt()}% · ${range?.let { "jarak empiris ${number(it)} m" }?:"jarak ditolak / di luar kalibrasi"}",style=MaterialTheme.typography.bodySmall)
            }
        } }
        Card { Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("1 · Asosiasi objek fisik",style=MaterialTheme.typography.titleMedium)
            Text("Pilih objek yang benar-benar Anda lihat. Meja/kursi lain sekelas dapat memberi koordinat salah. Kamera mengikuti rasio dataset: printer 9:16, kelas lain 3:4; rasio sama belum menjamin FOV sama.",style=MaterialTheme.typography.bodySmall)
            map?.items?.filter { it.type=="landmark" && it.position!=null }?.forEach { item ->
                OutlinedButton(onClick={ selectedLandmark=item.id;invalidateLive() },modifier=Modifier.fillMaxWidth()) {
                    Text("${if(selectedLandmark==item.id)"✓ " else ""}${item.name} (${item.id})${if(item.detectorClass.isBlank())" · kelas belum dikonfirmasi" else ""}")
                }
            }
            Text("2 · Kalibrasi arah kamera",style=MaterialTheme.typography.titleMedium)
            Text("Tahan HP tegak potret, kamera sejajar lantai. Hadapkan kamera ke arah yang diketahui pada DENAH, lalu tekan tombol yang sesuai. Ulangi setelah app dijeda.",style=MaterialTheme.typography.bodySmall)
            for(directions in listOf(listOf("Kanan +X" to 0.0,"Atas +Y" to 90.0),listOf("Kiri −X" to 180.0,"Bawah −Y" to -90.0))) {
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) { directions.forEach { (label,angle) -> OutlinedButton(onClick={
                    invalidateLive();status=if(heading.align(angle))"Arah kamera disejajarkan ke $label. Ulangi pengamatan landmark." else "Sensor belum siap / kamera miring. Tegakkan HP dan tahan sejajar lantai."
                 },modifier=Modifier.weight(1f)) { Text(label) } } }
            }
            OutlinedTextField(value=fovText,onValueChange={ fovText=it;invalidateLive() },label={ Text("FOV horizontal kamera potret (derajat)") },supportingText={ Text("60° hanya contoh, BUKAN kalibrasi HP. Ukur FOV untuk kamera/lensa/resolusi 1× yang sama dengan dataset.") },singleLine=true)
            Row { Checkbox(checked=experimental,onCheckedChange={ experimental=it;invalidateLive() });Text("Saya mengaktifkan EKSPERIMEN: asosiasi objek manual, kamera/FOV sama dataset dan jarak dianggap horizontal. Belum tervalidasi.",modifier=Modifier.padding(top=10.dp),style=MaterialTheme.typography.bodySmall) }
        } }
        if(map!=null) {
            MetricMapCanvas(map,pose,route,selectedLandmark)
            Card { Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Text("3 · Tujuan & suara",style=MaterialTheme.typography.titleMedium)
                if(!micGranted)Button(onClick={ micPermission.launch(Manifest.permission.RECORD_AUDIO) }) { Text("Izinkan mikrofon") }
                else Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Button(onClick={ tts.stop();asr.start() }) { Text("Ucapkan tujuan") }
                    OutlinedButton(onClick={ asr.stop() }) { Text("Stop VTT") }
                }
                if(transcript.isNotBlank())Text("VTT: $transcript")
                Text("Pengenal suara Android mungkin memerlukan layanan/jaringan sesuai konfigurasi HP.",style=MaterialTheme.typography.bodySmall)
                map.items.filter { it.type=="room" && it.waypointNodeId!=null }.forEach { destination ->
                    OutlinedButton(onClick={ speakRoute(destination) },modifier=Modifier.fillMaxWidth()) { Text("${if(selectedRoom==destination.id)"✓ " else ""}${destination.id} · ${destination.name}") }
                }
                Text(instruction)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Button(onClick={ selectedRoom?.let { id -> map.items.find { it.id==id }?.let { speakRoute(it) } }?:tts.speak("Belum ada tujuan aktif. Pilih tujuan terlebih dahulu.") }) { Text("Perbarui arahan") }
                    OutlinedButton(onClick={route=null;selectedRoom=null;instruction="Navigasi dibatalkan.";tts.stop()}){Text("Batalkan")}
                }
                Text("Langkah adalah perkiraan dengan stride ${number(map.strideM)} m. Perbarui arahan hanya dari pengamatan baru; hitungan langkah bukan bukti sampai.",style=MaterialTheme.typography.bodySmall)
            } }
        }
        WarningCard("BATASAN UJI", "36 gambar train + 6 gambar kursi validation. Belum ada ground truth X/Y/heading, kalibrasi intrinsik, atau uji HP independen. Tidak ada klaim 100% akurat. Tidak untuk berjalan tanpa pendamping.")
    }
}

@Composable private fun WarningCard(title:String,text:String) {
    Card(colors=CardDefaults.cardColors(containerColor=Color(0xffffedce))) { Column(Modifier.padding(14.dp)) { Text(title,style=MaterialTheme.typography.labelLarge);Text(text,style=MaterialTheme.typography.bodySmall) } }
}

@Composable private fun DepthCamera(map:MetricMap,profiles:List<RangeProfile>,heading:CameraHeading,
    settings:AtomicReference<DepthSettings>,active:AtomicBoolean,captureAspect:Int,onFrame:(DetectionFrame,DepthResult)->Unit) {
    val context=LocalContext.current;val lifecycle=LocalLifecycleOwner.current
    val view=remember { PreviewView(context).apply { scaleType=PreviewView.ScaleType.FIT_CENTER } }
    var frame by remember { mutableStateOf<DetectionFrame?>(null) }
    val main=remember { ContextCompat.getMainExecutor(context) };val callback=rememberUpdatedState(onFrame)
    DisposableEffect(view,lifecycle,map,profiles,captureAspect) {
        val worker=Executors.newSingleThreadExecutor();val running=AtomicBoolean(true)
        var detector:YoloDetector?=null;var provider:ProcessCameraProvider?=null
        var preview:Preview?=null;var analysis:ImageAnalysis?=null
        val session=DepthSession(map,profiles);var previous:DepthSettings?=null;var last=0L
        worker.execute {
            try { detector=YoloDetector(context) }
            catch(e:LinkageError) { callback.value(DetectionFrame(emptyList(),0,0,0),DepthResult(null,"Runtime LiteRT native tidak kompatibel: ${e.message}")) }
            catch(e:Exception) { callback.value(DetectionFrame(emptyList(),0,0,0),DepthResult(null,"Detector gagal: ${e.message}")) }
        }
        val future=ProcessCameraProvider.getInstance(context)
        future.addListener({
            if(running.get())try {
                provider=future.get()
                val preferredSize=if(captureAspect==AspectRatio.RATIO_16_9)Size(640,360) else Size(640,480)
                val resolution=ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy(captureAspect,AspectRatioStrategy.FALLBACK_RULE_AUTO)).setResolutionStrategy(ResolutionStrategy(preferredSize,ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()
                preview=Preview.Builder().setResolutionSelector(resolution).build().also { it.surfaceProvider=view.surfaceProvider }
                analysis=ImageAnalysis.Builder().setResolutionSelector(resolution).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build().also { useCase ->
                    useCase.setAnalyzer(worker) { image ->
                        try {
                            val now=SystemClock.elapsedRealtime()
                            if(running.get() && active.get() && detector!=null && now-last>=500) {
                                last=now;val config=settings.get()
                                if(config!=previous){session.reset();previous=config}
                                val before=heading.heading()
                                val detected=detector!!.detect(image)
                                val after=heading.heading()
                                val consistentHeading=before?.takeIf { after!=null && kotlin.math.abs(DepthMath.normalize(after-it))<8 }
                                val result=session.update(detected.boxes,config.landmarkId,consistentHeading,config.fov,now,config.experimental,width=detected.width,height=detected.height)
                                if(running.get())main.execute { if(running.get() && active.get() && settings.get()==config){frame=detected;callback.value(detected,result)} }
                            }
                        } catch(e:LinkageError) { session.reset();if(running.get())callback.value(DetectionFrame(emptyList(),0,0,0),DepthResult(null,"Runtime native gagal: ${e.message}")) }
                        catch(e:Exception) { session.reset();if(running.get())callback.value(DetectionFrame(emptyList(),0,0,0),DepthResult(null,"Inferensi gagal: ${e.message}")) }
                        finally { image.close() }
                    }
                }
                provider!!.bindToLifecycle(lifecycle,CameraSelector.DEFAULT_BACK_CAMERA,preview!!,analysis!!)
            } catch(e:Exception) { callback.value(DetectionFrame(emptyList(),0,0,0),DepthResult(null,"Kamera gagal: ${e.message}")) }
        },main)
        onDispose {
            running.set(false);analysis?.clearAnalyzer()
            val cases=listOfNotNull(preview,analysis);if(cases.isNotEmpty())provider?.unbind(*cases.toTypedArray())
            worker.execute { detector?.close() };worker.shutdown()
        }
    }
    Box(Modifier.fillMaxWidth().height(350.dp).background(Color.Black)) {
        androidx.compose.ui.viewinterop.AndroidView(factory={view},modifier=Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize()) {
            val current=frame?:return@Canvas
            if(current.width<=0 || current.height<=0)return@Canvas
            val scale=min(size.width/current.width,size.height/current.height)
            val ox=(size.width-current.width*scale)/2;val oy=(size.height-current.height*scale)/2
            val paint=Paint().apply { color=android.graphics.Color.GREEN;textSize=28f;isAntiAlias=true }
            for(box in current.boxes) {
                val x=ox+(box.left*current.width*scale).toFloat();val y=oy+(box.top*current.height*scale).toFloat()
                drawRect(Color.Green,Offset(x,y),ComposeSize((box.width*current.width*scale).toFloat(),(box.height*current.height*scale).toFloat()),style=Stroke(3f))
                drawContext.canvas.nativeCanvas.drawText("${box.label} ${(box.confidence*100).toInt()}%",x,y.coerceAtLeast(30f),paint)
            }
        }
    }
}

@Composable internal fun MetricMapCanvas(map:MetricMap,pose:PoseEstimate?,route:MetricRoute?,selected:String?) {
    Card { Column(Modifier.padding(12.dp)) {
        Text("Denah metrik · ${if(map.ready)"terkonfirmasi" else "DRAFT"}",style=MaterialTheme.typography.titleMedium)
        Canvas(Modifier.fillMaxWidth().height(260.dp)) {
            val maxX=map.nodes.maxOf { it.point.x }+2;val minX=map.nodes.minOf { it.point.x }-2
            val maxY=map.nodes.maxOf { it.point.y }+2;val minY=map.nodes.minOf { it.point.y }-2
            val scale=min(size.width/(maxX-minX),size.height/(maxY-minY)).toFloat()
            fun p(v:MetricPoint)=Offset(((v.x-minX)*scale).toFloat(),((maxY-v.y)*scale).toFloat())
            val nodes=map.nodes.associateBy { it.id }
            map.edges.forEach { drawLine(Ink,p(nodes.getValue(it.from).point),p(nodes.getValue(it.to).point),5f) }
            route?.points?.zipWithNext()?.forEach { (a,b)->drawLine(Color(0xffe18a28),p(a),p(b),8f) }
            val paint=Paint().apply { color=android.graphics.Color.DKGRAY;textSize=22f;isAntiAlias=true }
            map.items.filter { it.position!=null }.forEach { item ->
                val point=p(item.position!!)
                drawCircle(if(item.id==selected)Color(0xffb970cf) else if(item.type=="landmark")Mint else Color.White,7f,point)
                drawContext.canvas.nativeCanvas.drawText(item.id,point.x+8,point.y-6,paint)
            }
            pose?.let { drawCircle(Color(0xff3286d7),11f,p(it.position));drawCircle(Color.White,4f,p(it.position)) }
        }
        Text("Biru: estimasi kamera · hijau: landmark · oranye: rute · sumbu X kanan/Y atas (bukan utara kompas)",style=MaterialTheme.typography.bodySmall)
    } }
}
