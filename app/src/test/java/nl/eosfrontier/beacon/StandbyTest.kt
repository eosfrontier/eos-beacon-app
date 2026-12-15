package nl.eosfrontier.beacon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StandbyTest {

    private fun decide(
        mode: StandbyMode = StandbyMode.ALWAYS,
        alertActive: Boolean = false,
        locked: Boolean = true,
        canOverlay: Boolean = true,
        alertOpen: Boolean = false,
        msSinceFullScreenAlert: Long = -1,
    ) = Standby.decide(mode, alertActive, locked, canOverlay, alertOpen, msSinceFullScreenAlert)

    @Test
    fun `shows when on, locked and allowed`() {
        assertEquals(StandbyDecision.SHOW, decide())
    }

    @Test
    fun `stays away when off or the phone isn't locked`() {
        assertEquals(StandbyDecision.OFF, decide(mode = StandbyMode.OFF))
        assertEquals(StandbyDecision.NOT_LOCKED, decide(locked = false))
        // Off wins over everything else: nothing is logged for a feature nobody turned on.
        assertEquals(StandbyDecision.OFF, decide(mode = StandbyMode.OFF, locked = false, canOverlay = false))
    }

    @Test
    fun `only during an alert shows only while one is active`() {
        assertEquals(StandbyDecision.NO_ALERT, decide(mode = StandbyMode.DURING_ALERT, alertActive = false))
        assertEquals(StandbyDecision.SHOW, decide(mode = StandbyMode.DURING_ALERT, alertActive = true))
        assertEquals(StandbyDecision.SHOW, decide(mode = StandbyMode.ALWAYS, alertActive = false))
    }

    @Test
    fun `an alert is an active broadcast of priority 3 and up`() {
        val portal = Broadcast("Portal", "portal/bcportalinc", 3, 0, "0", "", 1, 1)
        assertTrue(Standby.isAlert(portal))
        assertTrue(Standby.isAlert(portal.copy(priority = 8, colorscheme = "attack")))
        assertFalse(Standby.isAlert(portal.copy(title = "Lunch announcement", file = "kitchen/bclunch", priority = 2)))
        assertFalse(Standby.isAlert(Broadcast.STANDBY))
        // All clear leaves Standby behind with the reset's time, still not an alert.
        assertFalse(Standby.isAlert(Broadcast.STANDBY.copy(receivedAt = 5)))
    }

    @Test
    fun `needs display over other apps`() {
        assertEquals(StandbyDecision.NO_PERMISSION, decide(canOverlay = false))
    }

    @Test
    fun `never covers a full-screen alert`() {
        assertEquals(StandbyDecision.ALERT_SHOWING, decide(alertOpen = true))
        // The alert's own screen turns the screen on, possibly before it has opened.
        assertEquals(StandbyDecision.ALERT_SHOWING, decide(msSinceFullScreenAlert = 0))
        assertEquals(StandbyDecision.ALERT_SHOWING, decide(msSinceFullScreenAlert = 9_999))
        assertEquals(StandbyDecision.SHOW, decide(msSinceFullScreenAlert = 10_000))
        assertEquals(StandbyDecision.ALERT_SHOWING, decide(alertOpen = true, canOverlay = false))
        assertEquals(StandbyDecision.ALERT_SHOWING, decide(mode = StandbyMode.DURING_ALERT, alertActive = true, alertOpen = true))
    }
}
