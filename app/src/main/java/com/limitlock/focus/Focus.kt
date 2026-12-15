package com.limitlock.focus

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Telephony
import android.telecom.TelecomManager

/**
 * Focus mode: for a chosen time (max 4 hours) every app is closed on open,
 * except calls, messages, clock and camera. It can only be undone in the first minute.
 */
object Focus {
    const val MIN_MIN = 5
    const val MAX_MIN = 240
    const val UNDO_MS = 60_000L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("focus", Context.MODE_PRIVATE)

    fun until(ctx: Context) = prefs(ctx).getLong("until", 0L)
    fun startedAt(ctx: Context) = prefs(ctx).getLong("startedAt", 0L)
    fun remaining(ctx: Context, now: Long = System.currentTimeMillis()) = (until(ctx) - now).coerceAtLeast(0L)
    fun active(ctx: Context, now: Long = System.currentTimeMillis()) = remaining(ctx, now) > 0L
    fun canUndo(ctx: Context, now: Long = System.currentTimeMillis()) = active(ctx, now) && now - startedAt(ctx) < UNDO_MS

    /** Starts focus for [minutes], clamped to 5 minutes .. 4 hours. Does nothing if focus is already on. */
    fun start(ctx: Context, minutes: Int, now: Long = System.currentTimeMillis()): Boolean {
        if (active(ctx, now)) return false
        val m = minutes.coerceIn(MIN_MIN, MAX_MIN)
        prefs(ctx).edit().putLong("until", now + m * 60_000L).putLong("startedAt", now).putInt("minutes", m).apply()
        return true
    }

    fun undo(ctx: Context, now: Long = System.currentTimeMillis()): Boolean {
        if (!canUndo(ctx, now)) return false
        prefs(ctx).edit().putLong("until", 0L).apply()
        return true
    }

    private var allowedCache: Set<String>? = null

    /** Apps that keep working in focus: this app, calls, SMS, clock, camera. */
    fun alwaysAllowed(ctx: Context): Set<String> = allowedCache ?: run {
        val pm = ctx.packageManager
        fun handler(i: Intent) = pm.resolveActivity(i, 0)?.activityInfo?.packageName
            ?.takeUnless { it == "android" || it.contains("resolver") }
        val set = linkedSetOf(ctx.packageName)
        runCatching { ctx.getSystemService(TelecomManager::class.java)?.defaultDialerPackage }.getOrNull()?.let(set::add)
        runCatching { Telephony.Sms.getDefaultSmsPackage(ctx) }.getOrNull()?.let(set::add)
        handler(Intent(AlarmClock.ACTION_SHOW_ALARMS))?.let(set::add)
        handler(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))?.let(set::add)
        set.also { allowedCache = it }
    }

    fun allowed(ctx: Context, pkg: String) = pkg in alwaysAllowed(ctx)

    fun allowedLabels(ctx: Context): List<String> {
        val pm = ctx.packageManager
        return alwaysAllowed(ctx).filter { it != ctx.packageName }.mapNotNull { pkg ->
            runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrNull()
        }
    }
}
