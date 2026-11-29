package app.profe.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.profe.R
import app.profe.core.Languages
import app.profe.core.ReminderPlanner
import app.profe.core.SignalType
import app.profe.profe
import app.profe.ui.MainActivity
import app.profe.widget.ProfeWidget
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.launch

object Reminders {
    private const val CHANNEL = "daily_lesson"
    private const val NOTIFICATION_ID = 1
    const val ACTION_FIRE = "app.profe.action.REMINDER_FIRE"
    const val ACTION_SNOOZE = "app.profe.action.REMINDER_SNOOZE"
    const val ACTION_DISMISS = "app.profe.action.REMINDER_DISMISS"
    const val ACTION_MIDNIGHT = "app.profe.action.MIDNIGHT"
    const val EXTRA_FOLLOW_UP = "follow_up"
    private const val SNOOZE_MINUTES = 60L

    fun createChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_DEFAULT)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun broadcast(context: Context, action: String, requestCode: Int, followUp: Boolean = false): PendingIntent =
        PendingIntent.getBroadcast(
            context, requestCode,
            Intent(context, ReminderReceiver::class.java).setAction(action).putExtra(EXTRA_FOLLOW_UP, followUp),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** Recomputes the next nudge from what the app has learned and (re)arms the alarm. Safe to call often. */
    fun reschedule(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        val state = context.profe.repo.state.value
        val plan = ReminderPlanner.next(ZonedDateTime.now(), state)
        val fire = broadcast(context, ACTION_FIRE, 10, followUp = plan?.kind == ReminderPlanner.Kind.FOLLOW_UP)
        am.cancel(fire)
        if (plan != null) {
            // Inexact but Doze-friendly; needs no special alarm permission.
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, plan.at.toInstant().toEpochMilli(), fire)
        }
        // Refresh the widget just after midnight so "done today" resets.
        val midnight = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).plusMinutes(1)
        am.set(AlarmManager.RTC, midnight.toInstant().toEpochMilli(), broadcast(context, ACTION_MIDNIGHT, 11))
    }

    fun snooze(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        val am = context.getSystemService(AlarmManager::class.java)
        am.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            System.currentTimeMillis() + SNOOZE_MINUTES * 60_000,
            broadcast(context, ACTION_FIRE, 12, followUp = true),
        )
    }

    fun cancelShown(context: Context) = NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)

    fun show(context: Context, followUp: Boolean, force: Boolean = false) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val repo = context.profe.repo
        val streak = repo.streak()
        if (streak.doneToday && !force) return
        val state = repo.state.value
        val lang = state.activeCourse?.language ?: return
        val flag = Languages.flag(lang)
        val name = state.settings.learnerName.trim()
        val hi = if (name.isNotEmpty()) "Hi $name!" else "Hi!"
        val topic = state.profileFor(lang).suggestedTopics.randomOrNull()
        val due = repo.dueWords(lang).size

        val (title, text) = when {
            followUp && streak.current > 0 -> "🔥 Your ${streak.current}-day streak is waiting" to "There's still time. Even 5 minutes counts."
            followUp -> "Still time for a quick lesson ⏳" to "A short conversation and you're done for today."
            streak.current >= 2 -> "🔥 ${streak.current} days in a row" to "$hi Keep it going with today's $lang lesson."
            topic != null -> "$hi Ready for some $lang? $flag" to "Idea for today: $topic"
            due > 0 -> "$hi $due $lang words to review" to "Profe will use them in today's conversation."
            else -> listOf(
                "Time for your $lang lesson $flag" to "Your tutor is waiting. 10 minutes today?",
                "$hi A little $lang today? ☕" to "One short conversation keeps you moving.",
            ).random()
        }

        val open = PendingIntent.getActivity(
            context, 20,
            Intent(context, MainActivity::class.java)
                .setAction(MainActivity.ACTION_START_LESSON)
                .putExtra(MainActivity.EXTRA_FROM_REMINDER, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setDeleteIntent(broadcast(context, ACTION_DISMISS, 13))
            .addAction(0, "Start", open)
            .addAction(0, "Later (1 h)", broadcast(context, ACTION_SNOOZE, 14))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.profe
        val pending = goAsync()
        app.appScope.launch {
            try {
                when (intent.action) {
                    Reminders.ACTION_FIRE -> {
                        Reminders.show(context, intent.getBooleanExtra(Reminders.EXTRA_FOLLOW_UP, false))
                        Reminders.reschedule(context)
                    }
                    Reminders.ACTION_SNOOZE -> {
                        app.repo.recordSignal(SignalType.SNOOZED)
                        Reminders.snooze(context)
                    }
                    Reminders.ACTION_DISMISS -> app.repo.recordSignal(SignalType.DISMISSED)
                    Reminders.ACTION_MIDNIGHT -> {
                        ProfeWidget.refresh(context)
                        Reminders.reschedule(context)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/** Alarms don't survive reboots or time-zone changes, so re-arm them. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Reminders.reschedule(context)
        val pending = goAsync()
        context.profe.appScope.launch {
            try { ProfeWidget.refresh(context) } finally { pending.finish() }
        }
    }
}
