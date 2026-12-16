package com.limitlock

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limitlock.backup.Backup
import com.limitlock.core.Day
import com.limitlock.engine.BlockActivity
import com.limitlock.engine.LockCard
import com.limitlock.engine.policy.Actions
import com.limitlock.engine.policy.Moment
import com.limitlock.engine.policy.TaskLockPolicy
import com.limitlock.focus.Focus
import com.limitlock.tasks.Task
import com.limitlock.tasks.Tasks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TasksTest {
    private lateinit var ctx: Context
    private val min = 60_000L
    private val day = 24 * 60 * min
    private val now = Day.start(System.currentTimeMillis()) + 10 * 60 * min   // 10 AM today

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        Tasks.resetForTests()
        ctx.deleteDatabase("tasks.db")
        com.limitlock.history.HistoryDb.resetForTests()
        listOf("focus", "rules").forEach { ctx.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
    }

    private fun added(r: Tasks.AddResult) = (r as Tasks.AddResult.Added).task

    @Test fun listStopsAtFiveOpenTasks() {
        repeat(5) { assertTrue(Tasks.add(ctx, "Task $it", now) is Tasks.AddResult.Added) }
        assertEquals(Tasks.AddResult.Full, Tasks.add(ctx, "One too many", now))
        assertEquals(Tasks.AddResult.Blank, Tasks.add(ctx, "   ", now))
        Tasks.setDone(ctx, Tasks.open(ctx, now).first().id, true, now)
        assertTrue("finishing one makes room", Tasks.add(ctx, "Now it fits", now) is Tasks.AddResult.Added)
    }

    @Test fun titlesAreTidied() {
        assertEquals("Pay the electricity bill", added(Tasks.add(ctx, "  Pay   the electricity\tbill ", now)).title)
    }

    @Test fun unfinishedTasksMoveToTodayAndCountTheDays() {
        val old = added(Tasks.add(ctx, "Renew licence", now - 2 * day))
        val doneYesterday = added(Tasks.add(ctx, "Gym", now - day))
        Tasks.setDone(ctx, doneYesterday.id, true, now - day + 60 * min)

        val today = Tasks.today(ctx, now)
        assertEquals(listOf("Renew licence"), today.map { it.title })
        assertEquals(2, today.single().carried)
        assertEquals(Day.start(now), today.single().day)
        assertEquals(old.id, today.single().id)
        assertEquals("finished tasks stay on their day", listOf("Gym"), Tasks.doneOn(ctx, Day.start(now - day)).map { it.title })
    }

    @Test fun openTasksComeFirstThenDone() {
        val a = added(Tasks.add(ctx, "A", now))
        added(Tasks.add(ctx, "B", now))
        Tasks.setDone(ctx, a.id, true, now + min)
        assertEquals(listOf("B", "A"), Tasks.today(ctx, now + 2 * min).map { it.title })
        assertEquals(1 to 2, Tasks.count(ctx, Day.start(now)))
    }

    @Test fun taskKeepsAppClosedUntilDone() {
        val gym = added(Tasks.add(ctx, "Gym", now, locks = setOf("com.instagram.android")))
        val blocks = mutableListOf<String>()
        val act = object : Actions {
            override fun block(pkg: String, mode: String) { blocks += mode }
            override fun notifyOnce(pkg: String, tag: String, title: String, text: String, toast: Boolean) = true
            override fun name(pkg: String) = "Instagram"
        }
        val status = TaskLockPolicy.check(Moment(ctx, "com.instagram.android", now, null, { 0L }), act)
        assertEquals(listOf(BlockActivity.TASK), blocks)
        assertEquals("Instagram opens after: Gym", status)
        assertNull(TaskLockPolicy.check(Moment(ctx, "com.whatsapp", now, null, { 0L }), act))

        Tasks.setDone(ctx, gym.id, true, now)
        assertNull("ticked off: app opens", TaskLockPolicy.check(Moment(ctx, "com.instagram.android", now, null, { 0L }), act))
    }

    @Test fun focusOnATaskAsksOnceWhenItEnds() {
        val t = added(Tasks.add(ctx, "Write report", now))
        assertTrue(Focus.start(ctx, 25, now, t.id, t.title))
        assertEquals("Write report", Focus.task(ctx, now + min))
        assertNull("not over yet", Focus.endedTaskToAsk(ctx, now + 10 * min))
        assertEquals(t.id to "Write report", Focus.endedTaskToAsk(ctx, now + 26 * min))
        assertNull("asks only once", Focus.endedTaskToAsk(ctx, now + 27 * min))
    }

    @Test fun lockCardSaysWhatsNext() {
        val open = listOf(Task(1, "Finish report", 0, 0), Task(2, "Call bank", 0, 0), Task(3, "Gym", 0, 0))
        val c = LockCard.content(open, doneToday = 1, status = "Instagram: 18m left today", screenMs = 130 * min, focusOn = false, focusTask = null)
        assertEquals("Next: Finish report · 2 more today", c.title)
        assertEquals("Screen time 2h 10m · Instagram: 18m left today", c.text)
        assertEquals(listOf("○  Finish report", "○  Call bank", "○  Gym", "✓  1 done today", c.text), c.lines)
        assertEquals(1L, c.nextId)
        assertTrue(c.canAdd && c.canFocus)

        val allDone = LockCard.content(emptyList(), 4, "", 60 * min, false, null)
        assertEquals("All 4 tasks done today", allDone.title)

        val focusing = LockCard.content(open, 0, "Focus mode · 20m left", null, focusOn = true, focusTask = "Finish report")
        assertEquals("Working on: Finish report", focusing.title)
        assertFalse(focusing.canFocus)

        val full = LockCard.content(List(5) { Task(it.toLong() + 1, "T$it", 0, 0) }, 0, "", null, false, null)
        assertFalse("no Add button at five", full.canAdd)
    }

    @Test fun tasksTravelInBackups() {
        val t = added(Tasks.add(ctx, "Gym", now, locks = setOf("com.instagram.android")))
        Tasks.setDone(ctx, t.id, true, now)
        added(Tasks.add(ctx, "Read 20 pages", now))
        val file = Backup.export(ctx)

        Tasks.resetForTests(); ctx.deleteDatabase("tasks.db")
        assertEquals(2, Backup.restore(ctx, file).tasks)
        val back = Tasks.today(ctx, now)
        assertEquals(listOf("Read 20 pages", "Gym"), back.map { it.title })
        assertEquals(setOf("com.instagram.android"), back.last().locks)
        assertEquals("restoring twice adds nothing", 0, Backup.restore(ctx, file).tasks)
    }
}
