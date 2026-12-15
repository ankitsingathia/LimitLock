package com.limitlock.update

import android.content.Context
import com.limitlock.BuildConfig
import com.limitlock.core.Notes
import com.limitlock.core.fmtDur
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Checks GitHub Releases for a newer LimitLock, once a day.
 *
 * The only request LimitLock ever makes is a GET of the latest release of the project's public
 * repo (BuildConfig.UPDATE_REPO). Nothing about the phone or its usage is sent.
 */
object Updater {
    private const val CHECK_EVERY_MS = 24 * 60 * 60_000L
    private const val RETRY_AFTER_FAIL_MS = 3 * 60 * 60_000L
    private val running = AtomicBoolean(false)

    data class Release(val version: String, val notes: String, val apkUrl: String, val apkSize: Long, val pageUrl: String)

    sealed interface Check {
        data class Found(val release: Release) : Check
        data object UpToDate : Check
        data class Failed(val reason: String) : Check
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("update", Context.MODE_PRIVATE)

    val repo: String get() = BuildConfig.UPDATE_REPO
    val repoUrl: String get() = "https://github.com/$repo"

    fun enabled(ctx: Context) = repo.isNotBlank() && prefs(ctx).getBoolean("on", true)
    fun setEnabled(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("on", on).apply()

    /** The newer release found by the last check, or null when LimitLock is up to date. */
    fun available(ctx: Context): Release? {
        val s = prefs(ctx).getString("release", null) ?: return null
        val r = runCatching { fromJson(JSONObject(s)) }.getOrNull() ?: return null
        return r.takeIf { isNewer(it.version, BuildConfig.VERSION_NAME) }
    }

    /** One line for Settings: "Up to date · checked 2h ago". */
    fun status(ctx: Context, now: Long = System.currentTimeMillis()): String {
        val p = prefs(ctx)
        available(ctx)?.let { return "LimitLock ${it.version} is available" }
        val at = p.getLong("checkedAt", 0L)
        if (p.getBoolean("failed", false)) return "Couldn't reach GitHub last time"
        return if (at == 0L) "Not checked yet" else "Up to date · checked ${ago(now - at)}"
    }

    /** Called often (from the engine and the app); checks in the background when a day has passed. */
    fun checkIfDue(ctx: Context, now: Long = System.currentTimeMillis()) {
        if (!enabled(ctx)) return
        val p = prefs(ctx)
        if (now - p.getLong("checkedAt", 0L) < CHECK_EVERY_MS) return
        if (now - p.getLong("triedAt", 0L) < RETRY_AFTER_FAIL_MS) return
        val app = ctx.applicationContext
        thread(name = "update-check", isDaemon = true) { check(app) }
    }

    /** Check right now (Settings → Check now). */
    suspend fun checkNow(ctx: Context): Check = withContext(Dispatchers.IO) { check(ctx.applicationContext) }

    private fun check(ctx: Context): Check {
        if (repo.isBlank()) return Check.Failed("No update source set")
        if (!running.compareAndSet(false, true)) return Check.Failed("Already checking")
        val p = prefs(ctx)
        val now = System.currentTimeMillis()
        p.edit().putLong("triedAt", now).apply()
        try {
            val r = fetchLatest(repo)
            val edit = p.edit().putLong("checkedAt", now).putBoolean("failed", false)
            if (r == null || !isNewer(r.version, BuildConfig.VERSION_NAME)) {
                edit.remove("release").apply()
                return Check.UpToDate
            }
            edit.putString("release", toJson(r).toString()).apply()
            if (p.getString("notified", null) != r.version) {
                Notes.update(ctx, r.version, firstLine(r.notes))
                p.edit().putString("notified", r.version).apply()
            }
            return Check.Found(r)
        } catch (e: Exception) {
            p.edit().putBoolean("failed", true).apply()
            return Check.Failed(e.message ?: "Network error")
        } finally {
            running.set(false)
        }
    }

    private fun fetchLatest(repo: String): Release? {
        val c = URL("https://api.github.com/repos/$repo/releases/latest").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 15_000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "LimitLock-Android")
            return when (val code = c.responseCode) {
                200 -> parse(c.inputStream.bufferedReader().use { it.readText() })
                404 -> null                                   // no release published yet
                else -> throw IOException("GitHub answered $code")
            }
        } finally {
            c.disconnect()
        }
    }

    /** Reads GitHub's "latest release" JSON. Null if it has no .apk attached. */
    internal fun parse(json: String): Release? {
        val o = JSONObject(json)
        if (o.optBoolean("draft") || o.optBoolean("prerelease")) return null
        val assets = o.optJSONArray("assets") ?: return null
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
            .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) } ?: return null
        return Release(
            version = o.getString("tag_name").trimStart('v', 'V'),
            notes = o.optString("body").trim(),
            apkUrl = apk.getString("browser_download_url"),
            apkSize = apk.optLong("size", 0L),
            pageUrl = o.optString("html_url"),
        )
    }

    /** "1.10.0" > "1.9.2". Anything after a '-' (1.2.0-beta) is ignored. */
    internal fun isNewer(remote: String, local: String): Boolean {
        fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val a = parts(remote); val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun toJson(r: Release) = JSONObject().put("v", r.version).put("n", r.notes).put("u", r.apkUrl)
        .put("s", r.apkSize).put("p", r.pageUrl)

    private fun fromJson(o: JSONObject) =
        Release(o.getString("v"), o.optString("n"), o.getString("u"), o.optLong("s"), o.optString("p"))

    /** First real line of the release notes, without Markdown markers. */
    fun firstLine(notes: String): String =
        notes.lineSequence().map { it.trim().trimStart('#', '-', '*', ' ') }.firstOrNull { it.isNotEmpty() } ?: ""

    private fun ago(ms: Long) = if (ms < 60_000L) "just now" else "${fmtDur(ms)} ago"
}
