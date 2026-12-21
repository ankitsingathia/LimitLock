package com.limitlock

import com.limitlock.schedule.Schedule
import com.limitlock.tasks.Task
import com.limitlock.ui.TaskSheetContent
import com.limitlock.ui.ScheduleItem
import com.limitlock.ui.ScheduleSheetContent

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule as JRule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import com.limitlock.core.Day
import com.limitlock.core.PermState
import com.limitlock.focus.Focus
import com.limitlock.limits.Rule
import com.limitlock.ui.AppInfo
import com.limitlock.ui.AppSheetContent
import com.limitlock.ui.BlockContent
import com.limitlock.ui.BlockScreen
import com.limitlock.ui.FocusSheetContent
import com.limitlock.ui.HomeScreen
import com.limitlock.ui.LimitTheme
import com.limitlock.ui.LocalPalette
import com.limitlock.ui.PickerScreen
import com.limitlock.ui.SettingsScreen
import com.limitlock.ui.SettingsState
import com.limitlock.ui.UpdateUi
import com.limitlock.ui.ScreenTimeScreen
import com.limitlock.ui.ScreenTimeDay
import com.limitlock.ui.AppUse
import com.limitlock.ui.SetupScreen

/** Renders each screen to screenshots/ so the design can be checked without a phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xxhdpi")
class ScreensTest {
    @get:JRule val compose = createComposeRule()

    private val min = 60_000L
    private val now = System.currentTimeMillis()
    private val old = now - 3_600_000L
    private val apps = listOf(
        AppInfo("com.instagram.android", "Instagram", null),
        AppInfo("com.pubg.imobile", "BGMI", null),
        AppInfo("com.google.android.youtube", "YouTube", null),
        AppInfo("com.snapchat.android", "Snapchat", null),
        AppInfo("com.whatsapp", "WhatsApp", null),
        AppInfo("com.android.chrome", "Chrome", null),
        AppInfo("com.spotify.music", "Spotify", null),
    )
    private val byPkg = apps.associateBy { it.pkg }
    private val rules = mapOf(
        "com.instagram.android" to Rule(60, 3, old),
        "com.pubg.imobile" to Rule(120, 3, old),
        "com.google.android.youtube" to Rule(45, 2, old),
    )
    private val usage = mapOf(
        "com.instagram.android" to 42 * min,
        "com.pubg.imobile" to 121 * min,
        "com.google.android.youtube" to 53 * min,
        "com.snapchat.android" to 31 * min,
        "com.whatsapp" to 64 * min,
        "com.android.chrome" to 12 * min,
    )
    private val allOn = PermState(usage = true, notif = true, battery = true)

    private fun shot(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent { LimitTheme(dark = dark) { content() } }
        compose.onRoot().captureRoboImage("../screenshots/$name.png")
    }

    private val home: @Composable () -> Unit = {
        HomeScreen(rules, mapOf("com.google.android.youtube" to Rule(30, 3)), usage, byPkg, allOn, now, {}, {}, {}, {}, "Quiet hours 11:00 PM to 6:00 AM")
    }

    @Test fun home_light() = shot("1_home_light", content = home)
    @Test fun home_dark() = shot("2_home_dark", dark = true, content = home)

    @Test fun home_empty() = shot("3_home_empty") {
        HomeScreen(emptyMap(), emptyMap(), usage, byPkg, allOn.copy(notif = false), now, {}, {}, {})
    }

    @Test fun setup() = shot("4_setup") {
        SetupScreen(PermState(usage = true, notif = false, battery = false, guard = false), "Xiaomi", {}, {})
    }

    @Test fun picker() = shot("5_picker") {
        PickerScreen(apps, usage, rules, {}, {})
    }

    private fun history(vararg minutes: Int): List<Pair<Long, Long>> {
        val today = Day.start(now)
        return minutes.mapIndexed { i, m -> Day.shift(today, i - minutes.size + 1) to m * min }
    }

    @Test fun sheet_edit() = shot("6_sheet_edit") {
        SheetFrame {
            AppSheetContent(byPkg.getValue("com.instagram.android"), 42 * min, rules["com.instagram.android"],
                false, null, history(55, 71, 48, 62, 30, 66, 42), now, {}, {})
        }
    }

    @Test fun sheet_new_dark() = shot("7_sheet_new_dark", dark = true) {
        SheetFrame {
            AppSheetContent(byPkg.getValue("com.snapchat.android"), 31 * min, null, false, null, null, now, {}, {})
        }
    }

    @Test fun home_focus_on() = shot("9_home_focus_on") {
        HomeScreen(rules, emptyMap(), usage, byPkg, allOn, now, {}, {}, {}, {}, null,
            focusUntil = now + 83 * min, focusStartedAt = now - 20_000L, clockOverride = now)
    }

    @Test fun home_update() = shot("14_home_update") {
        HomeScreen(rules, emptyMap(), usage, byPkg, allOn, now, {}, {}, {}, {}, null, clockOverride = now,
            update = UpdateUi("1.3.0", "Focus mode schedules, and a fix for Xiaomi phones"))
    }

    private fun stDay() = ScreenTimeDay(
        dayStart = Day.start(now), totalMs = 4 * 60 * min + 12 * min,
        apps = listOf(
            AppUse(byPkg.getValue("com.instagram.android"), 98 * min, 31, 60),
            AppUse(byPkg.getValue("com.google.android.youtube"), 71 * min, 9, 45),
            AppUse(byPkg.getValue("com.pubg.imobile"), 52 * min, 3, 120),
            AppUse(AppInfo("com.whatsapp", "WhatsApp", null), 31 * min, 44),
        ),
        unlocks = 63, opens = 87, firstUse = Day.start(now) + 7 * 60 * min + 12 * min,
        hourly = listOf(0, 0, 0, 0, 0, 0, 0, 14, 22, 9, 4, 6, 18, 11, 3, 5, 8, 12, 20, 34, 41, 30, 16, 0).map { it * min },
        weekAvgMs = 3 * 60 * min + 40 * min,
    )
    private fun week() = (6 downTo 0).map { Day.shift(Day.start(now), -it) }
        .zip(listOf(212, 175, 248, 190, 301, 156, 252).map { it * min })

    @Test fun screen_time() = shot("15_screen_time") {
        ScreenTimeScreen(stDay().copy(weekAvgMs = 3 * 60 * min + 40 * min), false, week(), Day.start(now),
            Day.start(now), Day.shift(Day.start(now), -40), {}, {}, {})
    }

    @Test fun screen_time_yesterday_dark() = shot("16_screen_time_yesterday_dark", dark = true) {
        val y = Day.shift(Day.start(now), -1)
        ScreenTimeScreen(stDay().copy(dayStart = y), false, week().dropLast(1).let { listOf(Day.shift(y, -6) to 140 * min) + it },
            y, Day.start(now), Day.shift(Day.start(now), -40), {}, {}, {})
    }

    @Test fun home_screen_time_card() = shot("17_home_screen_time") {
        HomeScreen(rules, emptyMap(), usage, byPkg, allOn, now, {}, {}, {}, {}, null, clockOverride = now,
            screenTimeMs = 4 * 60 * min + 12 * min, unlocksToday = 63)
    }

    @Test fun focus_sheet() = shot("10_focus_sheet") {
        SheetFrame { FocusSheetContent(listOf("Phone", "Messages", "Clock", "Camera"), true, {}, {}) }
    }

    private val ig = byPkg.getValue("com.instagram.android")

    @Test fun block_limit() = shot("11_block_limit", dark = true) {
        BlockScreen(BlockContent(ig, "Instagram is done\nfor today",
            "You used your full 1h. It opens again at midnight, in 6h 12m.", "Close"),
            shownAt = now - 80_000L, nowOverride = now, onPrimary = {})
    }

    @Test fun block_focus() = shot("12_block_focus", dark = true) {
        BlockScreen(BlockContent(ig, "Focus mode is on",
            "Instagram stays closed until focus ends. Calls and messages still work.", "Close", countdownTo = now + 4_325_000L),
            shownAt = now - 10_000L, nowOverride = now, onPrimary = {})
    }

    @Test fun block_nudge() = shot("13_block_nudge", dark = true) {
        BlockScreen(BlockContent(byPkg.getValue("com.google.android.youtube"), "Time's up on YouTube",
            "You've had your 45m for today. This is a good moment to stop.", "Close YouTube", "Keep using"),
            shownAt = now, nowOverride = now, onPrimary = {})
    }

    @Test fun settings() = shot("8_settings") {
        SettingsScreen(
            SettingsState(true, 23 * 60, 6 * 60, false, true, "1.4.0", schedules = listOf(
                ScheduleItem("a", "Work hours", "Mon–Fri · 9:00 AM–6:00 PM · 3 apps", on = true, active = true),
                ScheduleItem("b", "Sunday off", "Sun · all day · 1 app", on = false, active = false),
            )),
            { _, _, _ -> }, {}, {}, {},
        )
    }

    private val todayTasks = listOf(
        Task(1, "Finish electricity report", Day.start(now), now, carried = 2),
        Task(2, "Gym", Day.start(now), now, locks = setOf("com.instagram.android", "com.pubg.imobile")),
        Task(3, "Call the bank about the card", Day.start(now), now),
        Task(4, "Pay phone bill", Day.start(now), now, doneAt = now - 3_600_000L),
    )

    @Test fun home_tasks() = shot("27_home_today") {
        HomeScreen(rules, emptyMap(), usage, byPkg, allOn, now, {}, {}, {}, {}, null, clockOverride = now,
            screenTimeMs = 4 * 60 * min + 12 * min, unlocksToday = 63, tasks = todayTasks)
    }

    @Test fun home_tasks_empty_dark() = shot("28_home_today_empty_dark", dark = true) {
        HomeScreen(emptyMap(), emptyMap(), usage, byPkg, allOn, now, {}, {}, {}, {}, null, clockOverride = now, tasks = emptyList())
    }

    @Test fun task_sheet() = shot("29_task_sheet") {
        SheetFrame { TaskSheetContent(todayTasks[1], apps, focusOn = false, onSave = { _, _, _, _ -> }, onFocus = {}, onToggleDone = {}, onDelete = {}) }
    }

    @Test fun block_task() = shot("30_block_task", dark = true) {
        BlockScreen(BlockContent(ig, "First things first",
            "Instagram opens once this is done. Tick it off here or in LimitLock.", "Close", "It's done, open Instagram",
            task = "Gym", taskLabel = "Do this first"),
            shownAt = now - 20_000L, nowOverride = now, onPrimary = {})
    }

    @Test fun block_focus_task() = shot("31_block_focus_task", dark = true) {
        BlockScreen(BlockContent(ig, "Focus mode is on",
            "Instagram stays closed until focus ends. Calls and messages still work.", "Close", countdownTo = now + 1_380_000L,
            task = "Finish electricity report", taskLabel = "You're working on"),
            shownAt = now - 10_000L, nowOverride = now, onPrimary = {})
    }

    @Test fun block_pause() = shot("18_block_pause", dark = true) {
        BlockScreen(BlockContent(ig, "Take a breath",
            "You're opening Instagram. 42m of 1h used today. Still want it?", "Not now", "Open Instagram",
            secondaryEnabledAt = now + 7_000L, showBreak = false),
            shownAt = now - 3_000L, nowOverride = now, onPrimary = {})
    }

    @Test fun block_limit_extra() = shot("19_block_limit_extra", dark = true) {
        BlockScreen(BlockContent(ig, "Instagram is done\nfor today",
            "Take 30 seconds to decide. The extra 5 minutes are once a day, and then it closes until midnight.",
            "Close", "Use 5 more minutes", secondaryEnabledAt = now + 21_000L),
            shownAt = now - 40_000L, nowOverride = now, onPrimary = {})
    }

    @Test fun block_schedule() = shot("20_block_schedule", dark = true) {
        BlockScreen(BlockContent(byPkg.getValue("com.pubg.imobile"), "BGMI is off\nright now",
            "Work hours keeps it closed until 6:00 PM.", "Close"),
            shownAt = now - 20_000L, nowOverride = now, onPrimary = {})
    }

    @Test fun schedule_edit() = shot("21_schedule_edit") {
        SheetFrame {
            ScheduleSheetContent(
                Schedule(name = "Work hours", apps = setOf("com.instagram.android", "com.pubg.imobile", "com.google.android.youtube"),
                    days = (1..5).toSet(), start = 9 * 60, end = 18 * 60),
                apps, active = false, onSave = {}, onRemove = {},
            )
        }
    }

    @Test fun schedule_new_dark() = shot("22_schedule_new_dark", dark = true) {
        SheetFrame { ScheduleSheetContent(null, apps, active = false, onSave = {}, onRemove = {}) }
    }

    // ---------- 1.6.0 ----------

    @Test fun sheet_opens() = shot("33_sheet_opens") {
        SheetFrame {
            AppSheetContent(ig, 42 * min, Rule(60, 3, old, opens = 10), false, null, null, now, {}, {}, opensToday = 7)
        }
    }

    private val gymDaily = Task(2, "Gym", Day.start(now), now, locks = setOf("com.instagram.android"),
        repeat = com.limitlock.tasks.Repeat.WEEKDAYS, remindAt = 7 * 60, series = now)

    @Test fun task_sheet_repeat() = shot("34_task_sheet_repeat") {
        SheetFrame { TaskSheetContent(gymDaily, apps, focusOn = false, onSave = { _, _, _, _ -> }, onFocus = {}, onToggleDone = {}, onDelete = {}) }
    }

    @Test fun home_repeat_opens() = shot("35_home_repeat_opens") {
        HomeScreen(rules + ("com.instagram.android" to Rule(60, 3, old, opens = 10)), emptyMap(), usage, byPkg, allOn, now,
            {}, {}, {}, {}, null, clockOverride = now, screenTimeMs = 4 * 60 * min, unlocksToday = 51,
            tasks = listOf(todayTasks[0], gymDaily, todayTasks[2].copy(remindAt = 16 * 60), todayTasks[3]),
            opens = mapOf("com.instagram.android" to 7))
    }

    @Test @Config(qualifiers = "w400dp-h2000dp-xxhdpi")
    fun settings_160() = shot("36_settings_strict_web") {
        SettingsScreen(
            SettingsState(true, 23 * 60, 6 * 60, false, true, "1.6.0", sitesOn = true,
                strictUntil = Day.start(now) + (18 * 60 + 40) * min, strictWithFocus = true, weeklyOn = true),
            { _, _, _ -> }, {}, {}, {},
        )
    }

    private fun weekReview(): com.limitlock.review.WeekReview {
        val from = Day.shift(Day.start(now), -6)
        fun st(i: Int, ig: Int, yt: Int, wa: Int) = com.limitlock.usage.DayStats(Day.shift(from, i),
            mapOf("com.instagram.android" to ig * min, "com.google.android.youtube" to yt * min, "com.whatsapp" to wa * min),
            mapOf("com.instagram.android" to 8), 50, null, List(24) { 0L })
        val week = listOf(st(0, 55, 40, 60), st(1, 48, 30, 55), st(2, 70, 90, 50), st(3, 40, 20, 45), st(4, 62, 45, 70), st(5, 95, 120, 40), st(6, 50, 35, 50))
        val before = (0..6).map { st(it - 7, 80, 75, 60) }
        return com.limitlock.review.WeekReview.compute(from, week, before, rules,
            listOf(Task(1, "Gym", from, now, doneAt = now), Task(2, "Renew driving licence", Day.start(now), now, carried = 4),
                Task(3, "Pay phone bill", from, now, doneAt = now), Task(4, "Call the bank", from, now, doneAt = now)))
    }

    @Test @Config(qualifiers = "w400dp-h1200dp-xxhdpi")
    fun week_review() = shot("37_week_review") {
        com.limitlock.ui.WeekScreen(weekReview(), byPkg, emptyMap(), onBack = {})
    }

    @Test fun week_review_dark() = shot("38_week_review_dark", dark = true) {
        com.limitlock.ui.WeekScreen(weekReview(), byPkg, emptyMap(), onBack = {})
    }

    @Test fun block_opens() = shot("39_block_opens", dark = true) {
        BlockScreen(BlockContent(ig, "Instagram is done\nfor today",
            "You opened it 10 times, your limit for a day. It opens again at midnight, in 6h 12m.", "Close",
            task = "Finish electricity report"),
            shownAt = now - 20_000L, nowOverride = now, onPrimary = {})
    }

    @Test fun block_strict() = shot("40_block_strict", dark = true) {
        BlockScreen(BlockContent(AppInfo("com.android.settings", "Settings", null), "Strict mode is on",
            "Settings pages that can switch LimitLock off or remove it stay closed until it ends. Everything else works as usual.",
            "Close", countdownTo = now + 83 * min, showBreak = false),
            shownAt = now - 5_000L, nowOverride = now, onPrimary = {})
    }

    @Test fun block_website() = shot("41_block_website", dark = true) {
        BlockScreen(BlockContent(ig, "instagram.com is off\nright now",
            "Work hours keeps it closed until 6:00 PM.", "Close"),
            shownAt = now - 20_000L, nowOverride = now, onPrimary = {})
    }

    // ---------- 1.7.0 ----------

    @Test @Config(qualifiers = "w400dp-h2400dp-xxhdpi")
    fun settings_protection() = shot("42_settings_protection") {
        SettingsScreen(
            SettingsState(true, 23 * 60, 6 * 60, false, true, "1.7.0", sitesOn = true,
                uninstallBlocked = true, hideRecents = true, lockWhenOff = true, canOverlay = false),
            { _, _, _ -> }, {}, {}, {},
        )
    }

    @Test fun block_protection() = shot("43_block_protection", dark = true) {
        BlockScreen(BlockContent(ig, "LimitLock is\nswitched off",
            "While Accessibility is off for LimitLock, every app with a limit stays closed. Switch it back on to use Instagram within its limit.",
            "Close", "Turn back on", showBreak = false),
            shownAt = now - 5_000L, nowOverride = now, onPrimary = {})
    }

    @Composable private fun SheetFrame(content: @Composable () -> Unit) {
        val p = LocalPalette.current
        Box(Modifier.fillMaxSize().background(p.surface).padding(top = 24.dp)) { content() }
    }
}
