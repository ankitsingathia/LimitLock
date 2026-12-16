package com.limitlock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.limitlock.core.fmtClock
import com.limitlock.schedule.Schedule

private class Preset(val name: String, val days: Set<Int>, val start: Int, val end: Int)

private val PRESETS = listOf(
    Preset("Work hours", (1..5).toSet(), 9 * 60, 18 * 60),
    Preset("Study time", (1..7).toSet(), 18 * 60, 21 * 60),
    Preset("Bedtime", (1..7).toSet(), 23 * 60, 6 * 60),
)

/** Body of the sheet that adds or edits one schedule. */
@Composable
fun ScheduleSheetContent(
    initial: Schedule?,
    apps: List<AppInfo>?,
    active: Boolean,
    onSave: (Schedule) -> Unit,
    onRemove: () -> Unit,
) {
    val p = LocalPalette.current
    val key = initial?.id ?: "new"
    var name by remember(key) { mutableStateOf(initial?.name ?: "") }
    var days by remember(key) { mutableStateOf(initial?.days ?: (1..5).toSet()) }
    var start by remember(key) { mutableIntStateOf(initial?.start ?: 9 * 60) }
    var end by remember(key) { mutableIntStateOf(initial?.end ?: 18 * 60) }
    var chosen by remember(key) { mutableStateOf(initial?.apps ?: emptySet()) }
    val locked = active

    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp)) {
        Text(if (initial == null) "New schedule" else "Edit schedule", style = MaterialTheme.typography.titleLarge, color = p.ink)
        Text(
            "The apps you pick stay closed on these days and times, whatever their daily limit.",
            style = MaterialTheme.typography.bodyMedium, color = p.muted, modifier = Modifier.padding(top = 4.dp),
        )
        if (locked) Notice("This schedule is running. You can change it after ${fmtClock(initial?.end ?: end)}.")

        if (initial == null) {
            Label("Start from", top = 24.dp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PRESETS.forEach { pr ->
                    Pill(pr.name, selected = name == pr.name && days == pr.days && start == pr.start && end == pr.end) {
                        name = pr.name; days = pr.days; start = pr.start; end = pr.end
                    }
                }
            }
        }

        Label("Name", top = 24.dp)
        BasicTextField(
            value = name, onValueChange = { if (it.length <= 30) name = it }, enabled = !locked, singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = p.ink), cursorBrush = SolidColor(p.ink),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, p.line, RoundedCornerShape(14.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp),
            decorationBox = { inner ->
                if (name.isEmpty()) Text("Work hours, study, bedtime…", style = MaterialTheme.typography.bodyLarge, color = p.muted)
                inner()
            },
        )

        Label("Days", top = 24.dp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Schedule.DAY_SHORT.forEachIndexed { i, d ->
                val day = i + 1
                val on = day in days
                Box(
                    Modifier.size(40.dp).clip(CircleShape)
                        .background(if (on) p.ink else p.surface)
                        .border(1.dp, if (on) p.ink else p.line, CircleShape)
                        .clickable(enabled = !locked) { days = if (on) days - day else days + day },
                    contentAlignment = Alignment.Center,
                ) { Text(d.take(1), style = Numbers.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium), color = if (on) p.bg else p.ink) }
            }
        }

        Label("Time", top = 24.dp)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(1.dp, p.line, RoundedCornerShape(16.dp))) {
            TimeRow("From", start, !locked) { start = it }
            Hairline(16.dp)
            TimeRow("Until", end, !locked) { end = it }
        }
        Text(
            when {
                start == end -> "Same start and end: closed all day."
                end < start -> "Runs past midnight, until ${fmtClock(end)} the next morning."
                else -> ""
            },
            style = MaterialTheme.typography.bodySmall, color = p.muted, modifier = Modifier.padding(top = 8.dp, start = 4.dp),
        )

        Label("Apps · ${chosen.size} chosen", top = 20.dp)
        AppChecklist(apps, chosen, enabled = !locked) { chosen = it }

        val ready = !locked && name.isNotBlank() && days.isNotEmpty() && chosen.isNotEmpty()
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = {
                onSave(
                    (initial ?: Schedule(name = "", apps = emptySet(), days = emptySet(), start = 0, end = 0))
                        .copy(name = name.trim(), apps = chosen, days = days, start = start, end = end)
                )
            },
            enabled = ready,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = p.ink, contentColor = p.bg,
                disabledContainerColor = p.track, disabledContentColor = p.muted,
            ),
        ) {
            Text(
                when {
                    chosen.isEmpty() && !locked -> "Pick at least one app"
                    initial == null -> "Add schedule"
                    else -> "Save changes"
                },
                style = MaterialTheme.typography.labelLarge,
            )
        }
        if (initial != null) TextButton(onClick = onRemove, enabled = !locked, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text("Delete schedule", style = MaterialTheme.typography.labelLarge, color = if (locked) p.line else p.block)
        }
    }
}

/** Searchable app list with round ticks. Chosen apps float to the top. Shared by schedules and tasks. */
@Composable
internal fun AppChecklist(apps: List<AppInfo>?, chosen: Set<String>, enabled: Boolean, onChange: (Set<String>) -> Unit) {
    val p = LocalPalette.current
    var query by remember { mutableStateOf("") }
    BasicTextField(
        value = query, onValueChange = { query = it }, singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = p.ink), cursorBrush = SolidColor(p.ink),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.track)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        decorationBox = { inner ->
            if (query.isEmpty()) Text("Search apps", style = MaterialTheme.typography.bodyLarge, color = p.muted)
            inner()
        },
    )
    Spacer(Modifier.height(6.dp))
    if (apps == null) {
        Text("Loading apps…", style = MaterialTheme.typography.bodyMedium, color = p.muted, modifier = Modifier.padding(vertical = 12.dp))
        return
    }
    val q = query.trim().lowercase()
    val shown = apps.filter { q.isEmpty() || it.label.lowercase().contains(q) }.sortedBy { if (it.pkg in chosen) 0 else 1 }
    shown.forEach { a ->
        val on = a.pkg in chosen
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .clickable(enabled = enabled) { onChange(if (on) chosen - a.pkg else chosen + a.pkg) }
                .padding(vertical = 8.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(a, 36.dp)
            Spacer(Modifier.width(14.dp))
            Text(a.label, style = MaterialTheme.typography.bodyLarge, color = p.ink, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Box(
                Modifier.size(24.dp).clip(CircleShape)
                    .background(if (on) p.ink else p.surface)
                    .border(1.5.dp, if (on) p.ink else p.line, CircleShape),
                contentAlignment = Alignment.Center,
            ) { if (on) Icon(Icons.Filled.Check, null, tint = p.bg, modifier = Modifier.size(16.dp)) }
        }
    }
    if (shown.isEmpty()) Text("No app matches \"$query\".", style = MaterialTheme.typography.bodyMedium,
        color = p.muted, modifier = Modifier.padding(vertical = 12.dp))
}