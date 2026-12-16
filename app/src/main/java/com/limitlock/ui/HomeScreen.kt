package com.limitlock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.limitlock.core.Day
import com.limitlock.core.fmtDur
import com.limitlock.core.fmtMin
import com.limitlock.core.PermState
import com.limitlock.limits.KnownApps
import com.limitlock.limits.Levels
import com.limitlock.limits.Rule
import com.limitlock.limits.RuleStore
import com.limitlock.tasks.Task

@Composable
fun HomeScreen(
    rules: Map<String, Rule>,
    pending: Map<String, Rule?>,
    usage: Map<String, Long>,
    apps: Map<String, AppInfo>,
    perms: PermState,
    now: Long = System.currentTimeMillis(),
    onAdd: () -> Unit,
    onOpen: (String) -> Unit,
    onSetup: () -> Unit,
    onSettings: () -> Unit = {},
    quietLabel: String? = null,
    focusUntil: Long = 0L,
    focusStartedAt: Long = 0L,
    onFocusStart: () -> Unit = {},
    onFocusUndo: () -> Unit = {},
    clockOverride: Long? = null,
    update: UpdateUi? = null,
    onUpdate: () -> Unit = {},
    screenTimeMs: Long? = null,
    unlocksToday: Int = 0,
    onScreenTime: () -> Unit = {},
    tasks: List<Task>? = null,
    onTaskAdd: (String) -> Unit = {},
    onTaskToggle: (Task) -> Unit = {},
    onTaskOpen: (Task) -> Unit = {},
    opens: Map<String, Int> = emptyMap(),
) {
    val p = LocalPalette.current
    val limited = remember(rules, apps) {
        rules.entries.sortedBy { (apps[it.key]?.label ?: it.key).lowercase() }.map { it.key to it.value }
    }
    val suggestions = remember(rules, usage, apps) {
        val known = KnownApps.packages.filter { it in apps }
        val heavy = usage.filter { it.value >= 10 * 60_000L && it.key in apps }.keys
        (known + heavy).distinct().filter { it !in rules }.sortedByDescending { usage[it] ?: 0L }.take(10)
    }

    LazyColumn(
        Modifier.fillMaxSize().background(p.bg),
        contentPadding = PaddingValues(
            start = 20.dp, end = 20.dp,
            top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 12.dp,
            bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 32.dp,
        ),
    ) {
        item { TopBar(active = perms.usage && rules.isNotEmpty(), off = !perms.usage, onSetup = onSetup, onSettings = onSettings) }
        if (update != null) item { UpdateBanner(update, onUpdate) }

        item {
            if (rules.isEmpty()) EmptyHero(onAdd) else TodayHero(limited, usage, now)
        }
        if (quietLabel != null && rules.isNotEmpty()) item {
            Row(
                Modifier.padding(top = 16.dp).clip(RoundedCornerShape(50)).background(p.surface)
                    .clickable(onClick = onSettings).padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Lock, null, tint = p.muted, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(6.dp))
                Text(quietLabel, style = MaterialTheme.typography.labelMedium, color = p.ink)
            }
        }

        if (tasks != null) item { TodaySection(tasks, apps, onTaskAdd, onTaskToggle, onTaskOpen) }

        if (screenTimeMs != null) item { ScreenTimeCard(screenTimeMs, unlocksToday, onScreenTime) }

        item { FocusCard(focusUntil, focusStartedAt, clockOverride, onFocusStart, onFocusUndo) }

        val warning = when {
            !perms.usage -> "Usage access is off. Limits aren't being checked."
            !perms.guard -> "Accessibility is off, so apps are detected late and can't be closed."
            !perms.notif -> "Notifications are off, so you won't get reminders."
            else -> null
        }
        if (warning != null) item { WarningBanner(warning, onSetup) }

        if (limited.isNotEmpty()) {
            item { SectionHeader("Limits", action = "Add", onAction = onAdd) }
            itemsIndexed(limited, key = { _, it -> it.first }) { i, (pkg, rule) ->
                LimitRow(
                    app = apps[pkg], pkg = pkg, rule = rule, used = usage[pkg] ?: 0L,
                    hasPending = pending.containsKey(pkg), pend = pending[pkg], now = now, opened = opens[pkg] ?: 0,
                    shape = groupShape(i, limited.size), last = i == limited.lastIndex,
                ) { onOpen(pkg) }
            }
        }

        if (suggestions.isNotEmpty()) {
            item { SectionHeader("Worth limiting") }
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(end = 4.dp),
                ) {
                    items(suggestions, key = { it }) { pkg ->
                        SuggestionTile(apps.getValue(pkg), usage[pkg] ?: 0L) { onOpen(pkg) }
                    }
                }
            }
        }

        item {
            Text(
                "Your usage data never leaves this phone. LimitLock is open source.",
                style = MaterialTheme.typography.bodySmall, color = p.muted,
                modifier = Modifier.padding(top = 32.dp, start = 4.dp, end = 24.dp),
            )
        }
    }
}

