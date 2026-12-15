package com.limitlock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.limitlock.core.fmtDur
import com.limitlock.core.fmtMin
import com.limitlock.limits.Levels
import com.limitlock.limits.Rule

@Composable
fun PickerScreen(
    apps: List<AppInfo>?,
    usage: Map<String, Long>,
    rules: Map<String, Rule>,
    onPick: (String) -> Unit,
    onBack: () -> Unit,
) {
    val p = LocalPalette.current
    var q by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().background(p.bg).systemBarsPadding()) {
        Row(Modifier.padding(start = 4.dp, end = 16.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = p.ink) }
            Text("Choose an app", style = MaterialTheme.typography.titleLarge, color = p.ink)
        }

        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth().height(50.dp)
                .clip(RoundedCornerShape(14.dp)).background(p.surface).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Search, null, tint = p.muted, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                if (q.isEmpty()) Text("Search apps", style = MaterialTheme.typography.bodyLarge, color = p.muted)
                BasicTextField(
                    value = q, onValueChange = { q = it }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = p.ink),
                    cursorBrush = SolidColor(p.accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (q.isNotEmpty()) IconButton(onClick = { q = "" }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Filled.Close, "Clear", tint = p.muted, modifier = Modifier.size(18.dp))
            }
        }

        if (apps == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = p.accent, strokeWidth = 3.dp, modifier = Modifier.size(32.dp))
            }
            return@Column
        }

        val (usedToday, rest) = remember(apps, q, usage) {
            apps.filter { q.isBlank() || it.label.contains(q.trim(), ignoreCase = true) }
                .partition { (usage[it.pkg] ?: 0L) >= 60_000L }
                .let { (a, b) -> a.sortedByDescending { usage[it.pkg] ?: 0L } to b }
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
        ) {
            if (usedToday.isNotEmpty()) {
                item { SectionHeader("Used today") }
                itemsIndexed(usedToday, key = { _, a -> "u" + a.pkg }) { i, a ->
                    PickRow(a, usage[a.pkg] ?: 0L, rules[a.pkg], groupShape(i, usedToday.size), i == usedToday.lastIndex) { onPick(a.pkg) }
                }
            }
            if (rest.isNotEmpty()) {
                item { SectionHeader(if (usedToday.isEmpty()) "All apps" else "Other apps") }
                itemsIndexed(rest, key = { _, a -> "r" + a.pkg }) { i, a ->
                    PickRow(a, usage[a.pkg] ?: 0L, rules[a.pkg], groupShape(i, rest.size), i == rest.lastIndex) { onPick(a.pkg) }
                }
            }
            if (usedToday.isEmpty() && rest.isEmpty()) item {
                Text(
                    "No app called \"$q\"", style = MaterialTheme.typography.bodyMedium, color = p.muted,
                    modifier = Modifier.padding(top = 32.dp).fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun PickRow(
    app: AppInfo, used: Long, rule: Rule?,
    shape: androidx.compose.ui.graphics.Shape, last: Boolean, onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().clip(shape).background(p.surface).clickable(onClick = onClick)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(app, 40.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(app.label, style = MaterialTheme.typography.bodyLarge, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (used >= 60_000L) Text("${fmtDur(used)} today", style = MaterialTheme.typography.bodySmall, color = p.muted)
            }
            if (rule != null) {
                LevelDot(rule.level)
                Spacer(Modifier.width(6.dp))
                Text("${fmtMin(rule.limitMin)} · ${Levels.name(rule.level)}", style = MaterialTheme.typography.bodySmall, color = p.muted)
            } else {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = p.muted)
            }
        }
        if (!last) Hairline(70.dp)
    }
}
