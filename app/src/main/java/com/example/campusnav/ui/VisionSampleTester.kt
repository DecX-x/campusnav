package com.example.campusnav.ui

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.campusnav.navigation.CampusDatasetMap
import com.example.campusnav.navigation.CampusMapEdge
import com.example.campusnav.navigation.CampusMapRoute
import com.example.campusnav.sensors.LiveEnvironmentSnapshot
import com.example.campusnav.vision.LocationPrediction
import com.example.campusnav.vision.VisionLocationLabels
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class VisionTestDestination(
    val label: String,
    val rawLabel: String,
    val spatialIndicesBySession: Map<String, List<Int>>,
)

data class VisionTestSensorEvent(
    val name: String,
    val timestampNs: Long,
    val values: List<Double>,
)

data class VisionTestSession(
    val sessionId: String,
    val datasetName: String,
    val deviceModel: String,
    val sensorCatalog: List<String>,
)

data class VisionTestSample(
    val id: Int,
    val sessionId: String,
    val datasetName: String,
    val imageAsset: String,
    val frameIndex: Int,
    val timeMs: Double,
    val spatialIndex: Int,
    val rawLabel: String,
    val label: String,
    val sensorEvents: List<VisionTestSensorEvent>,
    val locationText: String,
    val cameraText: String,
    val gnssCount: Int,
    val gnssStatusCount: Int,
    val nmeaCount: Int,
    val telemetryJson: String,
)

data class VisionTestBundle(
    val sourceWarning: String,
    val stepWarning: String,
    val sessions: List<VisionTestSession>,
    val destinations: List<VisionTestDestination>,
    val routeEdges: List<CampusMapEdge>,
    val samples: List<VisionTestSample>,
)

data class VisionVoiceInput(val sequence: Int, val transcript: String)

private enum class DestinationInputMode { MANUAL, VOICE }

private fun JSONObject.doubleOrNull(key: String): Double? =
    if (isNull(key)) null else optDouble(key).takeIf { it.isFinite() }

private fun JSONObject.stringOr(key: String, fallback: String = ""): String =
    optString(key, fallback).takeIf { it != "null" } ?: fallback

private fun JSONArray.toIntList(): List<Int> = List(length()) { optInt(it) }

