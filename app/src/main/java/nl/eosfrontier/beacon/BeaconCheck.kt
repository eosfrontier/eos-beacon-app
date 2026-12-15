package nl.eosfrontier.beacon

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.util.EnumMap

/**
 * Makes a change on Beacon's side loud. The app relies on Beacon's event names, fields and values;
 * when Beacon changes one of them, the app would otherwise carry on with defaults and miss or mute
 * alerts while it says "online". These checks compare what arrives with what the app understands.
 * Each mismatch shows as "Beacon changed" on the home screen and in the status notification, with the
 * reason in the log.
 *
 * Each kind of data has its own [Slot]. A slot's problem stays until data of that kind arrives in good
 * shape again; an unknown event's stays until the next connect. Alerts keep working as well as they
 * can: a broadcast without a readable priority alerts as a heads-up ([UNREADABLE_PRIORITY]), not as a
 * quiet reminder.
 *
 * eos-beacon checks the same list from its side, in `test/companion-app.test.js`: change the two
 * together.
 */
object BeaconCheck {
    /** Every socket event Beacon sends (eos-beacon's index.js), to all screens or to the client that asked. */
    val KNOWN_EVENTS = setOf(
        "startConfig",
        "updateDynamicData",
        "broadcastReceive",
        "F5",
        "playAudioFile",
        "portalfrontend",
        "orbDivFlash",
        "authTrue",
        "authFalse",
        "sendMediaMisc",
    )

    /** The portal statuses the admin panel offers (`adm/panels/portal.html`). */
    val PORTAL_STATUSES = setOf("ok", "active", "shutdown", "unstable", "multirequest", "maintenance")

    /** The canopy (orb) statuses the admin panel sets (`adm/panels/orb.html`). */
    val CANOPY_STATUSES = setOf("active", "inactive")

    /** What a broadcast without a readable priority alerts as: a heads-up with sound. */
    const val UNREADABLE_PRIORITY = 3

    /** How long Beacon has, after a connect, to send its state and its start settings. */
    const val ANSWER_WAIT_MS = 10_000L

    /** One kind of data from Beacon. Each has its own problem, in this order on the home screen. */
    enum class Slot {
        /** The state and start settings that should follow every connect. */
        ANSWER,

        /** `startConfig`'s values. */
        START,

        /** `updateDynamicData`'s fields. */
        STATE,

        /** The portal and canopy status codes. */
        STATUS,

        /** The last `broadcastReceive`. */
        BROADCAST,

        /** A socket event the app doesn't know. */
        EVENT,

        /** The broadcast list (`/api/broadcasts`, or `broadcasts.js`). */
        CATALOGUE,

        /** The page Beacon shows now (`lastBC`), against the broadcast list. */
        PAGE,
    }

