package com.example.campusnav.depth

data class LandmarkMatch(val id: String?, val message: String, val automatic: Boolean)

/** A class-unique map match is an explicit experiment assumption, not instance recognition. */
object LandmarkAssociation {
    fun resolve(map: MetricMap, profiles: List<RangeProfile>, boxes: List<ObjectBox>, preferredId: String?, experimental: Boolean): LandmarkMatch {
        if (preferredId != null) return LandmarkMatch(preferredId, "Landmark dipilih pengguna.", false)
        if (!experimental) return LandmarkMatch(null, "Pilih landmark fisik di pengaturan. Pencocokan kelas otomatis hanya tersedia dalam eksperimen.", false)
        val visible = boxes.filter { it.fresh && it.valid() && it.confidence >= .35f }
        val candidates = map.items.filter { item ->
            if (item.type != "landmark" || item.position == null) false
            else {
                val label = item.detectorClass.ifBlank { item.id.takeIf { id -> profiles.any { it.label == id } } ?: "" }
                label.isNotEmpty() && visible.any { it.label == label }
            }
        }
        if (candidates.isEmpty()) {
            val mappedClasses=map.items.filter { it.type=="landmark" && it.position!=null }.mapNotNull { item ->
                item.detectorClass.ifBlank { item.id.takeIf { id -> profiles.any { p -> p.label==id } } }
            }.toSet()
            val unmapped=visible.map { it.label }.distinct().filter { it !in mappedClasses }
            if(unmapped.isNotEmpty())return LandmarkMatch(null,
                "YOLO mendeteksi ${unmapped.joinToString()}, tetapi belum ada koordinat ${unmapped.joinToString()} pada denah. Tambahkan objek fisik, ruas dan offset di Denah Studio, ekspor JSON, lalu import denah di Pengaturan.", false)
        }
        if (candidates.size != 1) return LandmarkMatch(null,
            if (candidates.isEmpty()) "Objek belum cocok dengan landmark berkoordinat pada denah."
            else "Beberapa landmark cocok. Pilih landmark fisik agar koordinat tidak tertukar.", false)
        val candidate = candidates.single()
        val label = candidate.detectorClass.ifBlank { candidate.id }
        if (visible.count { it.label == label } != 1) return LandmarkMatch(null, "Beberapa objek sekelas terlihat; posisi ambigu. Pilih gambar/landmark yang tidak ambigu.", false)
        return LandmarkMatch(candidate.id, "Eksperimen: kelas cocok unik dengan ${candidate.name}; pastikan objek fisiknya benar.", true)
    }
}
