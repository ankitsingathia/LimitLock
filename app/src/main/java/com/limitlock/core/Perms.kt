package com.limitlock.core

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.limitlock.engine.Guard
import com.limitlock.usage.DayUsage

data class PermState(
    val usage: Boolean, val notif: Boolean, val battery: Boolean, val guard: Boolean = true,
) {
    val allGood get() = usage && guard && notif && battery
}

object Perms {
    fun check(ctx: Context) = PermState(
        usage = DayUsage.hasAccess(ctx),
        notif = NotificationManagerCompat.from(ctx).areNotificationsEnabled(),
        battery = ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName),
        guard = Guard.isEnabled(ctx),
    )

    fun openAccessibility(ctx: Context) = open(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    fun openAppInfo(ctx: Context) = open(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri(ctx)))

    private fun pkgUri(ctx: Context) = Uri.parse("package:${ctx.packageName}")

    fun openUsage(ctx: Context) = open(ctx, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    fun openNotifications(ctx: Context) = open(ctx,
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
    @SuppressLint("BatteryLife")
    fun openBattery(ctx: Context) = open(ctx, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri(ctx)))

    private fun open(ctx: Context, i: Intent) {
        try { ctx.startActivity(i) }
        catch (_: Exception) { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri(ctx))) }
    }
}
