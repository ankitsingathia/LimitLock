package com.limitlock.usage

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import com.limitlock.core.Day

/**
 * Time spent in each app during one day, rebuilt from Android's own usage events
 * (the same source Digital Wellbeing uses), plus which app is on screen now.
 *
 * Only one app counts as "on screen" at a time: a new app coming to the
 * front ends the previous app's session. Turning the screen off ends it too.
 */
class DayUsage internal constructor(val dayStart: Long, private val dayEnd: Long = Long.MAX_VALUE) {
    private val totals = HashMap<String, Long>()
    private var cur: String? = null
    private var curStart = 0L
    private val curActivities = HashSet<String>()
    private var fedUntil = dayStart

    val foreground: String? get() = cur

    fun usedMs(pkg: String, now: Long = System.currentTimeMillis()): Long {
        val open = if (pkg == cur) (minOf(now, dayEnd) - maxOf(curStart, dayStart)).coerceAtLeast(0L) else 0L
        return (totals[pkg] ?: 0L) + open
    }

    fun all(now: Long = System.currentTimeMillis()): Map<String, Long> {
        val m = HashMap(totals)
        cur?.let { m[it] = usedMs(it, now) }
        return m
    }

    /** Reads the events that happened since the last pull. */
    fun pull(ctx: Context, until: Long = System.currentTimeMillis()) {
        if (until <= fedUntil) return
        val usm = ctx.getSystemService(UsageStatsManager::class.java)
        val events = usm.queryEvents(fedUntil, until)
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            feed(e.eventType, e.packageName, e.className ?: "", e.timeStamp)
        }
        fedUntil = until
    }

    internal fun feed(type: Int, pkg: String, activity: String, t: Long) {
        when (type) {
            RESUMED -> {
                if (pkg != cur) { close(t); cur = pkg; curStart = t }
                curActivities.add(activity)
            }
            PAUSED, STOPPED -> if (pkg == cur) {
                curActivities.remove(activity)
                if (curActivities.isEmpty()) close(t)
            }
            SCREEN_OFF, SHUTDOWN -> close(t)
        }
    }

    private fun close(t: Long) {
        val p = cur ?: return
        val s = maxOf(curStart, dayStart)
        val e = minOf(t, dayEnd)
        if (e > s) totals[p] = (totals[p] ?: 0L) + (e - s)
        cur = null
        curActivities.clear()
    }

    companion object {
        internal const val RESUMED = 1        // ACTIVITY_RESUMED / MOVE_TO_FOREGROUND
        internal const val PAUSED = 2         // ACTIVITY_PAUSED / MOVE_TO_BACKGROUND
        internal const val SCREEN_OFF = 16    // SCREEN_NON_INTERACTIVE
        internal const val STOPPED = 23       // ACTIVITY_STOPPED
        internal const val SHUTDOWN = 26      // DEVICE_SHUTDOWN

        /** Look a little before midnight so an app already open at 00:00 is counted from 00:00. */
        private const val LOOKBACK_MS = 3 * 3_600_000L

        fun today(ctx: Context): DayUsage {
            val start = Day.start()
            return DayUsage(start).apply { fedUntil = start - LOOKBACK_MS; pull(ctx) }
        }

        /** Usage between [start] and [end] (both in today's or an earlier day). */
        fun range(ctx: Context, start: Long, end: Long): DayUsage =
            DayUsage(start, end).apply { fedUntil = start - LOOKBACK_MS; pull(ctx, end) }

        /** Minutes used per day for one app, oldest first, ending with today. */
        fun history(ctx: Context, pkg: String, days: Int = 7): List<Pair<Long, Long>> {
            val now = System.currentTimeMillis()
            val today = Day.start(now)
            return (days - 1 downTo 0).map { back ->
                val start = Day.shift(today, -back)
                val end = Day.shift(start, 1)
                val until = minOf(end, now)
                val u = DayUsage(start, end).apply { fedUntil = start - LOOKBACK_MS; pull(ctx, until) }
                start to u.usedMs(pkg, until)
            }
        }

        @Suppress("DEPRECATION")   // the replacement needs API 36; this works on every version
        fun hasAccess(ctx: Context): Boolean {
            val ops = ctx.getSystemService(AppOpsManager::class.java)
            val mode = if (Build.VERSION.SDK_INT >= 29)
                ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
            else @Suppress("DEPRECATION")
                ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
            return if (mode == AppOpsManager.MODE_DEFAULT)
                ctx.checkCallingOrSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
            else mode == AppOpsManager.MODE_ALLOWED
        }
    }
}
