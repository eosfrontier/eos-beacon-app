package nl.eosfrontier.beacon

import org.junit.Assert.assertEquals
import org.junit.Test

class AlertScreenCheckTest {

    // Defaults: the 2026-12-15 case. The power button was pressed just before the alert came in, and
    // three seconds later the screen is still off and locked, without the alert screen.
    private fun decide(
        screenOnAtPost: Boolean = false,
        shown: Boolean = false,
        latest: Boolean = true,
        active: Boolean = true,
        screenOnNow: Boolean = false,
        locked: Boolean = true,
        allowed: Boolean = true,
        canOverlay: Boolean = true,
    ) = AlertScreenCheck.decide(screenOnAtPost, shown, latest, active, screenOnNow, locked, allowed, canOverlay)

    @Test
    fun `opens the alert screen Android missed`() {
        assertEquals(AlertScreenDecision.OPEN, decide())
        // Turned on again by hand: the lock screen only has the notification, so still open it.
        assertEquals(AlertScreenDecision.OPEN, decide(screenOnNow = true))
    }

    @Test
    fun `leaves it alone when it showed`() {
        assertEquals(AlertScreenDecision.SHOWN, decide(shown = true))
        assertEquals(AlertScreenDecision.SHOWN, decide(shown = true, screenOnAtPost = true, canOverlay = false))
    }

    @Test
    fun `a phone in use gets the heads-up notification Android chose`() {
        assertEquals(AlertScreenDecision.IN_USE, decide(screenOnAtPost = true))
        // Also when the screen went off after the heads-up: the user saw it and put the phone away.
        assertEquals(AlertScreenDecision.IN_USE, decide(screenOnAtPost = true, screenOnNow = false))
    }

    @Test
    fun `nothing to open after a newer alert, All clear or unlocking`() {
        assertEquals(AlertScreenDecision.OVER, decide(latest = false))
        assertEquals(AlertScreenDecision.OVER, decide(active = false))
        assertEquals(AlertScreenDecision.UNLOCKED, decide(screenOnNow = true, locked = false))
    }

    @Test
    fun `doesn't open what the user didn't allow`() {
        assertEquals(AlertScreenDecision.NOT_ALLOWED, decide(allowed = false))
        assertEquals(AlertScreenDecision.NO_PERMISSION, decide(canOverlay = false))
    }
}
