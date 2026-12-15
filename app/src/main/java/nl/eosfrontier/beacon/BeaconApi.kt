package nl.eosfrontier.beacon

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Beacon's HTTP side, all blocking: call it from a worker thread.
 *
 * - The catalogue of broadcasts, from `/api/broadcasts` (eos-beacon#38), or else read from
 *   `/broadcasts.js` and `/get-video-broadcasts`, so the app also works with a Beacon without #38.
 * - An alert page's text and sound, from `/broadcasts/<file>.html`.
 * - The sound clips under `/sounds/` (in memory only, see [AlertSound]).
 * - The in-character date, from Watchtower's time API, as the big screens get it.
 */
object BeaconApi {
    private const val WATCHTOWER_TIME = BuildConfig.WATCHTOWER_TIME_URL

    /** Beacon's biggest clip is about 1.5 MiB. */
    private const val MAX_CLIP_BYTES = 8L * 1024 * 1024

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()
    private val pages = ConcurrentHashMap<String, PageParser.PageDetails>()

    @Volatile
    private var catalogue: Map<String, Broadcast> = emptyMap()

    @Volatile
    private var catalogueFrom = ""

    /** What [BeaconCheck] found wrong with the last broadcast list Beacon gave, or "". */
    @Volatile
    var catalogueProblem = ""
        private set

    /** Forgets everything cached for one Beacon, e.g. after the address changed. */
    fun clearCaches() {
        pages.clear()
        catalogue = emptyMap()
        catalogueFrom = ""
        catalogueProblem = ""
    }

    /** The broadcast list as last loaded from [base], without asking Beacon; empty when there is none yet. */
    fun cachedCatalogue(base: String): Map<String, Broadcast> = if (catalogueFrom == base) catalogue else emptyMap()

    /**
     * Every broadcast Beacon knows, keyed by page name (what Beacon keeps as `lastBC`). Loaded once per
     * address; [refresh] loads it again. Empty when Beacon can't be reached.
     */
    fun catalogue(base: String, refresh: Boolean = false): Map<String, Broadcast> {
        if (!refresh && catalogueFrom == base && catalogue.isNotEmpty()) {
            return catalogue
        }
        val list = fromApi(base).ifEmpty { fromBroadcastsJs(base) }
        if (list.isNotEmpty()) {
            catalogueProblem = BeaconCheck.catalogueProblem(list)
        }
        val byPage = LinkedHashMap<String, Broadcast>()
        for (broadcast in list) {
            // bcdefault and bcreset share a page: keep the standby one, not the reset.
            val existing = byPage[broadcast.pageName]
            if (existing == null || (existing.isReset && !broadcast.isReset)) {
                byPage[broadcast.pageName] = broadcast
            }
        }
        if (byPage.isNotEmpty()) {
            catalogue = byPage
            catalogueFrom = base
            AppLog.log("api", "catalogue: ${byPage.size} broadcasts, ${byPage.values.count { it.sound.isNotEmpty() }} with a sound")
        }
        return byPage
    }

    /** An alert page's text and sound. Cached; an empty result (page unreachable) is not. */
    fun pageDetails(base: String, file: String): PageParser.PageDetails {
        if (file.isBlank()) {
            return PageParser.PageDetails.EMPTY
        }
        pages[file]?.let { return it }
        val url = base.toHttpUrlOrNull()?.newBuilder()?.addPathSegment("broadcasts")?.addPathSegments("$file.html")?.build()
            ?: return PageParser.PageDetails.EMPTY
        val html = get(url) ?: return PageParser.PageDetails.EMPTY
        val details = PageParser.details(html)
        pages[file] = details
        return details
    }

    /** A clip from `/sounds/`, in memory; null when Beacon doesn't have it or can't be reached. */
    fun fetchClip(base: String, clip: String): ByteArray? {
        val url = base.toHttpUrlOrNull()?.newBuilder()?.addPathSegment("sounds")?.addPathSegment(clip)?.build() ?: return null
        return try {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                // Beacon answers a missing file with its 404 page and status 200.
                if (!response.isSuccessful || response.header("Content-Type").orEmpty().startsWith("text/html")) {
                    AppLog.log("sound", "fetch $clip: HTTP ${response.code}, ${response.header("Content-Type")}")
                    return null
                }
                val length = response.body.contentLength()
                if (length > MAX_CLIP_BYTES) {
                    AppLog.log("sound", "fetch $clip: $length bytes is too big")
                    return null
                }
                val bytes = response.body.bytes()
                if (bytes.size > MAX_CLIP_BYTES) null else bytes
            }
        } catch (e: IOException) {
            AppLog.log("sound", "fetch $clip failed: ${e.javaClass.simpleName} ${e.message}")
            null
        }
    }

    /**
     * The in-character date as the big screens show it, e.g. "4 WEDNESDAY NOVEMBER 240NT": from
     * Watchtower when Beacon has [icDateEnabled], otherwise today's date plus [yearOffset] years.
     * Empty when Watchtower can't be reached.
     */
    fun icDate(icDateEnabled: Boolean, yearOffset: Int): String {
        if (!icDateEnabled) {
            val now = Calendar.getInstance()
            val day = now.get(Calendar.DAY_OF_MONTH)
            val weekday = now.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.LONG, Locale.US).orEmpty().uppercase(Locale.US)
            val month = now.getDisplayName(Calendar.MONTH, Calendar.LONG, Locale.US).orEmpty().uppercase(Locale.US)
            return "$day $weekday $month ${now.get(Calendar.YEAR) + yearOffset}"
        }
        val body = get(WATCHTOWER_TIME.toHttpUrl()) ?: return ""
        return try {
            val date = JSONObject(body)
            val day = date.optString("iDay")
            val weekday = date.optString("iDayName").uppercase(Locale.US)
            val month = date.optString("iMonthName").uppercase(Locale.US)
            "$day $weekday $month ${date.optString("iYear")}${date.optString("iYearAfter")}"
        } catch (e: JSONException) {
            AppLog.log("api", "IC date: unreadable answer from Watchtower")
            ""
        }
    }

    private fun fromApi(base: String): List<Broadcast> {
        val body = "$base/api/broadcasts".toHttpUrlOrNull()?.let { get(it) } ?: return emptyList()
        // A Beacon without the API answers with its 404 page (status 200), so check for JSON.
        if (!body.trimStart().startsWith("[")) {
            AppLog.log("api", "no /api/broadcasts on this Beacon; reading broadcasts.js instead")
            return emptyList()
        }
        return parseList(body)
    }

    private fun fromBroadcastsJs(base: String): List<Broadcast> {
        val js = "$base/broadcasts.js".toHttpUrlOrNull()?.let { get(it) } ?: return emptyList()
        val declared = PageParser.broadcastsJs(js).map { entry ->
            Broadcast(
                title = entry.title,
                file = entry.file,
                priority = entry.priority,
                durationMs = entry.duration.toLongOrNull() ?: 0,
                colorscheme = entry.colorscheme,
                sound = "",
                repeat = 0,
                receivedAt = 0,
            )
        }
        val videos = "$base/get-video-broadcasts".toHttpUrlOrNull()?.let { get(it) }?.let { parseList(it) } ?: emptyList()
        return declared + videos
    }

    private fun parseList(json: String): List<Broadcast> = try {
        val array = JSONArray(json)
        (0 until array.length()).map { Broadcast.fromJson(array.getJSONObject(it), 0) }
    } catch (e: JSONException) {
        AppLog.log("api", "unreadable broadcast list: ${e.message}")
        emptyList()
    }

    private fun get(url: HttpUrl): String? = try {
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (response.isSuccessful) {
                response.body.string()
            } else {
                AppLog.log("api", "${url.encodedPath}: HTTP ${response.code}")
                null
            }
        }
    } catch (e: IOException) {
        AppLog.log("api", "${url.encodedPath}: ${e.javaClass.simpleName} ${e.message}")
        null
    }
}
