package nl.eosfrontier.beacon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class PageParserTest {

    @Test
    fun `address gets https and loses its trailing slash`() {
        assertEquals("https://beacon.eosfrontier.space", PageParser.normalizeAddress("beacon.eosfrontier.space"))
        assertEquals("https://beacon.eosfrontier.space", PageParser.normalizeAddress("  https://beacon.eosfrontier.space/  "))
        assertEquals("http://192.168.1.20:5001", PageParser.normalizeAddress("http://192.168.1.20:5001/"))
        assertEquals("", PageParser.normalizeAddress("   "))
    }

    @Test
    fun `commented-out sound is not the page's sound`() {
        // bcdefault keeps an old beep in a comment; the reset must stay silent.
        val html = """
            <div class="bc-text">Standby</div>
            <script>
            // generateAudioPlayer('twobeep.ogg');
            /* generateAudioPlayer('alarm.ogg', '3'); */
            </script>
            <!-- <script>generateAudioPlayer('old.ogg')</script> -->
        """.trimIndent()
        val details = PageParser.details(html)
        assertEquals("", details.sound)
        assertEquals(0, details.repeat)
    }

    @Test
    fun `sound and repeat count come from generateAudioPlayer`() {
        assertEquals(PageParser.PageDetails(listOf("Cooldown"), "ONI.wav", 3), PageParser.details("<p>Cooldown</p><script>generateAudioPlayer('ONI.wav','3');</script>"))
        assertEquals(1, PageParser.details("<script>generateAudioPlayer(\"notice2.ogg\")</script>").repeat)
        assertEquals(2, PageParser.details("<script>generateAudioPlayer('a.ogg', 2)</script>").repeat)
    }

    @Test
    fun `text is the visible lines without markup, scripts or comments`() {
        val html = """
            <style>.x { color: red }</style>
            <div class="bc-title">KITCHEN NOTICE</div>
            <!-- <div>LUNCH IS SERVED IN THE MESS HALL</div> -->
            <div class="bc-text">LUNCH IS NOW AVAILABLE.<br>To maximize productivity, health&nbsp;and happiness, do not <b>skip</b> your meal.</div>
            <audio src="x.ogg"></audio>
            <script>var a = "<p>not text</p>";</script>
        """.trimIndent()
        assertEquals(
            listOf("KITCHEN NOTICE", "LUNCH IS NOW AVAILABLE.", "To maximize productivity, health and happiness, do not skip your meal."),
            PageParser.text(html),
        )
    }

    @Test
    fun `entities are decoded once`() {
        assertEquals(listOf("A & B < C — \"D\" é"), PageParser.text("<p>A &amp; B &lt; C &mdash; &quot;D&quot; &#233;</p>"))
        assertEquals(listOf("&lt;"), PageParser.text("<p>&amp;lt;</p>"))
    }

    @Test
    fun `broadcasts js declarations are read`() {
        val js = """
            var bcdefault = new broadcastObj("Standby", "bcdefault", 1, "0", "0");
            // var bcold = new broadcastObj("Old", "old", 5, "0", "0");
            var bcbomb = new broadcastObj('Bomb Alert','hazards/bcbomb',8,'0','hazard');
            var bclunch = new broadcastObj("Lunch announcement", "kitchen/bclunch", "2", "600000", "0");
        """.trimIndent()
        val entries = PageParser.broadcastsJs(js)
        assertEquals(listOf("bcdefault", "bcbomb", "bclunch"), entries.map { it.key })
        assertEquals(PageParser.CatalogueEntry("bcbomb", "Bomb Alert", "hazards/bcbomb", 8, "0", "hazard"), entries[1])
        assertEquals("600000", entries[2].duration)
        assertEquals(2, entries[2].priority)
    }

    /** Runs over Beacon's real pages when the eos-beacon checkout sits next to this repo. */
    @Test
    fun `real Beacon pages parse`() {
        val pages = listOf("../../eos-beacon-phase1/public/broadcasts", "../../eos-beacon/public/broadcasts")
            .map { File(it) }
            .firstOrNull { it.isDirectory }
        assumeTrue("no eos-beacon checkout next to this repo", pages != null)
        val root = pages!!

        val standby = PageParser.details(File(root, "bcdefault.html").readText())
        assertEquals("the reset page must not beep", "", standby.sound)

        val lunch = PageParser.details(File(root, "kitchen/bclunch.html").readText())
        assertTrue(lunch.text.toString(), lunch.text.any { it.contains("LUNCH IS NOW AVAILABLE", ignoreCase = true) })
        assertTrue(lunch.text.toString(), lunch.text.none { it.contains("generateAudioPlayer") || it.contains("<") })

        val all = root.walkTopDown().filter { it.isFile && it.extension == "html" }.toList()
        assertTrue(all.size > 20)
        for (page in all) {
            val details = PageParser.details(page.readText())
            assertTrue("${page.name}: markup left in ${details.text}", details.text.none { it.contains("<") && it.contains(">") })
            assertTrue("${page.name}: code left in ${details.text}", details.text.none { it.contains("function(") || it.contains("generateAudioPlayer") })
        }

        val js = File(root.parentFile, "broadcasts.js")
        if (js.isFile) {
            val entries = PageParser.broadcastsJs(js.readText())
            assertTrue("only ${entries.size} broadcasts read from broadcasts.js", entries.size > 25)
        }
    }
}
