package com.limitlock.tasks

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.limitlock.core.Day
import java.util.Calendar

/**
 * One thing to get done. [day] is the day it is planned for (local midnight, like Day.start()).
 * An unfinished task moves to the next day on its own, and [carried] counts how many days it has moved.
 * [locks] are apps that stay closed until it is done ("first things first").
 *
 * A repeating task ([repeat] = days of the week, bit 0 = Monday) is a series: each day it is due, a fresh
 * copy appears on the list. Missed copies stay on their own day instead of piling up. [series] ties the
 * copies together (the creation time of the first one), and the newest copy holds the settings.
 * [remindAt] is a minute of the day for a reminder, or -1.
 */
data class Task(
    val id: Long,
    val title: String,
    val day: Long,
    val created: Long,
    val doneAt: Long? = null,
    val carried: Int = 0,
    val locks: Set<String> = emptySet(),
    val repeat: Int = 0,
    val remindAt: Int = -1,
    val series: Long = 0L,
) {
    val done: Boolean get() = doneAt != null
    val repeats: Boolean get() = repeat != 0
}

/** Days of the week as a bit mask, Monday = bit 0. */
object Repeat {
    const val EVERY_DAY = 0b1111111
    const val WEEKDAYS = 0b0011111

    /** Monday = 1 ... Sunday = 7. */
    fun isoDay(t: Long): Int = (Calendar.getInstance().apply { timeInMillis = t }.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1

    fun has(mask: Int, isoDay: Int) = mask and (1 shl (isoDay - 1)) != 0

    fun label(mask: Int): String = when (mask) {
        0 -> "Doesn't repeat"
        EVERY_DAY -> "Every day"
        WEEKDAYS -> "Weekdays"
        0b1100000 -> "Weekends"
        else -> (1..7).filter { has(mask, it) }.joinToString(", ") { NAMES[it - 1] }
    }

    val NAMES = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
}

/**
 * The Today list. Deliberately short: at most [MAX_OPEN] unfinished tasks a day, so the list is
 * something you finish rather than a backlog. Done tasks are kept for good so each day in
 * Screen time history can show what got done.
 */
object Tasks {
    const val MAX_OPEN = 5
    const val MAX_TITLE = 80
    private const val DAY_MS = 24 * 60 * 60_000L

    sealed interface AddResult {
        data class Added(val task: Task) : AddResult
        data object Full : AddResult
        data object Blank : AddResult
    }

    private class Db(ctx: Context) : SQLiteOpenHelper(ctx, "tasks.db", null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE task (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, day INTEGER NOT NULL, " +
                    "created INTEGER NOT NULL, done_at INTEGER, carried INTEGER NOT NULL DEFAULT 0, locks TEXT NOT NULL DEFAULT '')"
            )
            db.execSQL("CREATE INDEX task_day ON task(day)")
            onUpgrade(db, 1, 2)
        }

