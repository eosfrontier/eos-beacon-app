package nl.eosfrontier.beacon

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay

/**
 * The alert that takes over the screen, also over the lock screen (without unlocking the phone).
 *
 * Android opens it through the alert notification's full-screen intent. It follows [BeaconState]:
 * a newer alert replaces what it shows, and All clear closes it. Dismiss closes it on this phone only;
 * the alert stays on the home screen and the widget until All clear. Home closes it the same way, so
 * the next alert opens a fresh one. Sound is played by [AlertSound], not here, so it also plays when
 * Android shows a heads-up notification instead. When Android misses the full-screen launch,
 * [AlertScreenCheck] opens it.
 */
class AlertActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        instances.incrementAndGet()
        showOverLockScreen()
        render(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        render(intent)
    }

    override fun onResume() {
        super.onResume()
        shownAt = SystemClock.elapsedRealtime()
    }

    // Home on the alert screen: Android keeps it behind the lock screen or the next app, where nobody
    // sees it, the standby screen stays away for it and the next alert reuses it. Close it instead.
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!isFinishing) {
            AppLog.log("alert", "left with Home: alert screen closed")
            finish()
        }
    }

    private fun showOverLockScreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun render(intent: Intent) {
        val test = intent.getBooleanExtra(EXTRA_TEST, false)
        val testAlert = if (test) AlertDispatcher.testBroadcast(Prefs(this).fullScreenFrom) else null
        if (testAlert == null && BeaconState.active.value.broadcast.isStandby) {
            AppLog.log("alert", "alert screen opened with nothing active; closing")
            finish()
            return
        }
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        AppLog.log("alert", "alert screen shown (phone locked: $locked, test: $test)")
        setContent {
            val active by BeaconState.active.collectAsState()
            val level by BeaconState.alertLevel.collectAsState()
            val shown = testAlert ?: active
            if (testAlert == null) {
                LaunchedEffect(active.broadcast.isStandby) {
                    if (active.broadcast.isStandby) {
                        AppLog.log("alert", "all clear: alert screen closed")
                        finish()
                    }
                }
            }
            if (!shown.broadcast.isStandby) {
                AlertScreen(
                    alert = shown,
                    level = level,
                    onSilence = {
                        AlertSound.stop()
                        AppLog.log("alert", "silenced")
                    },
                    onDismiss = {
                        AlertSound.stop()
                        Notifications.cancelAlert(this, test)
                        AppLog.log("alert", "dismissed on this phone")
                        finish()
                    },
                )
            }
        }
    }

    override fun onDestroy() {
        instances.decrementAndGet()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_TEST = "test"

        /** Alert screens that exist: two for a moment when a fresh one replaces the old one. */
        private val instances = AtomicInteger()

        /** Whether an alert screen exists (also behind the screen being off), so the standby screen stays out of its way. */
        val isOpen: Boolean
            get() = instances.get() > 0

        /** When an alert screen last came to the front ([SystemClock.elapsedRealtime]), 0 for never. */
        @Volatile
        var shownAt = 0L
            private set

        /** Opens the alert screen for what is active, or for the local [test] alert. */
        fun intent(context: Context, test: Boolean): Intent =
            Intent(context, AlertActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_TEST, test)
    }
}

/** The word above the title, as the big screens use them (a resource: see `res/values/strings.xml`). */
@StringRes
private fun labelFor(broadcast: Broadcast): Int = when (broadcast.colorscheme.lowercase()) {
    "attack" -> R.string.label_attack
    "hazard", "psyhazard" -> R.string.label_hazard
    else -> if (broadcast.priority >= 3) R.string.label_alert else R.string.label_notice
}

@Composable
private fun AlertScreen(alert: ActiveBroadcast, level: String, onSilence: () -> Unit, onDismiss: () -> Unit) {
    val broadcast = alert.broadcast
    val scheme = Schemes.of(broadcast.colorscheme)
    val time = SimpleDateFormat("HH:mm", Locale.US)
    var blinkOn by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(600)
            blinkOn = !blinkOn
        }
    }
    val levelName = AlertLevel.parse(level).name
    val soundMode by BeaconState.soundMode.collectAsState()
    val until = if (broadcast.durationMs > 0 && broadcast.receivedAt > 0) {
        "Active until about ${time.format(Date(broadcast.receivedAt + broadcast.durationMs))}"
    } else {
        "Active until Beacon sends All clear"
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(scheme.bg.color)
            .border(4.dp, scheme.border.color),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 22.dp),
        ) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("[BEACON]", color = scheme.title.color, fontFamily = BeaconFonts.profont, fontSize = 22.sp)
                    Pill("PRIORITY ${broadcast.priority}", scheme.title.color)
                }
                Spacer(Modifier.height(34.dp))
                Text(
                    stringResource(labelFor(broadcast)),
                    modifier = Modifier.alpha(if (blinkOn) 1f else 0f),
                    color = scheme.title.color,
                    fontFamily = BeaconFonts.profont,
                    fontSize = 20.sp,
                    letterSpacing = 3.sp,
                )
                Text(
                    broadcast.title.uppercase(Locale.US),
                    modifier = Modifier.padding(top = 8.dp, bottom = 18.dp),
                    color = Schemes.TEXT.color,
                    fontFamily = BeaconFonts.titillium,
                    fontWeight = FontWeight.Bold,
                    fontSize = 40.sp,
                    lineHeight = 41.sp,
                )
                if (alert.text.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).background(scheme.blocks.color)) {
                        Box(Modifier.width(3.dp).fillMaxHeight().background(scheme.border.color))
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            alert.text.forEach { line ->
                                Text(line, color = Schemes.TEXT.color, fontFamily = BeaconFonts.titillium, fontSize = 15.sp, lineHeight = 22.sp)
                            }
                        }
                    }
                }
                Text(
                    buildString {
                        if (broadcast.receivedAt > 0) {
                            append("Received ").append(time.format(Date(broadcast.receivedAt)))
                        }
                        if (levelName.isNotBlank()) {
                            if (isNotEmpty()) append(" · ")
                            append("Alert level: ").append(levelName)
                        }
                        append('\n').append(until)
                    },
                    modifier = Modifier.padding(top = 14.dp),
                    color = Schemes.MUTED.color,
                    fontFamily = BeaconFonts.titillium,
                    fontSize = 13.sp,
                    lineHeight = 21.sp,
                )
                if (soundMode != SoundMode.ON) {
                    Text(soundMode.alertNote, color = Schemes.AMBER.color, fontFamily = BeaconFonts.titillium, fontSize = 13.sp, lineHeight = 21.sp)
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BeaconButton("Silence", scheme, filled = false, modifier = Modifier.weight(1f), onClick = onSilence)
                BeaconButton("Dismiss", scheme, filled = true, modifier = Modifier.weight(1f), onClick = onDismiss)
            }
        }
    }
}
