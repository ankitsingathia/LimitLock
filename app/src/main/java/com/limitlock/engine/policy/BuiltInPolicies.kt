package com.limitlock.engine.policy

import com.limitlock.core.fmtClock
import com.limitlock.core.fmtDur
import com.limitlock.core.fmtMin
import com.limitlock.engine.BlockActivity
import com.limitlock.focus.Focus
import com.limitlock.limits.ExtraTime
import com.limitlock.protect.Protection
import com.limitlock.schedule.Schedules
import com.limitlock.tasks.Tasks
import com.limitlock.settings.Config

/**
 * Accessibility switched off, and the person chose to lock up when that happens: every app with a
 * limit counts as closed until it is back on, so turning it off gains nothing.
 */
object ProtectionOffPolicy : Policy {
    override fun check(m: Moment, act: Actions): String? {
        if (m.rule == null || !Protection.guardOff || !Protection.lockWhenOff(m.ctx)) return null
        act.block(m.pkg, BlockActivity.PROTECTION)
        return "Accessibility is off: limited apps stay closed"
    }
}

/** Focus mode: every app except calls, messages, clock and camera closes the moment it opens. */
object FocusPolicy : Policy {
    override fun check(m: Moment, act: Actions): String? {
        if (!Focus.active(m.ctx, m.now) || Focus.allowed(m.ctx, m.pkg)) return null
        act.block(m.pkg, BlockActivity.FOCUS)
        return "Focus mode · ${fmtDur(Focus.remaining(m.ctx, m.now))} left"
    }
}

/** Quiet hours: every app with a limit stays closed inside the nightly window. */
object QuietHoursPolicy : Policy {
    override fun check(m: Moment, act: Actions): String? {
        if (m.rule == null || !Config.quietActive(m.ctx, m.now)) return null
        act.block(m.pkg, BlockActivity.QUIET)
        return "Quiet hours until ${fmtClock(Config.quietEnd(m.ctx))}"
    }
}

/** Schedules: chosen apps stay closed on chosen days between two times. */
object SchedulePolicy : Policy {
    override fun check(m: Moment, act: Actions): String? {
        val s = Schedules.activeFor(m.ctx, m.pkg, m.now) ?: return null
        act.block(m.pkg, BlockActivity.SCHEDULE)
        return if (s.start == s.end) "${s.name}: closed all day" else "${s.name} until ${fmtClock(s.end)}"
    }
}

/** "First things first": an app stays closed until the task that locks it is ticked off. */
object TaskLockPolicy : Policy {
    override fun check(m: Moment, act: Actions): String? {
        val t = Tasks.lockFor(m.ctx, m.pkg, m.now) ?: return null
        act.block(m.pkg, BlockActivity.TASK)
        return "${act.name(m.pkg)} opens after: ${t.title}"
    }
}

/**
 * Pause before opening: a 10-second breather each time an app with this switched on is opened.
 * Skipped when coming straight back (within 2 minutes) and right after the person chose "Open".
 * Never ends the check: the daily limit still runs after it.
 */
object PausePolicy : Policy {
    private const val QUICK_RETURN_MS = 2 * 60_000L

    override fun check(m: Moment, act: Actions): String? {
        val rule = m.rule ?: return null
        val opened = m.openedAt ?: return null
        if (!rule.pause || m.web || m.now - opened > 3_000L) return null
        if (rule.level == 3 && m.used >= rule.limitMs && ExtraTime.left(m.ctx, m.pkg, m.now) == 0L) return null  // the limit screen comes instead
        if (m.lastLeftAt != null && opened - m.lastLeftAt < QUICK_RETURN_MS) return null
        if (PauseGate.passed(m.pkg, m.now)) return null
        act.block(m.pkg, BlockActivity.PAUSE)
        return null
    }
}

/** Remembers who just tapped "Open" on the pause screen, so it doesn't show again straight away. */
object PauseGate {
    private const val VALID_MS = 15_000L
    private val passedAt = HashMap<String, Long>()
    @Synchronized fun allow(pkg: String, now: Long = System.currentTimeMillis()) { passedAt[pkg] = now }
    @Synchronized fun passed(pkg: String, now: Long): Boolean = passedAt[pkg]?.let { now - it < VALID_MS } ?: false
}

