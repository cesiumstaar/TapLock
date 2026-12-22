package app.taplock.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.taplock.R
import app.taplock.data.AppData
import app.taplock.ui.MainActivity

/** The ongoing "TapLock is on" notification. */
object Notifications {
    private const val CHANNEL_ID = "sessions"
    private const val NOTIFICATION_ID = 1
    private var lastSignature: String? = null

    fun createChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL_ID, "Active sessions", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shows while TapLock is blocking apps"
            setShowBadge(false)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun sync(context: Context, data: AppData) {
        val active = data.sessions.mapNotNull { s -> data.profile(s.profileId)?.let { it to s } }
        val signature = active.joinToString("|") { (p, s) -> "${p.id}:${p.name}:${s.endsAt}:${s.onBreak}" }
        if (signature == lastSignature) return
        lastSignature = signature
        val nm = NotificationManagerCompat.from(context)
        if (active.isEmpty()) {
            nm.cancel(NOTIFICATION_ID)
            return
        }
        if (!canPost(context)) return

        val names = active.joinToString(", ") { it.first.name }
        val onBreak = active.all { it.second.onBreak }
        val soonestEnd = active.mapNotNull { it.second.endsAt }.minOrNull()
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_lock)
            .setContentTitle(if (onBreak) "On a break" else "TapLock is on")
            .setContentText(names)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(open)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
        if (soonestEnd != null && soonestEnd > System.currentTimeMillis()) {
            builder.setWhen(soonestEnd).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
        } else {
            builder.setShowWhen(false)
        }
        try {
            nm.notify(NOTIFICATION_ID, builder.build())
        } catch (_: SecurityException) {
        }
    }
}
