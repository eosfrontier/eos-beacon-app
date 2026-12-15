package nl.eosfrontier.beacon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * Runs [BeaconApi] against real Beacon servers, when given them; skipped otherwise.
 *
 * ```
 * gradlew testDebugUnitTest -PbeaconTestUrl=http://localhost:5098 -PbeaconLegacyUrl=http://localhost:5099
 * ```
 *
 * - `beaconTestUrl`: a Beacon with eos-beacon#38 (`/api/broadcasts`).
 * - `beaconLegacyUrl`: a Beacon without it, to check the fallback to `broadcasts.js`.
 */
class BeaconApiTest {
    private val withApi = System.getProperty("beaconTestUrl").orEmpty()
    private val legacy = System.getProperty("beaconLegacyUrl").orEmpty()

    @Before
    fun clear() {
        BeaconApi.clearCaches()
    }

    @Test
    fun `catalogue comes from the API`() {
        assumeTrue("no beaconTestUrl given", withApi.isNotEmpty())
        val catalogue = BeaconApi.catalogue(withApi)
        assertTrue("only ${catalogue.size} broadcasts", catalogue.size > 25)
        val standby = catalogue.getValue("bcdefault")
        assertEquals("bcdefault is the standby page, not the reset", 1, standby.priority)
        assertEquals("the reset must not beep", "", standby.sound)
        assertTrue("no sounds in the catalogue", catalogue.values.count { it.sound.isNotEmpty() } > 20)
        assertEquals("kitchen/bclunch", catalogue.getValue("bclunch").file)
        assertEquals("a real Beacon must not look changed", "", BeaconApi.catalogueProblem)
    }

    @Test
    fun `alert page text and sound`() {
        assumeTrue("no beaconTestUrl given", withApi.isNotEmpty())
        val lunch = BeaconApi.pageDetails(withApi, "kitchen/bclunch")
        assertTrue(lunch.text.toString(), lunch.text.any { it.contains("LUNCH IS NOW AVAILABLE", ignoreCase = true) })
        assertNotEquals("", lunch.sound)
        assertEquals(PageParser.PageDetails.EMPTY, BeaconApi.pageDetails(withApi, ""))
    }

    @Test
    fun `clip fetches into memory, and a missing one does not`() {
        assumeTrue("no beaconTestUrl given", withApi.isNotEmpty())
        val clip = BeaconApi.catalogue(withApi).values.first { it.sound.isNotEmpty() }.sound
        val bytes = BeaconApi.fetchClip(withApi, clip)
        assertTrue("$clip did not arrive", bytes != null)
        assertTrue("$clip is only ${bytes!!.size} bytes", bytes.size > 1000)
        val head = bytes.take(16).toByteArray().toString(Charsets.ISO_8859_1)
        assertTrue("$clip looks like HTML: $head", !head.trimStart().startsWith("<"))

        // Beacon answers a missing file with its 404 page and status 200: that must not count.
        assertEquals(null, BeaconApi.fetchClip(withApi, "nope.ogg"))
    }

    @Test
    fun `catalogue falls back to broadcasts js on a Beacon without the API`() {
        assumeTrue("no beaconLegacyUrl given", legacy.isNotEmpty())
        val catalogue = BeaconApi.catalogue(legacy)
        assertTrue("only ${catalogue.size} broadcasts", catalogue.size > 25)
        assertEquals(1, catalogue.getValue("bcdefault").priority)
        assertTrue("sounds without the API come from the pages", catalogue.values.all { it.sound.isEmpty() })
        assertEquals("a real Beacon must not look changed", "", BeaconApi.catalogueProblem)
        val lunch = BeaconApi.pageDetails(legacy, catalogue.getValue("bclunch").file)
        assertNotEquals("the sound is read from the page instead", "", lunch.sound)
    }

    @Test
    fun `real-world IC date without Watchtower`() {
        val date = BeaconApi.icDate(icDateEnabled = false, yearOffset = 200)
        assertTrue(date, Regex("\\d{1,2} [A-Z]+DAY [A-Z]+ \\d{4}").matches(date))
    }
}
