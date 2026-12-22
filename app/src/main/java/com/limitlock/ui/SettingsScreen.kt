package com.limitlock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
    val guardOn: Boolean = true,
    val sitesOn: Boolean = false,
    /** When strict mode ends, or 0 when it is off. */
    val strictUntil: Long = 0L,
    val strictWithFocus: Boolean = false,
    /** The "during focus" switch is what keeps strict mode on right now, so it can't be turned off. */
    val strictFocusLocked: Boolean = false,
    val weeklyOn: Boolean = true,
    val hideRecents: Boolean = true,
    /** Strict mode is running, so LimitLock stays hidden from recent apps whatever the switch says. */
    val hideRecentsForced: Boolean = false,
    val lockWhenOff: Boolean = false,
    val canOverlay: Boolean = true,
    val uninstallBlocked: Boolean = false,
    /** Wallpaper choices (id to name), the chosen one, and whether it is on the home screen now. */
    val wallpapers: List<Pair<String, String>> = emptyList(),
    val wallpaper: String = "",
    val wallpaperSet: Boolean = false,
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
    onSites: (Boolean) -> Unit = {},
    onStrict: (choice: Int) -> Unit = {},
    onStrictFocus: (Boolean) -> Unit = {},
    onWeekly: (Boolean) -> Unit = {},
    onHideRecents: (Boolean) -> Unit = {},
    onLockWhenOff: (Boolean) -> Unit = {},
    onOverlay: () -> Unit = {},
    onUninstallBlock: () -> Unit = {},
    onWallpaper: (String) -> Unit = {},
    onSetWallpaper: () -> Unit = {},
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

            SectionHeader("Websites")
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface)) {
                ToggleRow(
                    "Close websites too",
                    "instagram.com counts as Instagram: when the app is closed, so is the site, and time there counts toward its limit. " +
                        "Works in ${com.limitlock.web.Sites.BROWSER_NAMES.joinToString(", ")}. LimitLock reads only their address bar.",
                    s.sitesOn, enabled = s.guardOn, onChange = onSites,
                )
            }
            if (!s.guardOn) SmallNote("Needs Accessibility switched on for LimitLock.")

            SectionHeader("Protection")
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface)) {
                LinkRow(
                    if (s.uninstallBlocked) "Uninstalling is blocked" else "Block uninstalling",
                    if (s.uninstallBlocked) "To uninstall, first remove LimitLock under Device admin apps in Settings. Strict mode closes that page."
                    else "Android won't uninstall LimitLock until you remove it as a device admin in Settings first.",
                    onUninstallBlock,
                )
                Hairline(16.dp)
                ToggleRow(
                    "Hide from recent apps",
                    if (s.hideRecentsForced) "Always hidden while strict mode is on."
                    else "Nothing to swipe away. If it does get swiped or killed, LimitLock starts again by itself.",
                    s.hideRecents || s.hideRecentsForced, enabled = !s.hideRecentsForced, onChange = onHideRecents,
                )
                Hairline(16.dp)
                ToggleRow(
                    "Lock up if switched off",
                    "If Accessibility for LimitLock is turned off, every app with a limit stays closed until it's back on.",
                    s.lockWhenOff, enabled = true, onChange = onLockWhenOff,
                )
                if (s.lockWhenOff && !s.canOverlay) {
                    Hairline(16.dp)
                    LinkRow("Allow display over other apps", "Needed for the lock to work while Accessibility is off", onOverlay)
                }
            }

            SectionHeader("Strict mode")
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface)) {
                val on = s.strictUntil > 0L
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (on) {
                            Icon(Icons.Filled.Lock, null, tint = p.ink, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            if (on) "On until ${clockOf(s.strictUntil)}" else "Off",
                            style = MaterialTheme.typography.titleSmall, color = p.ink,
                        )
                    }
                    Text(
                        "Settings pages that can switch LimitLock off or remove it close the moment they open. " +
                            "It can't be ended early, only made longer, and never runs past midnight.",
                        style = MaterialTheme.typography.bodySmall, color = p.muted,
                    )
                    Text(
                        if (on) "Make it longer" else "Turn on for",
                        style = MaterialTheme.typography.labelMedium, color = p.muted, modifier = Modifier.padding(top = 14.dp),
                    )
                    Row(
                        Modifier.padding(top = 8.dp).fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("1 hour", "4 hours", "Rest of today").forEachIndexed { i, label ->
                            Pill(label, selected = false) { if (s.guardOn) onStrict(i) }
                        }
                    }
                }
                Hairline(16.dp)
                ToggleRow(
                    "Also during Focus", "Every focus session turns strict mode on until it ends.",
                    s.strictWithFocus, enabled = s.guardOn && !s.strictFocusLocked, onChange = onStrictFocus,
                )
            }
            if (!s.guardOn) SmallNote("Needs Accessibility switched on for LimitLock.")

            SectionHeader("Live wallpaper")
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface)) {
                LinkRow(
                    if (s.wallpaperSet) "LimitLock wallpaper is on" else "Set as wallpaper",
                    if (s.wallpaperSet) "Change or preview it" else "A calm moving wallpaper. It only draws while it's on screen.",
                    onSetWallpaper,
                )
                if (s.wallpapers.size > 1) {
                    Hairline(16.dp)
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        s.wallpapers.forEach { (id, name) -> Pill(name, selected = id == s.wallpaper) { onWallpaper(id) } }
                    }
                }
            }

            SectionHeader("Notifications")
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface)) {
                ToggleRow("Night summary", "At 9:30 PM, how each limited app went today.", s.summaryOn, true, onSummary)
                Hairline(16.dp)
                ToggleRow("Weekly review", "Sunday at 7 PM, your week against the one before.", s.weeklyOn, true, onWeekly)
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
private fun SmallNote(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, color = LocalPalette.current.muted,
        modifier = Modifier.padding(top = 10.dp, start = 4.dp),
    )
}

private fun clockOf(t: Long): String = fmtClock(
    java.util.Calendar.getInstance().apply { timeInMillis = t }.let { it.get(java.util.Calendar.HOUR_OF_DAY) * 60 + it.get(java.util.Calendar.MINUTE) }
).let { if (it == "12:00 AM") "midnight" else it }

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
