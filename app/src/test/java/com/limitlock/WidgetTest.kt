package com.limitlock

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.limitlock.limits.Rule
import com.limitlock.widget.LimitWidget
import com.limitlock.widget.WidgetLimit
import com.limitlock.widget.WidgetSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.junit.Rule as JRule

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xxhdpi")
class WidgetTest {
    @get:JRule val compose = createComposeRule()
    private val min = 60_000L

    @Test fun nearestToTheLimitComesFirst() {
        val rules = mapOf("ig" to Rule(60, 3), "yt" to Rule(45, 2), "bgmi" to Rule(120, 3), "chrome" to Rule(30, 1))
        val used = mapOf("ig" to 42 * min, "yt" to 50 * min, "bgmi" to 20 * min, "chrome" to 3 * min)
        val l = WidgetSnapshot.limits(rules, { used[it] ?: 0L }) { it }
        assertEquals(listOf("yt", "ig", "bgmi"), l.map { it.pkg })        // over, 70%, 17%; chrome (10%) doesn't fit
        assertEquals(1000, l[0].progress)
        assertEquals(700, l[1].progress)
        assertEquals("42m/1h", l[1].text)
    }

    @Test fun subtitleSaysWhatMatters() {
        assertEquals("63 unlocks", snap().subtitle)
        assertEquals("1 unlock", snap().copy(unlocks = 1).subtitle)
        assertEquals("1h 20m left", snap().copy(focusLeftMs = 80 * min).subtitle)
        assertEquals("Open LimitLock to finish setup", snap().copy(access = false).subtitle)
    }

    private fun snap() = WidgetSnapshot(
        access = true, totalMs = 3 * 60 * min + 12 * min, unlocks = 63, focusLeftMs = 0L,
        limits = listOf(
            WidgetLimit("com.google.android.youtube", "YouTube", 50 * min, 45 * min, 2),
            WidgetLimit("com.instagram.android", "Instagram", 42 * min, 60 * min, 3),
            WidgetLimit("com.pubg.imobile", "BGMI", 20 * min, 120 * min, 3),
        ),
    )

    /** Stand-in app icons: a coloured rounded square. */
    private fun icon(color: Int): Bitmap = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).also {
        Canvas(it).drawRoundRect(0f, 0f, 48f, 48f, 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
    }

    private fun shot(name: String, s: WidgetSnapshot, wide: Boolean, wallpaper: Long) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val icons = mapOf(
            "com.google.android.youtube" to icon(Color.rgb(0xE5, 0x3A, 0x2F)),
            "com.instagram.android" to icon(Color.rgb(0xC1, 0x3F, 0x8B)),
            "com.pubg.imobile" to icon(Color.rgb(0xD9, 0xA4, 0x2B)),
        )
        val views = LimitWidget.build(ctx, s, wide, icons)
        compose.setContent {
            Box(Modifier.background(androidx.compose.ui.graphics.Color(wallpaper)).padding(20.dp)) {
                Box(Modifier.size(if (wide) 300.dp else 150.dp, 150.dp)) {
                    AndroidView(factory = { c -> views.apply(c, FrameLayout(c)) })
                }
            }
        }
        compose.onRoot().captureRoboImage("../screenshots/$name.png")
    }

    @Test fun wide_light() = shot("23_widget_wide", snap(), wide = true, wallpaper = 0xFF8FA6B8)
    @Test fun small_light() = shot("24_widget_small", snap(), wide = false, wallpaper = 0xFF8FA6B8)

    @Config(qualifiers = "+night")
    @Test fun wide_dark_focus() = shot("25_widget_wide_dark_focus", snap().copy(focusLeftMs = 80 * min), wide = true, wallpaper = 0xFF2B3440)

    @Config(qualifiers = "+night")
    @Test fun wide_dark_tasks() = shot("32_widget_tasks_dark",
        snap().copy(limits = emptyList(), tasks = listOf("Finish electricity report", "Gym", "Call the bank")), wide = true, wallpaper = 0xFF2B3440)

    @Test fun tasksShowNextOnTheWidget() {
        assertEquals("Next: Gym", snap().copy(tasks = listOf("Gym")).subtitle)
        assertEquals("focus beats the task line", "1h 20m left", snap().copy(tasks = listOf("Gym"), focusLeftMs = 80 * min).subtitle)
    }

    @Config(qualifiers = "+night")
    @Test fun wide_dark_empty() = shot("26_widget_wide_dark_empty", snap().copy(limits = emptyList()), wide = true, wallpaper = 0xFF2B3440)
}
