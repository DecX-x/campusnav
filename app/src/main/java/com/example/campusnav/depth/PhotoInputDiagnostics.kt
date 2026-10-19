package com.example.campusnav.depth

import java.util.Locale
import kotlin.math.abs

/** Explain all independently known missing inputs, not only the first pose rejection. */
object PhotoInputDiagnostics {
    fun ratioName(ratio: Double): String = when {
        abs(ratio - .75) < .02 -> "3:4"
        abs(ratio - 9.0 / 16) < .02 -> "9:16"
        else -> "%.3f".format(Locale.US, ratio)
    }
    fun issues(map: MetricMap, profiles: List<RangeProfile>, boxes: List<ObjectBox>, width: Int, height: Int,
        landmarkId: String?, photoHeading: Double?, fov: Double?, experimental: Boolean, automaticGeometry: Boolean = false): List<String> {
        val problems = mutableListOf<String>()
        if (photoHeading == null || !photoHeading.isFinite())
            problems += "Arah kamera PADA FOTO belum diisi. Buka parameter: 0° kanan denah, 90° atas, 180° kiri, −90° bawah; bukan arah HP sekarang."
        if ((!automaticGeometry || !experimental) && (fov == null || !fov.isFinite() || fov !in 10.0..150.0))
            problems += "FOV horizontal foto harus berupa angka 10–150 derajat yang sesuai kamera/lensa."
        val match = LandmarkAssociation.resolve(map, profiles, boxes, landmarkId, experimental)
        if (match.id == null) problems += match.message
        else {
            val item = map.items.find { it.id == match.id }
            val label = item?.let { it.detectorClass.ifBlank { if (experimental) it.id else "" } }
            val profile = profiles.find { it.label == label }
            if ((!automaticGeometry || !experimental) && profile != null && width > 0 && height > 0 && abs(width.toDouble() / height - profile.sourceAspectRatio) > .02)
                problems += "Foto ${width}×${height} (${ratioName(width.toDouble() / height)}) berbeda dari kalibrasi $label (${ratioName(profile.sourceAspectRatio)}). Gunakan foto dengan rasio dan lensa yang sama atau kalibrasi fungsi jarak baru. Jangan stretch gambar."
        }
        return problems
    }
}
