package com.limitlock.core

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.limitlock.MainActivity
import com.limitlock.R

object Notes {
    const val SERVICE_ID = 1
    private const val WATCH = "watch"
    private const val ALERTS = "alerts"
    private const val UPDATES = "updates"

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(WATCH, "Running timer", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        nm.createNotificationChannel(
            NotificationChannel(ALERTS, "Time reminders", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(
            NotificationChannel(UPDATES, "App updates", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun openApp(ctx: Context) = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun service(ctx: Context, text: String): Notification =
        NotificationCompat.Builder(ctx, WATCH)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(0xFF1D6A51.toInt())
            .setContentTitle(text)
            .setContentText("LimitLock")
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openApp(ctx))
            .build()

    @SuppressLint("MissingPermission")
    fun alert(ctx: Context, pkg: String, title: String, text: String) {
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        val n = NotificationCompat.Builder(ctx, ALERTS)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(0xFF1D6A51.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openApp(ctx))
            .build()
        try { nm.notify(pkg.hashCode(), n) } catch (_: SecurityException) {}
    }

    @SuppressLint("MissingPermission")
    fun update(ctx: Context, version: String, summary: String) {
        channels(ctx)
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        val text = summary.ifBlank { "Open LimitLock to update." }
        val n = NotificationCompat.Builder(ctx, UPDATES)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(0xFF1D6A51.toInt())
            .setContentTitle("LimitLock $version is available")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(ctx))
            .build()
        try { nm.notify(UPDATE_ID, n) } catch (_: SecurityException) {}
    }

    private const val UPDATE_ID = 2
}