package com.limitlock.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.drawable.toBitmap
import com.limitlock.MainActivity
import com.limitlock.R
import com.limitlock.core.fmtDur
import com.limitlock.engine.Enforcer
import com.limitlock.focus.Focus
import com.limitlock.history.UsageHistory
import com.limitlock.limits.Rule
import com.limitlock.limits.RuleStore
import com.limitlock.tasks.Tasks
import com.limitlock.usage.DayUsage
import java.util.concurrent.Executors

/** One limited app as the widget shows it. */
data class WidgetLimit(val pkg: String, val label: String, val usedMs: Long, val limitMs: Long, val level: Int) {
    val over: Boolean get() = usedMs >= limitMs
    /** 0..1000, for the progress bar. */
    val progress: Int get() = if (limitMs <= 0) 0 else (usedMs * 1000 / limitMs).coerceIn(0, 1000).toInt()
    val text: String get() = "${fmtDur(usedMs)}/${fmtDur(limitMs)}"
}

/** Everything the widget shows, read once per refresh. Plain data so it can be tested. */
data class WidgetSnapshot(
    val access: Boolean,
    val totalMs: Long,
    val unlocks: Int,
    val focusLeftMs: Long,
    val limits: List<WidgetLimit>,
    /** Unfinished tasks for today, in list order. */
    val tasks: List<String> = emptyList(),
) {
    val subtitle: String get() = when {
        !access -> "Open LimitLock to finish setup"
        focusLeftMs <= 0 && tasks.isNotEmpty() -> "Next: ${tasks.first()}"
        focusLeftMs > 0 -> "${fmtDur(focusLeftMs)} left"
        else -> "$unlocks unlock${if (unlocks == 1) "" else "s"}"
    }

    companion object {
        const val ROWS = 3

        /** The limited apps closest to (or furthest past) their limit come first. */
        fun limits(rules: Map<String, Rule>, used: (String) -> Long, label: (String) -> String): List<WidgetLimit> =
            rules.map { (pkg, r) -> WidgetLimit(pkg, label(pkg), used(pkg), r.limitMs, r.level) }
                .sortedWith(compareByDescending<WidgetLimit> { it.usedMs.toDouble() / it.limitMs.coerceAtLeast(1) }.thenBy { it.label })
                .take(ROWS)
    }
}

/**
 * Home screen widget: today's screen time and unlocks, and in the wider size the three limited
 * apps nearest their limit. Built from plain RemoteViews so it needs no extra library, and the
 * same layout doubles as the preview in the widget picker.
 *
 * Refreshed by the engine once a minute while the screen is on (only if a widget exists), when the
 * app is left, and by Android every 30 minutes as a fallback.
 */
class LimitWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context, goAsync())

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        refresh(context, goAsync())

    companion object {
        private const val TAG = "LimitLock"
        /** At this width (dp) and up the widget also lists limited apps. */
        private const val WIDE_DP = 220
        private val worker = Executors.newSingleThreadExecutor()

        private fun ids(ctx: Context): IntArray =
            runCatching { AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, LimitWidget::class.java)) }
                .getOrDefault(IntArray(0))

        fun any(ctx: Context) = ids(ctx).isNotEmpty()

        /** Redraws every LimitLock widget. Call on the main thread; the work happens in the background. */
        fun refresh(context: Context, done: PendingResult? = null) {
            val ctx = context.applicationContext
            val ids = ids(ctx)
            if (ids.isEmpty()) { done?.finish(); return }
            // Live counts belong to the main thread, so take them here.
            val live = runCatching { if (Enforcer.isLive) Enforcer.liveUsage() else null }.getOrNull()
            worker.execute {
                try {
                    val snap = read(ctx, live)
                    val mgr = AppWidgetManager.getInstance(ctx)
                    for (id in ids) mgr.updateAppWidget(id, views(ctx, snap, mgr.getAppWidgetOptions(id)))
                } catch (t: Throwable) {
                    Log.w(TAG, "widget update failed", t)
                } finally {
                    done?.finish()
                }
            }
        }

        private fun read(ctx: Context, live: Map<String, Long>?): WidgetSnapshot {
            val now = System.currentTimeMillis()
            val focusLeft = Focus.remaining(ctx, now)
            val tasks = runCatching { Tasks.open(ctx, now).map { it.title } }.getOrDefault(emptyList())
            if (!DayUsage.hasAccess(ctx)) return WidgetSnapshot(false, 0L, 0, focusLeft, emptyList(), tasks)
            val du = DayUsage.today(ctx)
            // Same numbers as the Screen time page.
            val stats = UsageHistory.withLive(ctx, du.stats(now, UsageHistory.appFilter(ctx)), live.orEmpty())
            val used = live ?: du.all(now)
            val pm = ctx.packageManager
            val limits = WidgetSnapshot.limits(RuleStore.all(ctx), { used[it] ?: 0L }) { pkg ->
                runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
            }
            return WidgetSnapshot(true, stats.totalMs, stats.unlocks, focusLeft, limits, tasks)
        }

        /** Both sizes on Android 12+ (the launcher picks as the widget is resized); otherwise by current width. */
        internal fun views(ctx: Context, s: WidgetSnapshot, options: Bundle?): RemoteViews {
            val icons = s.limits.associate { it.pkg to icon(ctx, it.pkg) }
            if (Build.VERSION.SDK_INT >= 31) {
                return RemoteViews(mapOf(
                    SizeF(110f, 110f) to build(ctx, s, wide = false, icons),
                    SizeF(WIDE_DP.toFloat(), 110f) to build(ctx, s, wide = true, icons),
                ))
            }
            val width = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250) ?: 250
            return build(ctx, s, wide = width >= WIDE_DP, icons)
        }

        internal fun build(ctx: Context, s: WidgetSnapshot, wide: Boolean, icons: Map<String, Bitmap?>): RemoteViews {
            val v = RemoteViews(ctx.packageName, if (wide) R.layout.widget_wide else R.layout.widget_small)
            v.setTextViewText(R.id.w_total, if (s.access) fmtDur(s.totalMs) else "—")
            v.setTextViewText(R.id.w_sub, s.subtitle)
            v.setTextColor(R.id.w_sub, ctx.getColor(if (s.focusLeftMs > 0 && s.access) R.color.widget_accent else R.color.widget_muted))
            v.setTextViewText(R.id.w_label, if (s.focusLeftMs > 0) "Focus" else ctx.getString(R.string.widget_today))
            if (wide) {
                val rows = listOf(
                    Row(R.id.w_row1, R.id.w_icon1, R.id.w_name1, R.id.w_val1, R.id.w_bar1),
                    Row(R.id.w_row2, R.id.w_icon2, R.id.w_name2, R.id.w_val2, R.id.w_bar2),
                    Row(R.id.w_row3, R.id.w_icon3, R.id.w_name3, R.id.w_val3, R.id.w_bar3),
                )
                rows.forEachIndexed { i, r ->
                    val l = s.limits.getOrNull(i)
                    if (l == null) { v.setViewVisibility(r.root, View.GONE); return@forEachIndexed }
                    v.setViewVisibility(r.root, View.VISIBLE)
                    v.setTextViewText(r.name, l.label)
                    v.setTextViewText(r.value, l.text)
                    v.setTextColor(r.value, ctx.getColor(if (l.over) R.color.widget_block else R.color.widget_muted))
                    v.setProgressBar(r.bar, 1000, l.progress, false)
                    icons[l.pkg]?.let { v.setImageViewBitmap(r.icon, it) } ?: v.setImageViewResource(r.icon, R.drawable.widget_lock)
                    if (Build.VERSION.SDK_INT >= 31) {
                        // Calm until it matters: amber from 80%, red once the limit is reached.
                        val color = when { l.over -> R.color.widget_block; l.progress >= 800 -> R.color.widget_remind
                                           else -> R.color.widget_ink }
                        v.setColorStateList(r.bar, "setProgressTintList", ColorStateList.valueOf(ctx.getColor(color)))
                    }
                }
                // No limits: the right side lists today's tasks instead, or a nudge to add a limit.
                val showText = s.access && s.limits.isEmpty()
                v.setViewVisibility(R.id.w_empty, if (showText) View.VISIBLE else View.GONE)
                if (showText && s.tasks.isNotEmpty()) {
                    // The list is on the right, so the left side goes back to unlocks instead of repeating it.
                    v.setTextViewText(R.id.w_sub, s.copy(tasks = emptyList()).subtitle)
                    v.setTextViewText(R.id.w_empty, s.tasks.take(WidgetSnapshot.ROWS).joinToString("\n") { "○  ${short(it)}" })
                    v.setTextColor(R.id.w_empty, ctx.getColor(R.color.widget_ink))
                } else if (showText) {
                    v.setTextViewText(R.id.w_empty, ctx.getString(R.string.widget_no_limits))
                    v.setTextColor(R.id.w_empty, ctx.getColor(R.color.widget_muted))
                }
            }
            val open = PendingIntent.getActivity(
                ctx, 0,
                Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            v.setOnClickPendingIntent(R.id.w_root, open)
            return v
        }

        /** One line per task on the widget. */
        private fun short(title: String, max: Int = 22) = if (title.length <= max) title else title.take(max - 1).trimEnd() + "…"

        private class Row(val root: Int, val icon: Int, val name: Int, val value: Int, val bar: Int)

        private fun icon(ctx: Context, pkg: String): Bitmap? = runCatching {
            val px = (16 * ctx.resources.displayMetrics.density).toInt().coerceAtLeast(32)
            ctx.packageManager.getApplicationIcon(pkg).toBitmap(px, px)
        }.getOrNull()
    }
}
