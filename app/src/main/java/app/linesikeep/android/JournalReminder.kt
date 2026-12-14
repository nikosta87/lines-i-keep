package app.linesikeep.android

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import java.time.ZonedDateTime

class JournalReminder : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!context.readingStore().getBoolean("reminder", false)) return
        if (intent.action == FIRE && notificationsEnabled(context)) {
            val manager = context.getSystemService(NotificationManager::class.java)
            val localized = context.withAppLanguage()
            ensureChannel(localized)
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            manager.notify(81, Notification.Builder(localized, CHANNEL)
                .setSmallIcon(R.drawable.ic_lines)
                .setContentTitle(localized.getString(R.string.reminder_title))
                .setContentText(localized.getString(R.string.reminder_body))
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setAutoCancel(true).setContentIntent(open).build())
        }
        schedule(context)
    }

    companion object {
        private const val CHANNEL = "journal-reminder"
        private const val FIRE = "${BuildConfig.APPLICATION_ID}.DAILY_REMINDER"
        fun ensureChannel(context: Context) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.reminder_title), NotificationManager.IMPORTANCE_DEFAULT))
        }
        fun notificationsEnabled(context: Context): Boolean {
            val manager = context.getSystemService(NotificationManager::class.java)
            return (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
                && manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        }
        fun ensureScheduled(context: Context) {
            if (!context.readingStore().getBoolean("reminder", false)) return
            val alarm = PendingIntent.getBroadcast(context, 0, Intent(context, JournalReminder::class.java).setAction(FIRE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE)
            if (alarm == null) schedule(context)
        }
        fun schedule(context: Context) {
            val clock = context.getSystemService(AlarmManager::class.java)
            val prefs = context.readingStore()
            val delivery = PendingIntent.getBroadcast(context, 0, Intent(context, JournalReminder::class.java).setAction(FIRE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            clock.cancel(delivery)
            if (!prefs.getBoolean("reminder", false)) {
                delivery.cancel()
                context.getSystemService(NotificationManager::class.java).cancel(81)
                return
            }
            val minutes = prefs.getInt("minute", 1230).coerceIn(0, 1439)
            val now = ZonedDateTime.now()
            val today = now.toLocalDate().atTime(minutes / 60, minutes % 60)
            val next = if (today.atZone(now.zone).isAfter(now)) today else today.plusDays(1)
            clock.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.atZone(now.zone).toInstant().toEpochMilli(), delivery)
        }
    }
}