@Composable
private fun TopBar(active: Boolean, off: Boolean, onSetup: () -> Unit, onSettings: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(bottom = 28.dp), verticalAlignment = Alignment.CenterVertically) {
        Wordmark()
        Spacer(Modifier.weight(1f))
        val (dot, text) = when {
            off -> p.block to "Off"
            active -> p.accent to "On"
            else -> p.muted to "Idle"
        }
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(p.surface).clickable(onClick = onSetup)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(7.dp))
            Text(text, style = MaterialTheme.typography.labelMedium, color = p.ink)
        }
        Spacer(Modifier.width(4.dp))
        androidx.compose.material3.IconButton(onClick = onSettings) {
            Icon(Icons.Filled.Settings, "Settings", tint = p.ink, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun TodayHero(limited: List<Pair<String, Rule>>, usage: Map<String, Long>, now: Long) {
    val p = LocalPalette.current
    val used = limited.sumOf { usage[it.first] ?: 0L }
    val budget = limited.sumOf { it.second.limitMs }
    val date = SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(Date(now))
    Column {
        Text(date.uppercase(), style = MaterialTheme.typography.labelSmall, color = p.muted)
        Spacer(Modifier.height(6.dp))
        Text(
            bigDuration(used, 52.sp, 26.sp, p.muted),
            style = Numbers.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-1.5).sp),
            color = p.ink,
        )
        Text(
            "on limited apps today, out of ${fmtMin((budget / 60_000).toInt())}",
            style = MaterialTheme.typography.bodyMedium, color = p.muted,
        )
        Spacer(Modifier.height(18.dp))
        BudgetBar(limited, usage, budget)
    }
}

/** One bar, split per app in proportion to its share of the total budget. */
@Composable
private fun BudgetBar(limited: List<Pair<String, Rule>>, usage: Map<String, Long>, budget: Long) {
    val p = LocalPalette.current
    if (budget <= 0) return
    Row(Modifier.fillMaxWidth().height(10.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        limited.forEach { (pkg, rule) ->
            val frac = ((usage[pkg] ?: 0L).toFloat() / rule.limitMs).coerceIn(0f, 1f)
            val color = if (frac >= 1f) p.level(rule.level).takeIf { rule.level > 1 } ?: p.ink else p.ink
            Box(
                Modifier.weight(rule.limitMs.toFloat()).fillMaxHeight()
                    .clip(RoundedCornerShape(50)).background(p.track)
            ) {
                if (frac > 0f) Box(
                    Modifier.fillMaxWidth(frac.coerceAtLeast(0.04f)).fillMaxHeight()
                        .clip(RoundedCornerShape(50)).background(color)
                )
            }
        }
    }
}

@Composable
private fun EmptyHero(onAdd: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.padding(top = 24.dp)) {
        Text(
            "Decide how much of your day each app gets.",
            style = MaterialTheme.typography.headlineLarge, color = p.ink,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "Pick an app, give it a daily time, and choose how strict to be: a count, steady reminders, or a hard stop until midnight.",
            style = MaterialTheme.typography.bodyLarge, color = p.muted,
        )
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onAdd,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = p.ink, contentColor = p.bg),
            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 16.dp),
        ) { Text("Choose an app", style = MaterialTheme.typography.labelLarge) }
    }
}

