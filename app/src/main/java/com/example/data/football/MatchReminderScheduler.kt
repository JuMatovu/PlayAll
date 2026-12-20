package com.example.data.football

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

object MatchReminderScheduler {

    const val CHANNEL_ID = "playall_match_reminders"
    const val EXTRA_MATCH_ID = "extra_match_id"
    const val EXTRA_MATCH_TITLE = "extra_match_title"
    const val EXTRA_COMP_NAME = "extra_comp_name"
    const val EXTRA_MINUTES_BEFORE = "extra_minutes_before"

    fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "Football Match Reminders",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Kickoff reminders for followed football matches"
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    fun scheduleReminder(
        context: Context,
        matchId: String,
        matchTitle: String,
        competitionName: String,
        kickoffEpochMs: Long,
        minutesBefore: Int = 15
    ): Long {
        ensureNotificationChannel(context)
        val safeMinutes = minutesBefore.coerceIn(0, 120)
        val notifyAt = (kickoffEpochMs - safeMinutes * 60_000L)
            .coerceAtLeast(System.currentTimeMillis() + 5_000L)

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val intent = Intent(context, MatchReminderReceiver::class.java).apply {
            putExtra(EXTRA_MATCH_ID, matchId)
            putExtra(EXTRA_MATCH_TITLE, matchTitle)
            putExtra(EXTRA_COMP_NAME, competitionName)
            putExtra(EXTRA_MINUTES_BEFORE, safeMinutes)
        }
        val pending = PendingIntent.getBroadcast(
            context,
            matchId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager?.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, notifyAt, pending)
        return notifyAt
    }

    fun cancelReminder(context: Context, matchId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, MatchReminderReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            context,
            matchId.hashCode(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pending != null) {
            alarmManager.cancel(pending)
            pending.cancel()
        }
    }
}

class MatchReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        MatchReminderScheduler.ensureNotificationChannel(context)
        val matchId = intent.getStringExtra(MatchReminderScheduler.EXTRA_MATCH_ID) ?: return
        val title = intent.getStringExtra(MatchReminderScheduler.EXTRA_MATCH_TITLE) ?: "Match starting soon"
        val comp = intent.getStringExtra(MatchReminderScheduler.EXTRA_COMP_NAME) ?: "PlayAll Football"
        val minsBefore = intent.getIntExtra(MatchReminderScheduler.EXTRA_MINUTES_BEFORE, 15)
        val timeText = if (minsBefore <= 0) "Kickoff starting now" else "Kickoff in $minsBefore minutes"

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            context,
            matchId.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(context, MatchReminderScheduler.CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText("$comp • $timeText")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        runCatching { nm?.notify(matchId.hashCode(), notif) }
    }
}
