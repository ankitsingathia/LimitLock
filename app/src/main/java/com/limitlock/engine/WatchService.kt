package com.limitlock.engine

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import com.limitlock.core.Notes
import com.limitlock.focus.Focus
import com.limitlock.limits.RuleStore
import com.limitlock.schedule.Schedules
import com.limitlock.tasks.Tasks
import com.limitlock.usage.DayUsage

/**
 * Keeps LimitLock alive in the background with a quiet ongoing notification
 * ("Instagram: 12m left today"). The decisions themselves are made by [Enforcer].
 */
class WatchService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Enforcer.init(this)
        val n = Enforcer.cardFor("")
        if (Build.VERSION.SDK_INT >= 34) startForeground(Notes.SERVICE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(Notes.SERVICE_ID, n)
        running = true
        Enforcer.ensureTicking()
        com.limitlock.protect.Protection.scheduleChecks(this)
    }

    /** Swiped away from recent apps: some phones kill the whole app with it, so come back in a few seconds. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        com.limitlock.protect.Protection.scheduleRestart(this)
        super.onTaskRemoved(rootIntent)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    companion object {
        private const val TAG = "LimitLock"

        @Volatile var running = false
            private set

        fun startIfNeeded(ctx: Context) {
            val needed = RuleStore.all(ctx).isNotEmpty() || Focus.active(ctx) || Schedules.anyOn(ctx) || Tasks.open(ctx).isNotEmpty()
            if (!needed || !DayUsage.hasAccess(ctx)) return
            Enforcer.init(ctx)
            Enforcer.ensureTicking()
            try { ContextCompat.startForegroundService(ctx, Intent(ctx, WatchService::class.java)) }
            catch (e: Exception) { Log.w(TAG, "could not start watcher", e) }
        }
    }
}
