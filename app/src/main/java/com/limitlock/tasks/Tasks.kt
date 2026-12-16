package com.limitlock.tasks

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.limitlock.core.Day

/**
 * One thing to get done. [day] is the day it is planned for (local midnight, like Day.start()).
 * An unfinished task moves to the next day on its own, and [carried] counts how many days it has moved.
 * [locks] are apps that stay closed until it is done ("first things first").
 */
data class Task(
    val id: Long,
    val title: String,
    val day: Long,
    val created: Long,
    val doneAt: Long? = null,
    val carried: Int = 0,
    val locks: Set<String> = emptySet(),
) {
    val done: Boolean get() = doneAt != null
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

    private class Db(ctx: Context) : SQLiteOpenHelper(ctx, "tasks.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE task (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, day INTEGER NOT NULL, " +
                    "created INTEGER NOT NULL, done_at INTEGER, carried INTEGER NOT NULL DEFAULT 0, locks TEXT NOT NULL DEFAULT '')"
            )
            db.execSQL("CREATE INDEX task_day ON task(day)")
        }

        /** Add columns or tables here step by step from [old]; never drop saved tasks. */
        override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {}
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
    )

    private const val COLS = "id, title, day, created, done_at, carried, locks"

    private fun query(ctx: Context, where: String, args: Array<String>, order: String): List<Task> =
        db(ctx).rawQuery("SELECT $COLS FROM task WHERE $where ORDER BY $order", args).use { c ->
            buildList { while (c.moveToNext()) add(read(c)) }
        }

    /** Moves unfinished tasks from earlier days to [today], counting the days they moved. */
    @Synchronized
    private fun rollOver(ctx: Context, today: Long) {
        val late = query(ctx, "done_at IS NULL AND day < ?", arrayOf(today.toString()), "id")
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

    /** Today's list: unfinished first (oldest first), then what's done today. */
    fun today(ctx: Context, now: Long = System.currentTimeMillis()): List<Task> {
        val today = Day.start(now)
        rollOver(ctx, today)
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

    fun update(ctx: Context, id: Long, title: String, locks: Set<String>) {
        val clean = title.trim().replace(Regex("\\s+"), " ").take(MAX_TITLE)
        if (clean.isEmpty()) return
        db(ctx).update("task", ContentValues().apply { put("title", clean); put("locks", locks.joinToString(",")) },
            "id = ?", arrayOf(id.toString()))
        changed()
    }

    fun remove(ctx: Context, id: Long) {
        db(ctx).delete("task", "id = ?", arrayOf(id.toString()))
        changed()
    }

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
        val fresh = incoming.filter { (it.created to it.title) !in have }
        val d = db(ctx)
        d.beginTransaction()
        try {
            for (t in fresh) d.insert("task", null, ContentValues().apply {
                put("title", t.title.take(MAX_TITLE)); put("day", t.day); put("created", t.created)
                if (t.doneAt != null) put("done_at", t.doneAt) else putNull("done_at")
                put("carried", t.carried); put("locks", t.locks.joinToString(","))
            })
            d.setTransactionSuccessful()
        } finally { d.endTransaction() }
        if (fresh.isNotEmpty()) changed()
        return fresh.size
    }

    /** For tests: forget the open database so a fresh one is used. */
    internal fun resetForTests() = synchronized(this) { db?.close(); db = null; cacheKey = ""; changed() }
}
