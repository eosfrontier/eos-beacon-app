package nl.eosfrontier.beacon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckTest {

    @Test
    fun `a version is newer number by number`() {
        assertTrue(UpdateCheck.isNewer("0.2.4", "0.2.3"))
        assertTrue(UpdateCheck.isNewer("v0.3.0", "0.2.9"))
        assertTrue(UpdateCheck.isNewer("0.10.0", "0.9.1"))
        assertTrue(UpdateCheck.isNewer("1.0", "0.9.9"))
        assertFalse(UpdateCheck.isNewer("0.2.3", "0.2.3"))
        assertFalse(UpdateCheck.isNewer("0.2.3", "0.2.4"))
        assertFalse(UpdateCheck.isNewer("0.2", "0.2.0"))
        // The scan test build's suffix doesn't count.
        assertFalse(UpdateCheck.isNewer("0.2.3", "0.2.3-scantest"))
        assertTrue(UpdateCheck.isNewer("0.2.4", "0.2.3-scantest"))
    }

    @Test
    fun `reads GitHub's latest release`() {
        val json = """{"tag_name":"v0.2.4","html_url":"https://github.com/owner/repo/releases/tag/v0.2.4","draft":false,"prerelease":false,"assets":[]}"""
        assertEquals(Release("0.2.4", "https://github.com/owner/repo/releases/tag/v0.2.4"), UpdateCheck.parse(json))
    }

    @Test
    fun `ignores drafts, pre-releases and answers without a tag`() {
        assertTrue(UpdateCheck.parse("""{"tag_name":"v0.3.0","draft":true}""").isNone)
        assertTrue(UpdateCheck.parse("""{"tag_name":"v0.3.0","prerelease":true}""").isNone)
        assertTrue(UpdateCheck.parse("""{"message":"Not Found"}""").isNone)
    }

    @Test
    fun `shows a newer release until it is installed or dismissed`() {
        val release = Release("0.2.4", "https://example.org/r")
        assertEquals(release, UpdateCheck.visible(release, "0.2.3", ""))
        assertTrue(UpdateCheck.visible(release, "0.2.4", "").isNone)
        assertTrue(UpdateCheck.visible(release, "0.2.3", "0.2.4").isNone)
        // Dismissing 0.2.4 doesn't hide 0.2.5.
        assertEquals(Release("0.2.5", "u"), UpdateCheck.visible(Release("0.2.5", "u"), "0.2.3", "0.2.4"))
        assertTrue(UpdateCheck.visible(Release.NONE, "0.2.3", "").isNone)
    }
}
