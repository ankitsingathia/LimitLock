package com.limitlock.engine

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.widget.Toast
import com.limitlock.engine.policy.Actions
import com.limitlock.engine.policy.Moment
import com.limitlock.engine.policy.Policies
import com.limitlock.history.UsageHistory
import com.limitlock.schedule.Schedules
import com.limitlock.tasks.Tasks
import com.limitlock.update.Updater
import com.limitlock.widget.LimitWidget
import com.limitlock.core.AlertLog
import com.limitlock.core.Day
import com.limitlock.core.fmtDur
import com.limitlock.core.fmtMin
import com.limitlock.core.Notes
import com.limitlock.focus.Focus
import com.limitlock.limits.Rule
import com.limitlock.limits.RuleStore
import com.limitlock.settings.Config
import com.limitlock.tasks.Reminders
import com.limitlock.protect.Protection
import com.limitlock.strict.Strict
import com.limitlock.review.WeekReview
import com.limitlock.usage.DayUsage
import kotlin.concurrent.thread

/**
 * The one place that decides what happens to the app on screen.
 *
 * With [Guard] (Accessibility) on, Android tells us the instant an app opens, so time is
 * counted live and blocking is immediate. Without it we fall back to Android's usage
 * records, which some phones write minutes late.
 */
@SuppressLint("StaticFieldLeak")   // keeps only the application context, which lives as long as the app
object Enforcer {
    private const val TAG = "LimitLock"

