package nl.eosfrontier.beacon

/**
 * Reads what the app needs from Beacon's own files: an alert page's text and sound, and the broadcast
 * list in `broadcasts.js`. Plain Kotlin, so the unit tests can run it on the PC.
 *
 * Beacon's pages contain commented-out markup and code (Standby's beep, an older lunch text), so
 * comments are always removed first.
 */
object PageParser {

    /** What an alert page shows and plays. [sound] is empty when it plays nothing. */
    data class PageDetails(val text: List<String>, val sound: String, val repeat: Int) {
        companion object {
            val EMPTY = PageDetails(emptyList(), "", 0)
        }
    }

    /** One `new broadcastObj(...)` line from `broadcasts.js`. */
    data class CatalogueEntry(
        val key: String,
        val title: String,
        val file: String,
        val priority: Int,
        val duration: String,
        val colorscheme: String,
    )

    private val htmlComment = Regex("<!--[\\s\\S]*?-->")
    private val blockComment = Regex("/\\*[\\s\\S]*?\\*/")
    private val lineComment = Regex("(?m)^\\s*//.*$")
    private val hiddenBlocks = Regex("<(script|style|audio|video|noscript)\\b[\\s\\S]*?</\\1\\s*>", RegexOption.IGNORE_CASE)
    private val lineBreakTags = Regex(
        "<br\\s*/?>|</?(p|div|h[1-6]|li|ul|ol|tr|table|section|header|footer|center)\\b[^>]*>",
        RegexOption.IGNORE_CASE,
    )
    private val anyTag = Regex("<[^>]*>")
    private val numericEntity = Regex("&#(x[0-9a-fA-F]+|[0-9]+);")
    private val spaces = Regex("[ \\t\\u00A0]+")
    private val soundCall = Regex("generateAudioPlayer\\(\\s*['\"]([^'\"]+)['\"]\\s*(?:,\\s*['\"]?(\\d+)['\"]?)?")
    private val broadcastObj = Regex(
        "var\\s+(\\w+)\\s*=\\s*new\\s+broadcastObj\\(\\s*['\"]([^'\"]*)['\"]\\s*,\\s*['\"]([^'\"]*)['\"]\\s*,\\s*['\"]?(\\d+)['\"]?\\s*,\\s*['\"]?([^'\",)]*)['\"]?\\s*,\\s*['\"]([^'\"]*)['\"]\\s*\\)",
    )

    /** Removes HTML comments, block comments and whole-line `//` comments. */
    fun stripComments(source: String): String =
        source.replace(htmlComment, "").replace(blockComment, "").replace(lineComment, "")

    /** Reads an alert page: its visible text, line by line, and the clip it plays. */
    fun details(html: String): PageDetails {
        val clean = stripComments(html)
        val match = soundCall.find(clean)
        val sound = match?.groupValues?.get(1).orEmpty()
        val repeat = if (sound.isEmpty()) 0 else match?.groupValues?.get(2)?.toIntOrNull() ?: 1
        return PageDetails(text(clean), sound, repeat)
    }

    /** The visible text of a page, one entry per line, without empty lines. */
    fun text(html: String): List<String> {
        val withBreaks = stripComments(html)
            .replace(hiddenBlocks, "\n")
            .replace(lineBreakTags, "\n")
            .replace(anyTag, "")
        return decodeEntities(withBreaks)
            .lines()
            .map { it.replace(spaces, " ").trim() }
            .filter { it.isNotEmpty() }
    }

    /** Every broadcast `broadcasts.js` declares, in file order. */
    fun broadcastsJs(js: String): List<CatalogueEntry> =
        broadcastObj.findAll(stripComments(js)).map { m ->
            val g = m.groupValues
            CatalogueEntry(
                key = g[1],
                title = g[2],
                file = g[3],
                priority = g[4].toIntOrNull() ?: 1,
                duration = g[5].trim().ifEmpty { "0" },
                colorscheme = g[6].ifBlank { "0" },
            )
        }.toList()

    /**
     * Turns what someone typed into Beacon's address: `beacon.eosfrontier.space` becomes
     * `https://beacon.eosfrontier.space`, and a trailing slash goes.
     */
    fun normalizeAddress(input: String): String {
        val trimmed = input.trim().trimEnd('/')
        if (trimmed.isEmpty()) {
            return ""
        }
        return if (trimmed.contains("://")) trimmed else "https://$trimmed"
    }

    private fun decodeEntities(text: String): String =
        text.replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&hellip;", "…")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace(numericEntity) { m ->
                val value = m.groupValues[1]
                val code = if (value.startsWith("x")) value.substring(1).toIntOrNull(16) else value.toIntOrNull()
                if (code == null) m.value else String(Character.toChars(code))
            }
            .replace("&amp;", "&")
}
