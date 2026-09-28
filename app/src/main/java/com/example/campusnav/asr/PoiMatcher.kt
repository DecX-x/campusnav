package com.example.campusnav.asr

data class Poi(
    val id: String,
    val displayName: String,
    val aliases: List<String>
)

object PoiMatcher {
    private val pois = buildList {
        addPoi(
            id = "ruang_dosen",
            displayName = "Ruang Dosen",
            aliases = listOf(
                "ruang dosen", "dosen", "ruang pengajar", "ruang dosen pengajar",
                "kantor dosen", "office dosen", "ruang fakultas", "ruang prodi",
                "ruaŋ dosen", "dosen ruang"
            )
        )
        addPoi(
            id = "laboratorium",
            displayName = "Laboratorium",
            aliases = listOf(
                "laboratorium", "lab", "laboratorium komputer", "lab komputer",
                "laboratorium informatika", "lab informatika", "laboratorium desain",
                "lab desain", "laboratorijum"
            )
        )
        addPoi(
            id = "perpustakaan",
            displayName = "Perpustakaan",
            aliases = listOf(
                "perpustakaan", "pusat baca", "library", "ruang baca",
                "perpus", "perpustakan", "pərpustakaan"
            )
        )
        addPoi("lobby", "Lobby Utama", listOf("lobby", "lobi", "lobby utama", "lobi utama", "main lobby", "pintu masuk"))
        addPoi("kantin", "Kantin", listOf("kantin", "cafeteria", "kafetaria", "tempat makan", "food court", "makan"))
        addPoi("toilet", "Toilet", listOf("toilet", "kamar mandi", "wc", "restroom", "lavatory"))
        addPoi("mushola", "Mushola", listOf("mushola", "musala", "masjid", "tempat sholat", "ruang sholat"))
        addPoi("lift", "Lift", listOf("lift", "elevator", "elevetor", "naik lift"))
        addPoi("tangga", "Tangga", listOf("tangga", "stair", "stairs", "anak tangga"))
        addPoi("resepsionis", "Resepsionis", listOf("resepsionis", "front desk", "meja informasi", "informasi", "security"))
        addPoi("administrasi", "Administrasi", listOf("administrasi", "admin", "baa", "baak", "layanan mahasiswa", "akademik"))
        addPoi("ruang_kelas", "Ruang Kelas", listOf("ruang kelas", "kelas", "kelas umum", "ruangan kelas"))

        addPoi(
            "depan_lab_dkv", "Desain Komunikasi Visual",
            listOf("dkv", "d k v", "desain komunikasi visual", "lab dkv", "depan lab dkv")
        )
        addPoi(
            "depan_lab_ilkom", "Ilmu Komunikasi",
            listOf("ilkom", "ilmu komunikasi", "lab ilmu komunikasi", "laboratorium ilmu komunikasi")
        )
        addPoi(
            "depan_lab_psi", "Psikologi",
            listOf("psi", "p s i", "psikologi", "lab psikologi", "laboratorium psikologi")
        )
        addPoi(
            "depan_lab_sif", "Sistem Informasi",
            listOf("sif", "s i f", "sistem informasi", "sistem informatika", "lab sistem informasi")
        )
        addPoi(
            "depan_musholla", "Mushola",
            listOf("depan musholla", "depan mushola", "musholla kampus")
        )
        addPoi("koridor_toilet", "Koridor menuju toilet", listOf("koridor toilet", "koridor menuju toilet"))
        listOf("a", "b", "c", "d", "e", "f", "g").forEach { letter ->
            addPoi("koridor_$letter", "Koridor ${letter.uppercase()}", listOf("koridor $letter", "koridor ${letter.uppercase()}"))
        }

        listOf("A", "B").forEach { building ->
            for (floor in 5..8) {
                for (room in 1..10) {
                    val code = "$building$floor${room.toString().padStart(2, '0')}"
                    addRoom(code)
                }
            }
        }
    }

    fun match(raw: String): Poi? {
        val normalized = stripCommandPrefix(normalize(raw))
        if (normalized.isBlank()) return null

        // A room code outranks broad terms such as "lab" in "lab B508".
        val roomCode = Regex("(?<![a-z0-9])[ab]\\s*[5-8]\\s*0?[1-9][0-9]?(?![0-9])")
            .find(normalized)?.value?.replace(" ", "")
        if (roomCode != null) {
            pois.firstOrNull { it.id == "room_$roomCode" }?.let { return it }
        }

        val directPhonemeMatch = pois
            .flatMap { poi -> poi.aliases.map { alias -> poi to normalize(alias) } }
            .filter { (_, alias) -> alias.isNotBlank() && " $normalized ".contains(" $alias ") }
            .maxByOrNull { (_, alias) -> alias.length }
            ?.first
        if (directPhonemeMatch != null) return directPhonemeMatch

        return pois
            .map { poi ->
                val score = poi.aliases.maxOf { alias ->
                    similarity(normalized, normalize(alias))
                }
                poi to score
            }
            .filter { (_, score) -> score >= 0.55 }
            .maxByOrNull { (_, score) -> score }
            ?.first
    }

