package com.limitlock.limits

import android.content.Context
import org.json.JSONObject
import com.limitlock.core.Day

object RuleStore {
    /** A new Level 3 rule can still be loosened for this long, to undo a mistake. */
    const val GRACE_MS = 10 * 60_000L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("rules", Context.MODE_PRIVATE)

    fun all(ctx: Context): Map<String, Rule> {
        applyPendingIfDue(ctx)
        return readRules(prefs(ctx).getString("rules", "{}")!!)
    }

    /** Changes waiting for tomorrow. A null value means "remove the limit". */
    fun pending(ctx: Context): Map<String, Rule?> {
        applyPendingIfDue(ctx)
        val o = JSONObject(prefs(ctx).getString("pending", "{}")!!)
        return o.keys().asSequence().associateWith { k ->
            val r = o.getJSONObject(k)
            if (r.optBoolean("remove")) null else Rule(r.getInt("m"), r.getInt("l"), pause = r.optBoolean("p"), opens = r.optInt("o"))
        }
    }

    fun isLocked(rule: Rule?, now: Long = System.currentTimeMillis()) =
        rule != null && rule.level == 3 && now - rule.setAt > GRACE_MS

    fun isLooser(old: Rule, new: Rule?) =
        new == null || new.level < old.level || new.limitMin > old.limitMin ||
            (old.opens > 0 && (new.opens == 0 || new.opens > old.opens))

    /**
     * Saves a rule (or removes it when [rule] is null). Making a locked Level 3 rule
     * stricter applies now; making it looser is parked until tomorrow.
     */
    fun save(ctx: Context, pkg: String, rule: Rule?): SaveResult {
        val rules = all(ctx).toMutableMap()
        val old = rules[pkg]
        val p = prefs(ctx)
        val pending = JSONObject(p.getString("pending", "{}")!!)

        if (old != null && isLocked(old) && isLooser(old, rule)) {
            pending.put(pkg, if (rule == null) JSONObject().put("remove", true)
                             else JSONObject().put("m", rule.limitMin).put("l", rule.level).put("p", rule.pause).put("o", rule.opens))
            p.edit().putString("pending", pending.toString()).putString("pendingDay", Day.key()).apply()
            return SaveResult.FROM_TOMORROW
        }

        if (rule == null) rules.remove(pkg)
        else {
            // Keep the original Level 3 start time so tightening can't reopen the undo window.
            val keepSetAt = old != null && old.level == 3 && rule.level == 3
            rules[pkg] = rule.copy(setAt = if (keepSetAt) old!!.setAt else System.currentTimeMillis())
        }
        pending.remove(pkg)
        p.edit().putString("rules", writeRules(rules)).putString("pending", pending.toString()).apply()
        return SaveResult.APPLIED
    }

    private fun applyPendingIfDue(ctx: Context) {
        val p = prefs(ctx)
        val day = p.getString("pendingDay", null) ?: return
        if (day == Day.key()) return
        val rules = readRules(p.getString("rules", "{}")!!).toMutableMap()
        val o = JSONObject(p.getString("pending", "{}")!!)
        val now = System.currentTimeMillis()
        for (k in o.keys()) {
            val r = o.getJSONObject(k)
            if (r.optBoolean("remove")) rules.remove(k) else rules[k] = Rule(r.getInt("m"), r.getInt("l"), now, r.optBoolean("p"), r.optInt("o"))
        }
        p.edit().putString("rules", writeRules(rules)).remove("pending").remove("pendingDay").apply()
    }

    private fun readRules(s: String): Map<String, Rule> {
        val o = JSONObject(s)
        return o.keys().asSequence().associateWith { k ->
            o.getJSONObject(k).let { Rule(it.getInt("m"), it.getInt("l"), it.optLong("t", 0L), it.optBoolean("p"), it.optInt("o")) }
        }
    }

    private fun writeRules(m: Map<String, Rule>) = JSONObject().apply {
        m.forEach { (k, r) -> put(k, JSONObject().put("m", r.limitMin).put("l", r.level).put("t", r.setAt).put("p", r.pause).put("o", r.opens)) }
    }.toString()
}
