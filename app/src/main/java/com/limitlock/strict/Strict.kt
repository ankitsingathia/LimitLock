package com.limitlock.strict

import android.content.Context
import com.limitlock.core.Day
import com.limitlock.focus.Focus

/**
 * Strict mode: for a set time, LimitLock guards itself. Settings pages that show LimitLock
 * (App info, Accessibility, Usage access) and the uninstall dialog close the moment they open,
 * so it can't be switched off or removed on impulse.
 *
 * It is always time-boxed and can't be ended early or shortened, only extended. It never lasts
 * past the end of the day it was started on, so a mistake costs at most one day.
 */
object Strict {
    /** Packages whose screens can switch LimitLock off or remove it. Only these are looked at. */
    val GUARDED: Set<String> = setOf(
        "com.android.settings",
        "com.samsung.accessibility",
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        "com.samsung.android.packageinstaller",
        "com.miui.securitycenter",
        "com.coloros.safecenter",
        "com.oplus.safecenter",
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("strict", Context.MODE_PRIVATE)

    /** End of the strict time started by hand, or 0. */
    fun manualUntil(ctx: Context) = prefs(ctx).getLong("until", 0L)

    /** Also on whenever focus mode is on. */
    fun withFocus(ctx: Context) = prefs(ctx).getBoolean("withFocus", false)

    /** When strict mode ends, or 0 if it is off now. */
    fun until(ctx: Context, now: Long = System.currentTimeMillis()): Long {
        val manual = manualUntil(ctx).takeIf { it > now } ?: 0L
        val focus = if (withFocus(ctx) && Focus.active(ctx, now)) Focus.until(ctx) else 0L
        return maxOf(manual, focus)
    }

    fun active(ctx: Context, now: Long = System.currentTimeMillis()) = until(ctx, now) > now

    /**
     * Turns strict mode on until [end], capped at midnight. Returns false when that would end it
     * sooner than it already ends (it can only be extended).
     */
    fun startUntil(ctx: Context, end: Long, now: Long = System.currentTimeMillis()): Boolean {
        val capped = minOf(end, Day.shift(Day.start(now), 1))
        if (capped <= now || capped <= manualUntil(ctx)) return false
        prefs(ctx).edit().putLong("until", capped).apply()
        return true
    }

    /** Choices offered in Settings: an hour, four hours, or the rest of the day. */
    fun choiceEnd(choice: Int, now: Long = System.currentTimeMillis()): Long = when (choice) {
        0 -> now + 60 * 60_000L
        1 -> now + 4 * 60 * 60_000L
        else -> Day.shift(Day.start(now), 1)
    }

    /** The "during focus" switch can't be turned off while it is what keeps strict mode on. */
    fun setWithFocus(ctx: Context, on: Boolean, now: Long = System.currentTimeMillis()): Boolean {
        if (!on && withFocus(ctx) && Focus.active(ctx, now)) return false
        prefs(ctx).edit().putBoolean("withFocus", on).apply()
        return true
    }

    /** True when a screen from [pkg] showing [hasOwnName] must be closed now. */
    fun shouldClose(ctx: Context, pkg: String, hasOwnName: () -> Boolean, now: Long = System.currentTimeMillis()) =
        pkg in GUARDED && active(ctx, now) && hasOwnName()
}
