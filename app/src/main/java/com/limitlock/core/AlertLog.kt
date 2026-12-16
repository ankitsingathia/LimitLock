package com.limitlock.core

import android.content.Context

/** Remembers which notifications were already sent today, so each fires once. */
class AlertLog(ctx: Context, name: String = "alerts") {
    private val p = ctx.getSharedPreferences(name, Context.MODE_PRIVATE)
    private var day = p.getString("day", "")!!
    private val sent = p.getStringSet("sent", emptySet())!!.toMutableSet()

    fun once(key: String): Boolean {
        val today = Day.key()
        if (today != day) { day = today; sent.clear() }
        if (!sent.add(key)) return false
        p.edit().putString("day", day).putStringSet("sent", HashSet(sent)).apply()
        return true
    }
}
