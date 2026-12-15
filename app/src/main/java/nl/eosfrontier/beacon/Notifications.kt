package nl.eosfrontier.beacon

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Notification channels and builders. Every channel is silent: the app plays Beacon's own clip
 * itself ([AlertSound]), so the sound matches the big screens and follows the silent-mode setting.
 * A channel's vibration can't change once it exists, so [SoundMode.OFF] uses a still copy of the
 * alerts and alert-level channels.
 * The band shows what Gadgetbridge forwards: a notification's title, then its text.
 */
object Notifications {
    private const val CHANNEL_STATUS = "status"
    private const val CHANNEL_ALERTS = "alerts"
    private const val CHANNEL_REMINDERS = "reminders"
    private const val CHANNEL_LEVEL = "level"
    private const val CHANNEL_ALERTS_STILL = "alerts_still"
    private const val CHANNEL_LEVEL_STILL = "level_still"

    const val ID_STATUS = 1
    private const val ID_ALERT = 2
    private const val ID_REMINDER = 3
    private const val ID_LEVEL = 4
    private const val ID_TEST = 5

    private val vibration = longArrayOf(0, 600, 300, 600, 300, 600)

    /** Creates the channels. Safe to call again. */
    fun createChannels(context: Context) {
        val status = NotificationChannel(CHANNEL_STATUS, "Connection status", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Always there while the app is connected: alert level and what is active. Silent."
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
        }
        val alerts = NotificationChannel(CHANNEL_ALERTS, "Alerts (priority 3 and up)", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Beacon broadcasts of priority 3 and up. The app plays Beacon's own sound."
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(null, null)
            enableVibration(true)
            vibrationPattern = vibration
        }
        val reminders = NotificationChannel(CHANNEL_REMINDERS, "Reminders (priority 1–2)", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Reminders and announcements, such as hydration and lunch."
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(null, null)
        }
        val level = NotificationChannel(CHANNEL_LEVEL, "Alert level changes", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "When Beacon's alert level changes, e.g. to Code Red."
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(null, null)
            enableVibration(true)
        }
        val alertsStill = NotificationChannel(CHANNEL_ALERTS_STILL, "Alerts, sounds off", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Alerts while Beacon's sounds are off: no sound and no vibration."
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(null, null)
            enableVibration(false)
        }
        val levelStill = NotificationChannel(CHANNEL_LEVEL_STILL, "Alert level changes, sounds off", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Alert level changes while Beacon's sounds are off: no sound and no vibration."
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(null, null)
            enableVibration(false)
        }
        manager(context).createNotificationChannels(listOf(status, alerts, reminders, level, alertsStill, levelStill))
    }

    /** The foreground-service notification: alert level, what is active, and the connection. */
    fun status(context: Context): Notification {
        val level = BeaconState.alertLevel.value.replace(" - ", " · ").ifBlank { "Beacon" }
        val active = BeaconState.active.value.broadcast
        val sound = BeaconState.soundMode.value
        val text = buildString {
            append(connectionLine())
            if (!active.isStandby) {
                append(" · ").append(active.title)
            }
            if (sound != SoundMode.ON) {
                append(" · ").append(sound.sign.lowercase(Locale.US).replaceFirstChar { it.uppercase() })
            }
        }
        return NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_stat_beacon)
            .setContentTitle(level)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openApp(context))
            .build()
    }

    /** Re-posts the status notification, while the service runs. */
    fun updateStatus(context: Context) {
        if (canNotify(context) && BeaconState.connection.value != ConnectionState.STOPPED) {
            manager(context).notify(ID_STATUS, status(context))
        }
    }

    /**
     * Posts an alert. With [fullScreen], Android shows [AlertActivity] over the lock screen when the
     * phone is locked, and a heads-up notification when it is in use. A [test] alert uses its own id.
     */
    fun alert(context: Context, alert: ActiveBroadcast, fullScreen: Boolean, test: Boolean = false) {
        if (!canNotify(context)) {
            AppLog.log("notify", "no notification permission: alert '${alert.broadcast.title}' not shown")
            return
        }
        val id = if (test) ID_TEST else ID_ALERT
        val openAlert = PendingIntent.getActivity(
            context,
            id,
            AlertActivity.intent(context, test),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = alert.text.joinToString(" ").ifBlank { "Priority ${alert.broadcast.priority}" }
        val channel = if (BeaconState.soundMode.value.vibrates) CHANNEL_ALERTS else CHANNEL_ALERTS_STILL
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_beacon)
            .setColor(Schemes.of(alert.broadcast.colorscheme).border)
            .setContentTitle(alert.broadcast.title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(if (fullScreen) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openAlert)
            .setAutoCancel(true)
        if (fullScreen) {
            builder.setFullScreenIntent(openAlert, true)
        }
        manager(context).notify(id, builder.build())
        AppLog.log("notify", "alert '${alert.broadcast.title}' posted (full screen: $fullScreen, allowed: ${canUseFullScreenIntent(context)})")
    }

    /** Posts a priority 1–2 broadcast (reminder or announcement). */
    fun reminder(context: Context, reminder: ActiveBroadcast) {
        if (!canNotify(context)) {
            return
        }
        val text = reminder.text.joinToString(" ")
        val notification = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_beacon)
            .setContentTitle(reminder.broadcast.title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build()
        manager(context).notify(ID_REMINDER, notification)
    }

    /** Posts an alert-level change, e.g. to "Code Red - Immediate Threat. Weapons ready." */
    fun level(context: Context, level: String) {
        if (!canNotify(context)) {
            return
        }
        val parsed = AlertLevel.parse(level)
        val channel = if (BeaconState.soundMode.value.vibrates) CHANNEL_LEVEL else CHANNEL_LEVEL_STILL
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_beacon)
            .setContentTitle("Alert level: ${parsed.name}")
            .setContentText(parsed.detail)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build()
        manager(context).notify(ID_LEVEL, notification)
    }

    /** Removes the alert notification (All clear, or Dismiss). */
    fun cancelAlert(context: Context, test: Boolean = false) {
        manager(context).cancel(if (test) ID_TEST else ID_ALERT)
    }

    /** Whether full-screen alerts are allowed (special app access since Android 14). */
    fun canUseFullScreenIntent(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            manager(context).canUseFullScreenIntent()
        } else {
            true
        }

    /** Whether the notification permission is granted. */
    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /**
     * "Online since 09:02", "Offline since 12:01 · reconnecting", for the status line. When Beacon sent
     * something the app doesn't understand ([BeaconCheck]), it adds "Beacon changed: update the app".
     */
    fun connectionLine(): String {
        val since = BeaconState.connectionSince.value
        val time = if (since > 0) " since " + SimpleDateFormat("HH:mm", Locale.US).format(Date(since)) else ""
        val problem = BeaconState.connectionProblem.value
        val line = when (BeaconState.connection.value) {
            ConnectionState.ONLINE -> "Online$time"
            ConnectionState.CONNECTING -> "Connecting…"
            ConnectionState.OFFLINE -> "Offline$time" + if (problem.isNotEmpty()) " · $problem" else ""
            ConnectionState.STOPPED -> "Not connected" + if (problem.isNotEmpty()) " · $problem" else ""
        }
        return if (BeaconState.beaconProblems.value.isEmpty()) line else "$line · Beacon changed: update the app"
    }

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun manager(context: Context): NotificationManager =
        context.getSystemService(NotificationManager::class.java)
}
