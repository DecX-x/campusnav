package com.example.campusnav.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PoiMatcherTest {

    @Test
    fun `matches ruang dosen`() {
        val poi = PoiMatcher.match("bawa saya ke ruang dosen")
        assertNotNull(poi)
        assertEquals("ruang_dosen", poi!!.id)
    }

    @Test
    fun `matches perpustakaan`() {
        val poi = PoiMatcher.match("pergi ke perpustakaan")
        assertNotNull(poi)
        assertEquals("perpustakaan", poi!!.id)
    }

    @Test
    fun `matches laboratorium`() {
        val poi = PoiMatcher.match("arahkan saya ke laboratorium")
        assertNotNull(poi)
        assertEquals("laboratorium", poi!!.id)
    }

    @Test
    fun `matches room code like a501`() {
        val poi = PoiMatcher.match("ruang a501")
        assertNotNull(poi)
        assertEquals("room_a501", poi!!.id)
    }

    @Test
    fun `room code wins over generic laboratory in voice command`() {
        assertEquals("room_b508", PoiMatcher.match("Hello bawa saya ke lab B508")?.id)
        assertEquals("room_b508", PoiMatcher.match("bawa saya ke ruangan B 508")?.id)
    }

    @Test
    fun `full campus lab names beat generic laboratory aliases`() {
        assertEquals("room_b508", PoiMatcher.match("bawa saya ke Lab Komputer Informatika")?.id)
        assertEquals("room_b506", PoiMatcher.match("bawa saya ke Lab Robotik Informatika")?.id)
        assertEquals("depan_lab_ilkom", PoiMatcher.match("bawa saya ke Ilmu Komunikasi")?.id)
        assertEquals("depan_lab_sif", PoiMatcher.match("bawa saya ke Sistem Informasi")?.id)
        assertEquals("depan_lab_psi", PoiMatcher.match("bawa saya ke Psikologi")?.id)
    }

    @Test
    fun `returns null for unknown destination`() {
        assertNull(PoiMatcher.match("bawa saya ke planet mars"))
    }

    @Test
    fun `known destinations is non empty`() {
        assert(PoiMatcher.knownDestinations().isNotBlank())
    }
}
