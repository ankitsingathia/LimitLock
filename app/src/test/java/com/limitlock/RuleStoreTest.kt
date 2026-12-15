package com.limitlock

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.limitlock.limits.Rule
import com.limitlock.limits.RuleStore
import com.limitlock.limits.SaveResult

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RuleStoreTest {
    private lateinit var ctx: Context
    private val ig = "com.instagram.android"
    private val old = System.currentTimeMillis() - RuleStore.GRACE_MS - 60_000L

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        ctx.getSharedPreferences("rules", Context.MODE_PRIVATE).edit().clear().commit()
    }

    /** Puts a Level 3 rule in place as if it was set more than 10 minutes ago. */
    private fun lockedRule(min: Int = 60) {
        RuleStore.save(ctx, ig, Rule(min, 3))
        val p = ctx.getSharedPreferences("rules", Context.MODE_PRIVATE)
        p.edit().putString("rules", p.getString("rules", "")!!.replace(Regex("\"t\":\\d+"), "\"t\":$old")).commit()
        assertTrue(RuleStore.isLocked(RuleStore.all(ctx)[ig]))
    }

    @Test fun newRuleAppliesAtOnce() {
        assertEquals(SaveResult.APPLIED, RuleStore.save(ctx, ig, Rule(30, 2)))
        assertEquals(30, RuleStore.all(ctx)[ig]!!.limitMin)
    }

    @Test fun levelTwoCanBeLoosenedAnytime() {
        RuleStore.save(ctx, ig, Rule(30, 2))
        assertEquals(SaveResult.APPLIED, RuleStore.save(ctx, ig, Rule(120, 1)))
        assertEquals(120, RuleStore.all(ctx)[ig]!!.limitMin)
    }

    @Test fun freshLevelThreeCanBeUndoneWithinGrace() {
        RuleStore.save(ctx, ig, Rule(30, 3))
        assertFalse(RuleStore.isLocked(RuleStore.all(ctx)[ig]))
        assertEquals(SaveResult.APPLIED, RuleStore.save(ctx, ig, null))
        assertNull(RuleStore.all(ctx)[ig])
    }

    @Test fun lockedLevelThreeCanBeTightened() {
        lockedRule(60)
        assertEquals(SaveResult.APPLIED, RuleStore.save(ctx, ig, Rule(30, 3)))
        val r = RuleStore.all(ctx)[ig]!!
        assertEquals(30, r.limitMin)
        assertTrue("tightening must not reopen the undo window", RuleStore.isLocked(r))
    }

    @Test fun lockedLevelThreeLooseningWaitsForTomorrow() {
        lockedRule(60)
        assertEquals(SaveResult.FROM_TOMORROW, RuleStore.save(ctx, ig, Rule(120, 3)))
        assertEquals(SaveResult.FROM_TOMORROW, RuleStore.save(ctx, ig, Rule(60, 2)))
        assertEquals(SaveResult.FROM_TOMORROW, RuleStore.save(ctx, ig, null))
        assertEquals(60, RuleStore.all(ctx)[ig]!!.limitMin)
        assertTrue(RuleStore.pending(ctx).containsKey(ig))
    }

    @Test fun pendingChangeAppliesOnANewDay() {
        lockedRule(60)
        RuleStore.save(ctx, ig, Rule(120, 2))
        val p = ctx.getSharedPreferences("rules", Context.MODE_PRIVATE)
        p.edit().putString("pendingDay", "2000-01-01").commit()
        val r = RuleStore.all(ctx)[ig]!!
        assertEquals(120, r.limitMin)
        assertEquals(2, r.level)
        assertTrue(RuleStore.pending(ctx).isEmpty())
    }
}
