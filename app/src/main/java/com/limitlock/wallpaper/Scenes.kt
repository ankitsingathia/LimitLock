package com.limitlock.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * One look for the live wallpaper. [draw] paints a full frame for time [t] (ms since the wallpaper
 * became visible); [frameMs] is how often it needs a new frame. Slow scenes use long gaps to save battery.
 */
interface Scene {
    val id: String
    val name: String
    val frameMs: Long
    fun draw(c: Canvas, w: Int, h: Int, t: Long, dark: Boolean)
    fun release() {}
}

/**
 * The scenes on offer: the built-in one, plus every picture dropped into
 * `app/src/main/assets/wallpapers/` (JPG, PNG or WebP). Each picture becomes a scene that pans slowly,
 * so adding a wallpaper later is only adding a file.
 */
object Scenes {
    const val ASSET_DIR = "wallpapers"
    private val IMAGE = Regex(".*\\.(jpe?g|png|webp)$", RegexOption.IGNORE_CASE)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("config", Context.MODE_PRIVATE)

    /** (id, name) of every scene, built-in first. */
    fun available(ctx: Context): List<Pair<String, String>> {
        val files = runCatching { ctx.assets.list(ASSET_DIR)?.toList() }.getOrNull().orEmpty()
            .filter { IMAGE.matches(it) }.sorted()
        return listOf(DriftScene.ID to DriftScene.NAME) + files.map { "image:$it" to nameOf(it) }
    }

    /** "calm_lake.jpg" -> "Calm lake". */
    fun nameOf(file: String): String =
        file.substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim()
            .replaceFirstChar { it.uppercase() }

    fun chosen(ctx: Context): String {
        val id = prefs(ctx).getString("wallpaper", DriftScene.ID)!!
        return if (available(ctx).any { it.first == id }) id else DriftScene.ID
    }

    fun choose(ctx: Context, id: String) = prefs(ctx).edit().putString("wallpaper", id).apply()

    fun create(ctx: Context, id: String): Scene =
        if (id.startsWith("image:")) runCatching { ImageScene.load(ctx, id.removePrefix("image:")) }.getOrNull() ?: DriftScene()
        else DriftScene()
}

/** Built-in: two soft glows in LimitLock's green drifting over the background. Placeholder until real wallpapers come. */
class DriftScene : Scene {
    override val id = ID
    override val name = NAME
    override val frameMs = 66L   // ~15 frames a second is plenty for something this slow
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(c: Canvas, w: Int, h: Int, t: Long, dark: Boolean) {
        val bgTop = if (dark) 0xFF0D0E11.toInt() else 0xFFF3F1EC.toInt()
        val bgBottom = if (dark) 0xFF141A17.toInt() else 0xFFE6EEE9.toInt()
        paint.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), bgTop, bgBottom, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)

        val a = t / 1000.0 * 2 * PI / 40.0   // one slow lap every 40 seconds
        val r = max(w, h) * 0.55f
        glow(c, w * (0.3f + 0.15f * cos(a).toFloat()), h * (0.3f + 0.1f * sin(a).toFloat()), r,
            if (dark) 0x5563C9A2 else 0x441D6A51)
        glow(c, w * (0.7f + 0.15f * sin(a * 0.7).toFloat()), h * (0.75f + 0.08f * cos(a * 0.7).toFloat()), r * 0.9f,
            if (dark) 0x33B3862E else 0x33C9A24A)
        paint.shader = null
    }

    private fun glow(c: Canvas, x: Float, y: Float, r: Float, color: Int) {
        paint.shader = RadialGradient(x, y, r, color, color and 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r, paint)
    }

    companion object {
        const val ID = "drift"
        const val NAME = "Drift"
    }
}

/** A picture from assets/wallpapers, filling the screen and panning slowly from side to side. */
class ImageScene private constructor(override val id: String, override val name: String, private var bmp: Bitmap?) : Scene {
    override val frameMs = 100L
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val m = Matrix()

    override fun draw(c: Canvas, w: Int, h: Int, t: Long, dark: Boolean) {
        val b = bmp ?: return
        val scale = max(w.toFloat() / b.width, h.toFloat() / b.height) * 1.08f   // a little extra room to pan
        val spare = b.width * scale - w
        val phase = (sin(t / 1000.0 * 2 * PI / 60.0) + 1) / 2                   // there and back each minute
        m.setScale(scale, scale)
        m.postTranslate(-(spare * phase).toFloat(), (h - b.height * scale) / 2)
        c.drawColor(0xFF000000.toInt())
        c.drawBitmap(b, m, paint)
        if (dark) c.drawColor(0x33000000)   // a touch darker at night
    }

    override fun release() { bmp?.recycle(); bmp = null }

    companion object {
        /** Loads at most about 2400 px on the long side, so a large photo doesn't eat memory. */
        fun load(ctx: Context, file: String): ImageScene {
            val path = "${Scenes.ASSET_DIR}/$file"
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.assets.open(path).use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 2400) sample *= 2
            val bmp = ctx.assets.open(path).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
                ?: throw IllegalArgumentException("not a picture: $file")
            return ImageScene("image:$file", Scenes.nameOf(file), bmp)
        }
    }
}