    private lateinit var app: Context
    private val handler = Handler(Looper.getMainLooper())
    private var ticking = false
    private var updateCheckedAt = 0L
    private var widgetAt = 0L
    private lateinit var alerts: AlertLog
    private var rules: Map<String, Rule> = emptyMap()
    @Volatile private var rulesDirty = true
    private val rulesListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> rulesDirty = true }

    // Live tracking, fed by Guard.
    private var liveReady = false
    private var dayStart = 0L
    private var baseline: Map<String, Long> = emptyMap()   // from usage records, before Guard started
    private val liveTotals = HashMap<String, Long>()       // seen live since then
    private var fg: String? = null
    private var fgStart = 0L
    private val lastLeft = HashMap<String, Long>()
    /** The browser showing [fg]'s website, when fg came from a web page rather than the app. */
    private var fgBrowser: String? = null
    private var baselineOpens: Map<String, Int> = emptyMap()
    private val liveOpens = HashMap<String, Int>()
    private var skipOpenFor: String? = null   // already counted in the baseline
    private var strictBlockAt = 0L
    private var minorAt = 0L

    // Fallback tracking when Guard is off.
    private var polled: DayUsage? = null
    private var polledAt = 0L

    private var lastBlockPkg: String? = null
    private var lastBlockAt = 0L
    private var lastNote = ""
    private var lastCard: LockCard.Content? = null
    private var screenMs: Long? = null
    private var screenAt = 0L
    private val names = HashMap<String, String>()
    private var homes: Set<String> = emptySet()
    private var launchable: Set<String> = emptySet()
    private var pkgsAt = 0L

    fun init(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx.applicationContext
        alerts = AlertLog(app)
        Notes.channels(app)
        app.getSharedPreferences("rules", Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(rulesListener)
    }

    fun ensureTicking() {
        if (ticking) return
        ticking = true
        handler.post(tick)
    }

    private val tick = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            try { step(now) } catch (t: Throwable) { Log.w(TAG, "check failed", t) }
            Focus.endedTaskToAsk(app, now)?.let { (id, title) -> LockCard.askFocusDone(app, id, title); refreshCard() }
            if (now - updateCheckedAt > 15 * 60_000L) {
                updateCheckedAt = now
                Updater.checkIfDue(app, now)
                UsageHistory.syncIfDue(app, now)
            }
            if (now - minorAt >= 15_000L) {
                minorAt = now
                Guard.instance?.syncEvents(now)
                checkProtection(now)
                runCatching { Reminders.fireDue(app, now) }
                maybeSendWeekly(now)
            }
            val screenOn = app.getSystemService(PowerManager::class.java).isInteractive
            if (screenOn && now - widgetAt >= 60_000L) {
                widgetAt = now
                LimitWidget.refresh(app)
            }
            handler.postDelayed(this, if (screenOn) 1_000L else 15_000L)
        }
    }

    val isLive: Boolean get() = liveReady && Guard.instance != null

    // ---------------- live feed from Guard ----------------

    fun startLive(now: Long) {
        dayStart = Day.start(now)
        val du = if (DayUsage.hasAccess(app)) DayUsage.range(app, dayStart, now) else null
        baseline = du?.all(now) ?: emptyMap()
        baselineOpens = du?.allOpens() ?: emptyMap()
        skipOpenFor = du?.foreground
        liveTotals.clear()
        liveOpens.clear()
        fg = null
        fgBrowser = null
        fgStart = now
        liveReady = true
    }

    fun stopLive() {
        liveReady = false
        fg = null
    }

    /** Only real apps and home screens count as a switch; the notification shade, keyboards and dialogs don't. */
    fun isSwitch(pkg: String): Boolean {
        refreshPackages(System.currentTimeMillis())
        return pkg in launchable || pkg in homes || pkg == app.packageName
    }

    /**
     * A different app is on screen now (null = screen turned off). [site] is the app whose website
     * a browser is showing; it counts as that app when LimitLock has something to enforce on it.
     */
    fun onForeground(pkg: String?, now: Long, site: String? = null) {
        if (!liveReady) startLive(now)
        rollDay(now)
        val shown = if (pkg != null && site != null && wantsSite(site, now)) site else pkg
        val browser = if (shown != pkg) pkg else null
        if (shown == fg) { fgBrowser = browser; return }
        closeSession(now)
        fg = shown
        fgBrowser = browser
        fgStart = now
        if (shown != null && shown != skipOpenFor) liveOpens[shown] = (liveOpens[shown] ?: 0) + 1
        skipOpenFor = null
        step(now)
    }

    /** A website stands in for its app only when something applies to that app. */
    private fun wantsSite(site: String, now: Long): Boolean {
        if (rulesDirty) { rulesDirty = false; rules = RuleStore.all(app) }
        return rules.containsKey(site) || Schedules.activeFor(app, site, now) != null || Tasks.lockFor(app, site, now) != null
    }

    private fun liveOpensOf(pkg: String): Int = (baselineOpens[pkg] ?: 0) + (liveOpens[pkg] ?: 0)

    /** Today's opens per app for the UI, when Guard is on. */
    fun liveOpens(): Map<String, Int> {
        val keys = baselineOpens.keys + liveOpens.keys
        return keys.associateWith { liveOpensOf(it) }
    }

    private fun liveUsed(pkg: String, now: Long): Long =
        (baseline[pkg] ?: 0L) + (liveTotals[pkg] ?: 0L) + if (pkg == fg) (now - fgStart).coerceAtLeast(0L) else 0L

    /** Today's time per app for the UI. Live when Guard is on. Call on the main thread. */
    fun liveUsage(now: Long = System.currentTimeMillis()): Map<String, Long> {
        rollDay(now)
        val keys = baseline.keys + liveTotals.keys + listOfNotNull(fg)
        return keys.associateWith { liveUsed(it, now) }
    }

    private fun closeSession(now: Long) {
        val p = fg ?: return
        liveTotals[p] = (liveTotals[p] ?: 0L) + (now - fgStart).coerceAtLeast(0L)
        if (now - fgStart >= 5_000L) lastLeft[p] = now
        fg = null
    }

    private fun rollDay(now: Long) {
        val d = Day.start(now)
        if (d == dayStart) return
        dayStart = d
        baseline = emptyMap()
        liveTotals.clear()
        baselineOpens = emptyMap()
        liveOpens.clear()
        if (fgStart < d) fgStart = d
    }

    // ---------------- the check ----------------

    private fun step(now: Long) {
        if (!::app.isInitialized) return
        if (rulesDirty) { rulesDirty = false; rules = RuleStore.all(app) }
        val focusLeft = Focus.remaining(app, now)
        if (rules.isEmpty() && focusLeft <= 0L && !Schedules.anyOn(app) && Tasks.open(app, now).none { it.locks.isNotEmpty() }) {
            // Nothing to enforce, but the lock screen card still shows tasks and screen time.
            if (isLive) rollDay(now)
            maybeSendSummary(now) { 0L }
            setNote("", now)
            return
        }
        refreshPackages(now)

        val cur: String?
        val used: (String) -> Long
        val opens: (String) -> Int
        if (isLive) {
            rollDay(now)
            cur = fg
            used = { liveUsed(it, now) }
            opens = { liveOpensOf(it) }
        } else {
            if (!DayUsage.hasAccess(app)) { setNote("Needs Usage access: open LimitLock"); return }
            val prev = polled
            val du = if (prev != null && prev.dayStart == Day.start(now) && now - polledAt < 20_000L) prev.also { it.pull(app, now) }
                     else DayUsage.today(app).also { polled = it; polledAt = now }
            cur = du.foreground
            used = { du.usedMs(it, now) }
            opens = { du.opensOf(it) }
        }
        maybeSendSummary(now, used)
        setNote(decide(cur, now, used, opens, focusLeft), now)
    }

    private fun decide(pkg: String?, now: Long, used: (String) -> Long, opens: (String) -> Int, focusLeft: Long): String {
        val idle = if (focusLeft > 0L) "Focus mode · ${fmtDur(focusLeft)} left"
                   else if (rules.isEmpty()) (if (Schedules.anyOn(app)) "Schedules on" else "Today list on")
                   else "Watching ${rules.size} app${if (rules.size == 1) "" else "s"}"
        if (pkg == null || pkg == app.packageName || pkg in homes) return idle
        val live = isLive && pkg == fg
        val web = live && fgBrowser != null
        if (!web && launchable.isNotEmpty() && pkg !in launchable) return idle

        val moment = Moment(app, pkg, now, rules[pkg], used,
            openedAt = if (live) fgStart else null, lastLeftAt = if (live) lastLeft[pkg] else null,
            openCount = opens, web = web)
        for (policy in Policies.all) policy.check(moment, actions)?.let { return it }
        return idle
    }

    /** What policies are allowed to do. */
    private val actions = object : Actions {
        override fun block(pkg: String, mode: String) = this@Enforcer.block(pkg, mode)
        override fun name(pkg: String) = this@Enforcer.name(pkg)
        override fun notifyOnce(pkg: String, tag: String, title: String, text: String, toast: Boolean): Boolean {
            if (!alerts.once("$pkg|$tag")) return false
            Notes.alert(app, pkg, title, text)
            if (toast) Toast.makeText(app, "$title. $text", Toast.LENGTH_LONG).show()
            return true
        }
    }

    /**
     * Sends the app to the home screen and shows the block screen on top.
     * The block screen is a normal screen: Back or Close always leaves it.
     */
    private fun block(pkg: String, mode: String) {
        val now = System.currentTimeMillis()
        // Usage records lag, so without Guard the same app may look "open" for a while: don't re-show too often.
        val gap = if (isLive) 1_500L else 20_000L
        if (pkg == lastBlockPkg && now - lastBlockAt < gap) return
        lastBlockPkg = pkg
        lastBlockAt = now

        // A website is closed with Back, which leaves the page (or the tab) instead of the whole browser.
        val web = isLive && fgBrowser != null && pkg == fg
        val intent = BlockActivity.intent(app, mode, pkg, web)
        val nudge = mode == BlockActivity.NUDGE || mode == BlockActivity.OPENS_NUDGE
        val g = Guard.instance
        if (g != null) {
            if (!nudge) g.performGlobalAction(if (web) AccessibilityService.GLOBAL_ACTION_BACK else AccessibilityService.GLOBAL_ACTION_HOME)
            handler.postDelayed({ open(g, intent) }, if (nudge) 0L else 300L)
        } else {
            open(app, intent)
        }
    }

    private var protectionShown = false

    /** Accessibility switched off while there is something to enforce: say so, and keep saying it. */
    private fun checkProtection(now: Long) {
        val needed = rules.isNotEmpty() || Focus.active(app, now) || Schedules.anyOn(app) || Strict.active(app, now)
        val off = needed && !Guard.isEnabled(app)
        Protection.guardOff = off
        if (off == protectionShown) return
        protectionShown = off
        if (off) Notes.protectionOff(app, Protection.lockWhenOff(app)) else Notes.clearProtectionOff(app)
    }

    /** Strict mode: leave a Settings or uninstall screen that shows LimitLock, then say why. */
    fun closeGuarded(g: Guard, pkg: String) {
        val now = System.currentTimeMillis()
        if (now - strictBlockAt < 1_500L) return
        strictBlockAt = now
        g.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        handler.postDelayed({ g.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }, 150L)
        handler.postDelayed({ open(g, BlockActivity.intent(app, BlockActivity.STRICT, pkg)) }, 450L)
    }

    /** Sunday from 7 PM: one notification with how the week went. */
    private fun maybeSendWeekly(now: Long) {
        if (!Config.weeklyOn(app) || !WeekReview.isReviewTime(now) || !alerts.once("weekly")) return
        thread(name = "week-review", isDaemon = true) {
            runCatching {
                UsageHistory.sync(app, now)
                val r = WeekReview.build(app, now)
                if (r.hasData) Notes.week(app, r.headline(), r.notificationText())
            }
        }
    }

    private fun open(ctx: Context, intent: Intent) {
        try { ctx.startActivity(intent) } catch (e: Exception) { Log.w(TAG, "could not show block screen", e) }
    }

    /** Once a day after 9:30 PM: how each limited app went. */
    private fun maybeSendSummary(now: Long, used: (String) -> Long) {
        if (!Config.summaryOn(app) || Config.minuteOfDay(now) < Config.SUMMARY_AT_MIN) return
        val (done, total) = Tasks.count(app, Day.start(now))
        if (rules.isEmpty() && total == 0) return
        if (!alerts.once("summary")) return
        val taskLine = if (total > 0) "Tasks: $done of $total done" else null
        if (rules.isEmpty()) {
            Notes.alert(app, "summary", "Today: $done of $total tasks done",
                Tasks.today(app, now).joinToString("\n") { (if (it.done) "✓ " else "○ ") + it.title })
            return
        }
        val lines = rules.entries.sortedByDescending { used(it.key) }.map { (pkg, r) ->
            val u = used(pkg)
            "${name(pkg)}: ${fmtDur(u)} of ${fmtMin(r.limitMin)}${if (u > r.limitMs + 60_000L) " (over)" else ""}"
        }
        val kept = rules.count { used(it.key) <= it.value.limitMs + 60_000L }   // a Block app can run a few seconds past
        Notes.alert(app, "summary", "Today: $kept of ${rules.size} limits kept", (listOfNotNull(taskLine) + lines).joinToString("\n"))
    }

    private fun refreshPackages(now: Long) {
        if (launchable.isNotEmpty() && now - pkgsAt < 60_000L) return
        pkgsAt = now
        val pm = app.packageManager
        homes = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }.toSet()
        launchable = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName }.toSet()
    }

    fun name(pkg: String): String = names.getOrPut(pkg) {
        try { app.packageManager.getApplicationLabel(app.packageManager.getApplicationInfo(pkg, 0)).toString() }
        catch (_: Exception) { pkg }
    }

    private fun setNote(text: String, now: Long = System.currentTimeMillis()) {
        lastNote = text
        postCard(now)
    }

    /** Re-posts the lock screen card, but only when what it says has changed. */
    private fun postCard(now: Long) {
        if (!WatchService.running || !::app.isInitialized) return
        val c = LockCard.read(app, lastNote, screenTime(now), now)
        if (c == lastCard) return
        lastCard = c
        try { app.getSystemService(NotificationManager::class.java).notify(Notes.SERVICE_ID, LockCard.build(app, c)) }
        catch (_: Exception) {}
    }

    /** Tasks or focus changed outside the engine: redraw the card now. Main thread. */
    fun refreshCard() {
        lastCard = null
        postCard(System.currentTimeMillis())
    }

    /** The card shows the card for the service's first post too. */
    fun cardFor(status: String): android.app.Notification {
        val now = System.currentTimeMillis()
        return LockCard.build(app, LockCard.read(app, status, screenTime(now), now).also { lastCard = it })
    }

    /** Today's screen time for the card, worked out at most once a minute. Same count as the Screen time page. */
    private fun screenTime(now: Long): Long? {
        if (now - screenAt < 60_000L && screenMs != null) return screenMs
        screenAt = now
        val counts = when {
            isLive -> liveUsage(now)
            polled?.dayStart == Day.start(now) -> polled!!.all(now)
            else -> null
        }
        val keep = UsageHistory.appFilter(app)
        screenMs = counts?.filterKeys(keep)?.values?.sum()
        return screenMs
    }
}
