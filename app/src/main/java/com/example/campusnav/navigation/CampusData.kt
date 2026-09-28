package com.example.campusnav.navigation

object CampusData {

    fun buildGraph(): NavGraph {
        val nodes = listOf(
            NavNode("N001", "Lobby Utama", NodeType.START_POINT, poiId = "lobby"),
            NavNode("N002", "Koridor Utama", NodeType.PATH),
            NavNode("N003", "Persimpangan Koridor", NodeType.DECISION_POINT),
            NavNode("N004", "Laboratorium", NodeType.POINT_OF_INTEREST, poiId = "laboratorium"),
            NavNode("N005", "Ruang Dosen", NodeType.POINT_OF_INTEREST, poiId = "ruang_dosen"),
            NavNode("N006", "Perpustakaan", NodeType.POINT_OF_INTEREST, poiId = "perpustakaan"),
            NavNode("N007", "Kantin", NodeType.POINT_OF_INTEREST, poiId = "kantin"),
            NavNode("N008", "Mushola", NodeType.POINT_OF_INTEREST, poiId = "mushola"),
            NavNode("N009", "Toilet", NodeType.POINT_OF_INTEREST, poiId = "toilet"),
            NavNode("N010", "Lift", NodeType.POINT_OF_INTEREST, poiId = "lift"),
            NavNode("N011", "Tangga", NodeType.POINT_OF_INTEREST, poiId = "tangga"),
            NavNode("N012", "Resepsionis", NodeType.POINT_OF_INTEREST, poiId = "resepsionis"),
            NavNode("N013", "Administrasi", NodeType.POINT_OF_INTEREST, poiId = "administrasi"),
            NavNode("N014", "Ruang Kelas", NodeType.POINT_OF_INTEREST, poiId = "ruang_kelas")
        )

        val edges = listOf(
            NavEdge("E001", "N001", "N002", "Lurus", 5.0, "Jalan lurus sekitar lima meter menuju koridor utama."),
            NavEdge("E002", "N002", "N003", "Lurus", 8.0, "Lanjutkan berjalan lurus sampai persimpangan koridor."),
            NavEdge("E003", "N003", "N004", "Kiri", 6.0, "Belok kiri menuju laboratorium."),
            NavEdge("E004", "N003", "N005", "Kanan", 7.0, "Belok kanan menuju ruang dosen."),
            NavEdge("E005", "N002", "N006", "Kanan", 10.0, "Belok kanan dan ikuti koridor menuju perpustakaan."),
            NavEdge("E006", "N002", "N007", "Kiri", 12.0, "Belok kiri dan ikuti koridor menuju kantin."),
            NavEdge("E007", "N001", "N008", "Kanan", 9.0, "Belok kanan dari lobby menuju mushola."),
            NavEdge("E008", "N001", "N009", "Kiri", 8.0, "Belok kiri dari lobby menuju toilet."),
            NavEdge("E009", "N001", "N010", "Lurus", 4.0, "Jalan lurus menuju lift."),
            NavEdge("E010", "N001", "N011", "Lurus", 4.5, "Jalan lurus menuju tangga."),
            NavEdge("E011", "N001", "N012", "Lurus", 6.0, "Jalan lurus menuju meja resepsionis."),
            NavEdge("E012", "N001", "N013", "Kanan", 11.0, "Belok kanan menuju kantor administrasi."),
            NavEdge("E013", "N002", "N014", "Kiri", 7.0, "Belok kiri menuju area ruang kelas."),
            NavEdge("E014", "N003", "N002", "Lurus", 8.0, "Jalan lurus kembali menuju koridor utama."),
            NavEdge("E015", "N004", "N003", "Kanan", 6.0, "Belok kanan kembali menuju persimpangan koridor."),
            NavEdge("E016", "N005", "N003", "Kiri", 7.0, "Belok kiri kembali menuju persimpangan koridor."),
            NavEdge("E017", "N006", "N002", "Kiri", 10.0, "Belok kiri kembali menuju koridor utama."),
            NavEdge("E018", "N007", "N002", "Kanan", 12.0, "Belok kanan kembali menuju koridor utama."),
            NavEdge("E019", "N008", "N001", "Kiri", 9.0, "Belok kiri kembali menuju lobby utama."),
            NavEdge("E020", "N009", "N001", "Kanan", 8.0, "Belok kanan kembali menuju lobby utama."),
            NavEdge("E021", "N010", "N001", "Lurus", 4.0, "Jalan lurus kembali menuju lobby utama."),
            NavEdge("E022", "N011", "N001", "Lurus", 4.5, "Jalan lurus kembali menuju lobby utama."),
            NavEdge("E023", "N012", "N001", "Lurus", 6.0, "Jalan lurus kembali menuju lobby utama."),
            NavEdge("E024", "N013", "N001", "Kiri", 11.0, "Belok kiri kembali menuju lobby utama."),
            NavEdge("E025", "N014", "N002", "Kanan", 7.0, "Belok kanan kembali menuju koridor utama.")
        )

        val pois = listOf(
            PoiNode("laboratorium", "Laboratorium", "N004", listOf("lab", "laboratorium komputer")),
            PoiNode("ruang_dosen", "Ruang Dosen", "N005", listOf("dosen", "kantor dosen")),
            PoiNode("perpustakaan", "Perpustakaan", "N006", listOf("perpus", "ruang baca")),
            PoiNode("kantin", "Kantin", "N007", listOf("tempat makan")),
            PoiNode("mushola", "Mushola", "N008", listOf("masjid", "tempat sholat")),
            PoiNode("toilet", "Toilet", "N009", listOf("kamar mandi", "wc")),
            PoiNode("lift", "Lift", "N010", listOf("elevator")),
            PoiNode("tangga", "Tangga", "N011", listOf("stair")),
            PoiNode("resepsionis", "Resepsionis", "N012", listOf("meja informasi", "front desk")),
            PoiNode("administrasi", "Administrasi", "N013", listOf("baa", "baak", "layanan mahasiswa")),
            PoiNode("ruang_kelas", "Ruang Kelas", "N014", listOf("kelas")),
            PoiNode("lobby", "Lobby Utama", "N001", listOf("lobi", "pintu masuk"))
        )

        return NavGraph(nodes, edges, pois)
    }
}