private fun parseVisionTestBundle(json: String): VisionTestBundle {
    val root = JSONObject(json)
    val sessions = root.getJSONArray("source_sessions").let { array ->
        List(array.length()) { i ->
            val item = array.getJSONObject(i)
            val device = item.optJSONObject("device")
            val catalog = item.optJSONArray("sensor_catalog")
            VisionTestSession(
                sessionId = item.stringOr("session_id"),
                datasetName = item.stringOr("dataset_name"),
                deviceModel = device?.stringOr("model", "perangkat tidak diketahui") ?: "perangkat tidak diketahui",
                sensorCatalog = if (catalog == null) emptyList() else List(catalog.length()) { j ->
                    val sensor = catalog.getJSONObject(j)
                    "${sensor.stringOr("name")} · ${if (sensor.optBoolean("registered")) "terdaftar" else "tidak terdaftar"}"
                },
            )
        }
    }
    val destinations = root.getJSONArray("destinations").let { array ->
        List(array.length()) { i ->
            val item = array.getJSONObject(i)
            VisionTestDestination(
                label = VisionLocationLabels.displayName(item.stringOr("label")),
                rawLabel = item.stringOr("raw_label"),
                spatialIndicesBySession = item.getJSONObject("spatial_indices_by_session").let { sessions ->
                    buildMap {
                        val keys = sessions.keys()
                        while (keys.hasNext()) {
                            val session = keys.next()
                            put(session, sessions.getJSONArray(session).toIntList())
                        }
                    }
                },
            )
        }
    }
    val samples = root.getJSONArray("samples").let { array ->
        List(array.length()) { i ->
            val item = array.getJSONObject(i)
            val telemetry = item.getJSONObject("telemetry")
            val sensors = telemetry.getJSONArray("sensor_events").let { sensorArray ->
                List(sensorArray.length()) { j ->
                    val row = sensorArray.getJSONObject(j)
                    val values = row.getJSONArray("values")
                    VisionTestSensorEvent(
                        name = row.stringOr("sensor_name"),
                        timestampNs = row.optLong("timestamp_ns"),
                        values = List(values.length()) { values.optDouble(it) },
                    )
                }
            }
            val location = telemetry.optJSONObject("nearest_location")
            val locationText = if (location == null) "Lokasi tidak tersedia" else {
                val ageMs = absDiff(location.optLong("elapsed_realtime_ns"), item.optLong("elapsed_realtime_ns")) / 1_000_000.0
                String.format(
                    Locale.US,
                    "%s · %.6f, %.6f · akurasi %.1f m · selisih %.0f ms",
                    location.stringOr("provider"),
                    location.optDouble("latitude"),
                    location.optDouble("longitude"),
                    location.optDouble("accuracy_m"),
                    ageMs,
                )
            }
            val camera = telemetry.optJSONObject("nearest_camera_frame")
            val cameraText = if (camera == null) "Metadata kamera tidak tersedia" else {
                "${camera.optInt("width")}×${camera.optInt("height")} · rotasi ${camera.optInt("rotation_degrees")}°"
            }
            VisionTestSample(
                id = item.optInt("id"),
                sessionId = item.stringOr("session_id"),
                datasetName = item.stringOr("dataset_name"),
                imageAsset = item.stringOr("image"),
                frameIndex = item.optInt("frame_index"),
                timeMs = item.optDouble("time_ms"),
                spatialIndex = item.optInt("spatial_index"),
                rawLabel = item.stringOr("raw_label"),
                label = VisionLocationLabels.displayName(item.stringOr("label")),
                sensorEvents = sensors,
                locationText = locationText,
                cameraText = cameraText,
                gnssCount = telemetry.optJSONArray("gnss_measurements")?.length() ?: 0,
                gnssStatusCount = telemetry.optJSONArray("gnss_status")?.length() ?: 0,
                nmeaCount = telemetry.optJSONArray("nmea")?.length() ?: 0,
                telemetryJson = telemetry.toString(2),
            )
        }
    }
    val routeEdges = root.getJSONArray("route_edges").let { array ->
        List(array.length()) { i ->
            val edge = array.getJSONObject(i)
            CampusMapEdge(
                sessionId = edge.stringOr("session_id"),
                fromLabel = VisionLocationLabels.displayName(edge.stringOr("from")),
                toLabel = VisionLocationLabels.displayName(edge.stringOr("to")),
                estimatedSteps = edge.optInt("estimated_steps").coerceAtLeast(1),
                crossesCut = edge.optBoolean("crosses_cut"),
                accelerometerStepEstimate = edge.doubleOrNull("accelerometer_step_estimate")?.toInt(),
            )
        }
    }
    return VisionTestBundle(
        sourceWarning = root.stringOr("source_warning"),
        stepWarning = root.stringOr("destination_warning"),
        sessions = sessions,
        destinations = destinations,
        routeEdges = routeEdges,
        samples = samples,
    )
}

private fun absDiff(a: Long, b: Long): Long = if (a >= b) a - b else b - a

