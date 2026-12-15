package nl.eosfrontier.beacon

import android.annotation.SuppressLint
import android.app.WallpaperInfo
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri

/** "Never" in the full-screen setting: above Beacon's highest priority (10). */
private const val FULL_SCREEN_NEVER = 11

/**
 * The first-start walk-through, and the settings screen after that: Beacon's address, the permission
 * checks with a Fix button each, the alert settings and a local test alert.
 *
 * @param resumeTick Changes each time the app comes back to the front, to check the permissions again.
 */
@Composable
fun SetupScreen(
    firstRun: Boolean,
    resumeTick: Int,
    onRequestNotifications: () -> Unit,
    onAddressChanged: (String) -> Unit,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val prefs = remember { Prefs(context) }
    val scheme = Schemes.default
    val connection by BeaconState.connection.collectAsState()
    val problem by BeaconState.connectionProblem.collectAsState()

    val addressField = rememberTextFieldState(shortAddress(prefs.serverUrl))
    var savedAddress by remember { mutableStateOf(prefs.serverUrl) }
    var fullScreenFrom by remember { mutableIntStateOf(prefs.fullScreenFrom) }
    var reminders by remember { mutableStateOf(prefs.reminders) }
    var silentMode by remember { mutableStateOf(prefs.silentModeSound) }
    var standby by remember { mutableStateOf(prefs.standbyMode) }
    var testPending by remember { mutableStateOf(false) }

    val checks = remember(resumeTick) { PermissionChecks.read(context) }

    fun typedAddress(): String = PageParser.normalizeAddress(addressField.text.toString()).ifBlank { Prefs.DEFAULT_SERVER_URL }

    fun saveAddress() {
        focus.clearFocus()
        val before = prefs.serverUrl
        prefs.serverUrl = addressField.text.toString()
        savedAddress = prefs.serverUrl
        addressField.setTextAndPlaceCursorAtEnd(shortAddress(savedAddress))
        if (savedAddress != before) {
            onAddressChanged(savedAddress)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(scheme.bg.color)
            .safeDrawingPadding()
            .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 14.dp),
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("[BEACON]", color = scheme.title.color, fontFamily = BeaconFonts.profont, fontSize = 22.sp)
                Pill("SETUP", scheme.title.color)
            }

            Section("Beacon address", scheme)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicTextField(
                    state = addressField,
                    modifier = Modifier
                        .weight(1f)
                        .background(scheme.blocks.color)
                        .border(1.dp, scheme.title.color.copy(alpha = 0.5f))
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    textStyle = TextStyle(color = Schemes.TEXT.color, fontFamily = BeaconFonts.titillium, fontSize = 15.sp),
                    cursorBrush = SolidColor(scheme.title.color),
                    lineLimits = TextFieldLineLimits.SingleLine,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                    onKeyboardAction = { saveAddress() },
                )
                if (typedAddress() != savedAddress) {
                    SmallButton("SAVE", scheme) { saveAddress() }
                }
            }
            val status = when (connection) {
                ConnectionState.ONLINE -> "✔ connected"
                ConnectionState.CONNECTING -> "○ connecting…"
                else -> "✘ not connected" + if (problem.isNotEmpty()) ": $problem" else ""
            }
            Text(
                "https:// is added for you · $status",
                modifier = Modifier.padding(top = 0.dp),
                color = (if (connection == ConnectionState.ONLINE) Schemes.GREEN else Schemes.MUTED).color,
                fontFamily = BeaconFonts.titillium,
                fontSize = 12.sp,
            )
            if (savedAddress != Prefs.DEFAULT_SERVER_URL) {
                Text(
                    "This is not Eos Frontier's live Beacon. Use ${shortAddress(Prefs.DEFAULT_SERVER_URL)} again",
                    modifier = Modifier.clickable {
                        addressField.setTextAndPlaceCursorAtEnd(shortAddress(Prefs.DEFAULT_SERVER_URL))
                        saveAddress()
                    },
                    color = scheme.alt.color,
                    fontFamily = BeaconFonts.titillium,
                    fontSize = 12.sp,
                )
            }

            Section("Permissions", scheme)
            Check("Notifications", "", checks.notifications, scheme) { onRequestNotifications() }
            Check("Alerts over the lock screen", "", checks.fullScreen, scheme) { PermissionChecks.fixFullScreen(context) }
            Check("Battery: Unrestricted", "Samsung: also add to Never sleeping apps", checks.battery, scheme) { PermissionChecks.fixBattery(context) }

            Section("Alerts", scheme)
            SettingSelect(
                label = "Full screen from priority",
                sub = "",
                scheme = scheme,
                options = (3..10).toList() + FULL_SCREEN_NEVER,
                selected = fullScreenFrom,
                name = { if (it == FULL_SCREEN_NEVER) "Never" else it.toString() },
            ) {
                fullScreenFrom = it
                prefs.fullScreenFrom = it
            }
            SettingSelect(
                label = "Reminders (priority 1–2)",
                sub = if (reminders == ReminderMode.CHIME && !silentMode.soundsInSilentMode(1, fullScreenFrom)) "Muted while the phone is on silent" else "",
                scheme = scheme,
                options = ReminderMode.entries,
                selected = reminders,
                name = { it.label },
            ) {
                reminders = it
                prefs.reminders = it
            }
            SettingSelect(
                label = "Sound in silent mode",
                sub = silentMode.label,
                scheme = scheme,
                options = SilentModeSound.entries,
                selected = silentMode,
                name = { it.label },
            ) {
                silentMode = it
                prefs.silentModeSound = it
            }
            Section(stringResource(R.string.setup_lock_screen), scheme)
            SettingSelect(
                label = stringResource(R.string.setup_standby),
                sub = stringResource(
                    when (standby) {
                        StandbyMode.OFF -> R.string.setup_standby_sub
                        StandbyMode.ALWAYS -> R.string.setup_standby_always_sub
                        StandbyMode.DURING_ALERT -> R.string.setup_standby_alert_sub
                    },
                ),
                scheme = scheme,
                options = StandbyMode.entries,
                selected = standby,
                name = { it.label },
            ) {
                standby = it
                prefs.standbyMode = it
                AppLog.log("setup", "standby screen: ${it.label}")
            }
            if (standby != StandbyMode.OFF) {
                Check(stringResource(R.string.setup_overlay), stringResource(R.string.setup_overlay_sub), checks.overlay, scheme) { PermissionChecks.fixOverlay(context) }
            }
            ActionRow(
                label = stringResource(R.string.setup_wallpaper),
                small = stringResource(if (checks.wallpaper) R.string.setup_wallpaper_set else R.string.setup_wallpaper_sub),
                done = checks.wallpaper,
                action = "SET",
                scheme = scheme,
            ) { PermissionChecks.setWallpaper(context) }

            if (testPending) {
                Text(
                    "Test alert in 5 seconds: lock the phone now to see it over the lock screen. It plays on this phone only.",
                    color = scheme.alt.color,
                    fontFamily = BeaconFonts.titillium,
                    fontSize = 12.sp,
                )
            }
            Text(
                "Share the connection log",
                modifier = Modifier.padding(top = 4.dp).clickable { shareLog(context) },
                color = Schemes.MUTED.color,
                fontFamily = BeaconFonts.titillium,
                fontSize = 12.sp,
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BeaconButton("Test alert", scheme, filled = false, modifier = Modifier.weight(1f)) {
                testPending = true
                AlertDispatcher.testAlert(context)
            }
            BeaconButton(if (firstRun) "Start" else "Done", scheme, filled = true, modifier = Modifier.weight(1f)) {
                if (typedAddress() != savedAddress) {
                    saveAddress()
                }
                onDone()
            }
        }
    }
}

