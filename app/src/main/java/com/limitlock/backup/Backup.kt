package com.limitlock.backup

import android.content.Context
import com.limitlock.BuildConfig
import com.limitlock.history.HistoryDb
import com.limitlock.limits.Rule
import com.limitlock.limits.RuleStore
import com.limitlock.limits.SaveResult
import com.limitlock.schedule.Schedules
import com.limitlock.settings.Config
import com.limitlock.tasks.Task
import com.limitlock.tasks.Tasks
import com.limitlock.usage.DayStats
import org.json.JSONArray
import org.json.JSONObject

/**
 * Everything LimitLock keeps (limits, schedules, settings, history, tasks), in one JSON file the person saves wherever they like (Drive, a USB
 * stick, another phone). Nothing is uploaded by LimitLock itself.
 *
 * Restoring adds to what is on the phone and never lowers a guard: limits go through
 * [RuleStore.save], so a locked Block limit can't be loosened by restoring an old file, and days of
 * history already on the phone are kept as they are.
 */
object Backup {
    const val FORMAT = 1

    data class Restored(val limits: Int, val limitsTomorrow: Int, val schedules: Int, val days: Int, val tasks: Int = 0) {
        fun summary(): String {
            val parts = buildList {
                if (limits > 0) add("$limits limit${if (limits == 1) "" else "s"}")
                if (schedules > 0) add("$schedules schedule${if (schedules == 1) "" else "s"}")
                if (days > 0) add("$days day${if (days == 1) "" else "s"} of history")
                if (tasks > 0) add("$tasks task${if (tasks == 1) "" else "s"}")
            }
            val main = if (parts.isEmpty()) "Nothing new to restore" else "Restored " + parts.joinToString(", ")
            return if (limitsTomorrow > 0) "$main. $limitsTomorrow locked limit change${if (limitsTomorrow == 1) "" else "s"} start tomorrow." else main
        }
    }

