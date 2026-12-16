package com.limitlock.engine
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import com.limitlock.strict.Strict
import com.limitlock.web.Sites

/**
 * Accessibility service. Android calls it the moment any app's window comes to the front,
 * which gives real-time detection, and it may press Home for us, which is how apps get closed.
 *
 * Normally it only looks at which app is open. Two opt-in features read a little more:
 * "Close websites too" reads the address bar of a few browsers ([Sites]), and strict mode checks
 * whether a Settings screen shows LimitLock's name ([Strict]). Nothing else on screen is read.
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
        syncEvents()
        currentApp()?.let { report(it) }
        WatchService.startIfNeeded(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        val now = System.currentTimeMillis()
        if (pkg in Strict.GUARDED && closeIfGuarded(pkg, event.eventType, now)) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> report(pkg, now)
            // A new page in the same browser tab: read the address bar again, at most twice a second.
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ->
                if (pkg == browserShown && now - urlReadAt >= 500L) report(pkg, now)
        }
    }

    private var browserShown: String? = null
    private var urlReadAt = 0L
    private val lastSite = HashMap<String, String?>()
    private var strictCheckedAt = 0L

    private fun report(pkg: String, now: Long = System.currentTimeMillis()) {
        if (!Enforcer.isSwitch(pkg)) return
        var site: String? = null
        if (Sites.isBrowser(pkg) && Sites.on(this)) {
            browserShown = pkg
            urlReadAt = now
            // While the address can't be read (typing in it, toolbar hidden) keep what was there.
            val url = readUrl(pkg)
            site = if (url == null) lastSite[pkg] else Sites.appFor(url).also { lastSite[pkg] = it }
        } else browserShown = null
        Enforcer.onForeground(pkg, now, site)
    }

    /** The browser's address bar text, or null when it can't be read or is being typed in. */
    private fun readUrl(pkg: String): String? {
        val id = Sites.BROWSERS[pkg] ?: return null
        val root = try { rootInActiveWindow } catch (_: Exception) { null } ?: return null
        if (root.packageName?.toString() != pkg) return null
        val bar = root.findAccessibilityNodeInfosByViewId(id).firstOrNull() ?: return null
        if (bar.isFocused) return null
        return bar.text?.toString()
    }

    /** Strict mode: a Settings or uninstall screen showing LimitLock closes at once. */
    private fun closeIfGuarded(pkg: String, type: Int, now: Long): Boolean {
        if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && now - strictCheckedAt < 400L) return false
        strictCheckedAt = now
        if (!Strict.shouldClose(this, pkg, { showsOwnName(pkg) }, now)) return false
        Enforcer.closeGuarded(this, pkg)
        return true
    }

    private fun showsOwnName(pkg: String): Boolean {
        val root = try { rootInActiveWindow } catch (_: Exception) { null } ?: return false
        if (root.packageName?.toString() != pkg) return false
        return root.findAccessibilityNodeInfosByText(ownName).isNotEmpty()
    }

    private val ownName by lazy { applicationInfo.loadLabel(packageManager).toString() }

    private var contentEvents: Boolean? = null

    /**
     * Asks Android for "page changed" events only while websites or strict mode need them;
     * otherwise only app switches are delivered, which costs almost nothing.
     */
    fun syncEvents(now: Long = System.currentTimeMillis()) {
        val want = Sites.on(this) || Strict.active(this, now)
        if (want == contentEvents) return
        val info = serviceInfo ?: return
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            (if (want) AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED else 0)
        info.flags = info.flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        serviceInfo = info
        contentEvents = want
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
