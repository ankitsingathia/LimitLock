package com.limitlock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.limitlock.core.fmtMin
import com.limitlock.tasks.Task
import com.limitlock.tasks.Tasks

/** The Today list on the home screen: tick, add, tap a task for more. */
@Composable
fun TodaySection(
    tasks: List<Task>,
    apps: Map<String, AppInfo>,
    onAdd: (String) -> Unit,
    onToggle: (Task) -> Unit,
    onOpen: (Task) -> Unit,
) {
    val p = LocalPalette.current
    val open = tasks.count { !it.done }
    val done = tasks.size - open
    Row(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 10.dp, start = 4.dp, end = 4.dp), verticalAlignment = Alignment.Bottom) {
        Text("Today", style = MaterialTheme.typography.titleMedium, color = p.ink, modifier = Modifier.weight(1f))
        if (tasks.isNotEmpty()) Text("$done of ${tasks.size} done", style = MaterialTheme.typography.labelMedium, color = p.muted)
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface)) {
        tasks.forEach { t ->
            TaskRow(t, apps, onToggle = { onToggle(t) }, onOpen = { onOpen(t) })
            Hairline(54.dp)
        }
        if (open < Tasks.MAX_OPEN) AddRow(onAdd)
        else Text(
            "That's ${Tasks.MAX_OPEN} for today. Finish one to add another.",
            style = MaterialTheme.typography.bodyMedium, color = p.muted,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
        )
    }
    if (tasks.isEmpty()) Text(
        "Up to ${Tasks.MAX_OPEN} things. Anything unfinished moves to tomorrow, and the block screen reminds you what's next.",
        style = MaterialTheme.typography.bodySmall, color = p.muted,
        modifier = Modifier.padding(top = 10.dp, start = 4.dp, end = 12.dp),
    )
}

@Composable
private fun TaskRow(t: Task, apps: Map<String, AppInfo>, onToggle: () -> Unit, onOpen: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 12.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(42.dp).clip(CircleShape).clickable(onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) { Tick(t.done) }
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f)) {
            Text(
                t.title, style = MaterialTheme.typography.bodyLarge,
                color = if (t.done) p.muted else p.ink,
                textDecoration = if (t.done) TextDecoration.LineThrough else null,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            val locked = t.locks.mapNotNull { apps[it]?.label }
            if (!t.done && (locked.isNotEmpty() || t.carried > 0)) Row(
                Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                if (locked.isNotEmpty()) {
                    Icon(Icons.Filled.Lock, null, tint = p.muted, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        locked.joinToString(", ") + if (locked.size == 1) " waits for this" else " wait for this",
                        style = MaterialTheme.typography.bodySmall, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                if (t.carried > 0) {
                    if (locked.isNotEmpty()) Spacer(Modifier.width(8.dp))
                    Text(
                        "carried ${t.carried} day${if (t.carried == 1) "" else "s"}",
                        style = MaterialTheme.typography.bodySmall, color = p.remind, maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun Tick(done: Boolean) {
    val p = LocalPalette.current
    Box(
        Modifier.size(24.dp).clip(CircleShape)
            .background(if (done) p.accent else p.surface)
            .border(1.5.dp, if (done) p.accent else p.line, CircleShape),
        contentAlignment = Alignment.Center,
    ) { if (done) Icon(Icons.Filled.Check, "Done", tint = p.onAccent, modifier = Modifier.size(16.dp)) }
}

@Composable
private fun AddRow(onAdd: (String) -> Unit) {
    val p = LocalPalette.current
    var text by remember { mutableStateOf("") }
    fun submit() { if (text.isNotBlank()) { onAdd(text); text = "" } }
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Add, null, tint = p.muted, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(4.dp))
        BasicTextField(
            value = text, onValueChange = { if (it.length <= Tasks.MAX_TITLE) text = it }, singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = p.ink), cursorBrush = SolidColor(p.ink),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.weight(1f).padding(vertical = 12.dp),
            decorationBox = { inner ->
                if (text.isEmpty()) Text("Add a task for today", style = MaterialTheme.typography.bodyLarge, color = p.muted)
                inner()
            },
        )
        if (text.isNotBlank()) TextButton(onClick = ::submit) {
            Text("Add", style = MaterialTheme.typography.labelLarge, color = p.accent)
        }
    }
}

private val FOCUS_CHOICES = listOf(25, 50, 90)

/** The sheet behind one task: rename it, focus on it, make apps wait for it, tick or delete it. */
@Composable
fun TaskSheetContent(
    task: Task,
    apps: List<AppInfo>?,
    focusOn: Boolean,
    onSave: (title: String, locks: Set<String>) -> Unit,
    onFocus: (minutes: Int) -> Unit,
    onToggleDone: () -> Unit,
    onDelete: () -> Unit,
) {
    val p = LocalPalette.current
    var title by remember(task.id) { mutableStateOf(task.title) }
    var locks by remember(task.id) { mutableStateOf(task.locks) }
    val changed = title.trim() != task.title || locks != task.locks

    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp)) {
        Label(if (task.done) "Done today" else if (task.carried > 0) "Carried ${task.carried} day${if (task.carried == 1) "" else "s"}" else "Today", top = 0.dp)
        BasicTextField(
            value = title, onValueChange = { if (it.length <= Tasks.MAX_TITLE) title = it },
            textStyle = MaterialTheme.typography.titleLarge.copy(color = p.ink), cursorBrush = SolidColor(p.ink),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, p.line, RoundedCornerShape(14.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp),
        )

        if (!task.done) {
            Label("Focus on this", top = 24.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FOCUS_CHOICES.forEach { m -> Pill(fmtMin(m), selected = false) { if (!focusOn) onFocus(m) } }
            }
            Text(
                if (focusOn) "Focus is already on. You can start a new one when it ends."
                else "Every other app closes until the time is up, and the block screen shows this task. Calls and messages still work.",
                style = MaterialTheme.typography.bodySmall, color = p.muted, modifier = Modifier.padding(top = 10.dp, start = 4.dp),
            )

            Label("First things first", top = 24.dp)
            Text(
                "Keep apps closed until this is ticked off. You can change this any time.",
                style = MaterialTheme.typography.bodyMedium, color = p.muted, modifier = Modifier.padding(bottom = 10.dp),
            )
            AppChecklist(apps, locks, enabled = true) { locks = it }
        }

        Spacer(Modifier.height(20.dp))
        Button(
            onClick = { onSave(title, locks) },
            enabled = changed && title.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = p.ink, contentColor = p.bg,
                disabledContainerColor = p.track, disabledContentColor = p.muted,
            ),
        ) { Text("Save changes", style = MaterialTheme.typography.labelLarge) }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            TextButton(onClick = onToggleDone, modifier = Modifier.weight(1f)) {
                Text(if (task.done) "Not done yet" else "Mark as done", style = MaterialTheme.typography.labelLarge, color = p.accent)
            }
            TextButton(onClick = onDelete, modifier = Modifier.weight(1f)) {
                Text("Delete", style = MaterialTheme.typography.labelLarge, color = p.block)
            }
        }
    }
}
