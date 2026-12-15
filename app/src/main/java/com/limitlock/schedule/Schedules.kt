package com.limitlock.schedule

import android.content.Context
import com.limitlock.core.Day
import com.limitlock.core.fmtClock
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

/**
 * Chosen apps stay closed on chosen days between two times, e.g. games 9 AM to 6 PM on weekdays.
 * [days] uses 1 = Monday ... 7 = Sunday. A window may run past midnight (11 PM to 6 AM): it then
 * belongs to the day it starts on. start == end means the whole day.
 */
data class Schedule(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val apps: Set<String>,
    val days: Set<Int>,
    val start: Int,
    val end: Int,
    val on: Boolean = true,
) {
    fun summary(): String {
        val d = when (days) {
            (1..7).toSet() -> "Every day"
            (1..5).toSet() -> "Mon–Fri"
            setOf(6, 7) -> "Weekends"
            else -> days.sorted().joinToString(" ") { DAY_SHORT[it - 1] }
        }
        val t = if (start == end) "all day" else "${fmtClock(start)}–${fmtClock(end)}"
        return "$d · $t · ${apps.size} app${if (apps.size == 1) "" else "s"}"
    }

    companion object {
        val DAY_SHORT = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    }
}

object Schedules {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("schedules", Context.MODE_PRIVATE)

    fun anyOn(ctx: Context) = all(ctx).any { it.on && it.apps.isNotEmpty() }

    private var cacheRaw: String? = null
    private var cache: List<Schedule> = emptyList()

    @Synchronized
    fun all(ctx: Context): List<Schedule> {
        val raw = prefs(ctx).getString("list", "[]")!!
        if (raw != cacheRaw) {
            cache = runCatching { read(raw) }.getOrDefault(emptyList())
            cacheRaw = raw
        }
        return cache
    }

    /** The running schedule that closes [pkg] right now, or null. */
    fun activeFor(ctx: Context, pkg: String, now: Long = System.currentTimeMillis()): Schedule? =
        all(ctx).firstOrNull { it.on && pkg in it.apps && isActive(it, now) }

    /**
     * Adds or replaces a schedule. A schedule that is running can't be changed, switched off or
     * removed until it ends (same rule as quiet hours). Returns false when refused.
     */
    fun save(ctx: Context, s: Schedule, now: Long = System.currentTimeMillis()): Boolean {
        val list = all(ctx).toMutableList()
        val i = list.indexOfFirst { it.id == s.id }
        if (i >= 0 && list[i].on && isActive(list[i], now)) return false
        if (i >= 0) list[i] = s else list += s
        write(ctx, list)
        return true
    }

    fun remove(ctx: Context, id: String, now: Long = System.currentTimeMillis()): Boolean {
        val list = all(ctx).toMutableList()
        val old = list.firstOrNull { it.id == id } ?: return true
        if (old.on && isActive(old, now)) return false
        list.remove(old)
        write(ctx, list)
        return true
    }

    /** Adds schedules from a backup that aren't here yet. Returns how many were added. */
    fun addMissing(ctx: Context, incoming: List<Schedule>): Int {
        val list = all(ctx).toMutableList()
        val fresh = incoming.filter { s -> list.none { it.id == s.id } }
        list += fresh
        write(ctx, list)
        return fresh.size
    }

    fun isActive(s: Schedule, now: Long): Boolean {
        val c = Calendar.getInstance().apply { timeInMillis = now }
        val today = isoDay(c)
        val yesterday = if (today == 1) 7 else today - 1
        val minute = ((now - Day.start(now)) / 60_000L).toInt()
        return when {
            s.start == s.end -> today in s.days
            s.start < s.end -> today in s.days && minute >= s.start && minute < s.end
            else -> (today in s.days && minute >= s.start) || (yesterday in s.days && minute < s.end)
        }
    }

    private fun isoDay(c: Calendar) = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1   // Mon=1 ... Sun=7

    fun toJson(list: List<Schedule>): JSONArray = JSONArray().apply {
        list.forEach { s ->
            put(JSONObject().put("id", s.id).put("name", s.name).put("apps", JSONArray(s.apps.toList()))
                .put("days", JSONArray(s.days.toList())).put("start", s.start).put("end", s.end).put("on", s.on))
        }
    }

    fun read(json: String): List<Schedule> = fromJson(JSONArray(json))

    fun fromJson(a: JSONArray): List<Schedule> = (0 until a.length()).map { i ->
        val o = a.getJSONObject(i)
        val apps = o.getJSONArray("apps").let { arr -> (0 until arr.length()).map { arr.getString(it) }.toSet() }
        val days = o.getJSONArray("days").let { arr -> (0 until arr.length()).map { arr.getInt(it) }.toSet() }
        Schedule(o.getString("id"), o.getString("name"), apps, days, o.getInt("start"), o.getInt("end"), o.optBoolean("on", true))
    }

    private fun write(ctx: Context, list: List<Schedule>) =
        prefs(ctx).edit().putString("list", toJson(list).toString()).apply()
}
