package nl.eosfrontier.beacon

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.Executors

/**
 * Turns what Beacon sends into phone behaviour.
 *
 * The priority rule is the big screens' (`broadCast()` in Beacon's functions.js): a broadcast below the
 * active priority is ignored, and 99 resets to standby. Since eos-beacon#38 the server applies the same
 * rule and ends timed broadcasts itself, so this is a safety net for an older Beacon.
 *
 * | Priority                 | Phone                                              |
 * |--------------------------|----------------------------------------------------|
 * | full-screen setting (8+) | takes over the screen, also when locked; sound     |
 * | 3 up to that             | heads-up notification; sound                       |
 * | 1–2                      | reminder notification; chime, silent or nothing    |
 * | 99                       | all clear: alert closed, back to standby           |
 *
 * Each broadcast's page is read first (on a worker thread, one broadcast at a time, in order), so the
 * notification, and with it the band, gets the alert's own text.
 *
 * A timed broadcast ends with the server's All clear (eos-beacon#38). A Beacon without #38 leaves that
 * to the big screens, which each send a reset; when none comes ([EXPIRY_GRACE_MS] after the duration),
 * the phone goes back to standby by itself. That timer runs on uptime, so it can run late while the
 * phone sleeps.
 */
object AlertDispatcher {
    private const val RECENT_MAX = 10
    private const val TEST_DELAY_MS = 5_000L
    private const val DUPLICATE_WINDOW_MS = 10_000L
    private const val EXPIRY_GRACE_MS = 5_000L
    private val expiryToken = Any()

    /**
     * The page that ran out on this phone without an All clear. A Beacon without #38 keeps it as
     * `lastBC`, so catching up after a reconnect must not raise it again.
     */
    @Volatile
    private var expiredPage = ""
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    /** Loads what was active before the app restarted. Call once from [BeaconApp]. */
    fun restore(context: Context) {
        val prefs = Prefs(context)
        BeaconState.active.value = prefs.active
        BeaconState.recent.value = prefs.recent
        BeaconState.alertLevel.value = prefs.lastAlertLevel
        BeaconState.soundMode.value = prefs.soundMode
    }

    /** Handles a `broadcastReceive`. Call on the main thread. */
    fun onBroadcast(context: Context, broadcast: Broadcast) {
        val app = context.applicationContext
        val base = Prefs(app).serverUrl
        AppLog.log("broadcast", "'${broadcast.title}' file=${broadcast.file} priority=${broadcast.priority} sound=${broadcast.sound.ifEmpty { "-" }}")
        worker.execute {
            val details = if (broadcast.isReset) PageParser.PageDetails.EMPTY else BeaconApi.pageDetails(base, broadcast.file)
            main.post { apply(app, broadcast, details, catchUp = false) }
        }
    }

    /**
     * Brings the phone in line with Beacon after a (re)connect, from the server's `lastBC`: an alert
     * sent while the phone was offline still alerts, and a missed All clear still clears. An alert the
     * phone already showed (also before a restart) doesn't alert again.
     */
    fun catchUp(context: Context, lastBC: String) {
        if (lastBC.isBlank()) {
            return
        }
        val app = context.applicationContext
        val base = Prefs(app).serverUrl
        worker.execute {
            if (lastBC == BeaconState.active.value.broadcast.pageName) {
                return@execute
            }
            if (lastBC == expiredPage) {
                AppLog.log("broadcast", "catching up: Beacon still shows '$lastBC', which already ran out here")
                return@execute
            }
            expiredPage = ""
            val now = System.currentTimeMillis()
            if (lastBC == Broadcast.STANDBY_PAGE) {
                val reset = Broadcast.STANDBY.copy(priority = Broadcast.RESET_PRIORITY, receivedAt = now)
                main.post { apply(app, reset, PageParser.PageDetails.EMPTY, catchUp = true) }
                return@execute
            }
            val known = BeaconApi.catalogue(base)[lastBC]
            val broadcast = (known ?: Broadcast(lastBC, lastBC, 1, 0, "0", "", 0, 0)).copy(receivedAt = now)
            AppLog.log("broadcast", "catching up: Beacon shows '${broadcast.title}' (priority ${broadcast.priority})")
            val details = BeaconApi.pageDetails(base, broadcast.file)
            main.post { apply(app, broadcast, details, catchUp = true) }
        }
    }

