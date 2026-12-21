package com.limitlock.protect

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.PendingIntent
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.limitlock.engine.WatchService
import com.limitlock.strict.Strict
import com.limitlock.tasks.Reminders

/**
 * Keeping LimitLock running and in place, so the easy ways round it stop working:
 * - swiped away from recent apps: it starts itself again a few seconds later, and a check every
 *   15 minutes restarts it if a phone maker's battery saver killed it anyway;
 * - hidden from recent apps, so there is nothing to swipe (always while strict mode is on);
 * - Accessibility switched off: a notification that stays until it is back on, and optionally every
 *   limited app counts as closed until then;
 * - uninstalling: as a device admin, LimitLock can't be uninstalled until that is removed in Settings,
 *   and strict mode closes that page.
 */
object Protection {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("config", Context.MODE_PRIVATE)

    fun hideRecentsPref(ctx: Context) = prefs(ctx).getBoolean("hideRecents", true)
    fun setHideRecents(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("hideRecents", on).apply()

    /** Hidden when the person chose it, and always while strict mode runs. */
    fun hideFromRecents(ctx: Context, now: Long = System.currentTimeMillis()) = hideRecentsPref(ctx) || Strict.active(ctx, now)

    fun lockWhenOff(ctx: Context) = prefs(ctx).getBoolean("lockWhenOff", false)
    fun setLockWhenOff(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("lockWhenOff", on).apply()

    /** Set by the engine: LimitLock has something to enforce but Accessibility is switched off. */
    @Volatile var guardOff = false

    /** Applies the recent-apps setting to LimitLock's open screens. */
    fun applyRecents(ctx: Context) {
        val hide = hideFromRecents(ctx)
        runCatching { ctx.getSystemService(ActivityManager::class.java).appTasks.forEach { it.setExcludeFromRecents(hide) } }
    }

    /** "Display over other apps": without Accessibility, Android only lets the block screen open with this. */
    fun canOverlay(ctx: Context) = android.provider.Settings.canDrawOverlays(ctx)

    fun overlayRequest(ctx: Context): Intent = Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        android.net.Uri.parse("package:${ctx.packageName}"))

    // ---- staying alive ----

    private const val RESTART_DELAY_MS = 3_000L
    private const val CHECK_EVERY_MS = 15 * 60_000L

    private fun pending(ctx: Context, code: Int) = PendingIntent.getBroadcast(
        ctx, code, Intent(ctx, KeepAlive::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Called when LimitLock is swiped away: start again in a few seconds. */
    fun scheduleRestart(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + RESTART_DELAY_MS, pending(ctx, 1))
    }

    /** A check every 15 minutes that restarts the watcher if something killed it. */
    fun scheduleChecks(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + CHECK_EVERY_MS, CHECK_EVERY_MS, pending(ctx, 2))
    }

    // ---- device admin ----

    fun admin(ctx: Context) = ComponentName(ctx, Admin::class.java)

    fun isAdmin(ctx: Context) = runCatching {
        ctx.getSystemService(DevicePolicyManager::class.java).isAdminActive(admin(ctx))
    }.getOrDefault(false)

    /** Android's own "Activate device admin app?" screen, with our reason. */
    fun adminRequest(ctx: Context): Intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin(ctx))
        .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
            "LimitLock asks for this only so it can't be uninstalled on impulse. It uses no other admin powers: " +
                "it can't see your data, lock or wipe the phone. You can remove it in Settings, except while strict mode is on.")
}

/** Restarts the watcher after LimitLock was swiped away or killed. */
class KeepAlive : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ctx = context.applicationContext
        if (!WatchService.running) WatchService.startIfNeeded(ctx)
        runCatching { Reminders.schedule(ctx) }
    }
}

/** Device admin with no policies: its only effect is that Android refuses to uninstall LimitLock while it is on. */
class Admin : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence =
        "Without this, LimitLock can be uninstalled at any time. Your limits stay saved."
}
