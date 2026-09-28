package com.example.campusnav.vision

/** Human-readable corrections for legacy annotation typos; class order is unchanged. */
object VisionLocationLabels {
    private val displayAliases = mapOf(
        "deoan_lab_b506" to "depan_lab_b506",
        "depan_labb508" to "depan_lab_b508",
    )

    private val spokenNames = mapOf(
        "depan_lab_b506" to "Lab Robotik Informatika, ruang B lima nol enam",
        "depan_lab_b508" to "Lab Komputer Informatika, ruang B lima nol delapan",
        "depan_lab_dkv" to "Desain Komunikasi Visual",
        "depan_lab_ilkom" to "Ilmu Komunikasi",
        "depan_lab_psi" to "Psikologi",
        "depan_lab_sif" to "Sistem Informasi",
        "depan_musholla" to "Mushola",
        "koridor_toilet" to "Koridor menuju toilet",
        "toilet" to "Toilet",
        "lift" to "Lift",
    )

    fun displayName(label: String): String = displayAliases[label] ?: label

    fun spokenName(label: String): String {
        val canonical = displayName(label)
        return spokenNames[canonical] ?: canonical
            .replace('_', ' ')
            .split(' ')
            .joinToString(" ") { word ->
                if (word.length == 1) word.uppercase() else word.replaceFirstChar(Char::uppercase)
            }
    }
}
