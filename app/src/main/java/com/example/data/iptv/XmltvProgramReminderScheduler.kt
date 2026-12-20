package com.example.data.iptv

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R

/**
 * Schedules pre-program notifications for TV Guide entries using setAndAllowWhileIdle
 * (respecting Google Play no-SCHEDULE_EXACT_ALARM compliance).
 */
object XmltvProgramReminderScheduler {
    const val CHANNEL_ID = "playall_tv_guide_reminders"
    const val EXTRA_TITLE = "extra_prog_title"
    const val EXTRA_CHANNEL = "extra_prog_channel"
    const val EXTRA_KEY = "extra_prog_key"

    fun schedule(
        context: Context,
        key: String,
        title: String,
        channelName: String,
        startEpochMs: Long,
        minutesBefore: Int = 10
    ): Long {
        ensureNotificationChannel(context)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val now = System.currentTimeMillis()
        val triggerAt = (startEpochMs - (minutesBefore * 60_000L)).coerceAtLeast(now + 15_000L)
        val intent = buildIntent(context, key, title, channelName)
        val pending = PendingIntent.getBroadcast(
            context,
            key.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager?.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        return triggerAt
    }

    fun cancel(context: Context, key: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = buildIntent(context, key, "", "")
        val pending = PendingIntent.getBroadcast(
            context,
            key.hashCode(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pending != null) {
            alarmManager.cancel(pending)
            pending.cancel()
        }
    }

    fun isScheduled(context: Context, key: String): Boolean {
        val intent = buildIntent(context, key, "", "")
        return PendingIntent.getBroadcast(
            context,
            key.hashCode(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) != null
    }

    private fun buildIntent(context: Context, key: String, title: String, channelName: String): Intent =
        Intent(context, XmltvProgramReminderReceiver::class.java).apply {
            action = "com.example.PLAYALL_TV_GUIDE_REMINDER"
            putExtra(EXTRA_KEY, key)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_CHANNEL, channelName)
        }

    fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val existing = nm.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "TV Guide Reminders",
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply {
                        description = "Reminders for scheduled Live TV programs"
                    }
                )
            }
        }
    }
}

class XmltvProgramReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra(XmltvProgramReminderScheduler.EXTRA_TITLE) ?: "TV Program Starting"
        val channel = intent.getStringExtra(XmltvProgramReminderScheduler.EXTRA_CHANNEL) ?: "Live TV"
        val key = intent.getStringExtra(XmltvProgramReminderScheduler.EXTRA_KEY) ?: title

        XmltvProgramReminderScheduler.ensureNotificationChannel(context)
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPending = PendingIntent.getActivity(
            context,
            key.hashCode(),
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val notification = NotificationCompat.Builder(context, XmltvProgramReminderScheduler.CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle(title)
            .setContentText("Starting soon on $channel")
            .setAutoCancel(true)
            .setContentIntent(contentPending)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        nm.notify(key.hashCode(), notification)
    }
}
