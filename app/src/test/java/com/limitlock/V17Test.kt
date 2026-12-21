package com.limitlock

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limitlock.core.Day
import com.limitlock.engine.BlockActivity
import com.limitlock.engine.policy.Actions
import com.limitlock.engine.policy.Moment
import com.limitlock.engine.policy.Policies
import com.limitlock.engine.policy.ProtectionOffPolicy
import com.limitlock.limits.Rule
import com.limitlock.protect.Protection
import com.limitlock.strict.Strict
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Protection: lock when Accessibility is off, hiding from recent apps, device admin. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class V17Test {
    private lateinit var ctx: Context
    private val now = Day.start(System.currentTimeMillis()) + 10 * 3_600_000L

    private class FakeActions : Actions {
        val blocks = mutableListOf<String>()
        override fun block(pkg: String, mode: String) { blocks += mode }
        override fun notifyOnce(pkg: String, tag: String, title: String, text: String, toast: Boolean) = true
        override fun name(pkg: String) = "Instagram"
    }

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        listOf("config", "strict", "focus").forEach { ctx.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
        Protection.guardOff = false
    }

    @After fun tearDown() { Protection.guardOff = false }

    private fun moment(rule: Rule?) = Moment(ctx, "com.instagram.android", now, rule, { 0L })

    @Test fun lockUpOnlyWhenChosenAndAccessibilityIsOff() {
        val act = FakeActions()
        Protection.guardOff = true
        assertNull("not chosen: nothing closes", ProtectionOffPolicy.check(moment(Rule(60, 1)), act))
        Protection.setLockWhenOff(ctx, true)
        assertTrue(ProtectionOffPolicy.check(moment(Rule(60, 1)), act)!!.contains("Accessibility"))
        assertEquals("even Watch apps close", listOf(BlockActivity.PROTECTION), act.blocks)
        assertNull("apps without a limit are left alone", ProtectionOffPolicy.check(moment(null), act))
        Protection.guardOff = false
        assertNull("back on: normal rules", ProtectionOffPolicy.check(moment(Rule(60, 1)), act))
        assertEquals(1, act.blocks.size)
    }

    @Test fun protectionComesFirstInTheChain() {
        assertEquals(ProtectionOffPolicy, Policies.all.first())
    }

    @Test fun hiddenFromRecentsByDefaultAndAlwaysDuringStrict() {
        assertTrue(Protection.hideFromRecents(ctx, now))
        Protection.setHideRecents(ctx, false)
        assertFalse(Protection.hideFromRecents(ctx, now))
        Strict.startUntil(ctx, now + 3_600_000L, now)
        assertTrue("strict forces it", Protection.hideFromRecents(ctx, now + 60_000L))
        assertFalse(Protection.hideFromRecents(ctx, now + 2 * 3_600_000L))
    }

    @Test fun lockWhenOffIsOffByDefaultAndAdminStartsOff() {
        assertFalse(Protection.lockWhenOff(ctx))
        assertFalse(Protection.isAdmin(ctx))
        assertEquals("android.app.action.ADD_DEVICE_ADMIN", Protection.adminRequest(ctx).action)
    }
}
