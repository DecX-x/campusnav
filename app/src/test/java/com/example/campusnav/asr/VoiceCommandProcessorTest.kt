package com.example.campusnav.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCommandProcessorTest {

    @Test
    fun `repeat instruction is detected`() {
        val result = VoiceCommandProcessor.process("ulangi instruksi")
        assertEquals(VoiceCommandResult.RepeatInstruction, result)
    }

    @Test
    fun `cancel navigation is detected`() {
        val result = VoiceCommandProcessor.process("batalkan navigasi")
        assertEquals(VoiceCommandResult.CancelNavigation, result)
    }

    @Test
    fun `destination command is matched`() {
        val result = VoiceCommandProcessor.process("bawa saya ke perpustakaan")
        assertTrue(result is VoiceCommandResult.DestinationMatched)
        assertEquals("perpustakaan", (result as VoiceCommandResult.DestinationMatched).poi.id)
    }

    @Test
    fun `unknown command returns unknown`() {
        val result = VoiceCommandProcessor.process("asdfgh qwerty")
        assertTrue(result is VoiceCommandResult.Unknown)
    }

    @Test
    fun `blank input returns unknown`() {
        val result = VoiceCommandProcessor.process("   ")
        assertTrue(result is VoiceCommandResult.Unknown)
    }
}
