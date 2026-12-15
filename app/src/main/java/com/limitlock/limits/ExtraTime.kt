package com.limitlock.limits

import android.content.Context
import com.limitlock.core.Day

/**
 * "5 more minutes" after a Block limit: once per app per day, and only after waiting 30 seconds
 * on the block screen, so going over is a conscious choice.
 */
object ExtraTime {
    const val MINUTES = 5
    const val WAIT_MS = 30_000L
    private const val LENGTH_MS = MINUTES * 60_000L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("extra", Context.MODE_PRIVATE)

    /** Forget yesterday's grants. */
    private fun today(ctx: Context, now: Long) = prefs(ctx).also { p ->
        val key = Day.key(now)
        if (p.getString("day", null) != key) p.edit().clear().putString("day", key).apply()
    }

    /** True if [pkg] hasn't had its extra minutes today. */
    fun canAsk(ctx: Context, pkg: String, now: Long = System.currentTimeMillis()) = !today(ctx, now).contains(pkg)

    /** Starts 5 extra minutes for [pkg]. False if they were already used today. */
    fun grant(ctx: Context, pkg: String, now: Long = System.currentTimeMillis()): Boolean {
        val p = today(ctx, now)
        if (p.contains(pkg)) return false
        p.edit().putLong(pkg, now + LENGTH_MS).apply()
        return true
    }

    /** Extra time left for [pkg] right now, in ms (0 when none). */
    fun left(ctx: Context, pkg: String, now: Long = System.currentTimeMillis()): Long =
        (today(ctx, now).getLong(pkg, 0L) - now).coerceAtLeast(0L)
}
