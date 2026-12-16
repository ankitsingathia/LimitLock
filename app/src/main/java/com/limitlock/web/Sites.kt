package com.limitlock.web

import android.content.Context

/**
 * "Close websites too": instagram.com in Chrome counts as Instagram. When an app is closed
 * (its limit, a schedule, a task, focus), its website is closed as well, and time on the site
 * counts toward the app's limit.
 *
 * LimitLock reads only the address bar of the browsers below, and only while this is switched on.
 */
object Sites {
    /** Browser package to the id of its address bar. Other browsers aren't read. */
    val BROWSERS: Map<String, String> = mapOf(
        "com.android.chrome" to "com.android.chrome:id/url_bar",
        "com.chrome.beta" to "com.chrome.beta:id/url_bar",
        "com.sec.android.app.sbrowser" to "com.sec.android.app.sbrowser:id/location_bar_edit_text",
        "com.microsoft.emmx" to "com.microsoft.emmx:id/url_bar",
        "com.brave.browser" to "com.brave.browser:id/url_bar",
        "org.mozilla.firefox" to "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
    )

    val BROWSER_NAMES = listOf("Chrome", "Samsung Internet", "Edge", "Brave", "Firefox")

    /** Website to the app it stands for. Subdomains match too (m.youtube.com, www.instagram.com). */
    private val DOMAINS: Map<String, String> = mapOf(
        "instagram.com" to "com.instagram.android",
        "youtube.com" to "com.google.android.youtube",
        "youtu.be" to "com.google.android.youtube",
        "facebook.com" to "com.facebook.katana",
        "fb.com" to "com.facebook.katana",
        "x.com" to "com.twitter.android",
        "twitter.com" to "com.twitter.android",
        "reddit.com" to "com.reddit.frontpage",
        "snapchat.com" to "com.snapchat.android",
        "tiktok.com" to "com.zhiliaoapp.musically",
        "threads.net" to "com.instagram.barcelona",
        "threads.com" to "com.instagram.barcelona",
        "netflix.com" to "com.netflix.mediaclient",
        "hotstar.com" to "in.startv.hotstar",
        "sharechat.com" to "in.mohalla.sharechat",
        "linkedin.com" to "com.linkedin.android",
        "pinterest.com" to "com.pinterest",
        "primevideo.com" to "com.amazon.avod.thirdpartyclient",
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("config", Context.MODE_PRIVATE)
    fun on(ctx: Context) = prefs(ctx).getBoolean("sitesOn", false)
    fun setOn(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("sitesOn", on).apply()

    fun isBrowser(pkg: String) = pkg in BROWSERS

    /** "https://m.youtube.com/watch?v=1" -> "m.youtube.com". Null when the text isn't an address. */
    fun host(text: String): String? {
        var s = text.trim().lowercase()
        if (s.isEmpty() || ' ' in s) return null           // a search, not an address
        s = s.substringAfter("://")
        s = s.substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
        s = s.substringAfter('@')
        if ('.' !in s || s.startsWith('.') || s.endsWith('.')) return null
        return s
    }

    /** The app a page belongs to, or null. */
    fun appFor(url: String): String? {
        val h = host(url) ?: return null
        var d = h
        while (true) {
            DOMAINS[d]?.let { return it }
            val dot = d.indexOf('.')
            if (dot < 0 || d.indexOf('.', dot + 1) < 0) return null
            d = d.substring(dot + 1)
        }
    }

    /** Main website of an app, for messages like "instagram.com is closed". */
    fun siteOf(pkg: String): String? = DOMAINS.entries.firstOrNull { it.value == pkg }?.key
}
