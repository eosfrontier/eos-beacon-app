package nl.eosfrontier.beacon

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray

/** What priority 1–2 broadcasts (reminders, kitchen announcements) do on the phone. */
enum class ReminderMode(val label: String) {
    CHIME("Chime"),
    SILENT("Silent"),
    OFF("Off"),
}

/**
 * Which broadcasts still sound when the phone is on silent or vibrate. Those play on the alarm volume;
 * the rest on the notification volume, which silent mode mutes.
 */
enum class SilentModeSound(val label: String) {
    EVERYTHING("Every broadcast"),
    FROM_PRIORITY_3("Priority 3 and up"),
    FULL_SCREEN_ONLY("Full-screen alerts only"),
    NEVER("Never"),
    ;

    /** Whether a broadcast of [priority] plays on the alarm volume, so silent mode doesn't mute it. */
    fun soundsInSilentMode(priority: Int, fullScreenFrom: Int): Boolean = when (this) {
        EVERYTHING -> true
        FROM_PRIORITY_3 -> priority >= 3
        FULL_SCREEN_ONLY -> priority >= fullScreenFrom
        NEVER -> false
    }
}

/**
 * When Beacon's standby screen shows in front of the lock screen. Fingerprint unlock only works on the
 * phone's own lock screen, so "Only during an alert" keeps it out of the way the rest of the time.
 */
enum class StandbyMode(val label: String) {
    OFF("Off"),
    ALWAYS("Always"),
    DURING_ALERT("Only during an alert"),
}

/** The app's settings, plus the little state that has to survive a restart. */
class Prefs(context: Context) {
    private val prefs = context.getSharedPreferences("beacon", Context.MODE_PRIVATE)

    /**
     * Beacon's address, always with a scheme. Eos Frontier's live Beacon unless changed in Setup (for
     * testing against another Beacon); an empty value goes back to the default.
     */
    var serverUrl: String
        get() = prefs.getString(KEY_SERVER_URL, null)?.ifBlank { null } ?: DEFAULT_SERVER_URL
        set(value) = prefs.edit { putString(KEY_SERVER_URL, PageParser.normalizeAddress(value).ifBlank { DEFAULT_SERVER_URL }) }

    /** Broadcasts at or above this priority take over the screen, also over the lock screen. */
    var fullScreenFrom: Int
        get() = prefs.getInt(KEY_FULL_SCREEN_FROM, 8)
        set(value) = prefs.edit { putInt(KEY_FULL_SCREEN_FROM, value) }

    var reminders: ReminderMode
        get() = enumOr(prefs.getString(KEY_REMINDERS, null), ReminderMode.CHIME)
        set(value) = prefs.edit { putString(KEY_REMINDERS, value.name) }

    var silentModeSound: SilentModeSound
        get() = enumOr(prefs.getString(KEY_SILENT_MODE, null), SilentModeSound.FROM_PRIORITY_3)
        set(value) = prefs.edit { putString(KEY_SILENT_MODE, value.name) }

    /** When [UpdateCheck] last asked GitHub, in ms since 1970. */
    var lastUpdateCheck: Long
        get() = prefs.getLong(KEY_UPDATE_CHECKED, 0)
        set(value) = prefs.edit { putLong(KEY_UPDATE_CHECKED, value) }

    /** The latest release GitHub named at the last check. */
    var latestRelease: Release
        get() = Release(prefs.getString(KEY_UPDATE_VERSION, "") ?: "", prefs.getString(KEY_UPDATE_URL, "") ?: "")
        set(value) = prefs.edit {
            putString(KEY_UPDATE_VERSION, value.version)
            putString(KEY_UPDATE_URL, value.url)
        }

    /** The version whose banner was closed with ✕. */
    var dismissedVersion: String
        get() = prefs.getString(KEY_UPDATE_DISMISSED, "") ?: ""
        set(value) = prefs.edit { putString(KEY_UPDATE_DISMISSED, value) }

    /** On, vibration only, or off: the speaker button on the home screen. On by default. */
    var soundMode: SoundMode
        get() = enumOr(prefs.getString(KEY_SOUND_MODE, null), SoundMode.ON)
        set(value) = prefs.edit { putString(KEY_SOUND_MODE, value.name) }

    /**
     * When Beacon's standby screen shows in front of the lock screen. Off by default. 0.2.0 had an on/off
     * switch (`standby_screen`) instead; on reads as [StandbyMode.ALWAYS].
     */
    var standbyMode: StandbyMode
        get() = enumOr(prefs.getString(KEY_STANDBY_MODE, null), if (prefs.getBoolean(KEY_STANDBY_SWITCH, false)) StandbyMode.ALWAYS else StandbyMode.OFF)
        set(value) = prefs.edit {
            putString(KEY_STANDBY_MODE, value.name)
            remove(KEY_STANDBY_SWITCH)
        }

    /** The first-start walk through the setup screen is done. */
    var setupDone: Boolean
        get() = prefs.getBoolean(KEY_SETUP_DONE, false)
        set(value) = prefs.edit { putBoolean(KEY_SETUP_DONE, value) }

    /** The active broadcast, so a restarted app doesn't alert again for one it already showed. */
    var active: ActiveBroadcast
        get() {
            val stored = Broadcast.listFromJson(prefs.getString(KEY_ACTIVE, "[]") ?: "[]").firstOrNull() ?: return ActiveBroadcast(Broadcast.STANDBY, emptyList())
            val text = prefs.getString(KEY_ACTIVE_TEXT, "")?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()
            return ActiveBroadcast(stored, text)
        }
        set(value) = prefs.edit {
            putString(KEY_ACTIVE, JSONArray().put(value.broadcast.toJson()).toString())
            putString(KEY_ACTIVE_TEXT, value.text.joinToString("\n"))
        }

    /** The last broadcasts, newest first. */
    var recent: List<Broadcast>
        get() = Broadcast.listFromJson(prefs.getString(KEY_RECENT, "[]") ?: "[]")
        set(value) = prefs.edit { putString(KEY_RECENT, JSONArray(value.map { it.toJson() }).toString()) }

    /** The alert level last seen, to notice a change that happened while the app was away. */
    var lastAlertLevel: String
        get() = prefs.getString(KEY_LAST_LEVEL, "") ?: ""
        set(value) = prefs.edit { putString(KEY_LAST_LEVEL, value) }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: default

    companion object {
        /** Eos Frontier's live Beacon (a build setting, see app/build.gradle.kts). */
        const val DEFAULT_SERVER_URL = BuildConfig.DEFAULT_SERVER_URL

        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_FULL_SCREEN_FROM = "full_screen_from"
        private const val KEY_REMINDERS = "reminders"
        private const val KEY_SILENT_MODE = "silent_mode_sound"
        private const val KEY_SETUP_DONE = "setup_done"
        private const val KEY_STANDBY_SWITCH = "standby_screen"
        private const val KEY_STANDBY_MODE = "standby_mode"
        private const val KEY_SOUND_MODE = "sound_mode"
        private const val KEY_UPDATE_CHECKED = "update_checked"
        private const val KEY_UPDATE_VERSION = "update_version"
        private const val KEY_UPDATE_URL = "update_url"
        private const val KEY_UPDATE_DISMISSED = "update_dismissed"
        private const val KEY_ACTIVE = "active"
        private const val KEY_ACTIVE_TEXT = "active_text"
        private const val KEY_RECENT = "recent"
        private const val KEY_LAST_LEVEL = "last_alert_level"
    }
}
