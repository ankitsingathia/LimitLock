package com.limitlock.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** What the block screen says. Built by BlockActivity, or by tests with fixed values. */
data class BlockContent(
    val app: AppInfo?,
    val headline: String,
    val detail: String,
    val primary: String,
    val secondary: String? = null,
    /** When set, a big live countdown to this time (focus mode). */
    val countdownTo: Long? = null,
    /** The secondary button stays greyed out with a countdown until this time. */
    val secondaryEnabledAt: Long? = null,
    /** The "step away for 5 minutes" card. Off for the short pause before opening. */
    val showBreak: Boolean = true,
    /** A task from the Today list, shown under the text so the moment of distraction points somewhere. */
    val task: String? = null,
    /** What the task line is called: "Next on your list", "You're working on", "Do this first". */
    val taskLabel: String = "Next on your list",
)

const val BREAK_MS = 5 * 60_000L

/**
 * Full-screen "step away" screen. Always leavable: Back and the main button both close it.
 * The 5-minute break timer is a suggestion, not a lock.
 */
@Composable
fun BlockScreen(
    c: BlockContent,
    shownAt: Long,
    nowOverride: Long? = null,
    onPrimary: () -> Unit,
    onSecondary: () -> Unit = {},
) {
    val p = LocalPalette.current
    var now by remember { mutableLongStateOf(nowOverride ?: System.currentTimeMillis()) }
    if (nowOverride == null) LaunchedEffect(Unit) {
        while (true) { delay(1_000); now = System.currentTimeMillis() }
    }

    Column(
        Modifier.fillMaxSize().background(p.bg).systemBarsPadding().padding(horizontal = 28.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Wordmark()
        Spacer(Modifier.weight(1f))

        if (c.countdownTo != null) {
            val left = (c.countdownTo - now).coerceAtLeast(0L)
            Text(clock(left), style = Numbers.copy(fontSize = 64.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-2).sp), color = p.ink)
            Text("left in focus", style = MaterialTheme.typography.bodyMedium, color = p.muted)
            Spacer(Modifier.height(28.dp))
        } else if (c.app != null) {
            Box(Modifier.alpha(0.5f)) { AppIcon(c.app, 72.dp) }
            Spacer(Modifier.height(28.dp))
        }

        Text(
            c.headline, style = MaterialTheme.typography.headlineLarge.copy(fontSize = 30.sp, lineHeight = 36.sp),
            color = p.ink, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(c.detail, style = MaterialTheme.typography.bodyLarge, color = p.muted, textAlign = TextAlign.Center)
        if (c.task != null) {
            Spacer(Modifier.height(22.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.surface).padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(c.taskLabel.uppercase(), style = MaterialTheme.typography.labelSmall, color = p.muted)
                Spacer(Modifier.height(6.dp))
                Text(c.task, style = MaterialTheme.typography.titleMedium, color = p.ink, textAlign = TextAlign.Center)
            }
        }

        if (c.showBreak) {
            Spacer(Modifier.height(36.dp))
            BreakCard(elapsed = now - shownAt)
        }

        Spacer(Modifier.weight(1f))
        Button(
            onClick = onPrimary,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = p.ink, contentColor = p.bg),
        ) { Text(c.primary, style = MaterialTheme.typography.labelLarge) }
        if (c.secondary != null) {
            val wait = ((c.secondaryEnabledAt ?: 0L) - now).coerceAtLeast(0L)
            TextButton(onClick = onSecondary, enabled = wait == 0L, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(
                    if (wait == 0L) c.secondary else "${c.secondary} in ${(wait + 999) / 1000}s",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (wait == 0L) p.muted else p.muted.copy(alpha = 0.5f),
                )
            }
        }
    }
}

@Composable
private fun BreakCard(elapsed: Long) {
    val p = LocalPalette.current
    val left = (BREAK_MS - elapsed).coerceIn(0L, BREAK_MS)
    val done = left == 0L
    val frac = 1f - left.toFloat() / BREAK_MS
    Row(
        Modifier.fillMaxWidth().background(p.surface, RoundedCornerShape(22.dp)).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val w = 5.dp.toPx()
                val box = Size(size.width - w, size.height - w)
                val tl = Offset(w / 2, w / 2)
                drawArc(p.track, 0f, 360f, false, tl, box, style = Stroke(w))
                drawArc(p.accent, -90f, 360f * frac, false, tl, box, style = Stroke(w, cap = StrokeCap.Round))
            }
            Text(
                if (done) "✓" else clock(left),
                style = Numbers.copy(fontSize = if (done) 22.sp else 14.sp, fontWeight = FontWeight.SemiBold),
                color = p.ink,
            )
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (done) "Break done. Nice." else "Step away for 5 minutes",
                style = MaterialTheme.typography.titleMedium, color = p.ink,
            )
            Text(
                if (done) "Your eyes and your evening will thank you."
                else "Put the phone down. Look at something far away, stretch, drink some water.",
                style = MaterialTheme.typography.bodySmall, color = p.muted,
            )
        }
    }
}

/** 4:59 or 1:12:05 */
fun clock(ms: Long): String {
    val s = (ms / 1000).toInt()
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
