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
import com.limitlock.usage.DayUsage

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
        baseline = if (DayUsage.hasAccess(app)) DayUsage.range(app, dayStart, now).all(now) else emptyMap()
        liveTotals.clear()
        fg = null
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

    /** A different app is on screen now (null = screen turned off). */
    fun onForeground(pkg: String?, now: Long) {
        if (!liveReady) startLive(now)
        rollDay(now)
        if (pkg == fg) return
        closeSession(now)
        fg = pkg
        fgStart = now
        step(now)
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
        if (fgStart < d) fgStart = d
    }

    // ---------------- the check ----------------

    private fun step(now: Long) {
        if (!::app.isInitialized) return
        if (rulesDirty) { rulesDirty = false; rules = RuleStore.all(app) }
        val focusLeft = Focus.remaining(app, now)
        if (rules.isEmpty() && focusLeft <= 0L && !Schedules.anyOn(app)) {
            // Nothing to enforce, but the lock screen card still shows tasks and screen time.
            if (isLive) rollDay(now)
            maybeSendSummary(now) { 0L }
            setNote("", now)
            return
        }
        refreshPackages(now)

        val cur: String?
        val used: (String) -> Long
        if (isLive) {
            rollDay(now)
            cur = fg
            used = { liveUsed(it, now) }
        } else {
            if (!DayUsage.hasAccess(app)) { setNote("Needs Usage access: open LimitLock"); return }
            val prev = polled
            val du = if (prev != null && prev.dayStart == Day.start(now) && now - polledAt < 20_000L) prev.also { it.pull(app, now) }
                     else DayUsage.today(app).also { polled = it; polledAt = now }
            cur = du.foreground
            used = { du.usedMs(it, now) }
        }
        maybeSendSummary(now, used)
        setNote(decide(cur, now, used, focusLeft), now)
    }

    private fun decide(pkg: String?, now: Long, used: (String) -> Long, focusLeft: Long): String {
        val idle = if (focusLeft > 0L) "Focus mode · ${fmtDur(focusLeft)} left"
                   else if (rules.isEmpty()) "Schedules on"
                   else "Watching ${rules.size} app${if (rules.size == 1) "" else "s"}"
        if (pkg == null || pkg == app.packageName || pkg in homes) return idle
        if (launchable.isNotEmpty() && pkg !in launchable) return idle

        val live = isLive && pkg == fg
        val moment = Moment(app, pkg, now, rules[pkg], used,
            openedAt = if (live) fgStart else null, lastLeftAt = if (live) lastLeft[pkg] else null)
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

        val intent = BlockActivity.intent(app, mode, pkg)
        val g = Guard.instance
        if (g != null) {
            if (mode != BlockActivity.NUDGE) g.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            handler.postDelayed({ open(g, intent) }, if (mode == BlockActivity.NUDGE) 0L else 300L)
        } else {
            open(app, intent)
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
