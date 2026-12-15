package nl.eosfrontier.beacon

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.widget.RemoteViews
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The Beacon widget, for the home screen and (through Samsung's editor or LockStar) the lock screen. */
class BeaconWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        BeaconWidget.updateAll(context)
    }
}

/**
 * Fills every placed widget: the alert level, or the active alert in that alert's colours.
 *
 * - Nothing active: "Code Green" / "All clear · nothing active".
 * - An alert: "BOMB ALERT" / "Priority 8 · since 17:06 · Code Green".
 */
object BeaconWidget {
    /** Redraws all Beacon widgets. Does nothing when none are placed. */
    fun updateAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, BeaconWidgetProvider::class.java))
        if (ids.isEmpty()) {
            return
        }
        val active = BeaconState.active.value.broadcast
        val level = AlertLevel.parse(BeaconState.alertLevel.value)
        val scheme = if (active.isStandby) Schemes.default else Schemes.of(active.colorscheme)
        val (big, bigColor, line) = if (active.isStandby) {
            Triple(
                level.name.ifBlank { context.getString(R.string.widget_waiting) },
                Schemes.tone(level.tone, scheme),
                listOf(level.detail, "nothing active").filter { it.isNotBlank() }.joinToString(" · "),
            )
        } else {
            val since = if (active.receivedAt > 0) "since " + SimpleDateFormat("HH:mm", Locale.US).format(Date(active.receivedAt)) else ""
            Triple(
                active.title.uppercase(Locale.US),
                scheme.alt,
                listOf("Priority ${active.priority}", since, level.name).filter { it.isNotBlank() }.joinToString(" · "),
            )
        }
        val (connection, connectionColor) = when (BeaconState.connection.value) {
            ConnectionState.ONLINE -> "● CONNECTED" to Schemes.GREEN
            ConnectionState.CONNECTING -> "○ CONNECTING" to scheme.alt
            ConnectionState.OFFLINE -> "○ OFFLINE" to Schemes.RED
            ConnectionState.STOPPED -> "○ NOT RUNNING" to Schemes.RED
        }
        val openApp = PendingIntent.getActivity(
            context,
            10,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val views = RemoteViews(context.packageName, R.layout.beacon_widget).apply {
            setInt(R.id.widget_root, "setBackgroundResource", scheme.widgetBackground)
            setTextColor(R.id.widget_brand, scheme.title)
            setTextViewText(R.id.widget_connection, withSoundSign(connection, connectionColor))
            setTextColor(R.id.widget_connection, connectionColor)
            setTextViewText(R.id.widget_level, big)
            setTextColor(R.id.widget_level, bigColor)
            setTextViewText(R.id.widget_line, line)
            setOnClickPendingIntent(R.id.widget_root, openApp)
        }
        manager.updateAppWidget(ids, views)
    }

    /** "SOUNDS OFF · ● CONNECTED", the sign in amber, while the [SoundMode] isn't on; else [connection]. */
    private fun withSoundSign(connection: String, connectionColor: Int): CharSequence {
        val mode = BeaconState.soundMode.value
        if (mode == SoundMode.ON) {
            return connection
        }
        return SpannableStringBuilder()
            .append(mode.sign, ForegroundColorSpan(Schemes.AMBER), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            .append(" · ", ForegroundColorSpan(connectionColor), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            .append(connection, ForegroundColorSpan(connectionColor), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}
