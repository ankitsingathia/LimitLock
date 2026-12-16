package com.limitlock.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.limitlock.focus.Focus
import com.limitlock.focus.FocusTile
import com.limitlock.tasks.Tasks

/** Buttons on the lock screen card: tick the next task, add one by typing, or start focus. */
class TaskActions : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ctx = context.applicationContext
        Enforcer.init(ctx)
        when (intent.action) {
            DONE -> intent.getLongExtra(EXTRA_ID, 0L).takeIf { it != 0L }?.let { Tasks.setDone(ctx, it, true) }
            ADD -> RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_TITLE)?.toString()?.let { Tasks.add(ctx, it) }
            FOCUS -> {
                val id = intent.getLongExtra(EXTRA_ID, 0L)
                Focus.start(ctx, LockCard.FOCUS_MIN, taskId = id, taskTitle = intent.getStringExtra(EXTRA_TITLE).takeIf { id != 0L })
                FocusTile.refresh(ctx)
            }
        }
        intent.getIntExtra(EXTRA_CANCEL, 0).takeIf { it != 0 }?.let { NotificationManagerCompat.from(ctx).cancel(it) }
        // Re-posting the card also clears the "sending…" spinner after typing a task.
        LockCard.refresh(ctx)
        runCatching { com.limitlock.tasks.Reminders.schedule(ctx) }
    }

    companion object {
        const val DONE = "com.limitlock.task.DONE"
        const val ADD = "com.limitlock.task.ADD"
        const val FOCUS = "com.limitlock.task.FOCUS"
        const val EXTRA_ID = "id"
        const val EXTRA_TITLE = "title"
        const val EXTRA_CANCEL = "cancel"
        const val KEY_TITLE = "task_title"
    }
}