    /** Handles the alert level in each `updateDynamicData`. Call on the main thread. */
    fun onAlertLevel(context: Context, level: String) {
        if (level.isEmpty()) {
            return
        }
        val app = context.applicationContext
        val prefs = Prefs(app)
        val previous = prefs.lastAlertLevel
        BeaconState.alertLevel.value = level
        if (previous == level) {
            return
        }
        prefs.lastAlertLevel = level
        if (previous.isEmpty()) {
            return
        }
        if (AlertLevel.sameLevel(previous, level)) {
            AppLog.log("level", "same alert level, written differently: '$previous' -> '$level'")
            refreshSurfaces(app)
            return
        }
        AppLog.log("level", "alert level changed: '$previous' -> '$level'")
        Notifications.level(app, level)
        // The screens play this sound too. Not over an alert's own sound, which often comes with it.
        if (!AlertSound.isPlaying) {
            // A level change counts as priority 3.
            AlertSound.playRaw(app, R.raw.level_change, alarm = prefs.silentModeSound.soundsInSilentMode(3, prefs.fullScreenFrom))
        }
        refreshSurfaces(app)
    }

    /** Beacon's force reset (`F5`): the screens reload into standby. Call on the main thread. */
    fun onForceReset(context: Context) {
        val app = context.applicationContext
        AppLog.log("broadcast", "force reset by Beacon")
        AlertSound.stop()
        Notifications.cancelAlert(app)
        setActive(app, ActiveBroadcast(Broadcast.STANDBY.copy(receivedAt = System.currentTimeMillis()), emptyList()), addToRecent = false)
    }

    /**
     * A test alert on this phone only, in [TEST_DELAY_MS] so the phone can be locked first. Nothing
     * goes to Beacon, and the home screen doesn't change.
     */
    fun testAlert(context: Context) {
        val app = context.applicationContext
        AppLog.log("test", "test alert in ${TEST_DELAY_MS / 1000} s")
        main.postDelayed({
            val prefs = Prefs(app)
            val test = testBroadcast(prefs.fullScreenFrom)
            val postedAt = SystemClock.elapsedRealtime()
            Standby.fullScreenAlertAt = postedAt
            Notifications.alert(app, test, fullScreen = true, test = true)
            AlertScreenCheck.schedule(app, test.broadcast.title, postedAt, test = true)
            AlertSound.playRaw(app, R.raw.fallback_alert, alarm = prefs.silentModeSound.soundsInSilentMode(prefs.fullScreenFrom, prefs.fullScreenFrom))
        }, TEST_DELAY_MS)
    }

    /** What the test alert shows. */
    fun testBroadcast(priority: Int): ActiveBroadcast = ActiveBroadcast(
        Broadcast("Test alert", "", priority, 0, "attack", "", 1, System.currentTimeMillis()),
        listOf("This is a test on this phone only.", "Nothing was sent to Beacon, and nobody else sees it."),
    )

    /** Forgets the previous Beacon's state, after the address changed. Call on the main thread. */
    fun forgetServer(context: Context) {
        val app = context.applicationContext
        AlertSound.stop()
        Notifications.cancelAlert(app)
        val prefs = Prefs(app)
        prefs.lastAlertLevel = ""
        prefs.recent = emptyList()
        BeaconState.alertLevel.value = ""
        BeaconState.recent.value = emptyList()
        BeaconState.icDate.value = ""
        BeaconCheck.forget(app)
        setActive(app, ActiveBroadcast(Broadcast.STANDBY, emptyList()), addToRecent = false)
    }

    /** Redraws the status notification and the widget. */
    fun refreshSurfaces(context: Context) {
        Notifications.updateStatus(context)
        BeaconWidget.updateAll(context)
    }

