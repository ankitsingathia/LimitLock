package com.limitlock

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limitlock.core.Day
import com.limitlock.history.HistoryDb
import com.limitlock.usage.DayStats
import com.limitlock.usage.DayUsage
import com.limitlock.usage.DayUsage.Companion.KEYGUARD_HIDDEN
import com.limitlock.usage.DayUsage.Companion.PAUSED
import com.limitlock.usage.DayUsage.Companion.RESUMED
import com.limitlock.usage.DayUsage.Companion.SCREEN_OFF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HistoryTest {
    private val min = 60_000L
    private val hour = 60 * min
    private val day0 = Day.start(System.currentTimeMillis()) - 2 * 24 * hour   // a fixed day in the past
    private val ig = "com.instagram.android"
    private val yt = "com.google.android.youtube"

    // ---------- what one day looks like ----------

    @Test fun countsOpensUnlocksAndFirstUse() {
        val u = DayUsage(day0, day0 + 24 * hour)
        u.feed(KEYGUARD_HIDDEN, "android", "", day0 + 7 * hour)
        u.feed(RESUMED, ig, "Main", day0 + 7 * hour + 1 * min)
        u.feed(PAUSED, ig, "Main", day0 + 7 * hour + 11 * min)
        u.feed(RESUMED, yt, "Main", day0 + 9 * hour)
        u.feed(RESUMED, ig, "Main", day0 + 9 * hour + 5 * min)       // switching back counts as another open
        u.feed(SCREEN_OFF, "android", "", day0 + 9 * hour + 8 * min)
        u.feed(KEYGUARD_HIDDEN, "android", "", day0 + 20 * hour)

        val s = u.stats(day0 + 24 * hour)
        assertEquals(2, s.unlocks)
        assertEquals(day0 + 7 * hour + 1 * min, s.firstUse)
        assertEquals(2, s.opens[ig]); assertEquals(1, s.opens[yt])
        assertEquals(13 * min, s.appMs[ig]); assertEquals(5 * min, s.appMs[yt])
        assertEquals(18 * min, s.totalMs)
        assertEquals(3, s.totalOpens)
    }

    @Test fun splitsTimeAcrossHours() {
        val u = DayUsage(day0, day0 + 24 * hour)
        u.feed(RESUMED, ig, "Main", day0 + 10 * hour + 50 * min)
        u.feed(PAUSED, ig, "Main", day0 + 11 * hour + 20 * min)
        val h = u.stats(day0 + 24 * hour).hourly
        assertEquals(24, h.size)
        assertEquals(10 * min, h[10]); assertEquals(20 * min, h[11]); assertEquals(0L, h[12])
    }

    @Test fun onlyKeptAppsCount() {
        val u = DayUsage(day0, day0 + 24 * hour)
        u.feed(RESUMED, "com.android.launcher", "Home", day0 + 8 * hour)
        u.feed(RESUMED, ig, "Main", day0 + 8 * hour + 30 * min)
        u.feed(PAUSED, ig, "Main", day0 + 9 * hour)
        val s = u.stats(day0 + 24 * hour) { it == ig }
        assertEquals(setOf(ig), s.appMs.keys)
        assertEquals(30 * min, s.hourly.sum())
    }

    // ---------- saved history ----------

    private fun stats(dayStart: Long, igMin: Long, ytMin: Long) = DayStats(
        dayStart, mapOf(ig to igMin * min, yt to ytMin * min), mapOf(ig to 4, yt to 2), unlocks = 30,
        firstUse = dayStart + 7 * hour, hourly = List(24) { if (it == 21) (igMin + ytMin) * min else 0L },
    )

    @Test fun savesAndReloadsDays() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = HistoryDb.get(ctx)
        val d1 = Day.shift(day0, -1)
        db.save(stats(d1, 40, 20), mapOf(ig to "Instagram"), final = true)
        db.save(stats(day0, 90, 0), mapOf(ig to "Instagram"), final = false)
        db.save(stats(day0, 95, 10), mapOf(yt to "YouTube"), final = false)   // re-saving replaces the day

        val back = db.load(day0)!!
        assertEquals(105 * min, back.totalMs)
        assertEquals(30, back.unlocks)
        assertEquals(day0 + 7 * hour, back.firstUse)
        assertEquals(105 * min, back.hourly[21])
        assertEquals(mapOf(day0 to 105 * min, d1 to 60 * min), db.totals(d1, day0))
        assertTrue(db.isFinal(d1)); assertFalse(db.isFinal(day0))
        assertEquals(mapOf(ig to "Instagram", yt to "YouTube"), db.labels())
        assertTrue(db.oldestDay()!! <= d1)
        assertNull(db.load(Day.shift(day0, -400)))
    }
}
