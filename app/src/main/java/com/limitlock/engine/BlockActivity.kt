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
import com.limitlock.focus.Focus
import com.limitlock.limits.RuleStore
import com.limitlock.settings.Config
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
                    BlockScreen(c, shownAt.longValue, onPrimary = ::leave, onSecondary = { finish() })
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
        val pkg = i.getStringExtra(EXTRA_PKG) ?: ""
        val label = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault("This app")
        val icon = runCatching { packageManager.getApplicationIcon(pkg).toBitmap(192, 192).asImageBitmap() }.getOrNull()
        val app = AppInfo(pkg, label, icon)
        val rule = RuleStore.all(this)[pkg]
        val now = System.currentTimeMillis()
        if (content.value == null || now - shownAt.longValue > BREAK_RESET_MS) shownAt.longValue = now
        content.value = when (mode) {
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
            NUDGE -> BlockContent(
                app, "Time's up on $label",
                "You've had your ${rule?.let { fmtMin(it.limitMin) } ?: "time"} for today. This is a good moment to stop.",
                primary = "Close $label", secondary = "Keep using",
            )
            else -> BlockContent(
                app, "$label is done\nfor today",
                "You used your full ${rule?.let { fmtMin(it.limitMin) } ?: "time"}. It opens again at midnight, in ${fmtDur(Day.untilMidnight(now))}.",
                primary = "Close",
            )
        }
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
        private const val EXTRA_MODE = "mode"
        private const val EXTRA_PKG = "pkg"
        /** Re-opening the blocked app within this time keeps the break timer running instead of restarting it. */
        private const val BREAK_RESET_MS = 10 * 60_000L

        fun intent(ctx: Context, mode: String, pkg: String): Intent =
            Intent(ctx, BlockActivity::class.java)
                .putExtra(EXTRA_MODE, mode)
                .putExtra(EXTRA_PKG, pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
