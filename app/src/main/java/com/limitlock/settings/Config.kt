package com.limitlock.settings

import android.content.Context
import com.limitlock.core.Day

/** App-wide settings: quiet hours, the nightly summary and the weekly review. */
object Config {
    const val SUMMARY_AT_MIN = 21 * 60 + 30   // 9:30 PM

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("config", Context.MODE_PRIVATE)

    fun quietOn(ctx: Context) = prefs(ctx).getBoolean("quietOn", false)
    fun quietStart(ctx: Context) = prefs(ctx).getInt("quietStart", 23 * 60)
    fun quietEnd(ctx: Context) = prefs(ctx).getInt("quietEnd", 6 * 60)
    fun summaryOn(ctx: Context) = prefs(ctx).getBoolean("summaryOn", true)
    fun weeklyOn(ctx: Context) = prefs(ctx).getBoolean("weeklyOn", true)
    fun setWeekly(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("weeklyOn", on).apply()

    fun minuteOfDay(now: Long = System.currentTimeMillis()) = ((now - Day.start(now)) / 60_000L).toInt()

    /** True when [minute] falls inside a window that may wrap past midnight (e.g. 23:00 to 06:00). */
    fun inWindow(minute: Int, start: Int, end: Int) =
        if (start == end) false else if (start < end) minute in start until end else minute >= start || minute < end

    fun quietActive(ctx: Context, now: Long = System.currentTimeMillis()) =
        quietOn(ctx) && inWindow(minuteOfDay(now), quietStart(ctx), quietEnd(ctx))

    /** Quiet hours can't be switched off or moved while they are running. */
    fun setQuiet(ctx: Context, on: Boolean, start: Int, end: Int): Boolean {
        if (quietActive(ctx)) return false
        prefs(ctx).edit().putBoolean("quietOn", on).putInt("quietStart", start).putInt("quietEnd", end).apply()
        return true
    }

    fun setSummary(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("summaryOn", on).apply()
}
