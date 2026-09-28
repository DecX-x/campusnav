package com.example.campusnav.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisionDestinationResolverTest {
    private val destinations = listOf(
        "depan_lab_b506",
        "depan_lab_b508",
        "depan_lab_dkv",
        "depan_lab_ilkom",
        "depan_lab_psi",
        "depan_lab_sif",
        "koridor_toilet",
        "toilet",
        "lift",
    )

    @Test
    fun `hello natural command resolves B508 and not generic lab`() {
        assertEquals(
            VisionDestinationMatch.Matched("depan_lab_b508"),
            VisionDestinationResolver.resolve("Hello, bawa saya ke ruangan B508", destinations),
        )
    }

    @Test
    fun `spoken room digits resolve room code`() {
        assertEquals(
            VisionDestinationMatch.Matched("depan_lab_b508"),
            VisionDestinationResolver.resolve("bawa saya ke B lima nol delapan", destinations),
        )
    }

    @Test
    fun `specific koridor toilet wins over toilet`() {
        assertEquals(
            VisionDestinationMatch.Matched("koridor_toilet"),
            VisionDestinationResolver.resolve("navigasi ke koridor toilet", destinations),
        )
    }

    @Test
    fun `generic laboratory reports ambiguity instead of choosing arbitrary room`() {
        val result = VisionDestinationResolver.resolve("bawa saya ke laboratorium", destinations)
        assertTrue(result is VisionDestinationMatch.Ambiguous)
        assertEquals(6, (result as VisionDestinationMatch.Ambiguous).labels.size)
    }

    @Test
    fun `unavailable destination is not matched`() {
        assertEquals(
            VisionDestinationMatch.NotFound,
            VisionDestinationResolver.resolve("bawa saya ke perpustakaan", destinations),
        )
    }

    @Test
    fun `room label is formatted as natural Indonesian speech`() {
        assertEquals(
            "Lab Komputer Informatika, ruang B lima nol delapan",
            VisionDestinationResolver.spokenLabel("depan_lab_b508"),
        )
        assertEquals("Koridor menuju toilet", VisionDestinationResolver.spokenLabel("koridor_toilet"))
    }
}
