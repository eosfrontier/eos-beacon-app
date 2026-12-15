package nl.eosfrontier.beacon

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Keeps a live connection to Beacon in a foreground service of type `specialUse` (`dataSync` is
 * capped at 6 hours a day on Android 15+), and hands what arrives to [AlertDispatcher].
 *
 * On every (re)connect it asks for Beacon's state, catches up on what it missed, reloads the
 * broadcast catalogue and caches the sounds (on Wi-Fi). It logs disconnects, Doze and network changes,
 * plus an hourly heartbeat, so a night's connection can be checked afterwards.
 */
class BeaconService : Service(), BeaconSocket.Listener {

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var socket: BeaconSocket
    private var hasSocket = false
    private var stopping = false
    private var retryIndex = 0
    private var disconnectedAt = 0L
    private var catchUpPending = false
    private var icDateEnabled = false
    private var yearOffset = 0
    private val reconnect = Runnable { connect() }
    private val heartbeat = object : Runnable {
        override fun run() {
            logHeartbeat()
            UpdateCheck.checkIfDue(this@BeaconService)
            main.postDelayed(this, HEARTBEAT_MS)
        }
    }
    private val icDateRefresh = object : Runnable {
        override fun run() {
            refreshIcDate()
            main.postDelayed(this, IC_DATE_REFRESH_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter().apply {
            addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        ContextCompat.registerReceiver(this, powerReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        // Only a registered receiver hears the screen turn on (not one in the manifest).
        ContextCompat.registerReceiver(this, screenReceiver, IntentFilter(Intent.ACTION_SCREEN_ON), ContextCompat.RECEIVER_NOT_EXPORTED)
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(networkCallback)
        main.postDelayed(heartbeat, HEARTBEAT_MS)
        main.postDelayed(icDateRefresh, IC_DATE_REFRESH_MS)
        isRunning = true
        AppLog.log("service", "created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stopping = false
        BeaconState.connection.value = ConnectionState.CONNECTING
        goForeground()
        AppLog.log("service", if (intent == null) "restarted by Android" else "started")
        retryIndex = 0
        connect()
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        stopping = true
        main.removeCallbacksAndMessages(null)
        BeaconCheck.onDisconnected()
        if (hasSocket) {
            socket.close()
        }
        unregisterReceiver(powerReceiver)
        unregisterReceiver(screenReceiver)
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networkCallback)
        BeaconState.connection.value = ConnectionState.STOPPED
        BeaconState.connectionSince.value = 0
        BeaconWidget.updateAll(this)
        AppLog.log("service", "destroyed")
        super.onDestroy()
    }

    override fun onConnected() {
        val downFor = if (disconnectedAt > 0) " after ${(System.currentTimeMillis() - disconnectedAt) / 1000} s offline" else ""
        AppLog.log("socket", "connected$downFor")
        retryIndex = 0
        disconnectedAt = 0
        BeaconState.connection.value = ConnectionState.ONLINE
        BeaconState.connectionSince.value = System.currentTimeMillis()
        BeaconState.connectionProblem.value = ""
        catchUpPending = true
        BeaconCheck.onConnected(this)
        socket.emit("requestDynamicData")
        loadCatalogue()
        refreshIcDate()
        AlertDispatcher.refreshSurfaces(this)
    }

    override fun onDisconnected(reason: String) {
        BeaconCheck.onDisconnected()
        if (stopping) {
            return
        }
        if (disconnectedAt == 0L) {
            disconnectedAt = System.currentTimeMillis()
        }
        val delay = BACKOFF_MS[retryIndex.coerceAtMost(BACKOFF_MS.lastIndex)]
        retryIndex++
        AppLog.log("socket", "disconnected: $reason; retry in ${delay / 1000} s")
        BeaconState.connection.value = ConnectionState.OFFLINE
        BeaconState.connectionSince.value = disconnectedAt
        BeaconState.connectionProblem.value = "reconnecting"
        main.removeCallbacks(reconnect)
        main.postDelayed(reconnect, delay)
        AlertDispatcher.refreshSurfaces(this)
    }

    override fun onEvent(name: String, args: JSONArray) {
        when (name) {
            "updateDynamicData" -> onDynamicData(args.optJSONObject(0) ?: JSONObject())
            "broadcastReceive" -> AlertDispatcher.onBroadcast(this, BeaconCheck.onBroadcast(this, args.optJSONObject(0) ?: JSONObject()))
            "startConfig" -> onStartConfig(args)
            "F5" -> {
                AlertDispatcher.onForceReset(this)
                catchUpPending = true
                socket.emit("requestDynamicData")
            }
            // PA announcements and sound clips from the admin panel play on the big screens only.
            "playAudioFile" -> AppLog.log("event", "playAudioFile ${args.optString(0)} (not played on phones)")
            // Beacon's other events are for the big screens and the admin panel; an unknown one means Beacon changed.
            else -> BeaconCheck.onOtherEvent(this, name)
        }
    }

    private fun onDynamicData(data: JSONObject) {
        BeaconCheck.onState(this, data)
        BeaconState.portalStatus.value = data.optString("portalStatus", "ok")
        BeaconState.canopyStatus.value = data.optString("orbStatus", "active")
        BeaconState.connectedDevices.value = data.optInt("countClients", 0)
        if (data.has("ICDateEnabled") && data.optBoolean("ICDateEnabled") != icDateEnabled) {
            icDateEnabled = data.optBoolean("ICDateEnabled")
            refreshIcDate()
        }
        AlertDispatcher.onAlertLevel(this, data.optString("alertLevel", ""))
        if (catchUpPending) {
            catchUpPending = false
            AlertDispatcher.catchUp(this, data.optString("lastBC", ""))
        }
        AlertDispatcher.refreshSurfaces(this)
    }

    /** `startConfig`: port, appName, appDescription, appTagline, ICDateEnabled, yearOffset. */
    private fun onStartConfig(args: JSONArray) {
        BeaconCheck.onStart(this, args)
        icDateEnabled = args.optBoolean(4, false)
        yearOffset = args.optInt(5, 0)
        refreshIcDate()
    }

    private fun connect() {
        main.removeCallbacks(reconnect)
        if (hasSocket) {
            socket.close()
        }
        val url = Prefs(this).serverUrl
        if (url.isBlank()) {
            AppLog.log("socket", "no Beacon address set")
            BeaconState.connection.value = ConnectionState.OFFLINE
            BeaconState.connectionProblem.value = "no address set"
            AlertDispatcher.refreshSurfaces(this)
            return
        }
        BeaconState.connection.value = ConnectionState.CONNECTING
        try {
            socket = BeaconSocket(url, this)
            hasSocket = true
            socket.connect()
            AppLog.log("socket", "connecting to $url")
        } catch (e: IllegalArgumentException) {
            hasSocket = false
            AppLog.log("socket", "bad Beacon address '$url': ${e.message}")
            BeaconState.connection.value = ConnectionState.OFFLINE
            BeaconState.connectionProblem.value = "bad address"
        }
        AlertDispatcher.refreshSurfaces(this)
    }

    /** Reloads the broadcast catalogue, then caches its sounds when on an unmetered network. */
    private fun loadCatalogue() {
        val base = Prefs(this).serverUrl
        val metered = getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
        worker.execute {
            val catalogue = BeaconApi.catalogue(base, refresh = true)
            val problem = BeaconApi.catalogueProblem
            main.post { BeaconCheck.onCatalogue(this, problem, catalogue) }
            if (!metered) {
                AlertSound.prefetch(base, catalogue.values.map { it.sound }.toSet())
            }
        }
    }

    private fun refreshIcDate() {
        val enabled = icDateEnabled
        val offset = yearOffset
        worker.execute {
            val date = BeaconApi.icDate(enabled, offset)
            if (date.isNotEmpty()) {
                main.post { BeaconState.icDate.value = date }
            }
        }
    }

    private fun goForeground() {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, Notifications.ID_STATUS, Notifications.status(this), type)
    }

    private fun logHeartbeat() {
        val battery = getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val lastPing = if (hasSocket && socket.lastPingAt > 0) "${(System.currentTimeMillis() - socket.lastPingAt) / 1000} s ago" else "never"
        AppLog.log("heartbeat", "${BeaconState.connection.value}, battery $battery%, last ping $lastPing")
    }

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val power = context.getSystemService(PowerManager::class.java)
            when (intent.action) {
                PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED -> AppLog.log("power", "Doze: ${power.isDeviceIdleMode}")
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> AppLog.log("power", "battery saver: ${power.isPowerSaveMode}")
            }
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Standby.onScreenOn(context)
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            main.post {
                AppLog.log("net", "network available")
                if (BeaconState.connection.value == ConnectionState.OFFLINE && !stopping) {
                    retryIndex = 0
                    connect()
                }
            }
        }

        override fun onLost(network: Network) {
            main.post { AppLog.log("net", "network lost") }
        }
    }

    companion object {
        private const val HEARTBEAT_MS = 60 * 60 * 1000L
        private const val IC_DATE_REFRESH_MS = 30 * 60 * 1000L
        private val BACKOFF_MS = longArrayOf(1_000, 2_000, 5_000, 10_000, 20_000, 30_000)

        /** Whether the service exists in this process (created, not yet destroyed). */
        @Volatile
        var isRunning = false
            private set

        /** Starts the service, or reconnects it with the current settings if it runs. */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, BeaconService::class.java))
            } catch (e: IllegalStateException) {
                // Android 12+ refuses a foreground start from the background outside its exemptions.
                AppLog.log("service", "could not start: ${e.javaClass.simpleName} ${e.message}")
            }
        }
    }
}
