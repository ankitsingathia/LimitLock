package com.limitlock

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limitlock.backup.Backup
import com.limitlock.core.Day
import com.limitlock.engine.BlockActivity
import com.limitlock.engine.policy.Actions
import com.limitlock.engine.policy.Moment
import com.limitlock.engine.policy.OpenLimitPolicy
import com.limitlock.engine.policy.PausePolicy
import com.limitlock.focus.Focus
import com.limitlock.history.HistoryDb
import com.limitlock.limits.Rule
import com.limitlock.limits.RuleStore
import com.limitlock.review.WeekReview
import com.limitlock.strict.Strict
import com.limitlock.tasks.Reminders
import com.limitlock.tasks.Repeat
import com.limitlock.tasks.Task
import com.limitlock.tasks.Tasks
import com.limitlock.usage.DayStats
import com.limitlock.web.Sites
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Website blocking, strict mode, open limits, repeating tasks, reminders and the weekly review. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class V16Test {
    private lateinit var ctx: Context
    private val min = 60_000L
    private val today = Day.start(System.currentTimeMillis())
    private val now = today + 10 * 60 * min   // 10 AM today
    private fun dayAt(n: Int) = Day.shift(today, n) + 10 * 60 * min

    private class FakeActions : Actions {
        val blocks = mutableListOf<String>()
        val notes = mutableListOf<String>()
        override fun block(pkg: String, mode: String) { blocks += mode }
        override fun notifyOnce(pkg: String, tag: String, title: String, text: String, toast: Boolean): Boolean {
            if (tag in notes) return false
            notes += tag; return true
        }
        override fun name(pkg: String) = "Instagram"
    }

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        Tasks.resetForTests()
        ctx.deleteDatabase("tasks.db")
        HistoryDb.resetForTests()
        ctx.deleteDatabase("history.db")
        listOf("focus", "rules", "strict", "config").forEach { ctx.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
    }

    // ---------- websites ----------

    @Test fun addressesMapToTheirApps() {
        assertEquals("com.instagram.android", Sites.appFor("instagram.com/reels/"))
        assertEquals("com.instagram.android", Sites.appFor("https://www.instagram.com/p/abc?x=1"))
        assertEquals("com.google.android.youtube", Sites.appFor("m.youtube.com/watch?v=1"))
        assertEquals("com.twitter.android", Sites.appFor("x.com"))
        assertNull("a similar name is not the site", Sites.appFor("notx.com"))
        assertNull("a search is not an address", Sites.appFor("instagram reels funny"))
        assertNull(Sites.appFor("Search or type web address"))
        assertNull(Sites.appFor(""))
        assertEquals("m.youtube.com", Sites.host("HTTPS://m.YouTube.com:443/watch"))
        assertEquals("instagram.com", Sites.siteOf("com.instagram.android"))
    }

    @Test fun pauseIsSkippedOnWebsites() {
        val act = FakeActions()
        val rule = Rule(60, 2, pause = true)
        PausePolicy.check(Moment(ctx, "com.instagram.android", now, rule, { 0L }, openedAt = now, web = true), act)
        assertTrue(act.blocks.isEmpty())
        PausePolicy.check(Moment(ctx, "com.instagram.android", now, rule, { 0L }, openedAt = now), act)
        assertEquals(listOf(BlockActivity.PAUSE), act.blocks)
    }

    // ---------- strict mode ----------

    @Test fun strictModeCanOnlyBeMadeLonger() {
        assertFalse(Strict.active(ctx, now))
        assertTrue(Strict.startUntil(ctx, now + 60 * min, now))
        assertTrue(Strict.active(ctx, now + 59 * min))
        assertFalse("shorter is refused", Strict.startUntil(ctx, now + 30 * min, now))
        assertEquals(now + 60 * min, Strict.until(ctx, now))
        assertTrue("longer is fine", Strict.startUntil(ctx, now + 4 * 60 * min, now))
        assertFalse(Strict.active(ctx, now + 4 * 60 * min + 1))
    }

    @Test fun strictModeNeverRunsPastMidnight() {
        assertTrue(Strict.startUntil(ctx, now + 48 * 60 * min, now))
        assertEquals(Day.shift(today, 1), Strict.until(ctx, now))
        assertEquals(Day.shift(today, 1), Strict.choiceEnd(2, now))
    }

    @Test fun strictDuringFocusHoldsUntilFocusEnds() {
        assertTrue(Strict.setWithFocus(ctx, true, now))
        assertFalse("no focus, no strict", Strict.active(ctx, now))
        Focus.start(ctx, 25, now)
        assertTrue(Strict.active(ctx, now + min))
        assertFalse("can't switch it off mid-focus", Strict.setWithFocus(ctx, false, now + min))
        assertFalse(Strict.active(ctx, now + 26 * min))
        assertTrue(Strict.setWithFocus(ctx, false, now + 26 * min))
    }

    @Test fun strictOnlyClosesGuardedScreensShowingLimitLock() {
        Strict.startUntil(ctx, now + 60 * min, now)
        assertTrue(Strict.shouldClose(ctx, "com.android.settings", { true }, now))
        assertFalse("other Settings pages stay usable", Strict.shouldClose(ctx, "com.android.settings", { false }, now))
        assertFalse("other apps are never looked at", Strict.shouldClose(ctx, "com.whatsapp", { true }, now))
        assertFalse("off: nothing closes", Strict.shouldClose(ctx, "com.android.settings", { true }, now + 61 * min))
    }

    // ---------- open limits ----------

    private fun opensMoment(rule: Rule, opens: Int) =
        Moment(ctx, "com.instagram.android", now, rule, { 0L }, openCount = { opens })

    @Test fun blockClosesAfterTheLastOpen() {
        val act = FakeActions()
        val rule = Rule(60, 3, opens = 10)
        assertNull(OpenLimitPolicy.check(opensMoment(rule, 9), act))
        assertTrue(act.blocks.isEmpty())
        assertNull(OpenLimitPolicy.check(opensMoment(rule, 10), act))
        assertTrue("warned on the last open", "lastOpen" in act.notes)
        assertTrue(act.blocks.isEmpty())
        val status = OpenLimitPolicy.check(opensMoment(rule, 11), act)
        assertEquals(listOf(BlockActivity.OPENS), act.blocks)
        assertTrue(status!!.contains("10 opens"))
    }

    @Test fun remindNudgesOnEachExtraOpenAndWatchOnlyNotifies() {
        val remind = FakeActions()
        OpenLimitPolicy.check(opensMoment(Rule(60, 2, opens = 5), 6), remind)
        OpenLimitPolicy.check(opensMoment(Rule(60, 2, opens = 5), 6), remind)   // same open, every second
        OpenLimitPolicy.check(opensMoment(Rule(60, 2, opens = 5), 7), remind)
        assertEquals(listOf(BlockActivity.OPENS_NUDGE, BlockActivity.OPENS_NUDGE), remind.blocks)

        val watch = FakeActions()
        assertNull(OpenLimitPolicy.check(opensMoment(Rule(60, 1, opens = 5), 8), watch))
        assertTrue(watch.blocks.isEmpty())
        assertEquals(listOf("opens"), watch.notes)

        val none = FakeActions()
        assertNull(OpenLimitPolicy.check(opensMoment(Rule(60, 3), 99), none))
        assertTrue(none.blocks.isEmpty() && none.notes.isEmpty())
    }

    @Test fun loosenedOpenLimitsWaitForTomorrowOnLockedBlock() {
        val old = Rule(60, 3, opens = 10)
        assertTrue(RuleStore.isLooser(old, Rule(60, 3, opens = 0)))
        assertTrue(RuleStore.isLooser(old, Rule(60, 3, opens = 15)))
        assertFalse(RuleStore.isLooser(old, Rule(60, 3, opens = 5)))
        assertFalse("adding an open limit is stricter", RuleStore.isLooser(Rule(60, 3), Rule(60, 3, opens = 5)))
    }

    // ---------- repeating tasks ----------

    private fun added(title: String, at: Long = now) = (Tasks.add(ctx, title, at) as Tasks.AddResult.Added).task

    @Test fun repeatingTaskComesBackEachDayWithoutPilingUp() {
        val gym = added("Gym")
        Tasks.update(ctx, gym.id, "Gym", emptySet(), Repeat.EVERY_DAY, 7 * 60)
        val tomorrow = Tasks.today(ctx, dayAt(1)).filter { it.title == "Gym" }
        assertEquals("one fresh copy, the missed one stays behind", 1, tomorrow.size)
        assertEquals(0, tomorrow[0].carried)
        assertFalse(tomorrow[0].done)
        assertEquals(7 * 60, tomorrow[0].remindAt)
        assertEquals(gym.created, tomorrow[0].series)
        assertEquals("yesterday's copy is still on yesterday", 1, Tasks.count(ctx, today).second)

        Tasks.setDone(ctx, tomorrow[0].id, true, dayAt(1))
        assertEquals(1, Tasks.today(ctx, dayAt(2)).count { it.title == "Gym" && !it.done })
    }

    @Test fun repeatingTaskSkipsDaysNotChosen() {
        val t = added("Team call")
        val tomorrowDay = Repeat.isoDay(dayAt(1))
        Tasks.update(ctx, t.id, "Team call", emptySet(), Repeat.EVERY_DAY xor (1 shl (tomorrowDay - 1)), -1)
        assertTrue(Tasks.today(ctx, dayAt(1)).none { it.title == "Team call" })
        assertEquals(1, Tasks.today(ctx, dayAt(2)).count { it.title == "Team call" })
    }

    @Test fun deletingStopsTheSeriesAndTurningRepeatOffLetsItCarry() {
        val a = added("Water plants")
        Tasks.update(ctx, a.id, "Water plants", emptySet(), Repeat.EVERY_DAY, -1)
        val copy = Tasks.today(ctx, dayAt(1)).first { it.title == "Water plants" }
        Tasks.remove(ctx, copy.id)
        assertTrue(Tasks.today(ctx, dayAt(2)).none { it.title == "Water plants" })

        val b = added("Read", dayAt(2))
        Tasks.update(ctx, b.id, "Read", emptySet(), Repeat.EVERY_DAY, -1)
        Tasks.update(ctx, b.id, "Read", emptySet(), 0, -1)
        val next = Tasks.today(ctx, dayAt(3)).filter { it.title == "Read" }
        assertEquals(1, next.size)
        assertEquals("a one-off again: it carries", 1, next[0].carried)
    }

    @Test fun repeatLabels() {
        assertEquals("Every day", Repeat.label(Repeat.EVERY_DAY))
        assertEquals("Weekdays", Repeat.label(Repeat.WEEKDAYS))
        assertEquals("Mon, Wed, Fri", Repeat.label(0b0010101))
        assertTrue(Repeat.has(Repeat.WEEKDAYS, 5))
        assertFalse(Repeat.has(Repeat.WEEKDAYS, 6))
    }

    // ---------- reminders ----------

    @Test fun remindersFireFromTheirTimeAndPlanTheNextOne() {
        val tasks = listOf(
            Task(1, "Call the bank", today, now, remindAt = 16 * 60),
            Task(2, "Pills", today, now, remindAt = 9 * 60),
            Task(3, "Done already", today, now, doneAt = now, remindAt = 8 * 60),
            Task(4, "No reminder", today, now),
        )
        assertEquals(listOf(2L), Reminders.due(tasks, 10 * 60).map { it.id })
        assertEquals(listOf(1L, 2L), Reminders.due(tasks, 16 * 60).map { it.id })
        assertEquals(today + 16 * 60 * min, Reminders.nextAt(tasks, false, now))
        val late = today + 17 * 60 * min
        assertNull(Reminders.nextAt(tasks, false, late))
        assertEquals("a repeating reminder wakes just after midnight", Day.shift(today, 1) + min, Reminders.nextAt(tasks, true, late))
    }

    // ---------- weekly review ----------

    private fun stats(day: Long, ig: Long, yt: Long, igOpens: Int = 5) =
        DayStats(day, mapOf("com.instagram.android" to ig, "com.google.android.youtube" to yt),
            mapOf("com.instagram.android" to igOpens), 40, null, List(24) { 0L })

    @Test fun weekIsComparedWithTheWeekBefore() {
        val from = Day.shift(today, -6)
        val h = 60 * min
        val week = (0..6).map { i -> stats(Day.shift(from, i), (if (i == 2) 2 * h else 30 * min), 30 * min, igOpens = if (i == 4) 12 else 5) }
        val before = (0..6).map { i -> stats(Day.shift(from, i - 7), 2 * h, h) }
        val rules = mapOf("com.instagram.android" to Rule(60, 3, opens = 10))
        val tasks = listOf(
            Task(1, "Gym", from, now, doneAt = now), Task(2, "Renew licence", today, now, carried = 4),
            Task(3, "Pay bill", today, now, doneAt = now, carried = 1),
        )
        val r = WeekReview.compute(from, week, before, rules, tasks)

        assertEquals(7, r.days.size)
        assertEquals((6 * 60 * min + 150 * min) / 7, r.avgMs)
        assertEquals(3 * h, r.lastAvgMs)
        assertEquals(-60, r.change)
        assertEquals(Day.shift(from, 2), r.worst!!.first)
        assertEquals("over on time one day, over on opens another", 5, r.limitsKept)
        assertEquals(7, r.limitsChecked)
        assertEquals(2, r.tasksDone)
        assertEquals(3, r.tasksTotal)
        assertEquals("Renew licence" to 4, r.putOff)
        assertEquals("com.instagram.android", r.topApps.first().pkg)
        assertTrue(r.notificationText().startsWith("60% less than the week before."))
    }

    @Test fun emptyWeekHasNoData() {
        val r = WeekReview.compute(today, List(7) { null }, List(7) { null }, emptyMap(), emptyList())
        assertFalse(r.hasData)
        assertNull(r.change)
        assertNull(r.best)
        assertEquals("Tap to see your week.", r.notificationText())
    }

    @Test fun reviewWindowEndsTodayOnlyInTheEvening() {
        assertEquals(Day.shift(today, -1), WeekReview.window(now).second)
        assertEquals(today, WeekReview.window(today + 20 * 60 * min).second)
        assertEquals(Day.shift(today, -6), WeekReview.window(today + 20 * 60 * min).first)
    }

    // ---------- backup ----------

    @Test fun backupKeepsOpenLimitsAndRepeatingTasks() {
        RuleStore.save(ctx, "com.instagram.android", Rule(45, 2, opens = 10))
        val t = added("Gym")
        Tasks.update(ctx, t.id, "Gym", emptySet(), Repeat.WEEKDAYS, 7 * 60 + 30)
        Sites.setOn(ctx, true)
        val file = Backup.export(ctx)

        ctx.getSharedPreferences("rules", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("config", Context.MODE_PRIVATE).edit().clear().commit()
        Tasks.resetForTests(); ctx.deleteDatabase("tasks.db")

        Backup.restore(ctx, file)
        assertEquals(10, RuleStore.all(ctx)["com.instagram.android"]!!.opens)
        val back = Tasks.all(ctx).single()
        assertEquals(Repeat.WEEKDAYS, back.repeat)
        assertEquals(7 * 60 + 30, back.remindAt)
        assertEquals(t.created, back.series)
        assertTrue(Sites.on(ctx))
    }
}
