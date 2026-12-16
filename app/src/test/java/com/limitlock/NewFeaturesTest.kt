package com.limitlock

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limitlock.backup.Backup
import com.limitlock.core.Day
import com.limitlock.engine.BlockActivity
import com.limitlock.engine.policy.Actions
import com.limitlock.engine.policy.DailyLimitPolicy
import com.limitlock.engine.policy.Moment
import com.limitlock.engine.policy.PauseGate
import com.limitlock.engine.policy.PausePolicy
import com.limitlock.engine.policy.SchedulePolicy
import com.limitlock.history.HistoryDb
import com.limitlock.limits.ExtraTime
import com.limitlock.limits.Rule
import com.limitlock.limits.RuleStore
import com.limitlock.schedule.Schedule
import com.limitlock.schedule.Schedules
import com.limitlock.usage.DayStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NewFeaturesTest {
    private lateinit var ctx: Context
    private val min = 60_000L
    private val pkg = "com.instagram.android"

    private class FakeActions : Actions {
        val blocks = mutableListOf<String>()
        override fun block(pkg: String, mode: String) { blocks += mode }
        override fun notifyOnce(pkg: String, tag: String, title: String, text: String, toast: Boolean) = true
        override fun name(pkg: String) = "Instagram"
    }

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        listOf("rules", "schedules", "extra", "config", "focus").forEach {
            ctx.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
        resetHistoryDb()
        com.limitlock.tasks.Tasks.resetForTests()
        ctx.deleteDatabase("tasks.db")
    }

    /** A fixed local time: 2026-12-14 is a Monday. */
    private fun at(day: Int, hour: Int, minute: Int = 0): Long = Calendar.getInstance().apply {
        clear(); set(2026, Calendar.DECEMBER, day, hour, minute)
    }.timeInMillis

    // ---------- schedules ----------

    @Test fun daytimeScheduleRunsOnlyOnItsDaysAndHours() {
        val work = Schedule(name = "Work", apps = setOf(pkg), days = (1..5).toSet(), start = 9 * 60, end = 18 * 60)
        assertTrue(Schedules.isActive(work, at(14, 9, 0)))        // Monday 9:00
        assertTrue(Schedules.isActive(work, at(14, 17, 59)))
        assertFalse(Schedules.isActive(work, at(14, 18, 0)))      // ends at 18:00 sharp
        assertFalse(Schedules.isActive(work, at(14, 8, 59)))
        assertFalse(Schedules.isActive(work, at(19, 12, 0)))      // Saturday
    }

    @Test fun overnightScheduleBelongsToTheDayItStarts() {
        // Friday night only: 23:00 Fri to 06:00 Sat
        val late = Schedule(name = "Bed", apps = setOf(pkg), days = setOf(5), start = 23 * 60, end = 6 * 60)
        assertTrue(Schedules.isActive(late, at(18, 23, 30)))      // Friday 23:30
        assertTrue(Schedules.isActive(late, at(19, 5, 59)))       // Saturday early morning
        assertFalse(Schedules.isActive(late, at(18, 5, 0)))       // Friday early morning belongs to Thursday
        assertFalse(Schedules.isActive(late, at(19, 23, 30)))     // Saturday night
    }

    @Test fun sameStartAndEndMeansAllDay() {
        val sunday = Schedule(name = "Sunday off", apps = setOf(pkg), days = setOf(7), start = 0, end = 0)
        assertTrue(Schedules.isActive(sunday, at(20, 0, 1)))
        assertTrue(Schedules.isActive(sunday, at(20, 23, 59)))
        assertFalse(Schedules.isActive(sunday, at(21, 12, 0)))
    }

    @Test fun runningScheduleCantBeChangedOrRemoved() {
        val now = at(14, 10)
        val s = Schedule(name = "Work", apps = setOf(pkg), days = (1..5).toSet(), start = 9 * 60, end = 18 * 60)
        assertTrue(Schedules.save(ctx, s, now))
        assertFalse(Schedules.save(ctx, s.copy(on = false), now))
        assertFalse(Schedules.remove(ctx, s.id, now))
        assertTrue(Schedules.all(ctx).single().on)
        assertTrue(Schedules.remove(ctx, s.id, at(14, 19)))       // fine after it ends
        assertTrue(Schedules.all(ctx).isEmpty())
    }

    @Test fun scheduleClosesAppEvenWithoutALimit() {
        val now = at(14, 10)
        Schedules.save(ctx, Schedule(name = "Work", apps = setOf(pkg), days = (1..5).toSet(), start = 9 * 60, end = 18 * 60), now)
        val act = FakeActions()
        val status = SchedulePolicy.check(Moment(ctx, pkg, now, null, { 0L }), act)
        assertEquals(listOf(BlockActivity.SCHEDULE), act.blocks)
        assertEquals("Work until 6:00 PM", status)
        assertNull(SchedulePolicy.check(Moment(ctx, "com.other", now, null, { 0L }), act))
    }

    // ---------- 5 more minutes ----------

    @Test fun extraMinutesOncePerDayAndTheyKeepTheAppOpen() {
        val now = System.currentTimeMillis()
        assertTrue(ExtraTime.canAsk(ctx, pkg, now))
        assertTrue(ExtraTime.grant(ctx, pkg, now))
        assertFalse(ExtraTime.grant(ctx, pkg, now + min))        // only once a day
        assertEquals(4 * min, ExtraTime.left(ctx, pkg, now + min))

        val act = FakeActions()
        val status = DailyLimitPolicy.check(Moment(ctx, pkg, now + min, Rule(30, 3), { 40 * min }), act)
        assertTrue(act.blocks.isEmpty())
        assertTrue(status!!.contains("extra"))

        DailyLimitPolicy.check(Moment(ctx, pkg, now + 6 * min, Rule(30, 3), { 45 * min }), act)
        assertEquals(listOf(BlockActivity.LIMIT), act.blocks)    // closes again when they run out
    }

    @Test fun extraMinutesResetNextDay() {
        val today = System.currentTimeMillis()
        ExtraTime.grant(ctx, pkg, today)
        assertTrue(ExtraTime.canAsk(ctx, pkg, Day.start(today) + 25 * 60 * min))
    }

    // ---------- pause before opening ----------

    @Test fun pauseShowsOnAFreshOpenOnly() {
        val now = System.currentTimeMillis()
        val rule = Rule(60, 2, pause = true)
        val act = FakeActions()

        // just opened, not used for 10 minutes: pause, and the limit check still runs after it
        assertNull(PausePolicy.check(Moment(ctx, pkg, now, rule, { 0L }, openedAt = now, lastLeftAt = now - 10 * min), act))
        assertEquals(listOf(BlockActivity.PAUSE), act.blocks)

        // came straight back after 1 minute: no pause
        PausePolicy.check(Moment(ctx, pkg, now, rule, { 0L }, openedAt = now, lastLeftAt = now - min), act)
        // already open for a while: no pause
        PausePolicy.check(Moment(ctx, pkg, now, rule, { 0L }, openedAt = now - min), act)
        // pause switched off: no pause
        PausePolicy.check(Moment(ctx, pkg, now, Rule(60, 2), { 0L }, openedAt = now), act)
        assertEquals(1, act.blocks.size)
    }

    @Test fun pauseStepsAsideAfterOpenAndForAFinishedBlockApp() {
        val now = System.currentTimeMillis()
        val act = FakeActions()
        PauseGate.allow("com.gate.test", now)
        PausePolicy.check(Moment(ctx, "com.gate.test", now + 2_000, Rule(60, 2, pause = true), { 0L }, openedAt = now + 2_000), act)
        // a Block app over its limit gets the limit screen instead
        PausePolicy.check(Moment(ctx, pkg, now, Rule(30, 3, pause = true), { 31 * min }, openedAt = now), act)
        assertTrue(act.blocks.isEmpty())
    }

    @Test fun pauseFlagSurvivesSaving() {
        RuleStore.save(ctx, pkg, Rule(45, 2, pause = true))
        assertTrue(RuleStore.all(ctx)[pkg]!!.pause)
    }

    // ---------- backup ----------

    @Test fun backupRoundTrip() {
        val day = Day.start(System.currentTimeMillis()) - 3 * 24 * 60 * min
        RuleStore.save(ctx, pkg, Rule(45, 2, pause = true))
        Schedules.save(ctx, Schedule(name = "Study", apps = setOf(pkg), days = setOf(6), start = 18 * 60, end = 21 * 60), at(14, 10))
        HistoryDb.get(ctx).save(
            DayStats(day, mapOf(pkg to 50 * min), mapOf(pkg to 7), 31, day + 8 * 60 * min, List(24) { if (it == 21) 50 * min else 0L }),
            mapOf(pkg to "Instagram"), final = true,
        )
        val file = Backup.export(ctx)

        // a "new phone"
        listOf("rules", "schedules").forEach { ctx.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
        resetHistoryDb()
        assertTrue(ctx.deleteDatabase("history.db"))
        assertTrue(HistoryDb.get(ctx).days().isEmpty())

        val r = Backup.restore(ctx, file)
        assertEquals(Backup.Restored(limits = 1, limitsTomorrow = 0, schedules = 1, days = 1), r)
        assertEquals(Rule(45, 2, pause = true).let { it.limitMin to it.pause }, RuleStore.all(ctx)[pkg]!!.let { it.limitMin to it.pause })
        assertEquals("Study", Schedules.all(ctx).single().name)
        val back = HistoryDb.get(ctx).load(day)
        assertNotNull(back)
        assertEquals(50 * min, back!!.appMs[pkg])
        assertEquals(31, back.unlocks)
        assertEquals("Instagram", HistoryDb.get(ctx).labels()[pkg])

        // restoring twice adds nothing
        assertEquals("Nothing new to restore", Backup.restore(ctx, file).summary())
    }

    @Test fun restoringAnOldFileCantLoosenALockedBlock() {
        RuleStore.save(ctx, pkg, Rule(120, 1))
        val loose = Backup.export(ctx)
        ctx.getSharedPreferences("rules", Context.MODE_PRIVATE).edit().clear().commit()
        // Block at 30 minutes, set long enough ago to be locked
        RuleStore.save(ctx, pkg, Rule(30, 3))
        val o = org.json.JSONObject(ctx.getSharedPreferences("rules", Context.MODE_PRIVATE).getString("rules", "{}")!!)
        o.getJSONObject(pkg).put("t", System.currentTimeMillis() - 60 * min)
        ctx.getSharedPreferences("rules", Context.MODE_PRIVATE).edit().putString("rules", o.toString()).commit()

        val r = Backup.restore(ctx, loose)
        assertEquals(1, r.limitsTomorrow)
        assertEquals(3, RuleStore.all(ctx)[pkg]!!.level)
        assertEquals(30, RuleStore.all(ctx)[pkg]!!.limitMin)
    }

    @Test fun rejectsFilesThatArentBackups() {
        val e = runCatching { Backup.restore(ctx, """{"hello":1}""") }.exceptionOrNull()
        assertTrue(e is IllegalArgumentException)
        val newer = runCatching { Backup.restore(ctx, """{"app":"LimitLock","format":99}""") }.exceptionOrNull()
        assertTrue(newer!!.message!!.contains("newer"))
    }

    private fun resetHistoryDb() {
        val f = HistoryDb::class.java.getDeclaredField("instance").apply { isAccessible = true }
        (f.get(null) as HistoryDb?)?.close()
        f.set(null, null)
    }
}
