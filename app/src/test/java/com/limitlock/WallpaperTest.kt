package com.limitlock

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import com.limitlock.wallpaper.DriftScene
import com.limitlock.wallpaper.LimitWallpaper
import com.limitlock.wallpaper.Scenes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class WallpaperTest {
    private lateinit var ctx: Context

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        ctx.getSharedPreferences("config", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun builtInSceneIsAlwaysThereAndChosenByDefault() {
        assertEquals(DriftScene.ID to DriftScene.NAME, Scenes.available(ctx).first())
        assertEquals(DriftScene.ID, Scenes.chosen(ctx))
    }

    @Test fun missingChoiceFallsBackToBuiltIn() {
        Scenes.choose(ctx, "image:gone.jpg")
        assertEquals(DriftScene.ID, Scenes.chosen(ctx))
        assertTrue(Scenes.create(ctx, "image:gone.jpg") is DriftScene)
    }

    @Test fun fileNamesBecomeReadableNames() {
        assertEquals("Calm lake", Scenes.nameOf("calm_lake.jpg"))
        assertEquals("Night sky", Scenes.nameOf("night-sky.webp"))
    }

    @Test fun setIntentPointsAtOurWallpaper() {
        val i = LimitWallpaper.setIntent(ctx)
        assertEquals("android.service.wallpaper.CHANGE_LIVE_WALLPAPER", i.action)
        assertFalse(LimitWallpaper.isSet(ctx))
    }

    /** Draws the built-in scene at two moments: it moves, and a frame is saved for a look. */
    @Test fun driftSceneMoves() {
        fun frame(t: Long, dark: Boolean) = Bitmap.createBitmap(360, 780, Bitmap.Config.ARGB_8888).also {
            DriftScene().draw(Canvas(it), it.width, it.height, t, dark)
        }
        val a = frame(0, false); val b = frame(10_000, false)
        assertNotEquals("frames differ over time", a.getPixel(120, 240), b.getPixel(120, 240))
        File("../screenshots").mkdirs()
        listOf("44_wallpaper_light" to a, "45_wallpaper_dark" to frame(0, true)).forEach { (n, bmp) ->
            File("../screenshots/$n.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
