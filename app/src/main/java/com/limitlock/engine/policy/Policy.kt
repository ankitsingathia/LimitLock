package com.limitlock.engine.policy

import android.content.Context
import com.limitlock.limits.Rule

/**
 * One reason LimitLock may close or nag an app: focus mode, quiet hours, a daily limit...
 *
 * Every time an app comes to the front (and every second while it stays there), the engine
 * asks each policy in [Policies.all], in order. The first one that returns a status line has
 * handled the app and the rest are skipped. Return null to let the next policy decide.
 *
 * To add a feature, write a new Policy and add it to [Policies.all]. Nothing else in the engine changes.
 */
interface Policy {
    fun check(m: Moment, act: Actions): String?
}

object Policies {
    /** Order matters: stricter, time-boxed modes come first. */
    val all: List<Policy> = listOf(ProtectionOffPolicy, FocusPolicy, QuietHoursPolicy, SchedulePolicy, TaskLockPolicy, PausePolicy, OpenLimitPolicy, DailyLimitPolicy)
}

/** The app on screen right now, as a policy sees it. */
class Moment(
    val ctx: Context,
    val pkg: String,
    val now: Long,
    /** The daily limit set for this app, or null if it has none. */
    val rule: Rule?,
    private val usage: (String) -> Long,
    /** When this app came to the front (live tracking only), or null. */
    val openedAt: Long? = null,
    /** When this app was last left for another app or the screen went off, or null. */
    val lastLeftAt: Long? = null,
    /** How many times each app was opened today. */
    private val openCount: (String) -> Int = { 0 },
    /** True when this is the app's website in a browser rather than the app itself. */
    val web: Boolean = false,
) {
    /** Time spent in this app today, in ms. Computed only if a policy asks for it. */
    val used: Long by lazy { usage(pkg) }

    /** Times this app was opened today, counting this time. */
    val opens: Int by lazy { openCount(pkg) }
}

/** What a policy may do. Provided by the engine. */
interface Actions {
    /** Sends [pkg] to the home screen and shows the block screen in [mode] (see BlockActivity). */
    fun block(pkg: String, mode: String)

    /** Posts a notification at most once per app, per [tag], per day. Returns false if it was already sent today. */
    fun notifyOnce(pkg: String, tag: String, title: String, text: String, toast: Boolean = false): Boolean

    /** The app's display name, e.g. "Instagram". */
    fun name(pkg: String): String
}