        /** Add columns or tables here step by step from [old]; never drop saved tasks. */
        override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
            if (old < 2) {
                db.execSQL("ALTER TABLE task ADD COLUMN repeat INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE task ADD COLUMN remind INTEGER NOT NULL DEFAULT -1")
                db.execSQL("ALTER TABLE task ADD COLUMN series INTEGER NOT NULL DEFAULT 0")
            }
        }
    }

    @Volatile private var db: Db? = null
    private fun db(ctx: Context): SQLiteDatabase =
        (db ?: synchronized(this) { db ?: Db(ctx.applicationContext).also { db = it } }).writableDatabase

    // The engine asks "is this app locked by a task?" every second, so the open list is cached
    // and only re-read after a change or at midnight.
    @Volatile private var version = 0
    private var cacheKey = ""
    private var cacheToday: List<Task> = emptyList()

    private fun changed() { version++ }

    private fun read(c: Cursor): Task = Task(
        id = c.getLong(0), title = c.getString(1), day = c.getLong(2), created = c.getLong(3),
        doneAt = if (c.isNull(4)) null else c.getLong(4), carried = c.getInt(5),
        locks = c.getString(6).split(',').filter { it.isNotBlank() }.toSet(),
        repeat = c.getInt(7), remindAt = c.getInt(8), series = c.getLong(9),
    )

    private const val COLS = "id, title, day, created, done_at, carried, locks, repeat, remind, series"

    private fun query(ctx: Context, where: String, args: Array<String>, order: String): List<Task> =
        db(ctx).rawQuery("SELECT $COLS FROM task WHERE $where ORDER BY $order", args).use { c ->
            buildList { while (c.moveToNext()) add(read(c)) }
        }

    /**
     * Moves unfinished one-off tasks from earlier days to [today], counting the days they moved,
     * and puts today's copy of each repeating task on the list.
     */
    @Synchronized
    private fun rollOver(ctx: Context, today: Long, now: Long) {
        addRepeats(ctx, today, now)
        val late = query(ctx, "done_at IS NULL AND day < ? AND series = 0", arrayOf(today.toString()), "id")
        if (late.isEmpty()) return
        val d = db(ctx)
        d.beginTransaction()
        try {
            for (t in late) {
                val days = ((today - t.day + DAY_MS / 2) / DAY_MS).toInt().coerceAtLeast(1)
                d.update("task", ContentValues().apply { put("day", today); put("carried", t.carried + days) },
                    "id = ?", arrayOf(t.id.toString()))
            }
            d.setTransactionSuccessful()
        } finally { d.endTransaction() }
        changed()
    }

    /** The newest copy of every repeating series still set to repeat. */
    private fun seriesHeads(ctx: Context): List<Task> =
        query(ctx, "id IN (SELECT MAX(id) FROM task WHERE series != 0 GROUP BY series) AND repeat != 0", emptyArray(), "id")

    private fun addRepeats(ctx: Context, today: Long, now: Long) {
        val due = seriesHeads(ctx).filter { it.day < today && Repeat.has(it.repeat, Repeat.isoDay(today)) }
        if (due.isEmpty()) return
        val d = db(ctx)
        d.beginTransaction()
        try {
            for (t in due) d.insert("task", null, values(t.copy(day = today, created = now, doneAt = null, carried = 0)))
            d.setTransactionSuccessful()
        } finally { d.endTransaction() }
        changed()
    }

    private fun values(t: Task) = ContentValues().apply {
        put("title", t.title.take(MAX_TITLE)); put("day", t.day); put("created", t.created)
        if (t.doneAt != null) put("done_at", t.doneAt) else putNull("done_at")
        put("carried", t.carried); put("locks", t.locks.joinToString(","))
        put("repeat", t.repeat); put("remind", t.remindAt); put("series", t.series)
    }

    /** Today's list: unfinished first (oldest first), then what's done today. */
    fun today(ctx: Context, now: Long = System.currentTimeMillis()): List<Task> {
        val today = Day.start(now)
        rollOver(ctx, today, now)
        return query(ctx, "day = ?", arrayOf(today.toString()), "done_at IS NOT NULL, done_at, id")
    }

    /** Today's list from memory, re-read only after a change or at midnight. Cheap enough to call every second. */
    @Synchronized
    fun todayCached(ctx: Context, now: Long = System.currentTimeMillis()): List<Task> {
        if ("${Day.start(now)}:$version" != cacheKey) {
            cacheToday = today(ctx, now)
            cacheKey = "${Day.start(now)}:$version"
        }
        return cacheToday
    }

    /** Unfinished tasks for today. */
    fun open(ctx: Context, now: Long = System.currentTimeMillis()): List<Task> = todayCached(ctx, now).filter { !it.done }

    fun next(ctx: Context, now: Long = System.currentTimeMillis()): Task? = open(ctx, now).firstOrNull()

    /** The first unfinished task that keeps [pkg] closed, or null. */
    fun lockFor(ctx: Context, pkg: String, now: Long = System.currentTimeMillis()): Task? =
        open(ctx, now).firstOrNull { pkg in it.locks }

    fun add(ctx: Context, title: String, now: Long = System.currentTimeMillis(), locks: Set<String> = emptySet()): AddResult {
        val clean = title.trim().replace(Regex("\\s+"), " ").take(MAX_TITLE)
        if (clean.isEmpty()) return AddResult.Blank
        if (open(ctx, now).size >= MAX_OPEN) return AddResult.Full
        val day = Day.start(now)
        val id = db(ctx).insert("task", null, ContentValues().apply {
            put("title", clean); put("day", day); put("created", now); put("carried", 0); put("locks", locks.joinToString(","))
        })
        changed()
        return AddResult.Added(Task(id, clean, day, now, locks = locks))
    }

    /** Ticks or unticks a task. A task done today counts on today, even if it was planned earlier. */
    fun setDone(ctx: Context, id: Long, done: Boolean, now: Long = System.currentTimeMillis()) {
        val v = ContentValues()
        if (done) { v.put("done_at", now); v.put("day", Day.start(now)) } else v.putNull("done_at")
        if (!done) v.put("day", Day.start(now))
        db(ctx).update("task", v, "id = ?", arrayOf(id.toString()))
        changed()
    }

    /**
     * Saves a task's settings. Turning repeat on starts a series from this task; the new settings
     * apply to the copies made from now on.
     */
    fun update(ctx: Context, id: Long, title: String, locks: Set<String>, repeat: Int? = null, remindAt: Int? = null) {
        val clean = title.trim().replace(Regex("\\s+"), " ").take(MAX_TITLE)
        if (clean.isEmpty()) return
        val old = get(ctx, id) ?: return
        val v = ContentValues().apply {
            put("title", clean); put("locks", locks.joinToString(","))
            if (repeat != null) {
                put("repeat", repeat and Repeat.EVERY_DAY)
                if (repeat != 0 && old.series == 0L) put("series", old.created)
                if (repeat == 0 && old.series != 0L) {
                    // Stop the series, and let this copy carry over like any other task.
                    stopSeries(ctx, old.series)
                    put("series", 0L)
                }
            }
            if (remindAt != null) put("remind", if (remindAt in 0 until 1440) remindAt else -1)
        }
        db(ctx).update("task", v, "id = ?", arrayOf(id.toString()))
        changed()
    }

    /** Deletes a task. Deleting a repeating task also stops the series. */
    fun remove(ctx: Context, id: Long) {
        val t = get(ctx, id)
        if (t != null && t.series != 0L) stopSeries(ctx, t.series)
        db(ctx).delete("task", "id = ?", arrayOf(id.toString()))
        changed()
    }

    /** No more copies of [series]. Earlier copies stay where they are, done or missed. */
    private fun stopSeries(ctx: Context, series: Long) {
        db(ctx).update("task", ContentValues().apply { put("repeat", 0) }, "series = ?", arrayOf(series.toString()))
    }

    /** Tasks planned for any day in [from, to] (day starts), for the weekly review. */
    fun between(ctx: Context, from: Long, to: Long): List<Task> =
        query(ctx, "day BETWEEN ? AND ?", arrayOf(from.toString(), to.toString()), "day, id")

    fun get(ctx: Context, id: Long): Task? = query(ctx, "id = ?", arrayOf(id.toString()), "id").firstOrNull()

    /** What was finished on [dayStart], in the order it was done. */
    fun doneOn(ctx: Context, dayStart: Long): List<Task> =
        query(ctx, "done_at IS NOT NULL AND day = ?", arrayOf(dayStart.toString()), "done_at")

    /** (done, total) for [dayStart]. For today, "total" is what's on the list now. */
    fun count(ctx: Context, dayStart: Long): Pair<Int, Int> {
        val all = query(ctx, "day = ?", arrayOf(dayStart.toString()), "id")
        return all.count { it.done } to all.size
    }

    // ---- backup ----

    fun all(ctx: Context): List<Task> = query(ctx, "1 = 1", emptyArray(), "id")

    /** Adds tasks from a backup that aren't here yet (same title and creation time). Returns how many. */
    fun addMissing(ctx: Context, incoming: List<Task>): Int {
        val have = all(ctx).map { it.created to it.title }.toHashSet()
        // Oldest first, so the newest copy of a series ends up with the highest id and holds its settings.
        val fresh = incoming.filter { (it.created to it.title) !in have }.sortedBy { it.created }
        val d = db(ctx)
        d.beginTransaction()
        try {
            for (t in fresh) d.insert("task", null, values(t))
            d.setTransactionSuccessful()
        } finally { d.endTransaction() }
        if (fresh.isNotEmpty()) changed()
        return fresh.size
    }

    /** For tests: forget the open database so a fresh one is used. */
    internal fun resetForTests() = synchronized(this) { db?.close(); db = null; cacheKey = ""; changed() }
}