/**
 * Open limits: how many times a day an app may be opened, for the quick checks that never add up
 * to much time. The app's level decides what happens past the last open:
 * 1 Watch: one notification. 2 Remind: a reminder screen on each extra open. 3 Block: closed until midnight.
 * Returns null unless it closes the app, so the time limit is still checked after it.
 */
object OpenLimitPolicy : Policy {
    override fun check(m: Moment, act: Actions): String? {
        val rule = m.rule ?: return null
        if (rule.opens <= 0) return null
        val n = act.name(m.pkg)
        val count = m.opens
        when {
            count > rule.opens -> when (rule.level) {
                1 -> act.notifyOnce(m.pkg, "opens", "$n: opened $count times today", "Your limit is ${rule.opens} opens a day.")
                2 -> if (act.notifyOnce(m.pkg, "opens$count", "$n: open number $count today",
                        "Your limit is ${rule.opens} a day. Good moment to put it down."))
                    act.block(m.pkg, BlockActivity.OPENS_NUDGE)
                else -> {
                    act.block(m.pkg, BlockActivity.OPENS)
                    act.notifyOnce(m.pkg, "opensBlocked", "$n is closed for today",
                        "You opened it ${rule.opens} times. It opens again at midnight.")
                    return "$n: all ${rule.opens} opens used"
                }
            }
            count == rule.opens && rule.level > 1 -> act.notifyOnce(m.pkg, "lastOpen", "Last open of $n today",
                if (rule.level == 3) "Next time it stays closed until midnight." else "That's ${rule.opens} of ${rule.opens}.", toast = true)
        }
        return null
    }
}

/**
 * The daily limit and its three levels.
 * 1 Watch: one notification at the limit.
 * 2 Remind: warnings, then an on-screen reminder at the limit and every 15 minutes over.
 * 3 Block: warnings, then the app closes on every open until midnight.
 */
object DailyLimitPolicy : Policy {
    private const val NUDGE_EVERY_MS = 15 * 60_000L

    override fun check(m: Moment, act: Actions): String? {
        val rule = m.rule ?: return null
        val pkg = m.pkg
        val n = act.name(pkg)
        val used = m.used
        val left = rule.limitMs - used

        if (left <= 0) {
            when (rule.level) {
                1 -> act.notifyOnce(pkg, "limit", "$n: daily limit reached",
                    "You've used ${fmtDur(used)} today. Your limit is ${fmtMin(rule.limitMin)}.", toast = true)
                2 -> {
                    val over = -left
                    val first = over < NUDGE_EVERY_MS
                    if (act.notifyOnce(pkg, "nudge${over / NUDGE_EVERY_MS}",
                            if (first) "$n: time's up for today" else "$n: ${fmtDur(over)} over your limit",
                            "Your limit is ${fmtMin(rule.limitMin)}. Good moment to stop."))
                        act.block(pkg, BlockActivity.NUDGE)
                }
                else -> {
                    val extra = ExtraTime.left(m.ctx, pkg, m.now)
                    if (extra > 0) {
                        act.notifyOnce(pkg, "extra", "$n: 5 extra minutes", "After that it closes until midnight.")
                        return "$n: ${fmtDur(extra)} extra left"
                    }
                    act.block(pkg, BlockActivity.LIMIT)
                    act.notifyOnce(pkg, "blocked", "$n is closed for today",
                        "You used your ${fmtMin(rule.limitMin)}. It opens again at midnight.")
                }
            }
            return "$n: limit reached"
        }

        if (rule.level > 1) {
            val pct = used * 100 / rule.limitMs
            when {
                rule.level == 3 && left <= 60_000L ->
                    act.notifyOnce(pkg, "1min", "$n closes in 1 minute", "Then it stays closed until midnight.", toast = true)
                left <= 5 * 60_000L ->
                    act.notifyOnce(pkg, "5min", "$n: 5 minutes left",
                        if (rule.level == 3) "Then it closes for the rest of the day."
                        else "You've used ${fmtDur(used)} of ${fmtMin(rule.limitMin)}.", toast = true)
                rule.level == 2 && pct >= 90 -> act.notifyOnce(pkg, "90", "$n: 90% used", "${fmtDur(left)} left today.")
                rule.level == 2 && pct >= 75 -> act.notifyOnce(pkg, "75", "$n: 75% used", "${fmtDur(left)} left today.")
                pct >= 50 -> act.notifyOnce(pkg, "50", "$n: half your time is used", "${fmtDur(left)} left today.")
            }
        }
        return "$n: ${fmtDur(left)} left today"
    }
}
