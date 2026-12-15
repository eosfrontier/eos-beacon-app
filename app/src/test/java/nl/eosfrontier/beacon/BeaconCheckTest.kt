package nl.eosfrontier.beacon

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Beacon sends today passes; each kind of change on Beacon's side is caught. */
class BeaconCheckTest {

    /** Beacon's applicationState as `updateDynamicData` sends it (eos-beacon#38). */
    private fun state() = JSONObject(
        """{"countClients":3,"alertLevel":"Code Green - All clear","lastBC":"bcdefault","portalStatus":"ok",""" +
            """"orbStatus":"active","voiceEnabled":true,"appName":"BEACON","appDescription":"d","appTagline":"t","ICDateEnabled":false}""",
    )

    /** A `broadcastReceive` as Beacon sends it: priority as given in broadcasts.js, sound added by the server. */
    private fun bomb() = JSONObject(
        """{"title":"Bomb Alert","file":"hazards/bcbomb","priority":8,"duration":"0","colorscheme":"hazard","sound":"alarm.ogg","repeat":2}""",
    )

    private fun entry(title: String, file: String, priority: Int) = Broadcast(title, file, priority, 0, "0", "", 0, 0)

    private val catalogue = listOf(
        entry("Standby", "bcdefault", 1),
        entry("Standby", "bcdefault", 99),
        entry("Lunch announcement", "kitchen/bclunch", 2),
        entry("Bomb Alert", "hazards/bcbomb", 8),
        entry("System Diagnostics", "hack/bcsystemscan", 88),
        entry("ADMIN.OVERRIDE", "hack/bcfreezeall", 100),
    )

    @Test
    fun `what Beacon sends today passes`() {
        assertEquals("", BeaconCheck.stateProblem(state()))
        assertEquals("", BeaconCheck.startProblem(JSONArray("""[5000,"BEACON","d","t",false,0]""")))
        assertEquals("", BeaconCheck.broadcastProblem(bomb()))
        assertEquals("", BeaconCheck.broadcastProblem(bomb().put("priority", "8").put("sound", JSONObject.NULL)))
        assertEquals("", BeaconCheck.broadcastProblem(bomb().put("priority", 99)))
        // The hack broadcasts: System Diagnostics and ADMIN.OVERRIDE.
        assertEquals("", BeaconCheck.broadcastProblem(bomb().put("priority", 88)))
        assertEquals("", BeaconCheck.broadcastProblem(bomb().put("priority", 100)))
        assertEquals("", BeaconCheck.catalogueProblem(catalogue))
        assertEquals("", BeaconCheck.pageProblem("bcbomb", catalogue.associateBy { it.pageName }))
        assertEquals("", BeaconCheck.pageProblem("bcdefault", catalogue.associateBy { it.pageName }))
        BeaconCheck.KNOWN_EVENTS.forEach { assertEquals(it, "", BeaconCheck.eventProblem(it)) }
        BeaconCheck.PORTAL_STATUSES.forEach { assertEquals(it, "", BeaconCheck.statusProblem(it, "active")) }
        assertEquals("", BeaconCheck.statusProblem("ok", "inactive"))
    }

    @Test
    fun `renamed or missing state fields are caught`() {
        val renamed = state().apply { remove("lastBC") }.put("lastBroadcast", "bcdefault")
        assertEquals("its state came without \"lastBC\"", BeaconCheck.stateProblem(renamed))
        val wrongTypes = state().put("countClients", "3").put("alertLevel", JSONObject.NULL)
        assertEquals("its state came without \"alertLevel\" and \"countClients\"", BeaconCheck.stateProblem(wrongTypes))
        assertEquals("its start settings (startConfig) changed shape", BeaconCheck.startProblem(JSONArray("""[5000,"BEACON","d","t"]""")))
        assertEquals("its start settings (startConfig) changed shape", BeaconCheck.startProblem(JSONArray("""[{"port":5000}]""")))
    }

    @Test
    fun `a renamed event is caught`() {
        assertEquals("it sent \"broadcastAlert\", which the app doesn't know", BeaconCheck.eventProblem("broadcastAlert"))
    }

    @Test
    fun `new portal and canopy statuses are caught`() {
        assertEquals("it sent the portal status \"lockdown\", which the app doesn't know", BeaconCheck.statusProblem("lockdown", "active"))
        assertEquals("it sent the canopy status \"cooldown\", which the app doesn't know", BeaconCheck.statusProblem("ok", "cooldown"))
    }

    @Test
    fun `a broadcast without a page or a readable priority is caught`() {
        assertEquals("the broadcast \"Bomb Alert\" came without a page (\"file\")", BeaconCheck.broadcastProblem(bomb().apply { remove("file") }))
        assertEquals("a broadcast came without a page (\"file\")", BeaconCheck.broadcastProblem(JSONObject()))
        assertEquals("a broadcast came without a title", BeaconCheck.broadcastProblem(bomb().apply { remove("title") }))
        assertEquals(
            "the broadcast \"Bomb Alert\" came without a readable priority (\"high\")",
            BeaconCheck.broadcastProblem(bomb().put("priority", "high")),
        )
        assertEquals("the broadcast \"Bomb Alert\" came without a readable priority (none)", BeaconCheck.broadcastProblem(bomb().apply { remove("priority") }))
        assertEquals("the broadcast \"Bomb Alert\" has priority 0; Beacon's priorities start at 1", BeaconCheck.broadcastProblem(bomb().put("priority", 0)))
    }

    @Test
    fun `priority is read from a number or a string, nothing else`() {
        assertEquals(8, BeaconCheck.priorityOf(bomb()))
        assertEquals(8, BeaconCheck.priorityOf(bomb().put("priority", " 8 ")))
        assertNull(BeaconCheck.priorityOf(bomb().put("priority", "high")))
        assertNull(BeaconCheck.priorityOf(bomb().put("priority", JSONObject.NULL)))
        assertNull(BeaconCheck.priorityOf(bomb().put("priority", 8.5)))
        assertNull(BeaconCheck.priorityOf(bomb().apply { remove("priority") }))
        assertTrue(BeaconCheck.UNREADABLE_PRIORITY >= 3)
    }

    @Test
    fun `a broadcast list without standby or All clear is caught`() {
        assertEquals("its broadcast list has no standby page \"bcdefault\"", BeaconCheck.catalogueProblem(catalogue.filterNot { it.file == "bcdefault" && !it.isReset }))
        assertEquals("its broadcast list has no All clear (priority 99)", BeaconCheck.catalogueProblem(catalogue.filterNot { it.isReset }))
        assertEquals(
            "\"Panic\" in its broadcast list has priority 0; Beacon's priorities start at 1",
            BeaconCheck.catalogueProblem(catalogue + entry("Panic", "hazards/bcpanic", 0)),
        )
        assertEquals("\"Nowhere\" in its broadcast list has no page", BeaconCheck.catalogueProblem(catalogue + entry("Nowhere", "", 3)))
        // An empty list means Beacon couldn't be reached: nothing to judge.
        assertEquals("", BeaconCheck.catalogueProblem(emptyList()))
    }

    @Test
    fun `a current page outside the broadcast list is caught`() {
        val byPage = catalogue.associateBy { it.pageName }
        assertEquals("it shows the page \"bcbombs\", which isn't in its broadcast list", BeaconCheck.pageProblem("bcbombs", byPage))
        // Without a list yet, there's nothing to compare with.
        assertEquals("", BeaconCheck.pageProblem("bcbombs", emptyMap()))
    }
}
