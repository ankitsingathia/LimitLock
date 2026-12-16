package com.limitlock.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.limitlock.core.fmtDur
import com.limitlock.review.WeekReview
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The weekly review: seven days against the seven before. */
@Composable
fun WeekScreen(r: WeekReview?, apps: Map<String, AppInfo>, labels: Map<String, String>, onBack: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize().background(p.bg).systemBarsPadding().verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(start = 4.dp, end = 16.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = p.ink) }
            Text("Your week", style = MaterialTheme.typography.titleLarge, color = p.ink)
        }
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
            if (r == null || !r.hasData) {
                Text(
                    if (r == null) "Loading…" else "Nothing recorded for these days yet. Your first review comes after a week of use.",
                    style = MaterialTheme.typography.bodyLarge, color = p.muted, modifier = Modifier.padding(top = 24.dp, start = 4.dp),
                )
                return@Column
            }
            Text(range(r.from, r.to), style = MaterialTheme.typography.titleMedium, color = p.muted, modifier = Modifier.padding(top = 12.dp, start = 4.dp))

            Column(Modifier.padding(top = 14.dp, start = 4.dp)) {
                Text(bigDuration(r.avgMs, 56.sp, 26.sp, p.muted), style = Numbers.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-1.5).sp), color = p.ink)
                val c = r.change
                Text(
                    when {
                        c == null -> "a day on average"
                        c <= -3 -> "a day · ${-c}% less than the week before"
                        c >= 3 -> "a day · $c% more than the week before"
                        else -> "a day · about the same as the week before"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = when { c == null -> p.muted; c <= -3 -> p.accent; c >= 3 -> p.block; else -> p.muted },
                )
            }

            Spacer(Modifier.height(20.dp))
            WeekBars(r)

            if (r.best != null && r.worst != null) {
                Row(Modifier.padding(top = 20.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Tile("Lightest day", "${dayName(r.best.first)} · ${fmtDur(r.best.second)}", Modifier.weight(1f))
                    Tile("Heaviest day", "${dayName(r.worst.first)} · ${fmtDur(r.worst.second)}", Modifier.weight(1f))
                }
            }

            if (r.limitsChecked > 0 || r.tasksTotal > 0) SectionHeader("How it went")
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface)) {
                if (r.limitsChecked > 0) {
                    Line("Limits kept", "${r.limitsKept} of ${r.limitsChecked}",
                        "Each limited app, each day. Checked against the limits you have now.")
                }
                if (r.limitsChecked > 0 && r.tasksTotal > 0) Hairline(16.dp)
                if (r.tasksTotal > 0) Line("Tasks done", "${r.tasksDone} of ${r.tasksTotal}", null)
                r.putOff?.let { (title, days) ->
                    Hairline(16.dp)
                    Line("Kept moving", "$days day${if (days == 1) "" else "s"}", title)
                }
            }

            if (r.topApps.isNotEmpty()) {
                SectionHeader("Most time")
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface)) {
                    r.topApps.forEachIndexed { i, a ->
                        val info = apps[a.pkg] ?: AppInfo(a.pkg, labels[a.pkg] ?: a.pkg, null)
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(info, 38.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(info.label, style = MaterialTheme.typography.titleSmall, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(appChange(a.ms, a.lastMs), style = MaterialTheme.typography.bodySmall, color = p.muted, maxLines = 1)
                            }
                            Text(fmtDur(a.ms), style = Numbers.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium), color = p.ink)
                        }
                        if (i < r.topApps.lastIndex) Hairline(68.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekBars(r: WeekReview) {
    val p = LocalPalette.current
    val top = (maxOf(r.days.maxOf { it.second }, r.lastAvgMs ?: 0L) * 1.15f).coerceAtLeast(1f)
    Canvas(Modifier.fillMaxWidth().height(120.dp)) {
        val slot = size.width / r.days.size
        val barW = slot * 0.64f
        r.days.forEachIndexed { i, (_, ms) ->
            val x = i * slot + (slot - barW) / 2
            drawRoundRect(p.track, Offset(x, 0f), Size(barW, size.height), CornerRadius(8f, 8f))
            val h = (ms / top) * size.height
            if (h > 0f) drawRoundRect(if (r.worst?.first == r.days[i].first) p.ink else p.ink.copy(alpha = 0.35f),
                Offset(x, size.height - h), Size(barW, h), CornerRadius(8f, 8f))
        }
        r.lastAvgMs?.let { avg ->
            val y = size.height - (avg / top) * size.height
            drawLine(p.muted, Offset(0f, y), Offset(size.width, y), strokeWidth = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        r.days.forEach { (d, _) ->
            Text(dayName(d).take(1), style = MaterialTheme.typography.labelMedium, color = p.muted,
                textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        }
    }
    if (r.lastAvgMs != null) Text(
        "Dashed line: your daily average the week before (${fmtDur(r.lastAvgMs)}).",
        style = MaterialTheme.typography.bodySmall, color = p.muted, modifier = Modifier.padding(top = 8.dp, start = 4.dp),
    )
}

@Composable
private fun Tile(label: String, value: String, modifier: Modifier) {
    val p = LocalPalette.current
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(p.surface).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(value, style = Numbers.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold), color = p.ink, maxLines = 1)
        Text(label, style = MaterialTheme.typography.bodySmall, color = p.muted, maxLines = 1)
    }
}

@Composable
private fun Line(title: String, value: String, body: String?) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = p.ink)
            if (body != null) Text(body, style = MaterialTheme.typography.bodySmall, color = p.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(12.dp))
        Text(value, style = Numbers.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold), color = p.ink)
    }
}

/** Row on the Screen time page that opens the weekly review. */
@Composable
fun WeekCard(onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.padding(top = 20.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface)
            .clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Your week", style = MaterialTheme.typography.titleMedium, color = p.ink)
            Text("Seven days against the seven before, limits kept, tasks done", style = MaterialTheme.typography.bodySmall, color = p.muted)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = p.muted)
    }
}

private fun appChange(ms: Long, lastMs: Long): String {
    if (lastMs <= 0L) return "New this week"
    val diff = ms - lastMs
    return when {
        kotlin.math.abs(diff) < 10 * 60_000L -> "About the same as the week before"
        diff < 0 -> "${fmtDur(-diff)} less than the week before"
        else -> "${fmtDur(diff)} more than the week before"
    }
}

private fun dayName(d: Long) = SimpleDateFormat("EEE", Locale.getDefault()).format(Date(d))

private fun range(from: Long, to: Long): String {
    val f = SimpleDateFormat("d MMM", Locale.getDefault())
    return "${dayName(from)} ${f.format(Date(from))} to ${dayName(to)} ${f.format(Date(to))}"
}
