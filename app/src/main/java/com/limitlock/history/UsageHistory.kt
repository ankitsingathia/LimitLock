package com.limitlock.history

import android.content.Context
import android.content.Intent
import com.limitlock.core.Day
import com.limitlock.usage.DayStats
import com.limitlock.usage.DayUsage
import kotlin.concurrent.thread

/**
 * Copies each day of usage from Android into [HistoryDb] before Android forgets it (after about a week).
 * Today is always read fresh; yesterday is refreshed once more because Android writes records late;
 * older days are saved once and never change.
 */
object UsageHistory {
    /** How far back Android may still have detailed records. */
    private const val BACKFILL_DAYS = 10
    private const val SYNC_EVERY_MS = 30 * 60_000L
    @Volatile private var syncedAt = 0L
    private val lock = Any()

    /** Called often by the engine; saves in the background at most every 30 minutes. */
    fun syncIfDue(ctx: Context, now: Long = System.currentTimeMillis()) {
        if (now - syncedAt < SYNC_EVERY_MS) return
        syncedAt = now
        val app = ctx.applicationContext
        thread(name = "history-sync", isDaemon = true) { runCatching { sync(app, now) } }
    }

    /** Saves every day Android still knows about that isn't saved for good yet. Blocking. */
    fun sync(ctx: Context, now: Long = System.currentTimeMillis()) = synchronized(lock) {
        if (!DayUsage.hasAccess(ctx)) return
        val db = HistoryDb.get(ctx)
        val today = Day.start(now)
        val keep = appFilter(ctx)
        val pm = ctx.packageManager
        for (back in BACKFILL_DAYS downTo 0) {
            val start = Day.shift(today, -back)
            if (db.isFinal(start)) continue
            val end = Day.shift(start, 1)
            val stats = DayUsage.range(ctx, start, minOf(end, now)).stats(minOf(end, now), keep)
            // Days older than Android's memory come back empty: don't record those as "no use".
            if (stats.totalMs == 0L && back > 1) continue
            val labels = stats.appMs.keys.mapNotNull { pkg ->
                runCatching { pkg to pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrNull()
            }.toMap()
            db.save(stats, labels, final = back >= 2)
        }
        syncedAt = now
    }

    /** One day for the Screen time page: today is read live from Android, earlier days from history. */
    fun day(ctx: Context, dayStart: Long, now: Long = System.currentTimeMillis()): DayStats? {
        val today = Day.start(now)
        if (dayStart >= today) {
            if (!DayUsage.hasAccess(ctx)) return null
            return DayUsage.today(ctx).stats(now, appFilter(ctx))
        }
        return HistoryDb.get(ctx).load(dayStart)
            ?: if (DayUsage.hasAccess(ctx)) DayUsage.range(ctx, dayStart, Day.shift(dayStart, 1)).stats(Day.shift(dayStart, 1), appFilter(ctx))
                   .takeIf { it.totalMs > 0 } else null
    }

    /** Total per day for the [count] days ending on [lastDay], oldest first. Days with no record are 0. */
    fun totals(ctx: Context, lastDay: Long, count: Int, todayMs: Long?, now: Long = System.currentTimeMillis()): List<Pair<Long, Long>> {
        val first = Day.shift(lastDay, -(count - 1))
        val saved = HistoryDb.get(ctx).totals(first, lastDay)
        val today = Day.start(now)
        return (0 until count).map { i ->
            val d = Day.shift(first, i)
            d to (if (d == today && todayMs != null) todayMs else saved[d] ?: 0L)
        }
    }

    /** Average daily screen time over the saved days in the week before [dayStart], or null. */
    fun weekAverage(ctx: Context, dayStart: Long): Long? {
        val vals = HistoryDb.get(ctx).totals(Day.shift(dayStart, -7), Day.shift(dayStart, -1)).values.filter { it > 0 }
        return if (vals.isEmpty()) null else vals.sum() / vals.size
    }

    fun oldestDay(ctx: Context): Long? = HistoryDb.get(ctx).oldestDay()

    fun labels(ctx: Context): Map<String, String> = HistoryDb.get(ctx).labels()

    /**
     * Today's stats with live per-app times from the Accessibility service where they are higher
     * (Android's own records can lag a few minutes behind).
     */
    fun withLive(ctx: Context, s: DayStats, live: Map<String, Long>): DayStats {
        if (live.isEmpty()) return s
        val keep = appFilter(ctx)
        val ms = HashMap(s.appMs)
        for ((pkg, t) in live) if (keep(pkg) && t > (ms[pkg] ?: 0L)) ms[pkg] = t
        return s.copy(appMs = ms)
    }

    private var filter: ((String) -> Boolean)? = null
    private var filterAt = 0L

    /** Apps a person opens themselves, like Digital Wellbeing: launcher apps, minus home screens and LimitLock. */
    fun appFilter(ctx: Context): (String) -> Boolean {
        val now = System.currentTimeMillis()
        filter?.let { if (now - filterAt < 60_000L) return it }
        val pm = ctx.packageManager
        val launchable = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName }.toSet()
        val homes = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }.toSet()
        val own = ctx.packageName
        return { pkg: String -> pkg in launchable && pkg !in homes && pkg != own }.also { filter = it; filterAt = now }
    }
}
