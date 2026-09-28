package com.example.campusnav.vision

import org.junit.Assert.assertEquals
import org.junit.Test

class VisionLocationLabelsTest {
    @Test
    fun `legacy annotation typos get corrected for display without changing class order`() {
        assertEquals("depan_lab_b506", VisionLocationLabels.displayName("deoan_lab_b506"))
        assertEquals("depan_lab_b508", VisionLocationLabels.displayName("depan_labb508"))
        assertEquals("koridor_b", VisionLocationLabels.displayName("koridor_b"))
    }

    @Test
    fun `current node spoken names expand campus abbreviations`() {
        assertEquals("Lab Komputer Informatika, ruang B lima nol delapan", VisionLocationLabels.spokenName("depan_lab_b508"))
        assertEquals("Lab Robotik Informatika, ruang B lima nol enam", VisionLocationLabels.spokenName("depan_lab_b506"))
        assertEquals("Ilmu Komunikasi", VisionLocationLabels.spokenName("depan_lab_ilkom"))
        assertEquals("Sistem Informasi", VisionLocationLabels.spokenName("depan_lab_sif"))
        assertEquals("Psikologi", VisionLocationLabels.spokenName("depan_lab_psi"))
    }
}
