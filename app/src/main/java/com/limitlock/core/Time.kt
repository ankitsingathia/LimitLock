package com.limitlock.core

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object Day {
    fun key(t: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(t))

    fun start(t: Long = System.currentTimeMillis()): Long = Calendar.getInstance().apply {
        timeInMillis = t
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** Midnight [days] days after (or before) the midnight [dayStart]. Safe across DST changes. */
    fun shift(dayStart: Long, days: Int): Long = Calendar.getInstance().apply {
        timeInMillis = dayStart
        add(Calendar.DAY_OF_MONTH, days)
    }.timeInMillis

    fun untilMidnight(now: Long = System.currentTimeMillis()) = shift(start(now), 1) - now
}

fun fmtClock(minuteOfDay: Int): String {
    val m = ((minuteOfDay % 1440) + 1440) % 1440
    val h = m / 60
    val h12 = if (h % 12 == 0) 12 else h % 12
    return "%d:%02d %s".format(Locale.US, h12, m % 60, if (h < 12) "AM" else "PM")
}

fun fmtDur(ms: Long): String {
    if (ms <= 0) return "0m"
    val m = (ms / 60_000).toInt()
    return when {
        m < 1 -> "<1m"
        m < 60 -> "${m}m"
        m % 60 == 0 -> "${m / 60}h"
        else -> "${m / 60}h ${m % 60}m"
    }
}

fun fmtMin(min: Int) = fmtDur(min * 60_000L)
