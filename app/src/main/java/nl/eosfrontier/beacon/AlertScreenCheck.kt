package nl.eosfrontier.beacon

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings

/** What [AlertScreenCheck] does a few seconds after a full-screen alert. */
enum class AlertScreenDecision {
    /** The alert screen showed, as it should. */
    SHOWN,

    /** The screen was on when the alert came in: Android showed a heads-up notification on purpose. */
    IN_USE,

    /** A newer alert or All clear came in since; that one counts now. */
    OVER,

    /** The phone was unlocked and in use by the time of the check. */
    UNLOCKED,

    /** No notifications or no "Alerts over the lock screen": Android wasn't allowed to show it either. */
    NOT_ALLOWED,

    /** "Display over other apps" is off, so the app can't open it from the background. */
    NO_PERMISSION,

    /** Android missed it: open the alert screen. */
    OPEN,
}

/**
 * Opens the alert screen when Android didn't.
 *
 * Android shows a full-screen alert as a heads-up notification when it thinks the phone is in use. In
 * the second after the power button turns the screen off it still thinks so (seen 2026-12-15 on the
 * S24 FE, Android 17): the alert sounds, but the screen stays off and the lock screen only has the
 * notification. So [CHECK_AFTER_MS] after a full-screen alert that came in with the screen off, if the
 * alert screen hasn't shown, the app opens it itself, which turns the screen on. "Display over other
 * apps" lets it do that from the background, as it does for the standby screen.
 */
object AlertScreenCheck {
    /** Android's own full-screen launch took up to about a second (screen on, then the alert screen). */
    private const val CHECK_AFTER_MS = 3_000L

    /** How long the opened alert screen gets to show before the log says it didn't. */
    private const val OPENED_CHECK_MS = 2_000L

    private val main = Handler(Looper.getMainLooper())

    /**
     * What to do now.
     *
     * @param screenOnAtPost Whether the screen was on when the alert was posted ([PowerManager.isInteractive],
     *   which turns false as soon as the power button is pressed).
     * @param shown Whether an alert screen came to the front since the alert was posted.
     * @param latest Whether no newer full-screen alert was posted since.
     * @param active Whether the alert is still active (no All clear).
     */
    fun decide(
        screenOnAtPost: Boolean,
        shown: Boolean,
        latest: Boolean,
        active: Boolean,
        screenOnNow: Boolean,
        locked: Boolean,
        allowed: Boolean,
        canOverlay: Boolean,
    ): AlertScreenDecision = when {
        shown -> AlertScreenDecision.SHOWN
        screenOnAtPost -> AlertScreenDecision.IN_USE
        !latest || !active -> AlertScreenDecision.OVER
        screenOnNow && !locked -> AlertScreenDecision.UNLOCKED
        !allowed -> AlertScreenDecision.NOT_ALLOWED
        !canOverlay -> AlertScreenDecision.NO_PERMISSION
        else -> AlertScreenDecision.OPEN
    }

    /** Call right after posting a full-screen alert, with the [Standby.fullScreenAlertAt] it was posted at. */
    fun schedule(context: Context, title: String, postedAt: Long, test: Boolean) {
        val app = context.applicationContext
        val screenOnAtPost = app.getSystemService(PowerManager::class.java).isInteractive
        main.postDelayed({ check(app, title, postedAt, test, screenOnAtPost) }, CHECK_AFTER_MS)
    }

    private fun check(app: Context, title: String, postedAt: Long, test: Boolean, screenOnAtPost: Boolean) {
        val decision = decide(
            screenOnAtPost = screenOnAtPost,
            shown = AlertActivity.shownAt >= postedAt,
            latest = Standby.fullScreenAlertAt == postedAt,
            active = test || !BeaconState.active.value.broadcast.isStandby,
            screenOnNow = app.getSystemService(PowerManager::class.java).isInteractive,
            locked = app.getSystemService(KeyguardManager::class.java).isKeyguardLocked,
            allowed = Notifications.canNotify(app) && Notifications.canUseFullScreenIntent(app),
            canOverlay = Settings.canDrawOverlays(app),
        )
        when (decision) {
            AlertScreenDecision.OPEN -> open(app, title, test)
            AlertScreenDecision.NO_PERMISSION ->
                AppLog.log("alert", "alert screen for '$title' didn't open; can't open it: 'Display over other apps' is off")
            AlertScreenDecision.SHOWN, AlertScreenDecision.IN_USE, AlertScreenDecision.OVER,
            AlertScreenDecision.UNLOCKED, AlertScreenDecision.NOT_ALLOWED -> Unit
        }
    }

    private fun open(app: Context, title: String, test: Boolean) {
        AppLog.log("alert", "alert screen for '$title' didn't open (screen went off as it came in): opening it")
        val openedAt = SystemClock.elapsedRealtime()
        try {
            // A fresh alert screen: one left behind the screen being off may not turn the screen on again.
            app.startActivity(AlertActivity.intent(app, test).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK))
        } catch (e: RuntimeException) {
            AppLog.log("alert", "couldn't open the alert screen: $e")
            return
        }
        main.postDelayed({
            if (AlertActivity.shownAt < openedAt) {
                AppLog.log("alert", "alert screen for '$title' still not showing: Android blocked it or the screen stayed off")
            }
        }, OPENED_CHECK_MS)
    }
}