    fun knownDestinations(): String {
        return pois.joinToString(separator = ", ") { it.displayName }
    }

    private fun MutableList<Poi>.addPoi(id: String, displayName: String, aliases: List<String>) {
        add(
            Poi(
                id = id,
                displayName = displayName,
                aliases = aliases.distinct()
            )
        )
    }

    private fun MutableList<Poi>.addRoom(code: String) {
        val building = code.first().lowercase()
        val number = code.drop(1)
        val spokenDigits = number.map { digitName(it) }.joinToString(" ")
        val spokenDigitsWithNol = number.map { if (it == '0') "nol" else digitName(it) }.joinToString(" ")
        val spokenDigitsWithKosong = number.map { if (it == '0') "kosong" else digitName(it) }.joinToString(" ")
        val compactCode = "${building}${number}"
        val displayName = when (code) {
            "B508" -> "Lab Komputer Informatika, ruang B lima nol delapan"
            "B506" -> "Lab Robotik Informatika, ruang B lima nol enam"
            else -> "Ruang ${code.uppercase()}"
        }
        val campusAliases = when (code) {
            "B508" -> listOf(
                "lab komputer informatika", "laboratorium komputer informatika",
                "ruang komputer informatika", "informatika B508", "komputer B508",
            )
            "B506" -> listOf(
                "lab robotik informatika", "laboratorium robotik informatika",
                "ruang robotik informatika", "robotik B506",
            )
            else -> emptyList()
        }

        addPoi(
            id = "room_${code.lowercase()}",
            displayName = displayName,
            aliases = listOf(
                code,
                code.lowercase(),
                compactCode,
                "ruang $code",
                "ruangan $code",
                "kelas $code",
                "room $code",
                "ke $code",
                "$building $number",
                "ruang $building $number",
                "ruangan $building $number",
                "kelas $building $number",
                "$building $spokenDigits",
                "$building $spokenDigitsWithNol",
                "$building $spokenDigitsWithKosong",
                "ruang $building $spokenDigits",
                "ruang $building $spokenDigitsWithNol",
                "ruang $building $spokenDigitsWithKosong",
                "ruangan $building $spokenDigits",
                "kelas $building $spokenDigits"
            ) + campusAliases
        )
    }

    private val commandPrefixes = listOf(
        "mulai navigasi ke", "navigasi ke", "tolong antar ke", "tolong arahkan ke",
        "antar saya ke", "bawa saya ke", "arahkan saya ke", "tujuan saya ke",
        "saya ingin ke", "saya mau ke", "tolong ke", "pergi ke", "tujuan saya",
        "mau ke", "ingin ke", "carikan", "ke"
    )

    private fun stripCommandPrefix(text: String): String {
        var result = text
        for (prefix in commandPrefixes) {
            if (result.startsWith("$prefix ")) {
                result = result.removePrefix("$prefix ").trim()
                break
            }
        }
        return result
    }

    private fun digitName(digit: Char): String {
        return when (digit) {
            '0' -> "kosong"
            '1' -> "satu"
            '2' -> "dua"
            '3' -> "tiga"
            '4' -> "empat"
            '5' -> "lima"
            '6' -> "enam"
            '7' -> "tujuh"
            '8' -> "delapan"
            '9' -> "sembilan"
            else -> digit.toString()
        }
    }

    private fun normalize(text: String): String {
        return text
            .lowercase()
            .replace(Regex("[^a-z0-9əɲŋʃʒʔ\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun similarity(a: String, b: String): Double {
        if (a.isBlank() || b.isBlank()) return 0.0

        val distance = levenshtein(a, b)
        val maxLength = maxOf(a.length, b.length)

        return 1.0 - (distance.toDouble() / maxLength.toDouble())
    }

    private fun levenshtein(a: String, b: String): Int {
        val dp = Array(a.length + 1) { IntArray(b.length + 1) }

        for (i in 0..a.length) dp[i][0] = i
        for (j in 0..b.length) dp[0][j] = j

        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1

                dp[i][j] = minOf(
                    dp[i - 1][j] + 1,
                    dp[i][j - 1] + 1,
                    dp[i - 1][j - 1] + cost
                )
            }
        }

        return dp[a.length][b.length]
    }
}
