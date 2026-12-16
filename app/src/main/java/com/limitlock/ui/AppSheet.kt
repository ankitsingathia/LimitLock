package com.limitlock.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.limitlock.core.fmtDur
import com.limitlock.core.fmtMin
import com.limitlock.limits.Levels
import com.limitlock.limits.Rule
import com.limitlock.limits.RuleStore
import com.limitlock.limits.streak

private const val MIN_LIMIT = 5
private const val MAX_LIMIT = 12 * 60

/** Body of the bottom sheet used to add or change one app's limit. */
@Composable
fun AppSheetContent(
    app: AppInfo,
    usedToday: Long,
    existing: Rule?,
    hasPending: Boolean,
    pend: Rule?,
    history: List<Pair<Long, Long>>?,
    now: Long = System.currentTimeMillis(),
    onSave: (Rule) -> Unit,
    onRemove: () -> Unit,
    opensToday: Int = 0,
) {
    val p = LocalPalette.current
    var minutes by remember(app.pkg) { mutableIntStateOf(existing?.limitMin ?: 60) }
    var level by remember(app.pkg) { mutableIntStateOf(existing?.level ?: 2) }
    var pause by remember(app.pkg) { mutableStateOf(existing?.pause ?: false) }
    var opens by remember(app.pkg) { mutableIntStateOf(existing?.opens ?: 0) }
    val locked = RuleStore.isLocked(existing, now)
    val draft = Rule(minutes, level, pause = pause, opens = opens)
    val waits = existing != null && locked && RuleStore.isLooser(existing, draft)
    val unchanged = existing != null && existing.limitMin == minutes && existing.level == level &&
        existing.pause == pause && existing.opens == opens

    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(app, 52.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(app.label, style = MaterialTheme.typography.titleLarge, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (existing == null) "${fmtDur(usedToday)} today · no limit yet" else "${fmtDur(usedToday)} used today",
                    style = MaterialTheme.typography.bodyMedium, color = p.muted,
                )
            }
        }

        Label("Daily limit", top = 28.dp)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RoundStep("−", enabled = minutes > MIN_LIMIT) { minutes = stepDown(minutes) }
            Text(
                bigDuration(minutes * 60_000L, 46.sp, 22.sp, p.muted),
                style = Numbers.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp),
                color = p.ink, textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
            )
            RoundStep("+", enabled = minutes < MAX_LIMIT) { minutes = stepUp(minutes) }
        }
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(15, 30, 45, 60, 90, 120, 180).forEach { m ->
                Pill(fmtMin(m), selected = minutes == m) { minutes = m }
            }
        }

        Label("How strict", top = 28.dp)
        LevelSelector(level) { level = it }
        Spacer(Modifier.height(14.dp))
        Levels.points(level).forEach { point ->
            Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.padding(top = 7.dp).size(5.dp).clip(CircleShape).background(p.level(level)))
                Spacer(Modifier.width(10.dp))
                Text(point, style = MaterialTheme.typography.bodyMedium, color = p.ink)
            }
        }

        Label("Opens a day", top = 28.dp)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OPEN_CHOICES.forEach { n -> Pill(if (n == 0) "No limit" else "$n", selected = opens == n) { opens = n } }
        }
        Text(
            if (opens == 0) "For quick checks that add up. Opened $opensToday time${if (opensToday == 1) "" else "s"} today."
            else "Opened $opensToday of $opens today. Past $opens, " + when (level) {
                1 -> "you get one notification."
                2 -> "each extra open shows a reminder first."
                else -> "it stays closed until midnight."
            },
            style = MaterialTheme.typography.bodySmall, color = p.muted, modifier = Modifier.padding(top = 10.dp, start = 4.dp),
        )

        Spacer(Modifier.height(20.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(1.dp, p.line, RoundedCornerShape(16.dp))
                .clickable { pause = !pause }.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Pause before opening", style = MaterialTheme.typography.titleSmall, color = p.ink)
                Text(
                    "A 10-second breather each time you open it. Skipped if you come straight back.",
                    style = MaterialTheme.typography.bodySmall, color = p.muted,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = pause, onCheckedChange = { pause = it },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = p.accent, checkedThumbColor = p.onAccent,
                    uncheckedTrackColor = p.track, uncheckedThumbColor = p.muted, uncheckedBorderColor = p.line,
                ),
            )
        }

        if (!history.isNullOrEmpty() && history.any { it.second > 0 }) {
            Label("Last 7 days", top = 28.dp)
            WeekChart(history, (existing?.limitMs ?: minutes * 60_000L), p.level(existing?.level ?: level))
        }

        when {
            waits -> Notice("Block is locked for today. This change will start tomorrow; until then the current limit stays.")
            hasPending -> Notice(
                if (pend == null) "Waiting for tomorrow: this limit will be removed."
                else "Waiting for tomorrow: ${fmtMin(pend.limitMin)} · ${Levels.name(pend.level)}" +
                    (if (pend.opens > 0) " · ${pend.opens} opens." else ".")
            )
            locked -> Notice("Block is locked for today. You can make it stricter now; anything looser starts tomorrow.")
        }

        Spacer(Modifier.height(24.dp))
        Button(
            onClick = { onSave(draft) },
            enabled = !unchanged,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = p.ink, contentColor = p.bg,
                disabledContainerColor = p.track, disabledContentColor = p.muted,
            ),
        ) {
            Text(
                when { existing == null -> "Set limit"; waits -> "Save for tomorrow"; else -> "Save changes" },
                style = MaterialTheme.typography.labelLarge,
            )
        }
        if (existing != null) TextButton(onClick = onRemove, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(
                if (locked) "Remove limit (from tomorrow)" else "Remove limit",
                style = MaterialTheme.typography.labelLarge, color = p.block,
            )
        }
    }
}