    /** What's wrong with an `updateDynamicData` state, or "" when it has what the app reads. */
    fun stateProblem(state: JSONObject): String {
        val missing = listOf("alertLevel", "lastBC", "portalStatus", "orbStatus").filter { state.opt(it) !is String } +
            listOf("countClients").filter { state.opt(it) !is Number }
        return if (missing.isEmpty()) "" else "its state came without ${missing.joinToString(" and ") { "\"$it\"" }}"
    }

    /** A portal or canopy status the app has no wording for, or "". */
    fun statusProblem(portal: String, canopy: String): String = when {
        portal !in PORTAL_STATUSES -> "it sent the portal status \"$portal\", which the app doesn't know"
        canopy !in CANOPY_STATUSES -> "it sent the canopy status \"$canopy\", which the app doesn't know"
        else -> ""
    }

    /** `startConfig` is port, appName, appDescription, appTagline, ICDateEnabled, yearOffset. */
    fun startProblem(args: JSONArray): String =
        if (args.length() >= 6 && args.opt(4) is Boolean && args.opt(5) is Number) "" else "its start settings (startConfig) changed shape"

    /** A broadcast's priority, or null when it isn't a whole number. Beacon sends it as a number or a string. */
    fun priorityOf(broadcast: JSONObject): Int? {
        val value = broadcast.opt("priority")
        return if (value is Number || value is String) value.toString().trim().toIntOrNull() else null
    }

    /**
     * Beacon's priorities are whole numbers from 1; a higher one beats a lower one. Most broadcasts use 1
     * to 10, 99 is All clear, and two hack broadcasts use 88 and 100.
     */
    fun isKnownPriority(priority: Int): Boolean = priority >= 1

    /** What's wrong with a `broadcastReceive` payload, or "". */
    fun broadcastProblem(broadcast: JSONObject): String {
        val title = broadcast.opt("title")
        val name = if (title is String && title.isNotBlank()) "the broadcast \"$title\"" else "a broadcast"
        val file = broadcast.opt("file")
        val priority = priorityOf(broadcast)
        return when {
            file !is String || file.isBlank() -> "$name came without a page (\"file\")"
            title !is String -> "a broadcast came without a title"
            priority == null -> "$name came without a readable priority (${if (broadcast.has("priority")) "\"${broadcast.opt("priority")}\"" else "none"})"
            !isKnownPriority(priority) -> "$name has priority $priority; Beacon's priorities start at 1"
            else -> ""
        }
    }

    /** What's wrong with Beacon's broadcast list, or "". An empty list (Beacon unreachable) says nothing. */
    fun catalogueProblem(list: List<Broadcast>): String {
        if (list.isEmpty()) {
            return ""
        }
        val odd = list.firstOrNull { it.file.isBlank() || !isKnownPriority(it.priority) }
        return when {
            list.none { it.pageName == Broadcast.STANDBY_PAGE && !it.isReset } -> "its broadcast list has no standby page \"${Broadcast.STANDBY_PAGE}\""
            list.none { it.isReset } -> "its broadcast list has no All clear (priority ${Broadcast.RESET_PRIORITY})"
            odd != null && odd.file.isBlank() -> "\"${odd.title}\" in its broadcast list has no page"
            odd != null -> "\"${odd.title}\" in its broadcast list has priority ${odd.priority}; Beacon's priorities start at 1"
            else -> ""
        }
    }

    /** A current page (`lastBC`) that isn't in the broadcast list, or "". Says nothing without a list. */
    fun pageProblem(lastBC: String, catalogue: Map<String, Broadcast>): String =
        if (lastBC.isBlank() || lastBC == Broadcast.STANDBY_PAGE || catalogue.isEmpty() || lastBC in catalogue) {
            ""
        } else {
            "it shows the page \"$lastBC\", which isn't in its broadcast list"
        }

    /** A socket event the app doesn't know, or "". */
    fun eventProblem(name: String): String = if (name in KNOWN_EVENTS) "" else "it sent \"$name\", which the app doesn't know"

    private val main = Handler(Looper.getMainLooper())
    private val answerToken = Any()
    private val problems = EnumMap<Slot, String>(Slot::class.java)
    private var stateSeen = false
    private var startSeen = false
    private var lastPage = ""

    /** After a (re)connect: forgets the last connection's unknown events and waits for Beacon's answer. */
    fun onConnected(context: Context) {
        val app = context.applicationContext
        stateSeen = false
        startSeen = false
        set(app, Slot.EVENT, "")
        main.removeCallbacksAndMessages(answerToken)
        main.postAtTime({ checkAnswer(app) }, answerToken, SystemClock.uptimeMillis() + ANSWER_WAIT_MS)
    }

    /** After a disconnect: no answer to wait for. */
    fun onDisconnected() {
        main.removeCallbacksAndMessages(answerToken)
    }

    /** Checks a `startConfig`. */
    fun onStart(context: Context, args: JSONArray) {
        startSeen = true
        set(context, Slot.START, startProblem(args))
        if (stateSeen) {
            set(context, Slot.ANSWER, "")
        }
    }

    /** Checks an `updateDynamicData`: its fields, the status codes and the current page. */
    fun onState(context: Context, state: JSONObject) {
        stateSeen = true
        set(context, Slot.STATE, stateProblem(state))
        set(context, Slot.STATUS, statusProblem(state.optString("portalStatus", "ok"), state.optString("orbStatus", "active")))
        lastPage = state.optString("lastBC", "")
        set(context, Slot.PAGE, pageProblem(lastPage, BeaconApi.cachedCatalogue(Prefs(context).serverUrl)))
        if (startSeen) {
            set(context, Slot.ANSWER, "")
        }
    }

    /**
     * Checks a `broadcastReceive` and reads it. Without a readable priority it alerts as a heads-up
     * ([UNREADABLE_PRIORITY]) instead of Beacon's default 1, a quiet reminder.
     */
    fun onBroadcast(context: Context, json: JSONObject): Broadcast {
        set(context, Slot.BROADCAST, broadcastProblem(json))
        val broadcast = Broadcast.fromJson(json, System.currentTimeMillis())
        if (priorityOf(json) != null) {
            return broadcast
        }
        AppLog.log("check", "'${broadcast.title}' alerts as a heads-up (priority $UNREADABLE_PRIORITY)")
        return broadcast.copy(priority = UNREADABLE_PRIORITY)
    }

    /** Checks the name of an event the service doesn't handle. */
    fun onOtherEvent(context: Context, name: String) {
        val problem = eventProblem(name)
        if (problem.isNotEmpty()) {
            set(context, Slot.EVENT, problem)
        }
    }

    /** After the broadcast list loaded: its own [problem] (from [BeaconApi]) and the current page against it. */
    fun onCatalogue(context: Context, problem: String, catalogue: Map<String, Broadcast>) {
        if (catalogue.isEmpty()) {
            return
        }
        set(context, Slot.CATALOGUE, problem)
        set(context, Slot.PAGE, pageProblem(lastPage, catalogue))
    }

    /** Forgets everything, after the Beacon address changed. */
    fun forget(context: Context) {
        main.removeCallbacksAndMessages(answerToken)
        lastPage = ""
        Slot.entries.forEach { set(context, it, "") }
    }

    private fun checkAnswer(context: Context) {
        val problem = when {
            !stateSeen -> "it didn't send its state within ${ANSWER_WAIT_MS / 1000} s of connecting"
            !startSeen -> "it didn't send its start settings (startConfig) within ${ANSWER_WAIT_MS / 1000} s of connecting"
            else -> ""
        }
        set(context, Slot.ANSWER, problem)
    }

    private fun set(context: Context, slot: Slot, problem: String) {
        val old = problems[slot].orEmpty()
        if (old == problem) {
            return
        }
        if (problem.isEmpty()) {
            problems.remove(slot)
            AppLog.log("check", "fine again: $old")
        } else {
            problems[slot] = problem
            AppLog.log("check", "Beacon changed: $problem")
        }
        BeaconState.beaconProblems.value = problems.values.toList()
        AlertDispatcher.refreshSurfaces(context.applicationContext)
    }
}
