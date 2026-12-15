package com.limitlock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.limitlock.core.fmtClock

data class SettingsState(
    val quietOn: Boolean,
    val quietStart: Int,
    val quietEnd: Int,
    val quietActive: Boolean,
    val summaryOn: Boolean,
    val version: String,
    val updatesOn: Boolean = true,
    val updateStatus: String = "",
    val updatesAvailable: Boolean = true,
    val schedules: List<ScheduleItem> = emptyList(),
)

/** One schedule as the Settings list shows it. [active] = running right now, so it can't be changed. */
data class ScheduleItem(val id: String, val name: String, val summary: String, val on: Boolean, val active: Boolean)

@Composable
fun SettingsScreen(
    s: SettingsState,
    onQuiet: (on: Boolean, start: Int, end: Int) -> Unit,
    onSummary: (Boolean) -> Unit,
    onPermissions: () -> Unit,
    onBack: () -> Unit,
    onUpdates: (Boolean) -> Unit = {},
    onCheckNow: () -> Unit = {},
    onSource: () -> Unit = {},
    onAddSchedule: () -> Unit = {},
    onEditSchedule: (String) -> Unit = {},
    onToggleSchedule: (String, Boolean) -> Unit = { _, _ -> },
    onBackup: () -> Unit = {},
    onRestore: () -> Unit = {},
) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize().background(p.bg).systemBarsPadding().verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(start = 4.dp, end = 16.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = p.ink) }
            Text("Settings", style = MaterialTheme.typography.titleLarge, color = p.ink)
        }
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
            SectionHeader("Quiet hours")
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface)) {
                ToggleRow(
                    "Close limited apps at night",
                    "Every app with a limit stays closed during these hours, whatever its level and time left.",
                    s.quietOn, enabled = !s.quietActive,
                ) { onQuiet(it, s.quietStart, s.quietEnd) }
                Column(Modifier.alpha(if (s.quietOn) 1f else 0.45f)) {
                    Hairline(16.dp)
                    val editable = s.quietOn && !s.quietActive
                    TimeRow("From", s.quietStart, editable) { onQuiet(true, it, s.quietEnd) }
                    Hairline(16.dp)
                    TimeRow("Until", s.quietEnd, editable) { onQuiet(true, s.quietStart, it) }
                }
            }
            if (s.quietActive) Row(
                Modifier.padding(top = 10.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Lock, null, tint = p.muted, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    "Quiet hours are running. You can change them after ${fmtClock(s.quietEnd)}.",
                    style = MaterialTheme.typography.bodySmall, color = p.muted,
                )
            }

            SectionHeader("Schedules")
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface)) {
                s.schedules.forEach { sc ->
                    ScheduleRow(sc, onClick = { onEditSchedule(sc.id) }, onToggle = { onToggleSchedule(sc.id, it) })
                    Hairline(16.dp)
                }
                LinkRow(
                    "Add schedule",
                    if (s.schedules.isEmpty()) "Close chosen apps at set times, like work hours or study time" else "",
                    onAddSchedule,
                )
            }

            SectionHeader("Notifications")
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface)) {
                ToggleRow("Night summary", "At 9:30 PM, how each limited app went today.", s.summaryOn, true, onSummary)
            }

            if (s.updatesAvailable) {
                SectionHeader("Updates")
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface)) {
                    ToggleRow(
                        "Check for updates",
                        "Once a day, asks GitHub if a newer LimitLock is out. Nothing about you is sent.",
                        s.updatesOn, true, onUpdates,
                    )
                    Hairline(16.dp)
                    LinkRow("Check now", s.updateStatus, onCheckNow)
                }
            }

            SectionHeader("Backup")
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface)) {
                LinkRow("Save a backup", "Limits, schedules, settings and screen time history, to a file you choose", onBackup)
                Hairline(16.dp)
                LinkRow("Restore from a backup", "Adds to what's here. Locked limits stay locked.", onRestore)
            }

            SectionHeader("Phone")
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface)
                    .clickable(onClick = onPermissions).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Permissions", style = MaterialTheme.typography.titleSmall, color = p.ink)
                    Text("Usage access, Accessibility, notifications, battery", style = MaterialTheme.typography.bodySmall, color = p.muted)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = p.muted)
            }

            Column(Modifier.padding(top = 20.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface)) {
                LinkRow("Source code", "Open source under GPL-3.0, on GitHub", onSource)
            }

            Text(
                "LimitLock ${s.version}\nYour usage data never leaves this phone unless you save a backup. The only internet use is the update check.",
                style = MaterialTheme.typography.bodySmall, color = p.muted,
                modifier = Modifier.padding(top = 28.dp, start = 4.dp),
            )
        }
    }
}

@Composable
internal fun ToggleRow(title: String, body: String, on: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!on) }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = p.ink)
            Text(body, style = MaterialTheme.typography.bodySmall, color = p.muted)
        }
        Spacer(Modifier.width(16.dp))
        Switch(
            checked = on, onCheckedChange = onChange, enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedTrackColor = p.accent, checkedThumbColor = p.onAccent,
                uncheckedTrackColor = p.track, uncheckedThumbColor = p.muted, uncheckedBorderColor = p.line,
            ),
        )
    }
}

@Composable
internal fun TimeRow(label: String, minute: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = p.ink, modifier = Modifier.weight(1f))
        SmallStep("−", enabled) { onChange((minute - 30 + 1440) % 1440) }
        Text(
            fmtClock(minute), style = Numbers.copy(fontSize = 17.sp), color = p.ink,
            modifier = Modifier.width(96.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        SmallStep("+", enabled) { onChange((minute + 30) % 1440) }
    }
}

@Composable
private fun SmallStep(sign: String, enabled: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier.size(38.dp).clip(CircleShape).border(1.dp, p.line, CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(sign, fontFamily = Onest, fontSize = 20.sp, color = if (enabled) p.ink else p.line) }
}

@Composable
internal fun LinkRow(title: String, body: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = p.ink)
            if (body.isNotBlank()) Text(body, style = MaterialTheme.typography.bodySmall, color = p.muted)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = p.muted)
    }
}

@Composable
private fun ScheduleRow(s: ScheduleItem, onClick: () -> Unit, onToggle: (Boolean) -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.name, style = MaterialTheme.typography.titleSmall, color = p.ink)
                if (s.active && s.on) {
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.Filled.Lock, "Running now", tint = p.muted, modifier = Modifier.size(13.dp))
                }
            }
            Text(s.summary, style = MaterialTheme.typography.bodySmall, color = p.muted)
        }
        Spacer(Modifier.width(16.dp))
        Switch(
            checked = s.on, onCheckedChange = onToggle, enabled = !(s.on && s.active),
            colors = SwitchDefaults.colors(
                checkedTrackColor = p.accent, checkedThumbColor = p.onAccent,
                uncheckedTrackColor = p.track, uncheckedThumbColor = p.muted, uncheckedBorderColor = p.line,
            ),
        )
    }
}
