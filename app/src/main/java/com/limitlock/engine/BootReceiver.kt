package com.limitlock.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Starts the watcher again after a reboot or an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            WatchService.startIfNeeded(context)
            runCatching { com.limitlock.tasks.Reminders.schedule(context.applicationContext) }
            com.limitlock.protect.Protection.scheduleChecks(context.applicationContext)
        }
    }
}
