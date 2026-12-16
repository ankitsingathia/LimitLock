package com.limitlock.engine

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.limitlock.R
import com.limitlock.core.Notes
import com.limitlock.core.fmtDur
import com.limitlock.focus.Focus
import com.limitlock.tasks.Task
import com.limitlock.tasks.Tasks
import com.limitlock.widget.LimitWidget

/**
 * The lock screen card: LimitLock's ongoing notification, shown on the lock screen of every phone.
 *
 *   Next: Finish electricity report · 2 more today
 *   Screen time 2h 10m · Instagram: 18m left today
 *   [Done]  [Add task]  [Focus 25m]
 *
 * (A real lock screen widget only exists on a few phones; a notification works everywhere.)
 */
object LockCard {
    const val FOCUS_MIN = 25
    private const val FOCUS_DONE_ID = 3

    /** Everything the card shows. A data class, so the engine re-posts only when something changed. */
    data class Content(
        val title: String,
        val text: String,
        val lines: List<String>,
        val nextId: Long,
        val nextTitle: String?,
        val canAdd: Boolean,
        val canFocus: Boolean,
    )

    /** What the card says. Pure, so it can be tested without a phone. */
    fun content(
        open: List<Task>, doneToday: Int, status: String, screenMs: Long?,
        focusOn: Boolean, focusTask: String?,
    ): Content {
        val next = open.firstOrNull()
        val title = when {
            focusOn && focusTask != null -> "Working on: $focusTask"
            next != null -> "Next: ${next.title}" + if (open.size > 1) " · ${open.size - 1} more today" else ""
            doneToday > 0 -> "All $doneToday task${if (doneToday == 1) "" else "s"} done today"
            status.isNotBlank() -> status
            else -> "LimitLock"
        }
        val text = listOfNotNull(
            screenMs?.let { "Screen time ${fmtDur(it)}" },
            status.takeIf { it.isNotBlank() && it != title },
        ).joinToString(" · ").ifBlank { "Add a task for today" }
        val lines = buildList {
            open.forEach { add("○  ${it.title}") }
            if (doneToday > 0) add("✓  $doneToday done today")
            add(text)
        }
        return Content(
            title, text, lines, next?.id ?: 0L, next?.title,
            canAdd = open.size < Tasks.MAX_OPEN, canFocus = !focusOn,
        )
    }

    fun read(ctx: Context, status: String, screenMs: Long?, now: Long = System.currentTimeMillis()): Content {
        val today = Tasks.todayCached(ctx, now)
        return content(today.filter { !it.done }, today.count { it.done }, status, screenMs, Focus.active(ctx, now), Focus.task(ctx, now))
    }

    fun build(ctx: Context, c: Content): Notification {
        val b = NotificationCompat.Builder(ctx, Notes.CARD)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(0xFF1D6A51.toInt())
            .setContentTitle(c.title)
            .setContentText(c.text)
            .setStyle(NotificationCompat.InboxStyle().also { s -> c.lines.forEach { s.addLine(it) } })
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(Notes.openApp(ctx))
        if (c.nextId != 0L) b.addAction(0, "Done", action(ctx, TaskActions.DONE, 1) { putExtra(TaskActions.EXTRA_ID, c.nextId) })
        if (c.canAdd) {
            val input = RemoteInput.Builder(TaskActions.KEY_TITLE).setLabel("Add a task for today").build()
            b.addAction(
                NotificationCompat.Action.Builder(0, "Add task", action(ctx, TaskActions.ADD, 2, mutable = true))
                    .addRemoteInput(input).setAllowGeneratedReplies(false).build()
            )
        }
        if (c.canFocus) b.addAction(0, "Focus ${FOCUS_MIN}m", action(ctx, TaskActions.FOCUS, 3) {
            putExtra(TaskActions.EXTRA_ID, c.nextId); putExtra(TaskActions.EXTRA_TITLE, c.nextTitle)
        })
        return b.build()
    }

    private fun action(ctx: Context, what: String, code: Int, mutable: Boolean = false, extras: Intent.() -> Unit = {}): PendingIntent {
        val i = Intent(ctx, TaskActions::class.java).setAction(what).apply(extras)
        // Typing a task needs a mutable intent so Android can put the text in; it only ever goes to our own receiver.
        val flag = if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(ctx, code, i, flag or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** Tasks or focus changed: redraw the card and the home screen widget. */
    fun refresh(ctx: Context) {
        if (WatchService.running) Enforcer.refreshCard() else WatchService.startIfNeeded(ctx)
        LimitWidget.refresh(ctx)
    }

    /** After a focus session started for a task: "Did you finish it?" */
    @SuppressLint("MissingPermission")
    fun askFocusDone(ctx: Context, id: Long, title: String) {
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        val n = NotificationCompat.Builder(ctx, Notes.ALERTS)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(0xFF1D6A51.toInt())
            .setContentTitle("Focus is over")
            .setContentText("Did you finish \"$title\"?")
            .setAutoCancel(true)
            .setContentIntent(Notes.openApp(ctx))
            .addAction(0, "Yes, done", action(ctx, TaskActions.DONE, 4) {
                putExtra(TaskActions.EXTRA_ID, id); putExtra(TaskActions.EXTRA_CANCEL, FOCUS_DONE_ID)
            })
            .build()
        try { nm.notify(FOCUS_DONE_ID, n) } catch (_: SecurityException) {}
    }
}
