package nl.eosfrontier.beacon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundModeTest {

    @Test
    fun `on plays sounds and vibrates`() {
        assertTrue(SoundMode.ON.playsSound)
        assertTrue(SoundMode.ON.vibrates)
    }

    @Test
    fun `vibration only vibrates without sound`() {
        assertFalse(SoundMode.VIBRATE.playsSound)
        assertTrue(SoundMode.VIBRATE.vibrates)
    }

    @Test
    fun `off does neither`() {
        assertFalse(SoundMode.OFF.playsSound)
        assertFalse(SoundMode.OFF.vibrates)
    }

    @Test
    fun `every mode but on has a sign and an explanation`() {
        assertEquals("", SoundMode.ON.sign)
        SoundMode.entries.filter { it != SoundMode.ON }.forEach {
            assertTrue(it.name, it.sign.isNotBlank() && it.explanation.isNotBlank() && it.alertNote.isNotBlank())
        }
    }
}
