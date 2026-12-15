package com.limitlock.usage

/** One day of phone use: what the Screen time page shows and what history saves. */
data class DayStats(
    /** Local midnight that starts the day. */
    val dayStart: Long,
    /** Time on screen per app, ms. */
    val appMs: Map<String, Long>,
    /** Times each app was opened. */
    val opens: Map<String, Int>,
    val unlocks: Int,
    /** When the phone was first used that day, or null. */
    val firstUse: Long?,
    /** 24 values: ms of use in each hour, midnight first. */
    val hourly: List<Long>,
) {
    val totalMs: Long get() = appMs.values.sum()
    val totalOpens: Int get() = opens.values.sum()
}
