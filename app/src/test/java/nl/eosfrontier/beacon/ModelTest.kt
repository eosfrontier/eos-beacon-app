package nl.eosfrontier.beacon

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelTest {

    @Test
    fun `alert level splits into name and detail`() {
        assertEquals(AlertLevel("Code Green", "All clear", LevelTone.GREEN), AlertLevel.parse("Code Green - All clear"))
        assertEquals(LevelTone.RED, AlertLevel.parse("Code Red - Immediate Threat. Weapons ready.").tone)
        assertEquals(LevelTone.AMBER, AlertLevel.parse("Code Blue - Confirmed Threat. Weapons may be visible.").tone)
        assertEquals(LevelTone.RED, AlertLevel.parse("Class 6 Emergency - Extreme Imminent Threat to Bastion Eos").tone)
        assertEquals(AlertLevel("Class 4 Psychic Hazard", "", LevelTone.AMBER), AlertLevel.parse("Class 4 Psychic Hazard"))
    }

    @Test
    fun `an alert level written differently is the same level`() {
        // What a beacon-test restart sent on 2026-12-15: it chimed as a level change.
        assertTrue(AlertLevel.sameLevel("Code Green - All clear", "Code green - All clear"))
        assertTrue(AlertLevel.sameLevel("Code Red - Immediate Threat.", " code red  -  immediate threat. "))
        assertFalse(AlertLevel.sameLevel("Code Green - All clear", "Code Red - All clear"))
        assertFalse(AlertLevel.sameLevel("Code Red - Immediate Threat.", "Code Red - Weapons ready."))
    }

    @Test
    fun `portal and canopy use the screens' wording`() {
        assertEquals(StatusText(R.string.status_operational, R.string.status_nothing_to_report, true), portalStatusText("ok"))
        assertEquals(R.string.status_unstable, portalStatusText("unstable").title)
        assertFalse(portalStatusText("shutdown").ok)
        assertTrue(canopyStatusText("active").ok)
        assertFalse(canopyStatusText("inactive").ok)
    }

    @Test
    fun `page name is the file without its folder`() {
        val bomb = Broadcast("Bomb Alert", "hazards/bcbomb", 8, 0, "hazard", "", 0, 0)
        assertEquals("bcbomb", bomb.pageName)
        assertFalse(bomb.isStandby)
        assertTrue(Broadcast.STANDBY.isStandby)
        assertTrue(Broadcast.STANDBY.copy(priority = 99).isReset)
    }

    @Test
    fun `broadcastReceive payload is read, null sound included`() {
        val json = JSONObject("""{"title":"Bomb Alert","file":"hazards/bcbomb","priority":"8","duration":"0","colorscheme":"hazard","sound":null,"repeat":0}""")
        val bomb = Broadcast.fromJson(json, 1234)
        assertEquals(Broadcast("Bomb Alert", "hazards/bcbomb", 8, 0, "hazard", "", 0, 1234), bomb)

        val lunch = Broadcast.fromJson(JSONObject("""{"title":"Lunch","file":"kitchen/bclunch","priority":2,"duration":600000,"colorscheme":"0","sound":"announce.ogg","repeat":"1"}"""), 5)
        assertEquals("announce.ogg", lunch.sound)
        assertEquals(600000L, lunch.durationMs)
        assertEquals(2, lunch.priority)
    }

    @Test
    fun `stored broadcasts read back the same`() {
        val list = listOf(
            Broadcast("Bomb Alert", "hazards/bcbomb", 8, 0, "hazard", "alarm.ogg", 2, 1000),
            Broadcast.STANDBY,
        )
        val stored = org.json.JSONArray(list.map { it.toJson() }).toString()
        assertEquals(list, Broadcast.listFromJson(stored))
        assertEquals(emptyList<Broadcast>(), Broadcast.listFromJson("not json"))
    }

    @Test
    fun `silent mode setting decides which priorities use the alarm volume`() {
        val fullScreenFrom = 8
        assertTrue(SilentModeSound.EVERYTHING.soundsInSilentMode(1, fullScreenFrom))
        assertFalse(SilentModeSound.FROM_PRIORITY_3.soundsInSilentMode(2, fullScreenFrom))
        assertTrue(SilentModeSound.FROM_PRIORITY_3.soundsInSilentMode(3, fullScreenFrom))
        assertFalse(SilentModeSound.FULL_SCREEN_ONLY.soundsInSilentMode(7, fullScreenFrom))
        assertTrue(SilentModeSound.FULL_SCREEN_ONLY.soundsInSilentMode(8, fullScreenFrom))
        assertFalse(SilentModeSound.NEVER.soundsInSilentMode(10, fullScreenFrom))
    }
}