    private fun apply(app: Context, broadcast: Broadcast, details: PageParser.PageDetails, catchUp: Boolean) {
        val active = BeaconState.active.value.broadcast
        if (broadcast.isReset) {
            if (!active.isStandby) {
                AppLog.log("broadcast", "all clear")
                AlertSound.stop()
                Notifications.cancelAlert(app)
                setActive(app, ActiveBroadcast(Broadcast.STANDBY.copy(receivedAt = broadcast.receivedAt), emptyList()), addToRecent = false)
            }
            return
        }
        if (catchUp && broadcast.pageName == active.pageName) {
            return
        }
        // Beacon sends the new lastBC just before the broadcast itself, so right after a connect the
        // catch-up can beat the broadcastReceive by a moment: don't alert twice.
        if (!catchUp && broadcast.pageName == active.pageName && broadcast.receivedAt - active.receivedAt in 0..DUPLICATE_WINDOW_MS) {
            AppLog.log("broadcast", "'${broadcast.title}' already shown a moment ago")
            return
        }
        if (!catchUp && broadcast.priority < active.priority) {
            AppLog.log("broadcast", "ignored: priority ${broadcast.priority} is below the active ${active.priority}")
            return
        }

        // The sound: from the broadcast (eos-beacon#38), or else from its page.
        val fromServer = broadcast.sound.isNotEmpty()
        val resolved = broadcast.copy(
            sound = if (fromServer) broadcast.sound else details.sound,
            repeat = (if (fromServer) broadcast.repeat else details.repeat).coerceAtLeast(1),
        )
        val now = ActiveBroadcast(resolved, details.text)
        setActive(app, now, addToRecent = true)
        if (!catchUp) {
            expiredPage = ""
        }
        expireLocally(app, resolved)

        val prefs = Prefs(app)
        val base = prefs.serverUrl
        val priority = resolved.priority
        val alarm = prefs.silentModeSound.soundsInSilentMode(priority, prefs.fullScreenFrom)
        when {
            priority >= prefs.fullScreenFrom -> {
                val postedAt = SystemClock.elapsedRealtime()
                Standby.fullScreenAlertAt = postedAt
                Notifications.alert(app, now, fullScreen = true)
                AlertScreenCheck.schedule(app, resolved.title, postedAt, test = false)
                AlertSound.play(app, base, resolved.sound, resolved.repeat, alarm, fallback = true)
            }
            priority >= 3 -> {
                Notifications.alert(app, now, fullScreen = false)
                AlertSound.play(app, base, resolved.sound, resolved.repeat, alarm, fallback = false)
            }
            else -> when (prefs.reminders) {
                ReminderMode.CHIME -> {
                    Notifications.reminder(app, now)
                    AlertSound.play(app, base, resolved.sound, resolved.repeat, alarm, fallback = false)
                }
                ReminderMode.SILENT -> Notifications.reminder(app, now)
                ReminderMode.OFF -> Unit
            }
        }
    }

    /** Back to standby when a timed broadcast gets no All clear (see the class comment). */
    private fun expireLocally(app: Context, broadcast: Broadcast) {
        if (broadcast.durationMs <= 0) {
            return
        }
        val run = Runnable {
            if (BeaconState.active.value.broadcast == broadcast) {
                AppLog.log("broadcast", "'${broadcast.title}' ran its ${broadcast.durationMs / 1000} s without an All clear from Beacon; standby on this phone")
                expiredPage = broadcast.pageName
                val reset = Broadcast.STANDBY.copy(priority = Broadcast.RESET_PRIORITY, receivedAt = System.currentTimeMillis())
                apply(app, reset, PageParser.PageDetails.EMPTY, catchUp = false)
            }
        }
        main.postAtTime(run, expiryToken, SystemClock.uptimeMillis() + broadcast.durationMs + EXPIRY_GRACE_MS)
    }

    private fun setActive(app: Context, active: ActiveBroadcast, addToRecent: Boolean) {
        main.removeCallbacksAndMessages(expiryToken)
        val prefs = Prefs(app)
        BeaconState.active.value = active
        prefs.active = active
        if (addToRecent) {
            val recent = (listOf(active.broadcast) + BeaconState.recent.value).take(RECENT_MAX)
            BeaconState.recent.value = recent
            prefs.recent = recent
        }
        refreshSurfaces(app)
    }
}
