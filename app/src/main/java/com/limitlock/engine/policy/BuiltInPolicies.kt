package com.limitlock.engine.policy

import com.limitlock.core.fmtClock
import com.limitlock.core.fmtDur
import com.limitlock.core.fmtMin
import com.limitlock.engine.BlockActivity
import com.limitlock.focus.Focus
import com.limitlock.settings.Config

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
