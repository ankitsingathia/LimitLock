package com.limitlock.review

import android.content.Context
import com.limitlock.core.Day
import com.limitlock.core.fmtDur
import com.limitlock.history.HistoryDb
import com.limitlock.history.UsageHistory
import com.limitlock.limits.Rule
import com.limitlock.limits.RuleStore
import com.limitlock.settings.Config
import com.limitlock.tasks.Repeat
import com.limitlock.tasks.Task
import com.limitlock.tasks.Tasks
import com.limitlock.usage.DayStats
import kotlin.math.roundToInt

/** One app across the week, with the week before for comparison. */
data class AppWeek(val pkg: String, val ms: Long, val lastMs: Long)

/**
 * Seven days at a glance, compared with the seven before. Built from saved history, so it
 * works for any week LimitLock was installed.
 */
data class WeekReview(
    /** First and last day of the week (local midnights, both included). */
    val from: Long,
    val to: Long,
    /** Seven days, oldest first: day start to screen time. 0 where nothing was recorded. */
    val days: List<Pair<Long, Long>>,
    /** Average over the days that have a record, or 0. */
    val avgMs: Long,
    /** Same for the week before, or null if there's no record of it. */
    val lastAvgMs: Long?,
    val best: Pair<Long, Long>?,
    val worst: Pair<Long, Long>?,
    /** Days times limits where the app stayed within its limit, out of [limitsChecked]. */
    val limitsKept: Int,
    val limitsChecked: Int,
    val tasksDone: Int,
    val tasksTotal: Int,
    /** The task moved to the next day most often this week, and how many days. */
    val putOff: Pair<String, Int>?,
    val topApps: List<AppWeek>,
) {
    val hasData: Boolean get() = days.any { it.second > 0 }

    /** Percent change of the daily average against the week before, or null. */
    val change: Int? get() = lastAvgMs?.takeIf { it > 0 }?.let { ((avgMs - it) * 100.0 / it).roundToInt() }

    fun headline(): String = "Your week: ${fmtDur(avgMs)} a day"

    fun notificationText(): String = buildList {
        change?.let { c ->
            add(when {
                c <= -3 -> "${-c}% less than the week before."
                c >= 3 -> "$c% more than the week before."
                else -> "About the same as the week before."
            })
        }
        if (limitsChecked > 0) add("Kept to your limits $limitsKept of $limitsChecked times.")
        if (tasksTotal > 0) add("$tasksDone of $tasksTotal tasks done.")
        putOff?.let { add("Kept moving: ${it.first}.") }
    }.joinToString(" ").ifEmpty { "Tap to see your week." }

    companion object {
        /** Sunday from this minute of the day, the review is sent and covers Monday to today. */
        const val REVIEW_AT_MIN = 19 * 60

        fun isReviewTime(now: Long) = Repeat.isoDay(now) == 7 && Config.minuteOfDay(now) >= REVIEW_AT_MIN

        /** The seven days to review: ending today in the evening, otherwise ending yesterday. */
        fun window(now: Long): Pair<Long, Long> {
            val today = Day.start(now)
            val end = if (Config.minuteOfDay(now) >= REVIEW_AT_MIN) today else Day.shift(today, -1)
            return Day.shift(end, -6) to end
        }

        private const val SLACK_MS = 60_000L   // a Block app can run a few seconds past its limit

        /** The review from plain data. [week] and [before] hold seven days each, null where nothing was recorded. */
        fun compute(
            from: Long,
            week: List<DayStats?>,
            before: List<DayStats?>,
            rules: Map<String, Rule>,
            tasks: List<Task>,
        ): WeekReview {
            val days = week.mapIndexed { i, s -> Day.shift(from, i) to (s?.totalMs ?: 0L) }
            val recorded = days.filterIndexed { i, d -> week[i] != null && d.second > 0 }
            val lastRecorded = before.filterNotNull().filter { it.totalMs > 0 }

            var kept = 0; var checked = 0
            for (s in week) {
                if (s == null || s.totalMs == 0L) continue
                for ((pkg, r) in rules) {
                    checked++
                    val timeOk = (s.appMs[pkg] ?: 0L) <= r.limitMs + SLACK_MS
                    val opensOk = r.opens == 0 || (s.opens[pkg] ?: 0) <= r.opens
                    if (timeOk && opensOk) kept++
                }
            }

            fun sums(list: List<DayStats?>) = HashMap<String, Long>().also { m ->
                list.filterNotNull().forEach { s -> s.appMs.forEach { (k, v) -> m[k] = (m[k] ?: 0L) + v } }
            }
            val now = sums(week); val last = sums(before)
            val top = now.entries.sortedByDescending { it.value }.take(3).map { AppWeek(it.key, it.value, last[it.key] ?: 0L) }

            val moved = tasks.filter { it.carried > 0 }.maxByOrNull { it.carried }

            return WeekReview(
                from = from, to = Day.shift(from, 6), days = days,
                avgMs = if (recorded.isEmpty()) 0L else recorded.sumOf { it.second } / recorded.size,
                lastAvgMs = if (lastRecorded.isEmpty()) null else lastRecorded.sumOf { it.totalMs } / lastRecorded.size,
                best = recorded.minByOrNull { it.second }.takeIf { recorded.size >= 2 },
                worst = recorded.maxByOrNull { it.second }.takeIf { recorded.size >= 2 },
                limitsKept = kept, limitsChecked = checked,
                tasksDone = tasks.count { it.done }, tasksTotal = tasks.size,
                putOff = moved?.let { it.title to it.carried },
                topApps = top,
            )
        }

        /** Reads history (and today, live from Android) and builds the review. Blocking: call off the main thread. */
        fun build(ctx: Context, now: Long = System.currentTimeMillis()): WeekReview {
            val (from, to) = window(now)
            val today = Day.start(now)
            val db = HistoryDb.get(ctx)
            fun day(d: Long): DayStats? = if (d >= today) UsageHistory.day(ctx, d, now) else db.load(d)
            val week = (0..6).map { day(Day.shift(from, it)) }
            val before = (0..6).map { db.load(Day.shift(from, it - 7)) }
            return compute(from, week, before, RuleStore.all(ctx), Tasks.between(ctx, from, to))
        }
    }
}