/** The address without `https://`, as people type it; other schemes (`http://` for testing) stay. */
private fun shortAddress(url: String): String = url.removePrefix("https://")

@Composable
private fun Section(text: String, scheme: Scheme) {
    Text(
        text.uppercase(),
        modifier = Modifier.padding(top = 6.dp),
        color = scheme.title.color,
        fontFamily = BeaconFonts.titillium,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        letterSpacing = 1.5.sp,
    )
}

@Composable
private fun SmallButton(text: String, scheme: Scheme, onClick: () -> Unit) {
    Text(
        text,
        modifier = Modifier
            .border(1.dp, scheme.title.color)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        color = scheme.title.color,
        fontFamily = BeaconFonts.profont,
        fontSize = 12.sp,
    )
}

@Composable
private fun Check(label: String, small: String, ok: Boolean, scheme: Scheme, onFix: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(scheme.blocks.color).padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            if (ok) "✔" else "✘",
            modifier = Modifier.width(18.dp),
            color = (if (ok) Schemes.GREEN else Schemes.RED).color,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
        )
        Column(Modifier.weight(1f)) {
            Text(label, color = Schemes.TEXT.color, fontFamily = BeaconFonts.titillium, fontSize = 14.sp)
            if (small.isNotEmpty()) {
                Text(small, color = Schemes.MUTED.color, fontFamily = BeaconFonts.titillium, fontSize = 11.sp)
            }
        }
        if (!ok) {
            SmallButton("FIX", scheme, onFix)
        }
    }
}

