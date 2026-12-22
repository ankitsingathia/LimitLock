package com.limitlock.wallpaper

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder

/**
 * LimitLock's live wallpaper. It draws only while it is on screen and stops completely when the
 * screen is off or an app covers it, so it costs nothing in the background.
 */
class LimitWallpaper : WallpaperService() {
    override fun onCreateEngine(): Engine = SceneEngine()

    private inner class SceneEngine : Engine(), SharedPreferences.OnSharedPreferenceChangeListener {
        private val handler = Handler(Looper.getMainLooper())
        private var scene: Scene = Scenes.create(this@LimitWallpaper, Scenes.chosen(this@LimitWallpaper))
        private var visible = false
        private var shownAt = 0L
        private var w = 0
        private var h = 0
        private val prefs = getSharedPreferences("config", Context.MODE_PRIVATE)
        private val frame = Runnable { drawFrame() }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            prefs.registerOnSharedPreferenceChangeListener(this)
        }

        override fun onDestroy() {
            prefs.unregisterOnSharedPreferenceChangeListener(this)
            handler.removeCallbacks(frame)
            scene.release()
            super.onDestroy()
        }

        /** The scene was changed in LimitLock's Settings: switch straight away. */
        override fun onSharedPreferenceChanged(p: SharedPreferences?, key: String?) {
            if (key != "wallpaper") return
            scene.release()
            scene = Scenes.create(this@LimitWallpaper, Scenes.chosen(this@LimitWallpaper))
            if (visible) drawFrame()
        }

        override fun onVisibilityChanged(v: Boolean) {
            visible = v
            handler.removeCallbacks(frame)
            if (v) { if (shownAt == 0L) shownAt = SystemClock.uptimeMillis(); drawFrame() }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            w = width; h = height
            if (visible) drawFrame()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            handler.removeCallbacks(frame)
            super.onSurfaceDestroyed(holder)
        }

        private fun drawFrame() {
            handler.removeCallbacks(frame)
            if (!visible || w == 0 || h == 0) return
            val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val c = try { surfaceHolder.lockCanvas() } catch (_: Exception) { null }
            if (c != null) {
                try { scene.draw(c, w, h, SystemClock.uptimeMillis() - shownAt, dark) }
                finally { runCatching { surfaceHolder.unlockCanvasAndPost(c) } }
            }
            handler.postDelayed(frame, scene.frameMs)
        }
    }

    companion object {
        /** Android's "Set wallpaper" preview for LimitLock's live wallpaper. */
        fun setIntent(ctx: Context): Intent =
            Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(ctx, LimitWallpaper::class.java))

        /** True when LimitLock's wallpaper is the one on the home screen now. */
        fun isSet(ctx: Context): Boolean = runCatching {
            WallpaperManager.getInstance(ctx).wallpaperInfo?.packageName == ctx.packageName
        }.getOrDefault(false)
    }
}
