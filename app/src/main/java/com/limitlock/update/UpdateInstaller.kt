package com.limitlock.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Downloads a release APK and hands it to Android's installer.
 * Android always asks the user to confirm; an app that wasn't installed from a store can't update itself silently.
 */
object UpdateInstaller {

    sealed interface Result {
        data object Started : Result
        /** The user must allow "Install unknown apps" for LimitLock first; Settings has been opened. */
        data object NeedsPermission : Result
        data class Failed(val reason: String) : Result
    }

    /** Downloads [r] into the app's cache, reporting progress 0..1 (called on a background thread). */
    suspend fun download(ctx: Context, r: Updater.Release, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val out = File(dir, "LimitLock-${r.version}.apk")
        val c = URL(r.apkUrl).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 20_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "LimitLock-Android")
            if (c.responseCode != 200) throw IOException("Download failed (${c.responseCode})")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: r.apkSize
            var done = 0L
            var shown = -1
            c.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt()
                            if (pct != shown) { shown = pct; onProgress(pct / 100f) }
                        }
                    }
                }
            }
            out
        } finally {
            c.disconnect()
        }
    }

    /**
     * Makes sure the file is LimitLock, newer than this install, and signed with the same key.
     * Returns a reason to refuse, or null when it's fine.
     */
    fun verify(ctx: Context, apk: File): String? {
        val pm = ctx.packageManager
        @Suppress("DEPRECATION")
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val file = pm.getPackageArchiveInfo(apk.path, flags) ?: return "The download is damaged. Try again."
        val mine = pm.getPackageInfo(ctx.packageName, flags)
        if (file.packageName != ctx.packageName) return "That file isn't LimitLock."
        if (PackageInfoCompat.getLongVersionCode(file) <= PackageInfoCompat.getLongVersionCode(mine))
            return "That version isn't newer than the one you have."
        val a = signers(file); val b = signers(mine)
        if (a != null && b != null && a != b) return "That file isn't signed by LimitLock's key, so it wasn't installed."
        return null
    }

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String>? {
        val sigs = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        return sigs?.map { it.toCharsString() }?.toSet()?.takeIf { it.isNotEmpty() }
    }

    /** Opens Android's install screen for [apk]. */
    fun install(ctx: Context, apk: File): Result {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return Result.NeedsPermission
        }
        return try {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
            Result.Started
        } catch (e: Exception) {
            Result.Failed("Couldn't open the installer.")
        }
    }
}