    fun fileName(now: Long = System.currentTimeMillis()): String =
        "limitlock-backup-" + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(now)) + ".json"

    fun export(ctx: Context, now: Long = System.currentTimeMillis()): String {
        val rules = JSONObject().apply {
            RuleStore.all(ctx).forEach { (pkg, r) -> put(pkg, JSONObject().put("m", r.limitMin).put("l", r.level).put("p", r.pause).put("o", r.opens)) }
        }
        val settings = JSONObject()
            .put("quietOn", Config.quietOn(ctx)).put("quietStart", Config.quietStart(ctx)).put("quietEnd", Config.quietEnd(ctx))
            .put("summaryOn", Config.summaryOn(ctx)).put("weeklyOn", Config.weeklyOn(ctx))
            .put("sitesOn", com.limitlock.web.Sites.on(ctx))
        val db = HistoryDb.get(ctx)
        val days = JSONArray()
        for (d in db.days()) {
            val s = db.load(d) ?: continue
            val apps = JSONObject().apply { s.appMs.forEach { (pkg, ms) -> put(pkg, JSONArray().put(ms).put(s.opens[pkg] ?: 0)) } }
            days.put(
                JSONObject().put("day", d).put("unlocks", s.unlocks).put("firstUse", s.firstUse ?: JSONObject.NULL)
                    .put("hourly", JSONArray(s.hourly)).put("final", db.isFinal(d)).put("apps", apps)
            )
        }
        val labels = JSONObject().apply { db.labels().forEach { (k, v) -> put(k, v) } }
        return JSONObject()
            .put("app", "LimitLock").put("format", FORMAT).put("version", BuildConfig.VERSION_NAME).put("exportedAt", now)
            .put("rules", rules).put("settings", settings).put("schedules", Schedules.toJson(Schedules.all(ctx)))
            .put("history", JSONObject().put("labels", labels).put("days", days))
            .put("tasks", JSONArray().apply {
                Tasks.all(ctx).forEach { t ->
                    put(JSONObject().put("title", t.title).put("day", t.day).put("created", t.created)
                        .put("doneAt", t.doneAt ?: JSONObject.NULL).put("carried", t.carried).put("locks", JSONArray(t.locks.toList()))
                        .put("repeat", t.repeat).put("remindAt", t.remindAt).put("series", t.series))
                }
            })
            .toString()
    }

    /** Restores [text]. Throws [IllegalArgumentException] if it isn't a LimitLock backup this version can read. */
    fun restore(ctx: Context, text: String): Restored {
        val o = runCatching { JSONObject(text) }.getOrElse { throw IllegalArgumentException("This file isn't a LimitLock backup.") }
        if (o.optString("app") != "LimitLock") throw IllegalArgumentException("This file isn't a LimitLock backup.")
        if (o.optInt("format", 0) > FORMAT) throw IllegalArgumentException("This backup is from a newer LimitLock. Update the app first.")

        var limits = 0; var tomorrow = 0
        o.optJSONObject("rules")?.let { rules ->
            val current = RuleStore.all(ctx)
            for (pkg in rules.keys()) {
                val r = rules.getJSONObject(pkg)
                val rule = Rule(r.getInt("m").coerceIn(5, 12 * 60), r.getInt("l").coerceIn(1, 3), pause = r.optBoolean("p"),
                    opens = r.optInt("o").coerceIn(0, 200))
                val old = current[pkg]
                if (old != null && old.limitMin == rule.limitMin && old.level == rule.level && old.pause == rule.pause &&
                    old.opens == rule.opens) continue
                when (RuleStore.save(ctx, pkg, rule)) {
                    SaveResult.FROM_TOMORROW -> tomorrow++
                    else -> limits++
                }
            }
        }

        o.optJSONObject("settings")?.let { s ->
            if (s.has("quietOn")) Config.setQuiet(ctx, s.getBoolean("quietOn"), s.optInt("quietStart", 23 * 60), s.optInt("quietEnd", 6 * 60))
            if (s.has("summaryOn")) Config.setSummary(ctx, s.getBoolean("summaryOn"))
            if (s.has("weeklyOn")) Config.setWeekly(ctx, s.getBoolean("weeklyOn"))
            if (s.has("sitesOn")) com.limitlock.web.Sites.setOn(ctx, s.getBoolean("sitesOn"))
        }

        val schedules = o.optJSONArray("schedules")?.let { Schedules.addMissing(ctx, Schedules.fromJson(it)) } ?: 0

        var days = 0
        o.optJSONObject("history")?.let { h ->
            val db = HistoryDb.get(ctx)
            val have = db.days().toHashSet()
            val labelsJson = h.optJSONObject("labels") ?: JSONObject()
            val labels = labelsJson.keys().asSequence().associateWith { labelsJson.getString(it) }
            val arr = h.optJSONArray("days") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val d = arr.getJSONObject(i)
                val day = d.getLong("day")
                if (day in have) continue
                val ms = HashMap<String, Long>(); val opens = HashMap<String, Int>()
                val apps = d.getJSONObject("apps")
                for (pkg in apps.keys()) apps.getJSONArray(pkg).let { ms[pkg] = it.getLong(0); opens[pkg] = it.getInt(1) }
                val hourly = d.getJSONArray("hourly").let { a -> List(24) { if (it < a.length()) a.getLong(it) else 0L } }
                val first = if (d.isNull("firstUse")) null else d.getLong("firstUse")
                val stats = DayStats(day, ms, opens, d.optInt("unlocks"), first, hourly)
                db.save(stats, labels.filterKeys { it in ms }, d.optBoolean("final", true))
                days++
            }
        }
        val tasks = o.optJSONArray("tasks")?.let { arr ->
            Tasks.addMissing(ctx, (0 until arr.length()).map { i ->
                val t = arr.getJSONObject(i)
                val locks = t.optJSONArray("locks")?.let { l -> (0 until l.length()).map { l.getString(it) }.toSet() } ?: emptySet()
                Task(0L, t.getString("title"), t.getLong("day"), t.getLong("created"),
                    if (t.isNull("doneAt")) null else t.getLong("doneAt"), t.optInt("carried"), locks,
                    repeat = t.optInt("repeat") and com.limitlock.tasks.Repeat.EVERY_DAY,
                    remindAt = t.optInt("remindAt", -1).takeIf { it in 0 until 1440 } ?: -1,
                    series = t.optLong("series"))
            })
        } ?: 0
        return Restored(limits, tomorrow, schedules, days, tasks)
    }
}
