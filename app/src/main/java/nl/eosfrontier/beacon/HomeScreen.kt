package nl.eosfrontier.beacon

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What the big screens tell you, on the phone: the IC date, the alert level, the active broadcast with
 * its own text, portal and canopy status, the last broadcasts, connected devices and the connection.
 * It takes the active broadcast's colour scheme, like the screens.
 */
@Composable
fun HomeScreen(serverUrl: String, onOpenSetup: () -> Unit) {
    val connection by BeaconState.connection.collectAsState()
    val since by BeaconState.connectionSince.collectAsState()
    val problem by BeaconState.connectionProblem.collectAsState()
    val levelText by BeaconState.alertLevel.collectAsState()
    val portal by BeaconState.portalStatus.collectAsState()
    val canopy by BeaconState.canopyStatus.collectAsState()
    val devices by BeaconState.connectedDevices.collectAsState()
    val icDate by BeaconState.icDate.collectAsState()
    val active by BeaconState.active.collectAsState()
    val recent by BeaconState.recent.collectAsState()

    val broadcast = active.broadcast
    val scheme = if (broadcast.isStandby) Schemes.default else Schemes.of(broadcast.colorscheme)
    val time = SimpleDateFormat("HH:mm", Locale.US)
    val level = AlertLevel.parse(levelText)
    val context = LocalContext.current
    LaunchedEffect(Unit) { UpdateCheck.checkIfDue(context) }

    Column(
        Modifier
            .fillMaxSize()
            .background(scheme.bg.color)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("[BEACON]", color = scheme.title.color, fontFamily = BeaconFonts.profont, fontSize = 22.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SoundModeButton(scheme)
                when (connection) {
                    ConnectionState.ONLINE -> Pill("● ONLINE", Schemes.GREEN.color)
                    ConnectionState.CONNECTING -> Pill("○ CONNECTING", scheme.alt.color)
                    ConnectionState.OFFLINE, ConnectionState.STOPPED -> Pill("○ OFFLINE", Schemes.RED.color)
                }
            }
        }
        if (icDate.isNotEmpty()) {
            Text(icDate, modifier = Modifier.padding(top = 0.dp), color = Schemes.MUTED.color, fontFamily = BeaconFonts.profont, fontSize = 11.sp, letterSpacing = 1.sp)
        }
        SoundModeBar()
        BeaconChangedBanner()
        UpdateBanner(scheme)

        Panel(scheme, "Alert level", Modifier.fillMaxWidth()) {
            if (levelText.isEmpty()) {
                Text("Waiting for Beacon", color = Schemes.MUTED.color, fontFamily = BeaconFonts.titillium, fontSize = 15.sp)
            } else {
                Text(level.name, color = Schemes.tone(level.tone, scheme).color, fontFamily = BeaconFonts.titillium, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 32.sp)
                if (level.detail.isNotEmpty()) {
                    Text(level.detail, color = Schemes.MUTED.color, fontFamily = BeaconFonts.titillium, fontSize = 13.sp)
                }
            }
        }

        Panel(scheme, "Active broadcast", Modifier.fillMaxWidth()) {
            if (broadcast.isStandby) {
                Text("Standby", color = Schemes.TEXT.color, fontFamily = BeaconFonts.titillium, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text("Nothing active", color = Schemes.MUTED.color, fontFamily = BeaconFonts.titillium, fontSize = 13.sp)
            } else {
                Text(broadcast.title, color = Schemes.TEXT.color, fontFamily = BeaconFonts.titillium, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                if (active.text.isNotEmpty()) {
                    Text(
                        pageText(active.text, scheme.alt.color),
                        modifier = Modifier.padding(top = 4.dp),
                        color = Schemes.TEXT.color,
                        fontFamily = BeaconFonts.titillium,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    )
                }
                val since2 = if (broadcast.receivedAt > 0) " · since ${time.format(Date(broadcast.receivedAt))}" else ""
                Text("Priority ${broadcast.priority}$since2", modifier = Modifier.padding(top = 4.dp), color = Schemes.MUTED.color, fontFamily = BeaconFonts.titillium, fontSize = 12.sp)
            }
        }

        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatusTile(scheme, "Portal", portalStatusText(portal), Modifier.weight(1f).fillMaxHeight())
            StatusTile(scheme, "Canopy", canopyStatusText(canopy), Modifier.weight(1f).fillMaxHeight())
        }

        Panel(scheme, "Last broadcasts", Modifier.fillMaxWidth()) {
            if (recent.isEmpty()) {
                Text("None yet", color = Schemes.MUTED.color, fontFamily = BeaconFonts.titillium, fontSize = 13.sp)
            }
            recent.forEachIndexed { index, item ->
                if (index > 0) {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.07f))
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (item.receivedAt > 0) time.format(Date(item.receivedAt)) else "--:--", color = Schemes.MUTED.color, fontFamily = BeaconFonts.profont, fontSize = 11.sp)
                    Text(item.title, modifier = Modifier.weight(1f), color = Schemes.TEXT.color, fontFamily = BeaconFonts.titillium, fontSize = 13.sp)
                    PriorityBadge(item.priority)
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(serverUrl.substringAfter("://"), color = Schemes.MUTED.color, fontFamily = BeaconFonts.titillium, fontSize = 12.sp)
                val connectionLine = when (connection) {
                    ConnectionState.ONLINE -> listOf(if (devices > 0) "$devices devices connected" else "", "online since ${time.format(Date(since))}")
                    ConnectionState.CONNECTING -> listOf("connecting…")
                    else -> listOf(if (since > 0) "offline since ${time.format(Date(since))}" else "offline", problem)
                }.filter { it.isNotBlank() }.joinToString(" · ")
                Text(connectionLine, color = Schemes.MUTED.color, fontFamily = BeaconFonts.titillium, fontSize = 12.sp)
            }
            Box(
                Modifier
                    .size(40.dp)
                    .border(1.dp, scheme.title.color.copy(alpha = 0.5f))
                    .clickable(onClick = onOpenSetup),
                contentAlignment = Alignment.Center,
            ) {
                Text("⚙", color = scheme.title.color, fontSize = 18.sp)
            }
        }
    }
}

