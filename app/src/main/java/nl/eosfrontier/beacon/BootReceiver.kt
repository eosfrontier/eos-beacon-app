package nl.eosfrontier.beacon

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Reconnects after the phone restarts or the app is updated, once setup is done. Both broadcasts
 * may start a foreground service from the background.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                if (Prefs(context).setupDone && Prefs(context).serverUrl.isNotBlank()) {
                    AppLog.log("boot", "${intent.action}: starting the connection")
                    BeaconService.start(context)
                }
            }
        }
    }
}
