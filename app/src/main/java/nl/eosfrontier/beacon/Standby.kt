package nl.eosfrontier.beacon

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** What happens when the screen turns on, see [Standby.decide]. */
enum class StandbyDecision {
    /** Show the standby screen. */
    SHOW,

    /** The standby screen is off in Setup. */
    OFF,

    /** It only shows during an alert, and none is active. */
    NO_ALERT,

    /** The phone isn't locked (or has no lock screen): nothing to stand in front of. */
    NOT_LOCKED,

    /** "Display over other apps" is missing, so Android wouldn't let the screen open. */
    NO_PERMISSION,

    /** A full-screen alert is showing or about to: it stays on top. */
    ALERT_SHOWING,
}

/**
 * Beacon's standby screen in front of the lock screen (Phase 4, opt-in): [BeaconService] calls
 * [onScreenOn] when the screen turns on, and [StandbyActivity] shows over the lock screen without
 * unlocking. Swiping up closes it, which leaves the phone's own lock screen; unlocking closes it too.
 *
 * Android only lets an app open a screen from the background with "Display over other apps", so Setup
 * asks for it when the standby screen is turned on.
 */
object Standby {
    /** A full-screen alert posted less than this long ago is still on its way to the screen. */
    private const val ALERT_GRACE_MS = 10_000L

    /** From this priority a broadcast is an alert (a notification with sound); below it a reminder. */
    private const val ALERT_PRIORITY = 3

    /** Whether [broadcast] counts as an alert for [StandbyMode.DURING_ALERT]: active, and priority 3 or up. */
    fun isAlert(broadcast: Broadcast): Boolean = !broadcast.isStandby && broadcast.priority >= ALERT_PRIORITY

    /** When the last full-screen alert was posted ([SystemClock.elapsedRealtime]), 0 for never. */
    @Volatile
    var fullScreenAlertAt = 0L

    /**
     * Whether to show the standby screen now.
     *
     * @param alertActive Whether an alert ([isAlert]) is active, for [StandbyMode.DURING_ALERT].
     * @param msSinceFullScreenAlert Time since the last full-screen alert was posted, or a negative
     *   number for none: the alert opens its own screen, which turns the screen on, and the standby
     *   screen must not cover it.
     */
    fun decide(mode: StandbyMode, alertActive: Boolean, locked: Boolean, canOverlay: Boolean, alertOpen: Boolean, msSinceFullScreenAlert: Long): StandbyDecision = when {
        mode == StandbyMode.OFF -> StandbyDecision.OFF
        mode == StandbyMode.DURING_ALERT && !alertActive -> StandbyDecision.NO_ALERT
        !locked -> StandbyDecision.NOT_LOCKED
        alertOpen || msSinceFullScreenAlert in 0 until ALERT_GRACE_MS -> StandbyDecision.ALERT_SHOWING
        !canOverlay -> StandbyDecision.NO_PERMISSION
        else -> StandbyDecision.SHOW
    }

    /** The screen turned on: opens the standby screen when it's wanted and allowed. */
    fun onScreenOn(context: Context) {
        val alertAt = fullScreenAlertAt
        val decision = decide(
            mode = Prefs(context).standbyMode,
            alertActive = isAlert(BeaconState.active.value.broadcast),
            locked = context.getSystemService(KeyguardManager::class.java).isKeyguardLocked,
            canOverlay = Settings.canDrawOverlays(context),
            alertOpen = AlertActivity.isOpen,
            msSinceFullScreenAlert = if (alertAt > 0) SystemClock.elapsedRealtime() - alertAt else -1,
        )
        when (decision) {
            StandbyDecision.SHOW -> {
                AppLog.log("standby", "screen on: opening the standby screen")
                context.startActivity(
                    Intent(context, StandbyActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
                )
            }
            StandbyDecision.NO_PERMISSION -> AppLog.log("standby", "screen on: not shown, 'Display over other apps' is off")
            StandbyDecision.ALERT_SHOWING -> AppLog.log("standby", "screen on: not shown, a full-screen alert is on top")
            StandbyDecision.OFF, StandbyDecision.NO_ALERT, StandbyDecision.NOT_LOCKED -> Unit
        }
    }
}

/**
 * The standby screen (mock: `beacon-phone-mock/lockscreen.html`, screens 1–3). Shows over the lock
 * screen without unlocking, and closes when tapped or swiped up, on Home, when the phone is unlocked
 * (face) and when the screen turns off; [Standby.onScreenOn] opens it fresh the next time. In
 * [StandbyMode.DURING_ALERT] it also closes at All clear.
 *
 * The fingerprint sensor doesn't work while it shows: Android only listens for fingerprints on its own
 * lock screen, not while an app covers it. So unlocking takes a tap first.
 */
class StandbyActivity : ComponentActivity() {

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_USER_PRESENT -> close("phone unlocked")
                Intent.ACTION_SCREEN_OFF -> close("screen off")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        AppLog.log("standby", "shown")
        val duringAlertOnly = Prefs(this).standbyMode == StandbyMode.DURING_ALERT
        setContent { StandbyScreen(duringAlertOnly, onClose = { close(it) }) }
    }