@Composable
fun VisionSampleTester(
    onClose: () -> Unit,
    liveEnvironment: LiveEnvironmentSnapshot,
    onEnableLiveEnvironment: () -> Unit,
    voiceInput: VisionVoiceInput?,
    onSpeak: (String) -> Unit,
    onRunSample: (assetPath: String, onResult: (LocationPrediction?, String) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    var bundle by remember { mutableStateOf<VisionTestBundle?>(null) }
    var deployedModelLabels by remember { mutableStateOf<Set<String>>(emptySet()) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var selectedId by remember { mutableStateOf(0) }
    var selectedDestination by remember { mutableStateOf("") }
    var destinationInputMode by remember { mutableStateOf(DestinationInputMode.MANUAL) }
    var voiceInputBaseline by remember { mutableStateOf(voiceInput?.sequence ?: 0) }
    var lastHandledVoiceInput by remember { mutableStateOf(voiceInput?.sequence ?: 0) }
    var voiceResolutionMessage by remember { mutableStateOf("Pilih mode suara, lalu ucapkan tujuan.") }
    var speechPreview by remember { mutableStateOf<String?>(null) }
    var sampleMenuOpen by remember { mutableStateOf(false) }
    var destinationMenuOpen by remember { mutableStateOf(false) }
    var showFullTelemetry by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var resultIsModelPrediction by remember { mutableStateOf(false) }
    var resultRoute by remember { mutableStateOf<CampusMapRoute?>(null) }

    LaunchedEffect(voiceInput?.sequence, destinationInputMode, bundle?.destinations) {
        val input = voiceInput ?: return@LaunchedEffect
        val availableLabels = bundle?.destinations?.map { it.label } ?: return@LaunchedEffect
        if (destinationInputMode != DestinationInputMode.VOICE ||
            input.sequence <= voiceInputBaseline || input.sequence <= lastHandledVoiceInput
        ) return@LaunchedEffect
        lastHandledVoiceInput = input.sequence
        when (val resolution = VisionDestinationResolver.resolve(
            input.transcript,
            availableLabels,
        )) {
            is VisionDestinationMatch.Matched -> {
                selectedDestination = resolution.label
                voiceResolutionMessage = "Tujuan suara cocok: ${resolution.label}"
                speechPreview = "Tujuan uji dipilih: ${VisionDestinationResolver.spokenLabel(resolution.label)}."
                resultText = null
                resultRoute = null
            }
            is VisionDestinationMatch.Ambiguous -> {
                voiceResolutionMessage = "Tujuan masih ambigu (${resolution.labels.joinToString()}). Sebut kode/label yang lebih spesifik."
                speechPreview = null
            }
            VisionDestinationMatch.NotFound -> {
                voiceResolutionMessage = "Belum cocok dengan lokasi dataset. Coba sebut, misalnya, ‘bawa saya ke ruangan B508’."
                speechPreview = null
            }
        }
    }

    LaunchedEffect(context) {
        runCatching {
            withContext(Dispatchers.IO) {
                val parsed = context.assets.open("vision_samples/samples.json").bufferedReader().use {
                    parseVisionTestBundle(it.readText())
                }
                val modelLabels = runCatching {
                    context.assets.open("vision/labels.txt").bufferedReader().useLines { lines ->
                        lines.map(String::trim)
                            .filter(String::isNotEmpty)
                            .map(VisionLocationLabels::displayName)
                            .toSet()
                    }
                }.getOrDefault(emptySet())
                parsed to modelLabels
            }
        }.onSuccess { loaded ->
            bundle = loaded.first
            deployedModelLabels = loaded.second
            selectedDestination = loaded.first.destinations.firstOrNull()?.label.orEmpty()
        }.onFailure { loadError = it.message ?: it.javaClass.simpleName }
    }

    val samples = bundle?.samples.orEmpty()
    val sample = samples.firstOrNull { it.id == selectedId } ?: samples.firstOrNull()
    val destination = bundle?.destinations?.firstOrNull { it.label == selectedDestination }
    val image by produceState<ImageBitmap?>(initialValue = null, sample?.imageAsset) {
        value = null
        val asset = sample?.imageAsset ?: return@produceState
        value = withContext(Dispatchers.IO) {
            context.assets.open(asset).use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF0B0D11)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text("Uji Lokasi · 100 Sampel", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text("Gambar + sensor + GNSS dari sesi OpenOrbs", color = Color.LightGray, fontSize = 12.sp)
                    }
                    TextButton(onClick = onClose) { Text("Tutup") }
                }
                LiveEnvironmentCard(liveEnvironment, onEnableLiveEnvironment)

                when {
                    loadError != null -> InfoCard("Gagal memuat sampel: $loadError")
                    bundle == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    sample != null -> {
                        val sessionInfo = bundle?.sessions?.firstOrNull { it.sessionId == sample.sessionId }
                        Box {
                            OutlinedButton(onClick = { sampleMenuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                                Text("Sampel ${sample.id + 1}/$SAMPLE_COUNT · ${sample.datasetName} · ${VisionLocationLabels.spokenName(sample.label)} · frame #${sample.frameIndex}")
                            }
                            DropdownMenu(expanded = sampleMenuOpen, onDismissRequest = { sampleMenuOpen = false }) {
                                samples.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text("#${option.id + 1} · ${option.datasetName} · ${VisionLocationLabels.spokenName(option.label)} · ${(option.timeMs / 1000).toInt()} dtk") },
                                        onClick = {
                                            selectedId = option.id
                                            resultText = null
                                            resultRoute = null
                                            showFullTelemetry = false
                                            sampleMenuOpen = false
                                        },
                                    )
                                }
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF151A23))) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (image != null) {
                                    Image(
                                        bitmap = image!!,
                                        contentDescription = "Gambar sampel ${sample.label}",
                                        modifier = Modifier.fillMaxWidth().height(280.dp),
                                        contentScale = ContentScale.Fit,
                                    )
                                } else {
                                    Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator(Modifier.size(28.dp))
                                    }
                                }
                                Text("Label rujukan: ${VisionLocationLabels.spokenName(sample.label)}", color = Color.White, fontWeight = FontWeight.Bold)
                                Text("Frame #${sample.frameIndex} · ${"%.2f".format(sample.timeMs / 1000)} dtk · step pair #${sample.spatialIndex}", color = Color.LightGray, fontSize = 12.sp)
                            }
                        }

                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF151A23))) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("TELEMETRI SAMPEL", color = Color.White, fontWeight = FontWeight.Bold)
                                Text(
                                    "${sessionInfo?.datasetName ?: sample.datasetName} · ${sessionInfo?.deviceModel ?: "perangkat"} · inventaris ${sessionInfo?.sensorCatalog?.size ?: 0} sensor",
                                    color = Color.LightGray,
                                    fontSize = 11.sp,
                                )
                                Text("${sample.sensorEvents.size} event sensor · jendela ±250 ms", color = Color.LightGray, fontSize = 12.sp)
                                sample.sensorEvents.groupBy { it.name }.forEach { (name, rows) ->
                                    val latest = rows.maxByOrNull { it.timestampNs }
                                        ?.values?.joinToString(", ") { "%.2f".format(it) }.orEmpty()
                                    Text("$name (${rows.size}) · [$latest]", color = Color(0xFFB8C7D9), fontSize = 11.sp)
                                }
                                Text("Lokasi: ${sample.locationText}", color = Color.LightGray, fontSize = 11.sp)
                                Text("Kamera: ${sample.cameraText}", color = Color.LightGray, fontSize = 11.sp)
                                Text("GNSS ${sample.gnssCount} · status ${sample.gnssStatusCount} · NMEA ${sample.nmeaCount}", color = Color.LightGray, fontSize = 11.sp)
                                TextButton(onClick = { showFullTelemetry = !showFullTelemetry }) {
                                    Text(if (showFullTelemetry) "Sembunyikan data lengkap" else "Lihat data telemetry lengkap")
                                }
                                if (showFullTelemetry) {
                                    Text(
                                        "Inventaris sensor lengkap: ${sessionInfo?.sensorCatalog.orEmpty().joinToString("; ")}",
                                        color = Color(0xFFB8C7D9),
                                        fontSize = 9.sp,
                                        lineHeight = 12.sp,
                                    )
                                    Text(sample.telemetryJson, color = Color(0xFFB8C7D9), fontSize = 9.sp, lineHeight = 12.sp)
                                }
                            }
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = { destinationInputMode = DestinationInputMode.MANUAL },
                            ) { Text(if (destinationInputMode == DestinationInputMode.MANUAL) "✓ Manual" else "Manual") }
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    voiceInputBaseline = voiceInput?.sequence ?: 0
                                    lastHandledVoiceInput = voiceInputBaseline
                                    voiceResolutionMessage = "Mode suara aktif. Ucapkan tujuan dengan awalan seperti ‘Hello, bawa saya ke ruangan B508’."
                                    destinationInputMode = DestinationInputMode.VOICE
                                },
                            ) { Text(if (destinationInputMode == DestinationInputMode.VOICE) "✓ Suara" else "Suara") }
                        }

                        if (destinationInputMode == DestinationInputMode.MANUAL) {
                            Box {
                                OutlinedButton(onClick = { destinationMenuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                                    Text("Tujuan manual: ${destination?.label ?: "Pilih tujuan"}")
                                }
                                DropdownMenu(expanded = destinationMenuOpen, onDismissRequest = { destinationMenuOpen = false }) {
                                    bundle?.destinations.orEmpty().forEach { option ->
                                        DropdownMenuItem(
                                            text = { Text(VisionLocationLabels.spokenName(option.label)) },
                                            onClick = {
                                                selectedDestination = option.label
                                                speechPreview = "Tujuan uji dipilih: ${VisionDestinationResolver.spokenLabel(option.label)}."
                                                resultText = null
                                                resultRoute = null
                                                destinationMenuOpen = false
                                            },
                                        )
                                    }
                                }
                            }
                        } else {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF151A23))) {
                                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text("TUJUAN VIA SUARA", color = Color.White, fontWeight = FontWeight.Bold)
                                    Text(
                                        voiceInput?.transcript?.takeIf { it.isNotBlank() } ?: "Menunggu perintah suara…",
                                        color = Color(0xFFB8C7D9),
                                        fontSize = 14.sp,
                                    )
                                    Text(voiceResolutionMessage, color = Color.LightGray, fontSize = 12.sp)
                                    Text(
                                        "Lokasi yang dipilih: ${destination?.label ?: "belum dipilih"}",
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = { speechPreview?.let(onSpeak) },
                            enabled = destination != null && speechPreview != null,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("🔊 Putar preview dengan Android TTS")
                        }
                        speechPreview?.let { Text("Preview TTS: $it", color = Color.LightGray, fontSize = 12.sp) }

                        Button(
                            onClick = {
                                val chosen = requireNotNull(sample)
                                val target = requireNotNull(destination)
                                running = true
                                resultText = null
                                resultRoute = null
                                onRunSample(chosen.imageAsset) { prediction, modelStatus ->
                                    val selectedClassIsSupported = chosen.label in deployedModelLabels
                                    val modelLabel = prediction?.label?.let(VisionLocationLabels::displayName)
                                    val useModelLocation = prediction != null && selectedClassIsSupported
                                    val currentLabel = if (useModelLocation) modelLabel ?: chosen.label else chosen.label
                                    val route = bundle?.let {
                                        CampusDatasetMap.findRoute(currentLabel, target.label, it.routeEdges)
                                    }
                                    resultRoute = route
                                    val steps = route?.totalEstimatedSteps
                                    val status = when {
                                        prediction == null -> "Mode rujukan sampel · $modelStatus"
                                        !selectedClassIsSupported -> "Prediksi teratas ${modelLabel ?: "?"} · kelas sampel di luar cakupan ${deployedModelLabels.size} label model"
                                        else -> "Prediksi model ${(prediction.confidence * 100).toInt()}% · $modelStatus"
                                    }
                                    val spoken = when {
                                        route == null || steps == null -> "Belum ada koneksi rute pada denah untuk lokasi ini."
                                        steps == 0 -> "Anda sudah berada di ${VisionDestinationResolver.spokenLabel(target.label)}."
                                        else -> "Dari ${VisionDestinationResolver.spokenLabel(currentLabel)} menuju ${VisionDestinationResolver.spokenLabel(target.label)}, estimasi denah sekitar $steps langkah."
                                    }
                                    speechPreview = spoken
                                    val routeNames = route?.nodes?.joinToString(" → ") {
                                        VisionLocationLabels.spokenName(it)
                                    }.orEmpty()
                                    val cutWarning = if (route?.crossesCut == true) "\nPeringatan: jalur melewati segmen cut pada data rekaman." else ""
                                    val referenceNote = if (prediction != null && !selectedClassIsSupported) {
                                        "\nMinimap memakai label rujukan sampel karena kelas ini belum dilatih di model batch 1."
                                    } else ""
                                    resultText = "$status\nLokasi saat ini: ${VisionLocationLabels.spokenName(currentLabel)}\nKoordinat sampel: ${chosen.locationText}\nTujuan: ${VisionLocationLabels.spokenName(target.label)}\n$spoken\nEstimasi rute: $routeNames$cutWarning$referenceNote\nSkala langkah denah dikalibrasi ke patokan Koridor A → B508 = 8 langkah; sensor akselerometer ditampilkan sebagai pembanding. Ini tetap estimasi, bukan rute live terukur."
                                    resultIsModelPrediction = prediction != null
                                    running = false
                                }
                            },
                            enabled = !running,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (running) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            else Text("Jalankan uji sampel")
                        }

                        resultText?.let { result ->
                            InfoCard(result, highlight = resultIsModelPrediction)
                        }
                        resultRoute?.let { route ->
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF151A23))) {
                                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("MINIMAP RUTE SKEMATIK", color = Color.White, fontWeight = FontWeight.Bold)
                                    CampusRouteMinimap(bundle?.routeEdges.orEmpty(), route)
                                    Text(
                                        "Node dilewati: ${route.nodes.joinToString(" → ") { VisionLocationLabels.spokenName(it) }}",
                                        color = Color.LightGray,
                                        fontSize = 11.sp,
                                    )
                                    route.traversals.forEach { segment ->
                                        Text(
                                            "${VisionLocationLabels.spokenName(segment.fromLabel)} → ${VisionLocationLabels.spokenName(segment.toLabel)} · ~${segment.estimatedSteps} langkah denah${segment.accelerometerStepEstimate?.let { " · sensor $it" }.orEmpty()}${if (segment.crossesCut) " · cut" else ""}",
                                            color = if (segment.crossesCut) Color(0xFFFFD27A) else Color.LightGray,
                                            fontSize = 11.sp,
                                        )
                                    }
                                    Text("Denah tidak berskala; jumlah langkah masih estimasi.", color = Color(0xFFFFD27A), fontSize = 11.sp)
                                }
                            }
                        }
                        InfoCard(bundle?.sourceWarning.orEmpty())
                        InfoCard(bundle?.stepWarning.orEmpty())
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun LiveEnvironmentCard(snapshot: LiveEnvironmentSnapshot, onEnable: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF151A23))) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("TELEMETRI PONSEL SAAT INI", color = Color.White, fontWeight = FontWeight.Bold)
            Text("${snapshot.message.ifBlank { "Sensor belum diaktifkan" }} · ${snapshot.sensors.count { it.registered }}/${snapshot.sensors.size} sensor terdaftar", color = Color.LightGray, fontSize = 11.sp)
            Text("Langkah sesi: ${snapshot.steps} · ${snapshot.stepSource}", color = Color(0xFFB8C7D9), fontSize = 11.sp)
            snapshot.location?.let { fix ->
                val acc = if (fix.accuracyMeters.isFinite()) "±${fix.accuracyMeters.toInt()} m" else "akurasi tidak dilaporkan"
                Text("GPS ${fix.provider}: ${"%.6f".format(fix.latitude)}, ${"%.6f".format(fix.longitude)} · $acc", color = Color(0xFFB8C7D9), fontSize = 11.sp)
            }
            if (snapshot.latestReadings.isNotEmpty()) {
                Text(
                    snapshot.latestReadings.joinToString(" · ") { reading ->
                        "${reading.name}: ${reading.values.take(3).joinToString(",") { "%.1f".format(it) }}"
                    },
                    color = Color(0xFFB8C7D9),
                    fontSize = 9.sp,
                    lineHeight = 12.sp,
                )
            }
            OutlinedButton(onClick = onEnable, modifier = Modifier.fillMaxWidth()) {
                Text("Aktifkan / perbarui permission lokasi + langkah")
            }
        }
    }
}

