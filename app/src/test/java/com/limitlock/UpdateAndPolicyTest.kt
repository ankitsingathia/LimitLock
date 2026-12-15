package com.limitlock

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limitlock.engine.BlockActivity
import com.limitlock.engine.policy.Actions
import com.limitlock.engine.policy.DailyLimitPolicy
import com.limitlock.engine.policy.FocusPolicy
import com.limitlock.engine.policy.Moment
import com.limitlock.engine.policy.Policies
import com.limitlock.focus.Focus
import com.limitlock.limits.Rule
import com.limitlock.update.Updater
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
class UpdateAndPolicyTest {
    private lateinit var ctx: Context
    private val min = 60_000L

    /** Records what policies asked for instead of touching the phone. */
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
        ctx.getSharedPreferences("focus", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun moment(rule: Rule?, usedMs: Long, now: Long = System.currentTimeMillis()) =
        Moment(ctx, "com.instagram.android", now, rule, { usedMs })

    // ---------- updates ----------

    @Test fun versionsCompareAsNumbers() {
        assertTrue(Updater.isNewer("1.10.0", "1.9.9"))
        assertTrue(Updater.isNewer("2.0", "1.9.9"))
        assertTrue(Updater.isNewer("1.2.1", "1.2"))
        assertFalse(Updater.isNewer("1.2.0", "1.2.0"))
        assertFalse(Updater.isNewer("1.1.9", "1.2.0"))
        assertFalse(Updater.isNewer("1.2.0-beta", "1.2.0"))
    }

    @Test fun readsGithubRelease() {
        val json = """{"tag_name":"v1.3.0","draft":false,"prerelease":false,"html_url":"https://github.com/o/r/releases/tag/v1.3.0",
            "body":"## What's new\n- Focus mode schedules\n- Fixes","assets":[
            {"name":"checksums.txt","browser_download_url":"https://x/c","size":10},
            {"name":"LimitLock-1.3.0.apk","browser_download_url":"https://x/a.apk","size":1300000}]}"""
        val r = Updater.parse(json)!!
        assertEquals("1.3.0", r.version)
        assertEquals("https://x/a.apk", r.apkUrl)
        assertEquals(1_300_000L, r.apkSize)
        assertEquals("What's new", Updater.firstLine(r.notes))
    }

    @Test fun ignoresReleaseWithoutApkOrPrerelease() {
        assertNull(Updater.parse("""{"tag_name":"v2.0.0","assets":[]}"""))
        assertNull(Updater.parse("""{"tag_name":"v2.0.0","prerelease":true,"assets":[{"name":"a.apk","browser_download_url":"u"}]}"""))
    }

    // ---------- policies ----------

    @Test fun blockLevelClosesAppAtLimit() {
        val act = FakeActions()
        val status = DailyLimitPolicy.check(moment(Rule(60, 3), 61 * min), act)
        assertEquals(listOf(BlockActivity.LIMIT), act.blocks)
        assertEquals("Instagram: limit reached", status)
    }

    @Test fun remindLevelNudgesOncePerFifteenMinutes() {
        val act = FakeActions()
        DailyLimitPolicy.check(moment(Rule(60, 2), 60 * min), act)
        DailyLimitPolicy.check(moment(Rule(60, 2), 70 * min), act)     // same 15-minute window: no second screen
        DailyLimitPolicy.check(moment(Rule(60, 2), 76 * min), act)     // next window
        assertEquals(listOf(BlockActivity.NUDGE, BlockActivity.NUDGE), act.blocks)
    }

    @Test fun watchLevelNeverCloses() {
        val act = FakeActions()
        DailyLimitPolicy.check(moment(Rule(30, 1), 90 * min), act)
        assertTrue(act.blocks.isEmpty())
        assertEquals(listOf("limit"), act.notes)
    }

    @Test fun warnsAtHalfTime() {
        val act = FakeActions()
        val status = DailyLimitPolicy.check(moment(Rule(60, 3), 31 * min), act)
        assertEquals(listOf("50"), act.notes)
        assertEquals("Instagram: 29m left today", status)
    }

    @Test fun focusWinsOverEverythingElse() {
        val now = System.currentTimeMillis()
        Focus.start(ctx, 30, now)
        val act = FakeActions()
        val m = moment(Rule(60, 1), 0L, now)
        val handled = Policies.all.firstNotNullOfOrNull { it.check(m, act) }
        assertEquals(listOf(BlockActivity.FOCUS), act.blocks)
        assertTrue(handled!!.startsWith("Focus mode"))
        assertNull("focus lets calls through", FocusPolicy.check(Moment(ctx, ctx.packageName, now, null, { 0L }), act))
    }
}
