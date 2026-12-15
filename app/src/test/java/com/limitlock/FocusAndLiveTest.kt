package com.limitlock

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.limitlock.core.Day
import com.limitlock.engine.Enforcer
import com.limitlock.focus.Focus

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FocusAndLiveTest {
    private lateinit var ctx: Context
    private val min = 60_000L

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        ctx.getSharedPreferences("focus", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun focusIsCappedAtFourHours() {
        val now = System.currentTimeMillis()
        assertTrue(Focus.start(ctx, 600, now))
        assertEquals(240 * min, Focus.remaining(ctx, now))
    }

    @Test fun focusHasAMinimum() {
        val now = System.currentTimeMillis()
        Focus.start(ctx, 1, now)
        assertEquals(5 * min, Focus.remaining(ctx, now))
    }

    @Test fun focusCanOnlyBeUndoneInTheFirstMinute() {
        val now = System.currentTimeMillis()
        Focus.start(ctx, 60, now)
        assertFalse("not after a minute", Focus.undo(ctx, now + 61_000L))
        assertTrue(Focus.active(ctx, now + 61_000L))
        assertTrue("within the first minute", Focus.undo(ctx, now + 30_000L))
        assertFalse(Focus.active(ctx, now + 31_000L))
    }

    @Test fun focusCantBeRestartedWhileRunning() {
        val now = System.currentTimeMillis()
        Focus.start(ctx, 30, now)
        assertFalse(Focus.start(ctx, 240, now + 5 * min))
        assertEquals(25 * min, Focus.remaining(ctx, now + 5 * min))
    }

    @Test fun focusEndsOnItsOwn() {
        val now = System.currentTimeMillis()
        Focus.start(ctx, 30, now)
        assertFalse(Focus.active(ctx, now + 30 * min))
    }

    /** The live counter must add time the instant an app is on screen, with no waiting for usage records. */
    @Test fun liveCountingIsImmediate() {
        Enforcer.init(ctx)
        val t0 = Day.start() + 60 * min
        Enforcer.startLive(t0)
        Enforcer.onForeground("com.instagram.android", t0)
        assertEquals(3 * min, Enforcer.liveUsage(t0 + 3 * min)["com.instagram.android"])
        Enforcer.onForeground("com.google.android.youtube", t0 + 3 * min)
        Enforcer.onForeground(null, t0 + 10 * min)                 // screen off
        val u = Enforcer.liveUsage(t0 + 20 * min)
        assertEquals(3 * min, u["com.instagram.android"])
        assertEquals(7 * min, u["com.google.android.youtube"])
        Enforcer.onForeground("com.instagram.android", t0 + 30 * min)
        assertEquals(4 * min, Enforcer.liveUsage(t0 + 31 * min)["com.instagram.android"])
    }
}