@Composable
private fun CampusRouteMinimap(edges: List<CampusMapEdge>, route: CampusMapRoute) {
    val dedupedEdges = remember(edges) {
        edges.filterNot { it.crossesCut }.distinctBy { edge ->
            listOf(edge.fromLabel, edge.toLabel).sorted().joinToString("|")
        }
    }
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
            .background(Color(0xFF0D1118)),
    ) {
        val designWidth = 1672f
        val designHeight = 941f
        val margin = 16.dp.toPx()
        val scale = minOf((size.width - margin * 2) / designWidth, (size.height - margin * 2) / designHeight)
        val renderedWidth = designWidth * scale
        val renderedHeight = designHeight * scale
        val left = (size.width - renderedWidth) / 2f
        val top = (size.height - renderedHeight) / 2f
        fun point(label: String): Offset? {
            val p = CampusDatasetMap.nodePositions[label] ?: return null
            return Offset(left + p.x * designWidth * scale, top + p.y * designHeight * scale)
        }
        for (edge in dedupedEdges) {
            val from = point(edge.fromLabel) ?: continue
            val to = point(edge.toLabel) ?: continue
            drawLine(Color(0xFF465262), from, to, strokeWidth = 2.dp.toPx())
        }
        for (traversal in route.traversals) {
            val from = point(traversal.fromLabel) ?: continue
            val to = point(traversal.toLabel) ?: continue
            drawLine(Color(0xFF4CC9F0), from, to, strokeWidth = 4.dp.toPx())
        }
        for (label in CampusDatasetMap.nodePositions.keys) {
            val center = point(label) ?: continue
            val color = when (label) {
                route.nodes.firstOrNull() -> Color(0xFF80ED99)
                route.nodes.lastOrNull() -> Color(0xFFF7A35C)
                else -> Color(0xFFE8ECF3)
            }
            drawCircle(color, radius = 4.dp.toPx(), center = center)
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("● Lokasi", color = Color(0xFF80ED99), fontSize = 10.sp)
        Text("● Tujuan", color = Color(0xFFF7A35C), fontSize = 10.sp)
        Text("━━ Jalur", color = Color(0xFF4CC9F0), fontSize = 10.sp)
    }
}

@Composable
private fun InfoCard(text: String, highlight: Boolean = false) {
    Card(colors = CardDefaults.cardColors(containerColor = if (highlight) Color(0xFF123528) else Color(0xFF151A23))) {
        Text(text, Modifier.fillMaxWidth().padding(12.dp), color = Color.White, fontSize = 12.sp, lineHeight = 17.sp)
    }
}

fun loadVisionTestBundle(context: Context): VisionTestBundle =
    context.assets.open("vision_samples/samples.json").bufferedReader().use { parseVisionTestBundle(it.readText()) }

private const val SAMPLE_COUNT = 100
