package com.limitlock.engine

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.limitlock.core.Day
import com.limitlock.core.fmtClock
import com.limitlock.core.fmtDur
import com.limitlock.core.fmtMin
import com.limitlock.engine.policy.PauseGate
import com.limitlock.focus.Focus
import com.limitlock.limits.ExtraTime
import com.limitlock.schedule.Schedules
import com.limitlock.tasks.Tasks
import com.limitlock.limits.RuleStore
import com.limitlock.settings.Config
import com.limitlock.strict.Strict
import com.limitlock.web.Sites
import com.limitlock.ui.AppInfo
import com.limitlock.ui.BlockContent
import com.limitlock.ui.BlockScreen
import com.limitlock.ui.LimitTheme

/**
 * Shown over an app that has been closed. A normal screen, never a trap:
 * Back and the main button always leave it to the home screen.
 */
class BlockActivity : ComponentActivity() {
    private val content = mutableStateOf<BlockContent?>(null)
    private val shownAt = mutableLongStateOf(System.currentTimeMillis())
    private var mode = LIMIT
    private var pkg = ""
    private var web = false
    private var extraArmed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        load(intent)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave()
        })
        setContent {
            LimitTheme(dark = true) {
                content.value?.let { c ->
                    BlockScreen(c, shownAt.longValue, onPrimary = ::leave, onSecondary = ::secondary)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        load(intent)
    }

    private fun load(i: Intent) {
        mode = i.getStringExtra(EXTRA_MODE) ?: LIMIT
        if (i.getStringExtra(EXTRA_PKG) != pkg) extraArmed = false
        pkg = i.getStringExtra(EXTRA_PKG) ?: ""
        web = i.getBooleanExtra(EXTRA_WEB, false)
        val appLabel = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault("This app")
        // On a website the screens talk about the site, so it's clear why the browser page went away.
        val label = if (web) Sites.siteOf(pkg) ?: appLabel else appLabel
        val icon = runCatching { packageManager.getApplicationIcon(pkg).toBitmap(192, 192).asImageBitmap() }.getOrNull()
        val app = AppInfo(pkg, label, icon)
        val rule = RuleStore.all(this)[pkg]
        val now = System.currentTimeMillis()
        if (content.value == null || now - shownAt.longValue > BREAK_RESET_MS) shownAt.longValue = now
        val lock = if (mode == TASK) Tasks.lockFor(this, pkg, now) else null
        taskId = lock?.id ?: 0L
        val base = when (mode) {
            STRICT -> BlockContent(
                app, "Strict mode is on",
                "Settings pages that can switch LimitLock off or remove it stay closed until it ends. Everything else works as usual.",
                primary = "Close", countdownTo = Strict.until(this, now), showBreak = false,
            )
            PROTECTION -> BlockContent(
                app, "LimitLock is\nswitched off",
                "While Accessibility is off for LimitLock, every app with a limit stays closed. Switch it back on to use $label within its limit.",
                primary = "Close", secondary = "Turn back on", showBreak = false,
            )
            OPENS -> BlockContent(
                app, "$label is done\nfor today",
                "You opened it ${rule?.opens ?: 0} times, your limit for a day. It opens again at midnight, in ${fmtDur(Day.untilMidnight(now))}.",
                primary = "Close",
            )
            OPENS_NUDGE -> BlockContent(
                app, "That's open number ${(rule?.opens ?: 0) + 1}",
                "Your limit for $label is ${rule?.opens ?: 0} opens a day. Did you mean to open it?",
                primary = "Close $label", secondary = "Keep using",
            )
            TASK -> BlockContent(
                app, "First things first",
                if (lock != null) "$label opens once this is done. Tick it off here or in LimitLock."
                else "$label is free to open again.",
                primary = "Close", secondary = if (lock != null) "It's done, open $label" else "Open $label",
                task = lock?.title, taskLabel = "Do this first",
            )
            FOCUS -> BlockContent(
                app, "Focus mode is on",
                "$label stays closed until focus ends. Calls and messages still work.",
                primary = "Close", countdownTo = Focus.until(this),
            )
            QUIET -> BlockContent(
                app, "Quiet hours",
                "$label and your other limited apps open again at ${fmtClock(Config.quietEnd(this))}.",
                primary = "Close",
            )
            SCHEDULE -> {
                val s = Schedules.activeFor(this, pkg, now)
                BlockContent(
                    app, "$label is off\nright now",
                    when {
                        s == null -> "A schedule you set keeps it closed for now."
                        s.start == s.end -> "${s.name} keeps it closed all day today."
                        else -> "${s.name} keeps it closed until ${fmtClock(s.end)}."
                    },
                    primary = "Close",
                )
            }
            PAUSE -> {
                val used = runCatching { Enforcer.liveUsage(now)[pkg] ?: 0L }.getOrDefault(0L)
                BlockContent(
                    app, "Take a breath",
                    "You're opening $label. " + when {
                        rule != null -> "${fmtDur(used)} of ${fmtMin(rule.limitMin)} used today."
                        else -> "${fmtDur(used)} used today."
                    } + " Still want it?",
                    primary = "Not now", secondary = "Open $label",
                    secondaryEnabledAt = now + PAUSE_MS, showBreak = false,
                )
            }
            NUDGE -> BlockContent(
                app, "Time's up on $label",
                "You've had your ${rule?.let { fmtMin(it.limitMin) } ?: "time"} for today. This is a good moment to stop.",
                primary = "Close $label", secondary = "Keep using",
            )
            else -> BlockContent(
                app, "$label is done\nfor today",
                if (extraArmed) "Take 30 seconds to decide. The extra ${ExtraTime.MINUTES} minutes are once a day, and then it closes until midnight."
                else "You used your full ${rule?.let { fmtMin(it.limitMin) } ?: "time"}. It opens again at midnight, in ${fmtDur(Day.untilMidnight(now))}.",
                primary = "Close",
                secondary = if (ExtraTime.canAsk(this, pkg, now)) {
                    if (extraArmed) "Use ${ExtraTime.MINUTES} more minutes" else "${ExtraTime.MINUTES} more minutes"
                } else null,
                secondaryEnabledAt = if (extraArmed) armedAt + ExtraTime.WAIT_MS else null,
            )
        }
        // Every screen points at the Today list: the focus task while focusing, otherwise the next task.
        val focusTask = if (mode == FOCUS) Focus.task(this, now) else null
        content.value = when {
            base.task != null -> base
            focusTask != null -> base.copy(task = focusTask, taskLabel = "You're working on")
            else -> Tasks.next(this, now)?.let { base.copy(task = it.title) } ?: base
        }
    }

    private var taskId = 0L

    private var armedAt = 0L

    /** The quiet button under the main one. Its meaning depends on the screen. */
    private fun secondary() {
        when (mode) {
            PAUSE -> { PauseGate.allow(pkg); openApp() }
            TASK -> {
                if (taskId != 0L) {
                    Tasks.setDone(this, taskId, true)
                    LockCard.refresh(this)
                }
                PauseGate.allow(pkg)
                openApp()
            }
            PROTECTION -> {
                runCatching { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                finish()
            }
            NUDGE, OPENS_NUDGE -> finish()   // "Keep using": the app is still behind this screen
            LIMIT -> {
                if (!extraArmed) {
                    // First tap only starts a 30-second wait; going over should be a choice, not a reflex.
                    extraArmed = true
                    armedAt = System.currentTimeMillis()
                    load(intent)
                } else if (ExtraTime.grant(this, pkg)) {
                    PauseGate.allow(pkg)
                    openApp()
                } else finish()
            }
            else -> finish()
        }
    }

    private fun openApp() {
        // A website was closed with Back: finishing returns to the browser.
        if (web) { finish(); return }
        val launch = packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (launch != null) runCatching { startActivity(launch) }
        finish()
    }

    /** Leave to the home screen. For a nudge, "Keep using" just finishes and the app is still there. */
    private fun leave() {
        try {
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {}
        finish()
    }

    companion object {
        const val LIMIT = "limit"
        const val FOCUS = "focus"
        const val QUIET = "quiet"
        const val NUDGE = "nudge"
        const val SCHEDULE = "schedule"
        const val PAUSE = "pause"
        const val TASK = "task"
        const val OPENS = "opens"
        const val OPENS_NUDGE = "opens_nudge"
        const val STRICT = "strict"
        const val PROTECTION = "protection"
        /** How long the pause before opening lasts before "Open" can be tapped. */
        const val PAUSE_MS = 10_000L
        private const val EXTRA_MODE = "mode"
        private const val EXTRA_PKG = "pkg"
        private const val EXTRA_WEB = "web"
        /** Re-opening the blocked app within this time keeps the break timer running instead of restarting it. */
        private const val BREAK_RESET_MS = 10 * 60_000L

        fun intent(ctx: Context, mode: String, pkg: String, web: Boolean = false): Intent =
            Intent(ctx, BlockActivity::class.java)
                .putExtra(EXTRA_MODE, mode)
                .putExtra(EXTRA_PKG, pkg)
                .putExtra(EXTRA_WEB, web)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
