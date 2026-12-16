package com.limitlock.limits

/**
 * A daily time limit for one app.
 * level 1 = Watch (one heads-up), 2 = Remind (keeps nudging), 3 = Block (closed until midnight).
 * setAt = when this app was first put on Level 3; drives the short undo window.
 * pause = show a 10-second "take a breath" screen each time the app is opened.
 * opens = how many times a day the app may be opened, 0 = no open limit. Same level applies.
 */
data class Rule(
    val limitMin: Int,
    val level: Int,
    val setAt: Long = System.currentTimeMillis(),
    val pause: Boolean = false,
    val opens: Int = 0,
) {
    val limitMs: Long get() = limitMin * 60_000L
}

enum class SaveResult { APPLIED, FROM_TOMORROW }

object Levels {
    fun name(level: Int) = when (level) { 1 -> "Watch"; 2 -> "Remind"; else -> "Block" }

    fun tagline(level: Int) = when (level) {
        1 -> "Keep count, no pressure"
        2 -> "Nudges you until you stop"
        else -> "Closes the app for the day"
    }

    fun points(level: Int) = when (level) {
        1 -> listOf(
            "Tracks your time in the app",
            "One notification when you reach the limit",
        )
        2 -> listOf(
            "Reminders at 50%, 75%, 90% and 5 minutes left",
            "At the limit, a reminder on screen, then again every 15 minutes you keep going",
            "Never closes the app",
        )
        else -> listOf(
            "Warnings at 50%, 5 minutes and 1 minute left",
            "At the limit the app closes the moment it opens, until midnight",
            "After 10 minutes you can only make it stricter today",
        )
    }
}

/** Days in a row, ending yesterday, that stayed within [limitMs]. [days] is oldest first, today last. */
fun streak(days: List<Pair<Long, Long>>, limitMs: Long): Int =
    days.dropLast(1).asReversed().takeWhile { it.second <= limitMs }.size
