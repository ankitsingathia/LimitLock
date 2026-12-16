package com.limitlock.tasks

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.limitlock.core.AlertLog
import com.limitlock.core.Day
import com.limitlock.core.Notes
import com.limitlock.core.fmtClock
import com.limitlock.settings.Config

/**
 * Task reminders: "Call the bank" at 4:00 PM. One alarm is set, for the next reminder due;
 * when it rings it notifies everything due and sets the next one. The engine's own check every
 * 15 seconds backs it up, and each reminder fires once a day whichever gets there first.
 */
object Reminders {
    @Volatile private var log: AlertLog? = null
    private fun log(ctx: Context) = log ?: synchronized(this) { log ?: AlertLog(ctx.applicationContext, "reminders").also { log = it } }

    /** Open tasks whose reminder time has come, at minute [minuteNow] of the day. */
    fun due(tasks: List<Task>, minuteNow: Int): List<Task> =
        tasks.filter { !it.done && it.remindAt in 0..minuteNow }

    /** Notifies every reminder that is due and hasn't been sent today. */
    fun fireDue(ctx: Context, now: Long = System.currentTimeMillis()) {
        val l = log(ctx)
        for (t in due(Tasks.open(ctx, now), Config.minuteOfDay(now))) {
            if (l.once(key(t))) Notes.reminder(ctx, t.id, t.title, "Reminder for ${fmtClock(t.remindAt)}")
        }
    }

    /**
     * Call after a task's reminder is set or changed: a time already gone today is skipped
     * until tomorrow instead of firing straight away. Then sets the alarm.
     */
    fun changed(ctx: Context, task: Task, now: Long = System.currentTimeMillis()) {
        if (task.remindAt in 0..Config.minuteOfDay(now)) log(ctx).once(key(task))
        schedule(ctx, now)
    }

    private fun key(t: Task) = "remind|${t.id}"

    /** When the next alarm should ring: the next reminder today, else just after midnight if any series has one. */
    fun nextAt(open: List<Task>, anyRepeatingReminder: Boolean, now: Long): Long? {
        val today = Day.start(now)
        val minute = Config.minuteOfDay(now)
        val next = open.filter { !it.done && it.remindAt > minute }.minOfOrNull { it.remindAt }
        return when {
            next != null -> today + next * 60_000L
            anyRepeatingReminder -> Day.shift(today, 1) + 60_000L   // make tomorrow's copies, then plan again
            else -> null
        }
    }

    fun schedule(ctx: Context, now: Long = System.currentTimeMillis()) {
        val open = Tasks.open(ctx, now)
        val repeating = Tasks.todayCached(ctx, now).any { it.repeats && it.remindAt >= 0 }
        val at = nextAt(open, repeating, now)
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(ctx, 0, Intent(ctx, ReminderReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (at == null) { am.cancel(pi); return }
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }
}

/** Rings at the next reminder time. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ctx = context.applicationContext
        val now = System.currentTimeMillis()
        Reminders.fireDue(ctx, now)
        Reminders.schedule(ctx, now)
    }
}