/**
 * The bar under the IC date while Beacon sends something the app doesn't understand ([BeaconCheck]).
 * It has no ✕: it goes away by itself once Beacon's data matches again.
 */
@Composable
private fun BeaconChangedBanner() {
    val problems by BeaconState.beaconProblems.collectAsState()
    if (problems.isEmpty()) {
        return
    }
    val more = if (problems.size > 1) " (and ${problems.size - 1} more, see the log)" else ""
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(Schemes.RED.color.copy(alpha = 0.14f)),
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(Schemes.RED.color))
        Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text("BEACON CHANGED", color = Schemes.RED.color, fontFamily = BeaconFonts.profont, fontSize = 12.sp, letterSpacing = 1.sp)
            Text(
                "This app doesn't fully understand this Beacon: ${problems.first()}$more. Alerts may be missed or wrong until the app is updated.",
                color = Schemes.TEXT.color,
                fontFamily = BeaconFonts.titillium,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
        }
    }
}

/**
 * A page's text as one paragraph. A short first line in capitals ("KITCHEN NOTICE") is the page's
 * heading: shown in the scheme's accent colour, as the screens do.
 */
internal fun pageText(lines: List<String>, accent: Color) = buildAnnotatedString {
    val first = lines.first()
    val heading = lines.size > 1 && first.length <= 40 && first == first.uppercase(Locale.US)
    if (heading) {
        withStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)) {
            append(first)
        }
        append("  ")
        append(lines.drop(1).joinToString(" "))
    } else {
        append(lines.joinToString(" "))
    }
}

@Composable
internal fun StatusTile(scheme: Scheme, header: String, status: StatusText, modifier: Modifier) {
    Panel(scheme, header, modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (status.ok) "✔" else "▲", color = (if (status.ok) Schemes.GREEN else scheme.alt).color, fontSize = 14.sp)
            Text(stringResource(status.title), color = Schemes.TEXT.color, fontFamily = BeaconFonts.titillium, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
        val detail = stringResource(status.detail)
        if (detail.isNotEmpty()) {
            Text(detail, color = Schemes.MUTED.color, fontFamily = BeaconFonts.titillium, fontSize = 13.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
internal fun PriorityBadge(priority: Int) {
    val (background, text) = when {
        priority >= 8 -> Color(0xFFBC0000) to Color.White
        priority >= 3 -> Color(0xFF0B5E66) to Color.White
        else -> Color(0xFF333333) to Color(0xFFCCCCCC)
    }
    Text(
        "P$priority",
        modifier = Modifier.background(background).padding(horizontal = 5.dp, vertical = 1.dp),
        color = text,
        fontFamily = BeaconFonts.profont,
        fontSize = 10.sp,
    )
}
