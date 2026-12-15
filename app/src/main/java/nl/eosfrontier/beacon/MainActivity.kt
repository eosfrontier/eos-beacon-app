package nl.eosfrontier.beacon

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * The app: the setup screen on first start, then the home screen (the gear opens setup again).
 * Opening the app makes sure the connection service runs.
 */
class MainActivity : ComponentActivity() {

    private var resumeTick by mutableIntStateOf(0)

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        AppLog.log("setup", "notification permission granted: $granted")
        if (!granted) {
            PermissionChecks.openNotificationSettings(this)
        }
        resumeTick++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val prefs = Prefs(this)
        BeaconService.start(this)
        setContent {
            var setupDone by remember { mutableStateOf(prefs.setupDone) }
            var showSetup by remember { mutableStateOf(!prefs.setupDone) }
            var serverUrl by remember { mutableStateOf(prefs.serverUrl) }
            BackHandler(enabled = showSetup && setupDone) { showSetup = false }
            if (showSetup) {
                SetupScreen(
                    firstRun = !setupDone,
                    resumeTick = resumeTick,
                    onRequestNotifications = { requestNotifications() },
                    onAddressChanged = { url ->
                        AppLog.log("setup", "Beacon address changed to $url")
                        serverUrl = url
                        AlertDispatcher.forgetServer(this)
                        BeaconApi.clearCaches()
                        AlertSound.clearCache()
                        BeaconService.start(this)
                    },
                    onDone = {
                        prefs.setupDone = true
                        setupDone = true
                        showSetup = false
                    },
                )
            } else {
                HomeScreen(serverUrl = serverUrl, onOpenSetup = { showSetup = true })
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
    }

    /** Asks for the permission while it can be asked for; otherwise opens the app's notification settings. */
    private fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !Notifications.canNotify(this)) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            PermissionChecks.openNotificationSettings(this)
        }
    }
}