@Composable
private fun WarningBanner(text: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.padding(top = 24.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(p.block.copy(alpha = if (p.dark) 0.16f else 0.09f))
            .clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Warning, null, tint = p.block, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = p.ink, modifier = Modifier.weight(1f))
        Text("Fix", style = MaterialTheme.typography.labelLarge, color = p.block, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun LimitRow(
    app: AppInfo?, pkg: String, rule: Rule, used: Long,
    hasPending: Boolean, pend: Rule?, now: Long, opened: Int,
    shape: androidx.compose.ui.graphics.Shape, last: Boolean, onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val left = rule.limitMs - used
    val frac = used.toFloat() / rule.limitMs
    val blocked = rule.level == 3 && (left <= 0 || (rule.opens > 0 && opened > rule.opens))
    val levelColor = p.level(rule.level)

    Column(Modifier.fillMaxWidth().clip(shape).background(p.surface).clickable(onClick = onClick)) {
        Row(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(app, 44.dp, fallbackLabel = pkg)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    app?.label ?: pkg, style = MaterialTheme.typography.titleMedium, color = p.ink,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LevelDot(rule.level)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "${Levels.name(rule.level)} · ${fmtDur(used)} of ${fmtMin(rule.limitMin)}" +
                            (if (rule.opens > 0) " · ${opened.coerceAtMost(rule.opens)}/${rule.opens} opens" else ""),
                        style = MaterialTheme.typography.bodySmall, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End) {
                when {
                    blocked -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Lock, null, tint = p.block, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Blocked", style = MaterialTheme.typography.titleSmall, color = p.block)
                        }
                        Text("opens in ${fmtDur(Day.untilMidnight(now))}", style = MaterialTheme.typography.bodySmall, color = p.muted)
                    }
                    left <= 0 -> {
                        Text(fmtDur(-left).let { if (it == "0m") "Done" else it }, style = Numbers.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold), color = levelColor)
                        Text("over", style = MaterialTheme.typography.bodySmall, color = p.muted)
                    }
                    else -> {
                        Text(fmtDur(left), style = Numbers.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold), color = p.ink)
                        Text("left", style = MaterialTheme.typography.bodySmall, color = p.muted)
                    }
                }
            }
        }
        Meter(
            fraction = frac.coerceIn(0f, 1f),
            color = when { frac >= 1f -> levelColor; frac >= 0.8f -> p.remind; else -> p.accent },
            modifier = Modifier.padding(start = 74.dp, end = 16.dp),
        )
        when {
            hasPending -> NoteLine(
                if (pend == null) "Limit ends tomorrow"
                else "From tomorrow: ${fmtMin(pend.limitMin)} · ${Levels.name(pend.level)}"
            )
            RuleStore.isLocked(rule, now) && !blocked -> NoteLine("Locked for today")
        }
        Spacer(Modifier.height(14.dp))
        if (!last) Hairline(startInset = 74.dp)
    }
}

@Composable
private fun NoteLine(text: String) {
    val p = LocalPalette.current
    Row(Modifier.padding(start = 74.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Lock, null, tint = p.muted, modifier = Modifier.size(12.dp))
        Spacer(Modifier.width(5.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = p.muted)
    }
}

@Composable
private fun SuggestionTile(app: AppInfo, used: Long, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.width(112.dp).clip(RoundedCornerShape(18.dp)).background(p.surface)
            .clickable(onClick = onClick).padding(14.dp),
    ) {
        AppIcon(app, 38.dp)
        Spacer(Modifier.height(12.dp))
        Text(app.label, style = MaterialTheme.typography.labelLarge, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (used > 0) "${fmtDur(used)} today" else "Set a limit",
                style = MaterialTheme.typography.bodySmall, color = p.muted, modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = p.muted, modifier = Modifier.size(16.dp))
        }
    }
}
