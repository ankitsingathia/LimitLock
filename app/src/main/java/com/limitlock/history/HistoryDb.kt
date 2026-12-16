package com.limitlock.history

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.limitlock.usage.DayStats

/**
 * Every day of phone use, kept on the phone for good. Android itself only keeps about a week of
 * detailed usage, so LimitLock copies each day here. A year is well under 1 MB.
 *
 * Days are keyed by their local midnight (epoch ms), the same value as Day.start().
 */
class HistoryDb private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "history.db", null, VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE day (day INTEGER PRIMARY KEY, total_ms INTEGER NOT NULL, unlocks INTEGER NOT NULL, first_use INTEGER, hourly TEXT NOT NULL, final INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE app_day (day INTEGER NOT NULL, pkg TEXT NOT NULL, ms INTEGER NOT NULL, opens INTEGER NOT NULL, PRIMARY KEY (day, pkg))")
        db.execSQL("CREATE TABLE app (pkg TEXT PRIMARY KEY, label TEXT NOT NULL)")
    }

    /** Add new tables or columns here, step by step from [old], so saved history survives updates. */
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {}

    /** Saves a day, replacing what was stored for it. [final] means it won't change any more. */
    fun save(s: DayStats, labels: Map<String, String>, final: Boolean) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.insertWithOnConflict("day", null, ContentValues().apply {
                put("day", s.dayStart); put("total_ms", s.totalMs); put("unlocks", s.unlocks)
                put("first_use", s.firstUse); put("hourly", s.hourly.joinToString(",")); put("final", if (final) 1 else 0)
            }, SQLiteDatabase.CONFLICT_REPLACE)
            db.delete("app_day", "day = ?", arrayOf(s.dayStart.toString()))
            for ((pkg, ms) in s.appMs) {
                db.insert("app_day", null, ContentValues().apply {
                    put("day", s.dayStart); put("pkg", pkg); put("ms", ms); put("opens", s.opens[pkg] ?: 0)
                })
            }
            for ((pkg, label) in labels) {
                db.insertWithOnConflict("app", null, ContentValues().apply { put("pkg", pkg); put("label", label) },
                    SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun load(dayStart: Long): DayStats? {
        val db = readableDatabase
        val head = db.rawQuery("SELECT unlocks, first_use, hourly FROM day WHERE day = ?", arrayOf(dayStart.toString())).use { c ->
            if (!c.moveToFirst()) return null
            Triple(c.getInt(0), if (c.isNull(1)) null else c.getLong(1), c.getString(2))
        }
        val ms = HashMap<String, Long>(); val opens = HashMap<String, Int>()
        db.rawQuery("SELECT pkg, ms, opens FROM app_day WHERE day = ?", arrayOf(dayStart.toString())).use { c ->
            while (c.moveToNext()) { ms[c.getString(0)] = c.getLong(1); opens[c.getString(0)] = c.getInt(2) }
        }
        val hourly = head.third.split(',').map { it.toLongOrNull() ?: 0L }.let { if (it.size == 24) it else List(24) { 0L } }
        return DayStats(dayStart, ms, opens, head.first, head.second, hourly)
    }

    fun isFinal(dayStart: Long): Boolean =
        readableDatabase.rawQuery("SELECT final FROM day WHERE day = ?", arrayOf(dayStart.toString())).use { c ->
            c.moveToFirst() && c.getInt(0) == 1
        }

    /** Total screen time per saved day in [from, to]. */
    fun totals(from: Long, to: Long): Map<Long, Long> =
        readableDatabase.rawQuery("SELECT day, total_ms FROM day WHERE day BETWEEN ? AND ?", arrayOf(from.toString(), to.toString())).use { c ->
            buildMap { while (c.moveToNext()) put(c.getLong(0), c.getLong(1)) }
        }

    /** Every saved day, oldest first. */
    fun days(): List<Long> = readableDatabase.rawQuery("SELECT day FROM day ORDER BY day", null).use { c ->
        buildList { while (c.moveToNext()) add(c.getLong(0)) }
    }

    /** The first day with saved history, or null. */
    fun oldestDay(): Long? = readableDatabase.rawQuery("SELECT MIN(day) FROM day", null).use { c ->
        if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
    }

    /** Names of apps seen in history, including ones uninstalled since. */
    fun labels(): Map<String, String> = readableDatabase.rawQuery("SELECT pkg, label FROM app", null).use { c ->
        buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) }
    }

    companion object {
        private const val VERSION = 1
        @Volatile private var instance: HistoryDb? = null
        fun get(ctx: Context): HistoryDb =
            instance ?: synchronized(this) { instance ?: HistoryDb(ctx.applicationContext).also { instance = it } }

        /** For tests: close and forget the open database. */
        internal fun resetForTests() = synchronized(this) { instance?.close(); instance = null }
    }
}
