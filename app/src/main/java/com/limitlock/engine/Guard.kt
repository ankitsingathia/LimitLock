package com.limitlock.engine
import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat

/**
 * Accessibility service. Android calls it the moment any app's window comes to the front,
 * which gives real-time detection, and it may press Home for us, which is how apps get closed.
 * It only looks at which app is open, never at what is on screen.
 */
class Guard : AccessibilityService() {

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val now = System.currentTimeMillis()
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> Enforcer.onForeground(null, now)
                Intent.ACTION_USER_PRESENT, Intent.ACTION_SCREEN_ON -> currentApp()?.let { report(it) }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Enforcer.init(this)
        Enforcer.startLive(System.currentTimeMillis())
        Enforcer.ensureTicking()
        ContextCompat.registerReceiver(this, screen, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        currentApp()?.let { report(it) }
        WatchService.startIfNeeded(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        report(pkg)
    }

    private fun report(pkg: String) {
        if (Enforcer.isSwitch(pkg)) Enforcer.onForeground(pkg, System.currentTimeMillis())
    }

    private fun currentApp(): String? = try { rootInActiveWindow?.packageName?.toString() } catch (_: Exception) { null }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        shutDown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutDown()
        super.onDestroy()
    }

    private fun shutDown() {
        if (instance !== this) return
        instance = null
        Enforcer.stopLive()
        try { unregisterReceiver(screen) } catch (_: Exception) {}
    }

    companion object {
        @Volatile var instance: Guard? = null
            private set

        /** True when the user has switched LimitLock on in Accessibility settings. */
        fun isEnabled(ctx: Context): Boolean {
            val list = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val me = ComponentName(ctx, Guard::class.java)
            return list.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}
