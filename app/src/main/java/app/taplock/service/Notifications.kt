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
import java.time.ZoneId
import app.taplock.R
import app.taplock.core.AppCatalog
import app.taplock.core.Urges
import app.taplock.data.AppData
import app.taplock.ui.MainActivity

/** The ongoing "TapLock is on" notification, and the short "TapLock blocked X" pop-ups. */
object Notifications {
    private const val CHANNEL_ID = "sessions"
    private const val BLOCKS_CHANNEL_ID = "blocks"
    private const val NOTIFICATION_ID = 1
    private const val BLOCK_NOTIFICATION_ID = 2
    private const val BLOCK_NOTICE_MS = 8_000L
    private var lastSignature: String? = null

    fun createChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL_ID, "Active sessions", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shows while TapLock is blocking apps"
            setShowBadge(false)
        }
        // High importance so it pops up over the screen, but without sound or vibration.
        val blocks = NotificationChannel(BLOCKS_CHANNEL_ID, "Blocked apps and sites", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "A short pop-up each time TapLock blocks something, so you know it wasn't a glitch"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(channel, blocks))
    }

    /**
     * Pops up "TapLock blocked Instagram" right when something is blocked. [target] is the urge
     * target (a package, a web target or the private-tabs target), [pkg] the app it happened in.
     */
    fun blocked(context: Context, data: AppData, profileId: String, pkg: String, target: String) {
        if (!canPost(context)) return
        val profile = data.profile(profileId)?.name ?: "A profile"
        val title = when {
            target == Urges.PRIVATE_TARGET -> "TapLock closed private tabs"
            Urges.isWeb(target) -> "TapLock blocked ${Urges.domainOf(target)}"
            else -> "TapLock blocked ${AppCatalog.label(context, pkg)}"
        }
        val tries = Urges.count(data, Urges.day(System.currentTimeMillis(), ZoneId.systemDefault()), profileId, target)
        val text = "$profile is on." + when {
            tries <= 1 -> ""
            else -> " That's $tries tries today."
        }
        val open = PendingIntent.getActivity(
            context, 1,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, BLOCKS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_lock)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH) // pop-up on Android 7 and older
            .setDefaults(0)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setTimeoutAfter(BLOCK_NOTICE_MS)
            .setContentIntent(open)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(BLOCK_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }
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
