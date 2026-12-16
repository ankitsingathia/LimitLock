package com.limitlock.ui

import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.limitlock.core.Day
import com.limitlock.core.fmtClock
import com.limitlock.core.fmtDur
import com.limitlock.core.fmtMin
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** One app's use on one day. */
data class AppUse(val app: AppInfo, val ms: Long, val opens: Int, val limitMin: Int? = null)

/** Everything the Screen time page shows for the chosen day. */
data class ScreenTimeDay(
    val dayStart: Long,
    val totalMs: Long,
    val apps: List<AppUse>,
    val unlocks: Int,
    val opens: Int,
    val firstUse: Long?,
    val hourly: List<Long>,
    /** Average of the saved days in the week before, or null if there are none yet. */
    val weekAvgMs: Long?,
    /** Tasks from the Today list finished that day. */
    val tasksDone: List<String> = emptyList(),
)

@Composable
fun ScreenTimeScreen(
    day: ScreenTimeDay?,
    loading: Boolean,
    /** 7 days ending on [selected], oldest first: day start to total ms. */
    week: List<Pair<Long, Long>>,
    selected: Long,
    today: Long,
    savedSince: Long?,
    onDay: (Long) -> Unit,
    onApp: (String) -> Unit,
    onBack: () -> Unit,
    onWeek: () -> Unit = {},
) {
    val p = LocalPalette.current
    val canBack = savedSince == null || selected > savedSince
    val canForward = selected < today

    LazyColumn(
        Modifier.fillMaxSize().background(p.bg),
        contentPadding = PaddingValues(
            start = 20.dp, end = 20.dp,
            top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 4.dp,
            bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 32.dp,
        ),
    ) {
        item {
            Row(Modifier.padding(start = 0.dp, bottom = 8.dp).offset(x = (-12).dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = p.ink) }
                Text("Screen time", style = MaterialTheme.typography.titleLarge, color = p.ink)
            }
        }

        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onDay(Day.shift(selected, -1)) }, enabled = canBack) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous day", tint = if (canBack) p.ink else p.line)
                }
                Text(
                    dayTitle(selected, today), style = MaterialTheme.typography.titleMedium, color = p.ink,
                    modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                IconButton(onClick = { onDay(Day.shift(selected, 1)) }, enabled = canForward) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next day", tint = if (canForward) p.ink else p.line)
                }
            }
        }

        item { WeekChart(week, selected, today, onDay) }
        item { WeekCard(onWeek) }

        if (day == null) {
            item {
                Text(
                    when {
                        loading -> "Loading…"
                        savedSince != null && selected < savedSince ->
                            "LimitLock started saving your history on ${longDate(savedSince)}."
                        else -> "Nothing was recorded for this day."
                    },
                    style = MaterialTheme.typography.bodyLarge, color = p.muted,
                    modifier = Modifier.padding(top = 32.dp, start = 4.dp),
                )
            }
        } else {
            item { Totals(day, isToday = selected == today) }
            item { Stats(day) }
            item {
                SectionHeader("By hour")
                HourChart(day.hourly)
            }
            if (day.tasksDone.isNotEmpty()) {
                item { SectionHeader("Got done") }
                item {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface).padding(vertical = 6.dp)) {
                        day.tasksDone.forEach { t ->
                            Row(Modifier.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Check, null, tint = p.accent, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(12.dp))
                                Text(t, style = MaterialTheme.typography.bodyLarge, color = p.ink)
                            }
                        }
                    }
                }
            }
            if (day.apps.isNotEmpty()) {
                item { SectionHeader("Apps") }
                val top = day.apps.first().ms.coerceAtLeast(1L)
                itemsIndexed(day.apps, key = { _, it -> it.app.pkg }) { i, a ->
                    AppUseRow(a, a.ms.toFloat() / top, groupShape(i, day.apps.size), last = i == day.apps.lastIndex) { onApp(a.app.pkg) }
                }
            }
        }

        item {
            Text(
                (if (savedSince != null) "History saved on this phone since ${longDate(savedSince)}. " else "") +
                    "Android keeps only about a week of detail; LimitLock keeps every day for as long as it's installed.",
                style = MaterialTheme.typography.bodySmall, color = p.muted,
                modifier = Modifier.padding(top = 28.dp, start = 4.dp, end = 12.dp),
            )
        }
    }
}

