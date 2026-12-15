package nl.eosfrontier.beacon

import android.app.Application
import android.os.Handler
import android.os.Looper

/**
 * Sets up the log and the notification channels, loads what was active before a restart, and makes
 * sure the connection runs once setup is done.
 */
class BeaconApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        Notifications.createChannels(this)
        AlertDispatcher.restore(this)
        UpdateCheck.restore(this)
        AppLog.log("app", "started, version ${BuildConfig.VERSION_NAME}")
        startConnectionIfMissing()
    }

    /**
     * After an update Android sometimes never delivers `MY_PACKAGE_REPLACED` (2 of 4 updates in
     * 0.1.3–0.2.1), so [BootReceiver] doesn't reconnect, while the process still starts (for the
     * wallpaper or a widget). So any start of the app checks after [START_CHECK_MS] whether something
     * started the connection (boot, update, opening the app, Android's restart), and starts it if not.
     * Allowed from the background because the app is exempt from battery optimisation (Setup).
     */
    private fun startConnectionIfMissing() {
        val prefs = Prefs(this)
        if (!prefs.setupDone || prefs.serverUrl.isBlank()) {
            return
        }
        Handler(Looper.getMainLooper()).postDelayed({
            if (!BeaconService.isRunning) {
                AppLog.log("app", "connection not running: starting it")
                BeaconService.start(this)
            }
        }, START_CHECK_MS)
    }

    private companion object {
        const val START_CHECK_MS = 5_000L
    }
}
