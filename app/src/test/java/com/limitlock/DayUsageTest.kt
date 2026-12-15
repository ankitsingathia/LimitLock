package com.limitlock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import com.limitlock.core.fmtClock
import com.limitlock.core.fmtDur
import com.limitlock.limits.streak
import com.limitlock.settings.Config
import com.limitlock.usage.DayUsage
import com.limitlock.usage.DayUsage.Companion.PAUSED
import com.limitlock.usage.DayUsage.Companion.RESUMED
import com.limitlock.usage.DayUsage.Companion.SCREEN_OFF
import com.limitlock.usage.DayUsage.Companion.STOPPED

class DayUsageTest {
    private val day = 1_000_000_000_000L
    private val min = 60_000L
    private val ig = "com.instagram.android"
    private val yt = "com.google.android.youtube"

    @Test fun countsOneSession() {
        val u = DayUsage(day)
        u.feed(RESUMED, ig, "Main", day + 10 * min)
        u.feed(PAUSED, ig, "Main", day + 25 * min)
        assertEquals(15 * min, u.usedMs(ig, day + 60 * min))
        assertNull(u.foreground)
    }

    @Test fun openSessionCountsUpToNow() {
        val u = DayUsage(day)
        u.feed(RESUMED, ig, "Main", day + 10 * min)
        assertEquals(ig, u.foreground)
        assertEquals(5 * min, u.usedMs(ig, day + 15 * min))
    }

    @Test fun movingBetweenScreensOfOneAppIsOneSession() {
        val u = DayUsage(day)
        u.feed(RESUMED, ig, "Feed", day)
        u.feed(RESUMED, ig, "Reels", day + 2 * min)   // new screen resumes before old one pauses
        u.feed(PAUSED, ig, "Feed", day + 2 * min)
        u.feed(STOPPED, ig, "Feed", day + 2 * min)
        u.feed(PAUSED, ig, "Reels", day + 7 * min)
        assertEquals(7 * min, u.usedMs(ig, day + 30 * min))
    }

    @Test fun switchingAppsEndsPreviousSessionEvenIfPauseIsMissing() {
        val u = DayUsage(day)
        u.feed(RESUMED, ig, "Main", day)
        u.feed(RESUMED, yt, "Watch", day + 4 * min)   // Instagram's pause event was lost
        u.feed(PAUSED, yt, "Watch", day + 10 * min)
        assertEquals(4 * min, u.usedMs(ig, day + 60 * min))
        assertEquals(6 * min, u.usedMs(yt, day + 60 * min))
    }

    @Test fun screenOffStopsTheClock() {
        val u = DayUsage(day)
        u.feed(RESUMED, ig, "Main", day)
        u.feed(SCREEN_OFF, "android", "", day + 3 * min)
        assertEquals(3 * min, u.usedMs(ig, day + 60 * min))
        assertNull(u.foreground)
    }

    @Test fun sessionStartedBeforeMidnightCountsFromMidnight() {
        val u = DayUsage(day)
        u.feed(RESUMED, ig, "Main", day - 20 * min)
        u.feed(PAUSED, ig, "Main", day + 5 * min)
        assertEquals(5 * min, u.usedMs(ig, day + 60 * min))
    }

    @Test fun pastDayIsCutAtMidnight() {
        val end = day + 24 * 60 * min
        val u = DayUsage(day, end)
        u.feed(RESUMED, ig, "Main", end - 10 * min)
        assertEquals(10 * min, u.usedMs(ig, end + 30 * min))
    }

    @Test fun lateStopFromPreviousAppIsIgnored() {
        val u = DayUsage(day)
        u.feed(RESUMED, ig, "Main", day)
        u.feed(PAUSED, ig, "Main", day + 5 * min)
        u.feed(RESUMED, yt, "Watch", day + 5 * min)
        u.feed(STOPPED, ig, "Main", day + 6 * min)     // arrives after YouTube is already in front
        assertEquals(yt, u.foreground)
        assertEquals(5 * min, u.usedMs(ig, day + 20 * min))
        assertEquals(15 * min, u.usedMs(yt, day + 20 * min))
    }

    @Test fun formatting() {
        assertEquals("0m", fmtDur(0))
        assertEquals("<1m", fmtDur(30_000))
        assertEquals("45m", fmtDur(45 * min))
        assertEquals("1h", fmtDur(60 * min))
        assertEquals("2h 5m", fmtDur(125 * min))
    }

    @Test fun quietWindowWrapsPastMidnight() {
        val s = 23 * 60; val e = 6 * 60
        assertEquals(true, Config.inWindow(23 * 60 + 30, s, e))
        assertEquals(true, Config.inWindow(2 * 60, s, e))
        assertEquals(false, Config.inWindow(6 * 60, s, e))
        assertEquals(false, Config.inWindow(14 * 60, s, e))
        assertEquals(true, Config.inWindow(14 * 60, 13 * 60, 15 * 60))
        assertEquals(false, Config.inWindow(10, 10, 10))
    }

    @Test fun clockFormat() {
        assertEquals("12:00 AM", fmtClock(0))
        assertEquals("6:30 AM", fmtClock(6 * 60 + 30))
        assertEquals("12:00 PM", fmtClock(12 * 60))
        assertEquals("11:00 PM", fmtClock(23 * 60))
    }

    @Test fun streakCountsBackFromYesterday() {
        val d = { m: Int -> 0L to m * min }
        // oldest ... yesterday, today
        assertEquals(2, streak(listOf(d(90), d(30), d(70), d(50), d(40), d(200)), 60 * min))
        assertEquals(0, streak(listOf(d(30), d(90), d(10)), 60 * min))
    }
}