@Composable
private fun WeekChart(week: List<Pair<Long, Long>>, selected: Long, today: Long, onDay: (Long) -> Unit) {
    val p = LocalPalette.current
    val max = (week.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(60 * 60_000L)
    Row(
        Modifier.padding(top = 8.dp).fillMaxWidth().height(132.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        week.forEach { (d, ms) ->
            val isSel = d == selected
            val future = d > today
            Column(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = !future) { onDay(d) }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    if (ms > 0) shortDur(ms) else "",
                    style = Numbers.copy(fontSize = 10.sp), color = if (isSel) p.ink else p.muted, maxLines = 1,
                )
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), contentAlignment = Alignment.BottomCenter) {
                    val f = (ms.toFloat() / max).coerceIn(0f, 1f)
                    Box(
                        Modifier.fillMaxWidth().fillMaxHeight(if (ms > 0) f.coerceAtLeast(0.03f) else 0.03f)
                            .clip(RoundedCornerShape(6.dp)).background(if (isSel) p.accent else p.track),
                    )
                }
                Text(
                    letter(d), style = MaterialTheme.typography.labelMedium,
                    color = if (isSel) p.ink else p.muted, fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
private fun Totals(d: ScreenTimeDay, isToday: Boolean) {
    val p = LocalPalette.current
    Column(Modifier.padding(top = 24.dp, start = 4.dp)) {
        Text(
            bigDuration(d.totalMs, 56.sp, 26.sp, p.muted),
            style = Numbers.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-1.5).sp), color = p.ink,
        )
        val avg = d.weekAvgMs
        val line = when {
            avg == null || avg <= 0 -> if (isToday) "So far today" else "Screen time"
            isToday -> "So far today · your daily average is ${fmtDur(avg)}"
            kotlin.math.abs(d.totalMs - avg) < 5 * 60_000L -> "About your daily average"
            d.totalMs < avg -> "${fmtDur(avg - d.totalMs)} less than your daily average"
            else -> "${fmtDur(d.totalMs - avg)} more than your daily average"
        }
        Text(line, style = MaterialTheme.typography.bodyMedium, color = p.muted)
    }
}

@Composable
private fun Stats(d: ScreenTimeDay) {
    Row(Modifier.padding(top = 20.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Stat("Unlocks", d.unlocks.toString(), Modifier.weight(1f))
        Stat("Apps opened", d.opens.toString(), Modifier.weight(1f))
        Stat("First use", d.firstUse?.let { fmtClock(minuteOf(it)) } ?: "–", Modifier.weight(1f))
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    val p = LocalPalette.current
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(p.surface).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(value, style = Numbers.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold), color = p.ink, maxLines = 1)
        Text(label, style = MaterialTheme.typography.bodySmall, color = p.muted, maxLines = 1)
    }
}

@Composable
private fun HourChart(hourly: List<Long>) {
    val p = LocalPalette.current
    val max = (hourly.maxOrNull() ?: 0L).coerceAtLeast(15 * 60_000L).toFloat()
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface).padding(16.dp)) {
        Canvas(Modifier.fillMaxWidth().height(96.dp)) {
            val gap = 3.dp.toPx()
            val w = (size.width - gap * 23) / 24
            hourly.forEachIndexed { i, ms ->
                val h = if (ms > 0) (ms / max * size.height).coerceAtLeast(3.dp.toPx()) else 2.dp.toPx()
                drawRoundRect(
                    color = if (ms > 0) p.accent else p.track,
                    topLeft = Offset(i * (w + gap), size.height - h),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(3.dp.toPx()),
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            listOf("12 AM", "6 AM", "12 PM", "6 PM").forEach {
                Text(it, style = MaterialTheme.typography.labelSmall, color = p.muted, modifier = Modifier.weight(1f))
            }
        }
        val peak = hourly.indices.maxByOrNull { hourly[it] }
        if (peak != null && hourly[peak] > 0) Text(
            "Busiest hour: ${fmtClock(peak * 60)} to ${fmtClock((peak + 1) * 60)}, ${fmtDur(hourly[peak])}",
            style = MaterialTheme.typography.bodySmall, color = p.muted, modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun AppUseRow(a: AppUse, frac: Float, shape: androidx.compose.ui.graphics.Shape, last: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().clip(shape).background(p.surface).clickable(onClick = onClick)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(a.app, 38.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(a.app.label, style = MaterialTheme.typography.titleSmall, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "Opened ${a.opens} time${if (a.opens == 1) "" else "s"}" + (a.limitMin?.let { " · limit ${fmtMin(it)}" } ?: ""),
                    style = MaterialTheme.typography.bodySmall, color = p.muted, maxLines = 1,
                )
                Meter(frac, p.accent, Modifier.padding(top = 8.dp).fillMaxWidth(), height = 3.dp)
            }
            Spacer(Modifier.width(14.dp))
            Text(fmtDur(a.ms), style = Numbers.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium), color = p.ink)
        }
        if (!last) Hairline(68.dp)
    }
}

/** Small card on the home screen that opens the Screen time page. */
@Composable
fun ScreenTimeCard(totalMs: Long, unlocks: Int, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.padding(top = 24.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface)
            .clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Screen time today", style = MaterialTheme.typography.titleMedium, color = p.ink)
            Text(
                "All apps, ${unlocks} unlock${if (unlocks == 1) "" else "s"} · by hour and by day",
                style = MaterialTheme.typography.bodySmall, color = p.muted,
            )
        }
        Text(fmtDur(totalMs), style = Numbers.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold), color = p.ink)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = p.muted)
    }
}

private fun dayTitle(d: Long, today: Long) = when (d) {
    today -> "Today"
    Day.shift(today, -1) -> "Yesterday"
    else -> SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(d))
}

private fun longDate(d: Long) = SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(d))

private fun letter(d: Long) = SimpleDateFormat("EEE", Locale.getDefault()).format(Date(d)).take(1)

private fun minuteOf(t: Long) = Calendar.getInstance().apply { timeInMillis = t }
    .let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }

/** "3h" or "45m" for the small labels above the bars. */
private fun shortDur(ms: Long): String {
    val m = (ms / 60_000).toInt()
    return when {
        m < 60 -> "${m}m"
        m >= 600 || m % 60 < 6 -> "${m / 60}h"
        else -> "%.1fh".format(Locale.US, m / 60.0)
    }
}