private val OPEN_CHOICES = listOf(0, 5, 10, 15, 20, 30)

private fun stepUp(m: Int) = (if (m < 60) m + 5 else m + 15).coerceAtMost(MAX_LIMIT)
private fun stepDown(m: Int) = (if (m <= 60) m - 5 else m - 15).coerceAtLeast(MIN_LIMIT)

@Composable
internal fun Label(text: String, top: androidx.compose.ui.unit.Dp) {
    Text(
        text.uppercase(), style = MaterialTheme.typography.labelSmall, color = LocalPalette.current.muted,
        modifier = Modifier.padding(top = top, bottom = 12.dp),
    )
}

@Composable
internal fun RoundStep(sign: String, enabled: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier.size(52.dp).clip(CircleShape).border(1.dp, p.line, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(sign, fontFamily = Onest, fontSize = 26.sp, color = if (enabled) p.ink else p.line)
    }
}

@Composable
internal fun Pill(text: String, selected: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier.clip(RoundedCornerShape(50))
            .background(if (selected) p.ink else p.surface)
            .border(1.dp, if (selected) p.ink else p.line, RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp),
    ) {
        Text(text, style = Numbers.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium), color = if (selected) p.bg else p.ink)
    }
}

@Composable
private fun LevelSelector(level: Int, onChange: (Int) -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.track).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (l in 1..3) {
            val selected = l == level
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                    .background(if (selected) p.surface else p.track)
                    .clickable { onChange(l) }.padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LevelDot(l)
                    Spacer(Modifier.width(6.dp))
                    Text(Levels.name(l), style = MaterialTheme.typography.labelLarge, color = if (selected) p.ink else p.muted)
                }
                Text("Level $l", style = MaterialTheme.typography.bodySmall, color = p.muted)
            }
        }
    }
    Text(
        Levels.tagline(level), style = MaterialTheme.typography.titleSmall, color = p.level(level),
        modifier = Modifier.padding(top = 14.dp),
    )
}

@Composable
internal fun Notice(text: String) {
    val p = LocalPalette.current
    Row(
        Modifier.padding(top = 20.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.track).padding(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(Icons.Filled.Lock, null, tint = p.ink, modifier = Modifier.size(16.dp).padding(top = 1.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = p.ink)
    }
}

/** Seven bars, one per day, with the limit drawn as a dashed line. */
@Composable
private fun WeekChart(days: List<Pair<Long, Long>>, limitMs: Long, overColor: androidx.compose.ui.graphics.Color) {
    val p = LocalPalette.current
    val top = (maxOf(days.maxOf { it.second }, limitMs) * 1.15f).coerceAtLeast(1f)
    val avg = days.dropLast(1).map { it.second }.let { if (it.isEmpty()) 0L else it.sum() / it.size }
    val dayFmt = remember { SimpleDateFormat("EEE", Locale.getDefault()) }

    val run = streak(days, limitMs)
    val kept = days.dropLast(1).count { it.second <= limitMs }
    Row(Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(bigDuration(avg, 24.sp, 15.sp, p.muted), style = Numbers.copy(fontWeight = FontWeight.SemiBold), color = p.ink)
            Text("average a day", style = MaterialTheme.typography.bodySmall, color = p.muted)
        }
        Column(Modifier.weight(1f)) {
            Text(
                androidx.compose.ui.text.buildAnnotatedString {
                    withStyle(androidx.compose.ui.text.SpanStyle(fontSize = 24.sp)) { append("$run") }
                    withStyle(androidx.compose.ui.text.SpanStyle(fontSize = 15.sp, color = p.muted)) { append(if (run == 1) " day" else " days") }
                },
                style = Numbers.copy(fontWeight = FontWeight.SemiBold), color = if (run >= 3) p.accent else p.ink,
            )
            Text("in a row within limit", style = MaterialTheme.typography.bodySmall, color = p.muted)
        }
    }
    Text(
        "Kept to this limit on $kept of the last ${days.size - 1} days.",
        style = MaterialTheme.typography.bodySmall, color = p.muted, modifier = Modifier.padding(top = 10.dp),
    )
    Spacer(Modifier.height(14.dp))
    Canvas(Modifier.fillMaxWidth().height(110.dp)) {
        val slot = size.width / days.size          // same slots as the day labels below
        val barW = slot * 0.64f
        days.forEachIndexed { i, (_, ms) ->
            val h = (ms / top) * size.height
            val x = i * slot + (slot - barW) / 2
            val color = when {
                ms > limitMs -> overColor
                i == days.lastIndex -> p.ink
                else -> p.ink.copy(alpha = 0.28f)
            }
            drawRoundRect(p.track, Offset(x, 0f), Size(barW, size.height), CornerRadius(8f, 8f))
            if (h > 0f) drawRoundRect(color, Offset(x, size.height - h), Size(barW, h), CornerRadius(8f, 8f))
        }
        val y = size.height - (limitMs / top) * size.height
        drawLine(
            p.muted, Offset(0f, y), Offset(size.width, y), strokeWidth = 2f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
        )
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        days.forEachIndexed { i, (start, _) ->
            Text(
                dayFmt.format(Date(start)).take(1), style = MaterialTheme.typography.labelMedium,
                color = if (i == days.lastIndex) p.ink else p.muted,
                textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
            )
        }
    }
}
