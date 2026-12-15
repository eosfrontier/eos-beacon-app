package nl.eosfrontier.beacon

import androidx.annotation.StringRes
import org.json.JSONArray
import org.json.JSONObject

/** Where the connection to Beacon stands. */
enum class ConnectionState {
    STOPPED,
    CONNECTING,
    ONLINE,
    OFFLINE,
}

/**
 * One Beacon broadcast, as `broadcastReceive` sends it (or as `/api/broadcasts` lists it).
 *
 * @property file Path of the alert page under `/broadcasts/`, without `.html`, e.g. `hazards/bcbomb`.
 * @property priority 1–10; 99 means reset ("all clear").
 * @property durationMs How long the alert stays active; 0 means until something replaces it.
 * @property colorscheme Beacon's colour scheme: `0` (default), `attack`, `hazard`, `psyhazard` or `gray`.
 * @property sound The clip under `/sounds/` that the alert page plays, or empty for none.
 * @property repeat How often the page plays the clip.
 * @property receivedAt When the phone received it (epoch millis), 0 for catalogue entries.
 */
data class Broadcast(
    val title: String,
    val file: String,
    val priority: Int,
    val durationMs: Long,
    val colorscheme: String,
    val sound: String,
    val repeat: Int,
    val receivedAt: Long,
) {
    /** Priority 99: Beacon's reset, "all clear". */
    val isReset: Boolean get() = priority == RESET_PRIORITY

    /** Nothing active: the standby page. */
    val isStandby: Boolean get() = pageName == STANDBY_PAGE

    /** The page's name without its folder, which is what Beacon keeps as `lastBC`. */
    val pageName: String get() = file.substringAfterLast('/')

    /** Stored form, for [Prefs]. */
    fun toJson(): JSONObject = JSONObject()
        .put("title", title)
        .put("file", file)
        .put("priority", priority)
        .put("duration", durationMs)
        .put("colorscheme", colorscheme)
        .put("sound", sound)
        .put("repeat", repeat)
        .put("receivedAt", receivedAt)

    companion object {
        const val RESET_PRIORITY = 99
        const val STANDBY_PAGE = "bcdefault"

        /** Nothing active. */
        val STANDBY = Broadcast("Standby", STANDBY_PAGE, 1, 0, "0", "", 0, 0)

        /**
         * Reads a `broadcastReceive` payload or a catalogue entry. Beacon sends numbers as strings or as
         * numbers, and `sound` is null when the page plays nothing.
         */
        fun fromJson(json: JSONObject, receivedAt: Long): Broadcast = Broadcast(
            title = json.optString("title", "Untitled Broadcast"),
            file = json.optString("file", ""),
            priority = json.optString("priority", "1").toIntOrNull() ?: 1,
            durationMs = json.optString("duration", "0").toLongOrNull() ?: 0,
            colorscheme = json.optString("colorscheme", "0").ifBlank { "0" },
            sound = if (json.isNull("sound")) "" else json.optString("sound", ""),
            repeat = json.optString("repeat", "0").toIntOrNull() ?: 0,
            receivedAt = if (json.has("receivedAt")) json.optLong("receivedAt") else receivedAt,
        )

        /** Reads a list stored with [toJson]. */
        fun listFromJson(text: String): List<Broadcast> = try {
            val array = JSONArray(text)
            (0 until array.length()).map { fromJson(array.getJSONObject(it), 0) }
        } catch (e: org.json.JSONException) {
            emptyList()
        }
    }
}

/** The active broadcast with the text of its page, as the home screen and alert screen show it. */
data class ActiveBroadcast(val broadcast: Broadcast, val text: List<String>)

/**
 * A status as the big screens word it: a title, a line of detail ([R.string.status_no_detail] for
 * none), and whether all is well. The words are string resources, never text in the code: see the
 * note in `res/values/strings.xml`.
 */
data class StatusText(@StringRes val title: Int, @StringRes val detail: Int, val ok: Boolean)

/** Beacon's wording for each portal status (`updatePortalStatus()` in functions.js). */
fun portalStatusText(code: String): StatusText = when (code) {
    "unstable" -> StatusText(R.string.status_unstable, R.string.status_unstable_detail, false)
    "multirequest" -> StatusText(R.string.status_multirequest, R.string.status_multirequest_detail, false)
    "shutdown" -> StatusText(R.string.status_offline, R.string.status_shutdown_detail, false)
    "active" -> StatusText(R.string.status_active, R.string.status_active_detail, false)
    "maintenance" -> StatusText(R.string.status_maintenance, R.string.status_maintenance_detail, false)
    else -> StatusText(R.string.status_operational, R.string.status_nothing_to_report, true)
}

/** Beacon's wording for the canopy (orb) status (`updateOrbStatus()` in functions.js). */
fun canopyStatusText(code: String): StatusText =
    if (code == "inactive") {
        StatusText(R.string.status_offline, R.string.status_no_detail, false)
    } else {
        StatusText(R.string.status_operational, R.string.status_no_detail, true)
    }

/** How an alert level reads at a glance. */
enum class LevelTone {
    GREEN,
    AMBER,
    RED,
}

/**
 * An alert level such as "Code Red - Immediate Threat. Weapons ready.", split into its name
 * ("Code Red") and the rest, with a tone for its colour.
 */
data class AlertLevel(val name: String, val detail: String, val tone: LevelTone) {
    companion object {
        fun parse(level: String): AlertLevel {
            val split = level.indexOf(" - ")
            val name = if (split > 0) level.substring(0, split).trim() else level.trim()
            val detail = if (split > 0) level.substring(split + 3).trim() else ""
            val lower = level.lowercase()
            val tone = when {
                "green" in lower -> LevelTone.GREEN
                "red" in lower || "class 5" in lower || "class 6" in lower -> LevelTone.RED
                else -> LevelTone.AMBER
            }
            return AlertLevel(name, detail, tone)
        }

        /**
         * Whether [a] and [b] are the same level, written differently: capitals and spaces don't
         * count. Beacon starts with "Code green - All clear", the admin panel sets "Code Green - All
         * clear", so a server restart must not sound like a level change.
         */
        fun sameLevel(a: String, b: String): Boolean = normalize(a) == normalize(b)

        private fun normalize(level: String): String = level.trim().replace(WHITESPACE, " ").lowercase()

        private val WHITESPACE = Regex("\\s+")
    }
}