    override fun onResume() {
        super.onResume()
        // Unlocked while we were behind something else (e.g. the alert screen): not wanted any more.
        if (!getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            close("phone not locked")
        }
    }

    // Home on the standby screen: Android puts it behind the lock screen without closing it (and trims
    // it a few seconds later). Close it ourselves. Not called when an alert screen opens on top.
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        close("left with Home")
    }

    override fun onDestroy() {
        unregisterReceiver(receiver)
        super.onDestroy()
    }

    private fun close(why: String) {
        if (!isFinishing) {
            AppLog.log("standby", "closed: $why")
            finish()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
            } else {
                @Suppress("DEPRECATION")
                overridePendingTransition(0, 0)
            }
        }
    }
}

/**
 * The standby screen's content: Beacon's clock and the IC date, the alert level, what's active, portal
 * and canopy, and the last broadcasts, in the active broadcast's colours. Without a connection it
 * turns gray, says so, and fades the last known state. Tap or swipe up to close.
 *
 * @param duringAlertOnly Close when the alert is over ([StandbyMode.DURING_ALERT]).
 * @param onClose Closes the screen; given why, for the log.
 */
@Composable
private fun StandbyScreen(duringAlertOnly: Boolean, onClose: (String) -> Unit) {
    val context = LocalContext.current
    val connection by BeaconState.connection.collectAsState()
    val since by BeaconState.connectionSince.collectAsState()
    val levelText by BeaconState.alertLevel.collectAsState()
    val portal by BeaconState.portalStatus.collectAsState()
    val canopy by BeaconState.canopyStatus.collectAsState()
    val icDate by BeaconState.icDate.collectAsState()
    val active by BeaconState.active.collectAsState()
    val recent by BeaconState.recent.collectAsState()

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000 - now % 60_000 + 50)
        }
    }

    val offline = connection == ConnectionState.OFFLINE || connection == ConnectionState.STOPPED
    val broadcast = active.broadcast
    val alertActive = Standby.isAlert(broadcast)
    LaunchedEffect(alertActive) {
        if (duringAlertOnly && !alertActive) {
            onClose("alert over")
        }
    }
    val scheme = when {
        offline -> Schemes.gray
        broadcast.isStandby -> Schemes.default
        else -> Schemes.of(broadcast.colorscheme)
    }
    val time = SimpleDateFormat("HH:mm", Locale.US)
    val clock = SimpleDateFormat(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm", Locale.US).format(Date(now))
    val level = AlertLevel.parse(levelText)
    val stale = if (offline) 0.45f else 1f

    val threshold = with(LocalDensity.current) { 120.dp.toPx() }
    var dragY by remember { mutableFloatStateOf(0f) }

    Column(
        Modifier
            .fillMaxSize()
            .background(scheme.bg.color)
            .pointerInput(Unit) { detectTapGestures(onTap = { onClose("tapped") }) }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = { if (dragY < -threshold) onClose("swiped away") else dragY = 0f },
                    onDragCancel = { dragY = 0f },
                ) { _, amount -> dragY = (dragY + amount).coerceAtMost(0f) }
            }
            .offset { IntOffset(0, dragY.roundToInt()) }
            .alpha((1f + dragY / (threshold * 3)).coerceIn(0.2f, 1f))
            .safeDrawingPadding()
            .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("[BEACON]", color = scheme.title.color, fontFamily = BeaconFonts.profont, fontSize = 22.sp)
            when (connection) {
                ConnectionState.ONLINE -> Pill("● ONLINE", Schemes.GREEN.color)
                ConnectionState.CONNECTING -> Pill("○ CONNECTING", scheme.alt.color)
                ConnectionState.OFFLINE, ConnectionState.STOPPED -> Pill("✘ OFFLINE", Schemes.RED.color)
            }
        }
        Text(
            clock,
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            color = scheme.title.color,
            fontFamily = BeaconFonts.profont,
            fontSize = 96.sp,
            lineHeight = 96.sp,
            letterSpacing = (-2).sp,
            textAlign = TextAlign.Center,
        )
        if (icDate.isNotEmpty()) {
            Text(
                icDate,
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                color = scheme.alt.color,
                fontFamily = BeaconFonts.profont,
                fontSize = 13.sp,
                letterSpacing = 2.sp,
                textAlign = TextAlign.Center,
            )
        }
        SoundModeSign(Modifier.align(Alignment.CenterHorizontally))

        if (offline) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).background(Schemes.RED.color.copy(alpha = 0.12f))) {
                Box(Modifier.width(3.dp).fillMaxHeight().background(Schemes.RED.color))
                Text(
                    if (since > 0) stringResource(R.string.standby_offline, time.format(Date(since))) else stringResource(R.string.standby_offline_unknown),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    color = Color(0xFFFFD6D2),
                    fontFamily = BeaconFonts.titillium,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                )
            }
        }

        val levelHeader = if (offline && since > 0) stringResource(R.string.standby_level_at, time.format(Date(since))) else "Alert level"
        Panel(scheme, levelHeader, Modifier.fillMaxWidth().alpha(stale)) {
            if (levelText.isEmpty()) {
                Text("Waiting for Beacon", color = Schemes.MUTED.color, fontFamily = BeaconFonts.titillium, fontSize = 15.sp)
            } else {
                val levelColor = if (offline) Schemes.TEXT else Schemes.tone(level.tone, scheme)
                Text(level.name, color = levelColor.color, fontFamily = BeaconFonts.titillium, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 32.sp)
                if (level.detail.isNotEmpty()) {
                    Text(level.detail, color = Schemes.MUTED.color, fontFamily = BeaconFonts.titillium, fontSize = 13.sp)
                }
            }
        }

        if (!offline || !broadcast.isStandby) {
            val activeHeader = if (!broadcast.isStandby && broadcast.receivedAt > 0) {
                stringResource(R.string.standby_active_since, time.format(Date(broadcast.receivedAt)))
            } else {
                "Active broadcast"
            }
            Panel(scheme, activeHeader, Modifier.fillMaxWidth().alpha(stale)) {
                if (broadcast.isStandby) {
                    Text("Nothing active", color = Schemes.MUTED.color, fontFamily = BeaconFonts.titillium, fontSize = 13.sp)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(broadcast.title, color = Schemes.TEXT.color, fontFamily = BeaconFonts.titillium, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                        PriorityBadge(broadcast.priority)
                    }
                    if (active.text.isNotEmpty()) {
                        Text(
                            pageText(active.text, scheme.alt.color),
                            modifier = Modifier.padding(top = 4.dp),
                            color = Schemes.TEXT.color,
                            fontFamily = BeaconFonts.titillium,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).alpha(stale), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatusTile(scheme, "Portal", portalStatusText(portal), Modifier.weight(1f).fillMaxHeight())
            StatusTile(scheme, "Canopy", canopyStatusText(canopy), Modifier.weight(1f).fillMaxHeight())
        }

        if (recent.isNotEmpty()) {
            Panel(scheme, "Last broadcasts", Modifier.fillMaxWidth().wrapContentHeight().alpha(stale)) {
                recent.take(3).forEachIndexed { index, item ->
                    if (index > 0) {
                        HorizontalDivider(color = Color.White.copy(alpha = 0.07f))
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (item.receivedAt > 0) time.format(Date(item.receivedAt)) else "--:--", color = Schemes.MUTED.color, fontFamily = BeaconFonts.profont, fontSize = 11.sp)
                        Text(item.title, modifier = Modifier.weight(1f), color = Schemes.TEXT.color, fontFamily = BeaconFonts.titillium, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        PriorityBadge(item.priority)
                    }
                }
            }
        }

        Spacer(Modifier.weight(1f))
        Text("︿", modifier = Modifier.fillMaxWidth(), color = scheme.title.color, fontSize = 16.sp, textAlign = TextAlign.Center)
        Text(
            stringResource(R.string.standby_swipe),
            modifier = Modifier.fillMaxWidth().padding(top = 0.dp),
            color = Schemes.MUTED.color,
            fontFamily = BeaconFonts.titillium,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
        )
    }
}
