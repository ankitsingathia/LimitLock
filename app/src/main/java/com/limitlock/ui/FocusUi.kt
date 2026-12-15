package com.limitlock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import com.limitlock.core.fmtClock
import com.limitlock.core.fmtMin
import com.limitlock.focus.Focus

/** Home-screen card: a Start button, or a live countdown while focus is on. */
@Composable
fun FocusCard(
    until: Long,
    startedAt: Long,
    nowOverride: Long? = null,
    onStart: () -> Unit,
    onUndo: () -> Unit,
) {
    val p = LocalPalette.current
    var now by remember { mutableLongStateOf(nowOverride ?: System.currentTimeMillis()) }
    val active = until > now
    if (nowOverride == null) LaunchedEffect(active) {
        while (true) { delay(1_000); now = System.currentTimeMillis() }
    }

    if (!active) {
        Row(
            Modifier.padding(top = 24.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface)
                .clickable(onClick = onStart).padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Focus mode", style = MaterialTheme.typography.titleMedium, color = p.ink)
                Text(
                    "Close every app except calls, messages, clock and camera. Up to 4 hours.",
                    style = MaterialTheme.typography.bodySmall, color = p.muted,
                )
            }
            Spacer(Modifier.width(14.dp))
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(p.ink).padding(horizontal = 18.dp, vertical = 10.dp),
            ) { Text("Start", style = MaterialTheme.typography.labelLarge, color = p.bg) }
        }
        return
    }

    val undoLeft = ((startedAt + Focus.UNDO_MS - now) / 1000).toInt()
    val endMinute = java.util.Calendar.getInstance().apply { timeInMillis = until }
        .let { it.get(java.util.Calendar.HOUR_OF_DAY) * 60 + it.get(java.util.Calendar.MINUTE) }
    Column(
        Modifier.padding(top = 24.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(p.ink).padding(20.dp),
    ) {
        Text("FOCUS MODE ON", style = MaterialTheme.typography.labelSmall, color = p.bg.copy(alpha = 0.6f))
        Text(
            clock(until - now),
            style = Numbers.copy(fontSize = 48.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1.5).sp),
            color = p.bg,
        )
        Text(
            "Ends at ${fmtClock(endMinute)}. Every other app closes the moment it opens.",
            style = MaterialTheme.typography.bodySmall, color = p.bg.copy(alpha = 0.7f),
        )
        if (undoLeft > 0) Text(
            "Started by mistake? Undo (${undoLeft}s)",
            style = MaterialTheme.typography.labelLarge, color = if (p.dark) LightPalette.accent else DarkPalette.accent,
            modifier = Modifier.padding(top = 12.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onUndo).padding(vertical = 4.dp),
        )
    }
}

/** Bottom-sheet body for choosing how long to focus. */
@Composable
fun FocusSheetContent(
    stillWorks: List<String>,
    guardOn: Boolean,
    onStart: (Int) -> Unit,
    onEnableGuard: () -> Unit,
) {
    val p = LocalPalette.current
    var minutes by remember { mutableIntStateOf(60) }

    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp)) {
        Text("Focus mode", style = MaterialTheme.typography.titleLarge, color = p.ink)
        Text(
            "Every app closes the moment you open it, until the timer ends.",
            style = MaterialTheme.typography.bodyMedium, color = p.muted,
        )

        Label("How long", top = 28.dp)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RoundStep("−", enabled = minutes > Focus.MIN_MIN) { minutes = (minutes - if (minutes <= 30) 5 else 15).coerceAtLeast(Focus.MIN_MIN) }
            Text(
                bigDuration(minutes * 60_000L, 46.sp, 22.sp, p.muted),
                style = Numbers.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp),
                color = p.ink, textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
            )
            RoundStep("+", enabled = minutes < Focus.MAX_MIN) { minutes = (minutes + if (minutes < 30) 5 else 15).coerceAtMost(Focus.MAX_MIN) }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(25, 45, 60, 90, 120, 180, 240).forEach { m -> Pill(fmtMin(m), selected = minutes == m) { minutes = m } }
        }
        Text("4 hours at most.", style = MaterialTheme.typography.bodySmall, color = p.muted, modifier = Modifier.padding(top = 10.dp))

        if (stillWorks.isNotEmpty()) {
            Label("Still works", top = 24.dp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                stillWorks.forEach { name ->
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).border(1.dp, p.line, RoundedCornerShape(50))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) { Text(name, style = MaterialTheme.typography.labelLarge, color = p.ink) }
                }
            }
        }

        if (guardOn) Notice("Once it starts it can't be stopped. You get 1 minute to undo a mistake.")
        else Column(
            Modifier.padding(top = 20.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(p.block.copy(alpha = if (p.dark) 0.16f else 0.09f)).clickable(onClick = onEnableGuard).padding(14.dp),
        ) {
            Text("Turn on Accessibility first", style = MaterialTheme.typography.titleSmall, color = p.block)
            Text(
                "Focus needs it to close apps the instant they open. Tap here to open the setting.",
                style = MaterialTheme.typography.bodySmall, color = p.ink,
            )
        }

        Spacer(Modifier.height(24.dp))
        Button(
            onClick = { onStart(minutes) },
            enabled = guardOn,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = p.ink, contentColor = p.bg,
                disabledContainerColor = p.track, disabledContentColor = p.muted,
            ),
        ) { Text("Start focus for ${fmtMin(minutes)}", style = MaterialTheme.typography.labelLarge) }
    }
}