/** Something to do in another Android screen: a button until it's done, then a tick. */
@Composable
private fun ActionRow(label: String, small: String, done: Boolean, action: String, scheme: Scheme, onAction: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(scheme.blocks.color).padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = Schemes.TEXT.color, fontFamily = BeaconFonts.titillium, fontSize = 14.sp)
            if (small.isNotEmpty()) {
                Text(small, color = Schemes.MUTED.color, fontFamily = BeaconFonts.titillium, fontSize = 11.sp)
            }
        }
        if (done) {
            Text("✔", color = Schemes.GREEN.color, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        } else {
            SmallButton(action, scheme, onAction)
        }
    }
}

@Composable
private fun <T> SettingSelect(
    label: String,
    sub: String,
    scheme: Scheme,
    options: List<T>,
    selected: T,
    name: (T) -> String,
    onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().background(scheme.blocks.color).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = Schemes.TEXT.color, fontFamily = BeaconFonts.titillium, fontSize = 14.sp)
            if (sub.isNotEmpty()) {
                Text(sub, color = Schemes.MUTED.color, fontFamily = BeaconFonts.titillium, fontSize = 11.sp)
            }
        }
        Box {
            Text(
                name(selected) + " ▾",
                modifier = Modifier
                    .border(1.dp, scheme.title.color.copy(alpha = 0.5f))
                    .clickable { open = true }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                color = scheme.title.color,
                fontFamily = BeaconFonts.profont,
                fontSize = 13.sp,
            )
            DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = scheme.blocksMedium.color) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                name(option),
                                color = (if (option == selected) scheme.title else Schemes.TEXT).color,
                                fontFamily = BeaconFonts.titillium,
                                fontSize = 15.sp,
                            )
                        },
                        onClick = {
                            open = false
                            onSelect(option)
                        },
                    )
                }
            }
        }
    }
}

/** The permission checks on the setup screen, and the Android screens their Fix buttons open. */
object PermissionChecks {
    /**
     * @property overlay "Display over other apps", which the standby screen needs.
     * @property wallpaper Beacon is the home or lock screen wallpaper.
     */
    data class Result(val notifications: Boolean, val fullScreen: Boolean, val battery: Boolean, val overlay: Boolean, val wallpaper: Boolean)

    fun read(context: Context): Result = Result(
        notifications = NotificationManagerCompat.from(context).areNotificationsEnabled(),
        fullScreen = Notifications.canUseFullScreenIntent(context),
        battery = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName),
        overlay = Settings.canDrawOverlays(context),
        wallpaper = isBeaconWallpaper(context),
    )

    /** The "Display over other apps" page for this app. */
    fun fixOverlay(context: Context) {
        open(context, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri()))
    }

    /**
     * Android's preview of the Beacon wallpaper, where the user sets it (for the home screen, the lock
     * screen or both: the phone decides what it offers). Falls back to the list of live wallpapers.
     */
    fun setWallpaper(context: Context) {
        val preview = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(context, BeaconWallpaperService::class.java))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(preview)
        } catch (e: ActivityNotFoundException) {
            AppLog.log("setup", "no live wallpaper preview; opening the live wallpaper list")
            open(context, Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
        }
    }

    private fun isBeaconWallpaper(context: Context): Boolean {
        val manager = WallpaperManager.getInstance(context)
        fun mine(info: WallpaperInfo?) = info?.packageName == context.packageName
        val lock = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && mine(manager.getWallpaperInfo(WallpaperManager.FLAG_LOCK))
        return mine(manager.wallpaperInfo) || lock
    }

    /** Android 14+: the "Full screen notifications" special access page for this app. */
    fun fixFullScreen(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            open(context, Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, "package:${context.packageName}".toUri()))
        }
    }

    /**
     * Asks to leave the app out of battery optimisation ("Unrestricted"). Play forbids this request for
     * most apps; this one is sideloaded, and a live alert connection is the case it exists for.
     */
    @SuppressLint("BatteryLife")
    fun fixBattery(context: Context) {
        open(context, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri()))
    }

    /** The app's notification settings, for when the permission can no longer be asked for. */
    fun openNotificationSettings(context: Context) {
        open(context, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }

    private fun open(context: Context, intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            AppLog.log("setup", "no screen for ${intent.action}; opening app details")
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}

/** Shares the connection log as text, e.g. to send after a night's test. */
private fun shareLog(context: Context) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, "Beacon app log")
        .putExtra(Intent.EXTRA_TEXT, AppLog.text().takeLast(80_000))
    context.startActivity(Intent.createChooser(send, "Share the Beacon log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
