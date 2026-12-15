package nl.eosfrontier.beacon

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * How Beacon alerts on this phone, picked with the speaker button on the home screen: for a mission,
 * outside the bastion, or a meeting while someone tests Beacon. Alerts always still show and reach
 * the band; only the phone's own sound and vibration change.
 *
 * @property label The name in the speaker button's menu.
 * @property sign The amber sign on the home screen, standby screen and widget while not [ON].
 * @property explanation What still happens, for the bar on the home screen.
 * @property alertNote The line on the alert screen.
 */
enum class SoundMode(val label: String, val sign: String, val explanation: String, val alertNote: String) {
    /** Beacon's sounds, and vibration. */
    ON("Sound and vibration", "", "", ""),

    /** No sounds; the alert notifications still vibrate. */
    VIBRATE(
        "Vibration only",
        "VIBRATION ONLY",
        "No Beacon sounds. Alerts still show, vibrate and buzz the band.",
        "Vibration only: this alert made no sound",
    ),

    /** No sound and no vibration: alerts and level changes go to notification channels that don't vibrate. */
    OFF(
        "Off: no sound, no vibration",
        "SOUNDS OFF",
        "No sound or vibration. Alerts still show and buzz the band.",
        "Sounds off: this alert was silent",
    ),
    ;

    /** Whether Beacon plays its sounds. */
    val playsSound: Boolean get() = this == ON

    /** Whether alert and alert-level notifications vibrate. */
    val vibrates: Boolean get() = this != OFF
}

/** Changes the [SoundMode]: kept in [Prefs], live in [BeaconState], and shown on every surface. */
object Sound {
    /** Sets [mode]; stops a sound that is playing when the new mode has none. Call on the main thread. */
    fun set(context: Context, mode: SoundMode) {
        val app = context.applicationContext
        Prefs(app).soundMode = mode
        BeaconState.soundMode.value = mode
        if (!mode.playsSound) {
            AlertSound.stop()
        }
        AppLog.log("sound", "mode: ${mode.label}")
        AlertDispatcher.refreshSurfaces(app)
    }
}

/** The speaker button for the home screen's top bar; a tap opens a menu with the three modes. */
@Composable
fun SoundModeButton(scheme: Scheme) {
    val context = LocalContext.current
    val mode by BeaconState.soundMode.collectAsState()
    var open by remember { mutableStateOf(false) }
    val amber = Schemes.AMBER.color
    val fill = if (mode == SoundMode.OFF) amber else Color.Transparent
    val outline = if (mode == SoundMode.ON) scheme.title.color.copy(alpha = 0.5f) else amber
    val icon = when (mode) {
        SoundMode.ON -> scheme.title.color
        SoundMode.VIBRATE -> amber
        SoundMode.OFF -> Color(0xFF241500)
    }
    Box {
        Box(
            Modifier
                .size(width = 40.dp, height = 30.dp)
                .background(fill)
                .border(1.dp, outline)
                .clickable { open = true },
            contentAlignment = Alignment.Center,
        ) {
            SoundIcon(mode, icon, 20.dp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = scheme.blocksMedium.color) {
            SoundMode.entries.forEach { option ->
                val color = if (option == mode) scheme.title.color else Schemes.TEXT.color
                DropdownMenuItem(
                    text = { Text(option.label, color = color, fontFamily = BeaconFonts.titillium, fontSize = 15.sp) },
                    leadingIcon = { SoundIcon(option, color, 20.dp) },
                    onClick = {
                        open = false
                        if (option != mode) {
                            Sound.set(context, option)
                        }
                    },
                )
            }
        }
    }
}

/** The bar under the IC date on the home screen while the mode isn't [SoundMode.ON]. */
@Composable
fun SoundModeBar() {
    val mode by BeaconState.soundMode.collectAsState()
    if (mode == SoundMode.ON) {
        return
    }
    val amber = Schemes.AMBER.color
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).background(amber.copy(alpha = 0.14f))) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(amber))
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SoundIcon(mode, amber, 16.dp)
            Column {
                Text(mode.sign, color = amber, fontFamily = BeaconFonts.profont, fontSize = 12.sp, letterSpacing = 1.sp)
                Text(
                    "${mode.explanation} Tap the speaker to change.",
                    color = Color(0xFFFFE2B8),
                    fontFamily = BeaconFonts.titillium,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }
        }
    }
}

/** The amber sign for the standby screen while the mode isn't [SoundMode.ON]. */
@Composable
fun SoundModeSign(modifier: Modifier = Modifier) {
    val mode by BeaconState.soundMode.collectAsState()
    if (mode == SoundMode.ON) {
        return
    }
    val amber = Schemes.AMBER.color
    Row(
        modifier.border(1.dp, amber).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SoundIcon(mode, amber, 15.dp)
        Text(mode.sign, color = amber, fontFamily = BeaconFonts.profont, fontSize = 14.sp, letterSpacing = 1.sp)
    }
}

/** A speaker with waves (on), a phone shaking (vibration only), or a speaker crossed out (off). */
@Composable
fun SoundIcon(mode: SoundMode, color: Color, size: Dp) {
    Canvas(Modifier.size(size)) {
        val u = this.size.width / 24f
        val line = Stroke(width = 2f * u, cap = StrokeCap.Round)
        if (mode == SoundMode.VIBRATE) {
            drawRoundRect(color, Offset(8f * u, 4f * u), Size(8f * u, 16f * u), CornerRadius(1.5f * u), style = line)
            for ((x, side) in listOf(4f to -1f, 20f to 1f)) {
                val zigzag = Path().apply {
                    moveTo(x * u, 8f * u)
                    lineTo((x + side * 1.5f) * u, 10f * u)
                    lineTo(x * u, 12f * u)
                    lineTo((x + side * 1.5f) * u, 14f * u)
                    lineTo(x * u, 16f * u)
                }
                drawPath(zigzag, color, style = line)
            }
            return@Canvas
        }
        val speaker = Path().apply {
            moveTo(3f * u, 9f * u)
            lineTo(7f * u, 9f * u)
            lineTo(12f * u, 5f * u)
            lineTo(12f * u, 19f * u)
            lineTo(7f * u, 15f * u)
            lineTo(3f * u, 15f * u)
            close()
        }
        drawPath(speaker, color)
        if (mode == SoundMode.ON) {
            drawArc(color, -50f, 100f, false, Offset(11f * u, 8.5f * u), Size(7f * u, 7f * u), style = line)
            drawArc(color, -55f, 110f, false, Offset(10f * u, 5f * u), Size(12f * u, 14f * u), style = line)
        } else {
            drawLine(color, Offset(16f * u, 9f * u), Offset(22f * u, 15f * u), strokeWidth = 2f * u, cap = StrokeCap.Round)
            drawLine(color, Offset(22f * u, 9f * u), Offset(16f * u, 15f * u), strokeWidth = 2f * u, cap = StrokeCap.Round)
        }
    }
}
