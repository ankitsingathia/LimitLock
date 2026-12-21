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
    private const val WATCH = "watch"   // replaced by the lock screen card channel in 1.5
    const val CARD = "today"
    const val ALERTS = "alerts"
    private const val UPDATES = "updates"
    const val REMINDERS = "reminders"

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        // Default importance (not "silent") so phones show it on the lock screen; no sound or buzz.
        nm.createNotificationChannel(
            NotificationChannel(CARD, "Lock screen card", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Your next task and today's screen time, on the lock screen"
                setShowBadge(false); setSound(null, null); enableVibration(false)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            })
        nm.deleteNotificationChannel(WATCH)
        nm.createNotificationChannel(
            NotificationChannel(ALERTS, "Time reminders", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(
            NotificationChannel(UPDATES, "App updates", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(
            NotificationChannel(REMINDERS, "Task reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "A task you asked to be reminded about, at the time you chose"
            })
    }

    /** Accessibility is off while LimitLock has limits to keep: stays until it is back on. */
    @SuppressLint("MissingPermission")
    fun protectionOff(ctx: Context, locking: Boolean) {
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        val open = PendingIntent.getActivity(ctx, 4,
            Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val text = if (locking) "Every app with a limit stays closed until you switch LimitLock back on in Accessibility."
                   else "Apps can't be closed on time until you switch LimitLock back on in Accessibility."
        val n = NotificationCompat.Builder(ctx, ALERTS)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(0xFFB3261E.toInt())
            .setContentTitle("LimitLock is switched off")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "Turn back on", open)
            .build()
        try { nm.notify(PROTECTION_ID, n) } catch (_: SecurityException) {}
    }

    fun clearProtectionOff(ctx: Context) = NotificationManagerCompat.from(ctx).cancel(PROTECTION_ID)

    /** Opens LimitLock on a given page ("week" for the weekly review). */
    fun openPage(ctx: Context, page: String) = PendingIntent.getActivity(
        ctx, page.hashCode(),
        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(MainActivity.EXTRA_OPEN, page),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    @SuppressLint("MissingPermission")
    fun week(ctx: Context, title: String, text: String) {
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        val n = NotificationCompat.Builder(ctx, ALERTS)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(0xFF1D6A51.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openPage(ctx, MainActivity.OPEN_WEEK))
            .build()
        try { nm.notify(WEEK_ID, n) } catch (_: SecurityException) {}
    }

    /** A task reminder, with a Done button that ticks it off without opening the app. */
    @SuppressLint("MissingPermission")
    fun reminder(ctx: Context, id: Long, title: String, text: String) {
        channels(ctx)
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        val notifId = REMINDER_BASE + (id % 100_000).toInt()
        val done = PendingIntent.getBroadcast(
            ctx, notifId,
            Intent(ctx, com.limitlock.engine.TaskActions::class.java).setAction(com.limitlock.engine.TaskActions.DONE)
                .putExtra(com.limitlock.engine.TaskActions.EXTRA_ID, id)
                .putExtra(com.limitlock.engine.TaskActions.EXTRA_CANCEL, notifId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, REMINDERS)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(0xFF1D6A51.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openApp(ctx))
            .addAction(0, "Done", done)
            .build()
        try { nm.notify(notifId, n) } catch (_: SecurityException) {}
    }

    fun openApp(ctx: Context) = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)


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
    private const val WEEK_ID = 3
    private const val PROTECTION_ID = 4
    private const val REMINDER_BASE = 1_000
}