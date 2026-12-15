package com.limitlock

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
        SettingsScreen(SettingsState(true, 23 * 60, 6 * 60, false, true, "1.0.0"), { _, _, _ -> }, {}, {}, {})
    }

    @Composable private fun SheetFrame(content: @Composable () -> Unit) {
        val p = LocalPalette.current
        Box(Modifier.fillMaxSize().background(p.surface).padding(top = 24.dp)) { content() }
    }
}
