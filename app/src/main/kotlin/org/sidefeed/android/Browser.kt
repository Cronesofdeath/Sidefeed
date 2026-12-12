package org.sidefeed.android

import android.net.Uri
import android.graphics.Bitmap
import android.view.View

internal const val HOME = "https://www.reddit.com/"
internal const val POPULAR = "https://www.reddit.com/r/popular/hot/?geo_filter=global"
internal const val REDDIT_PREFERENCES = "https://www.reddit.com/settings/preferences"

internal data class BrowserOptions(
    val hideAds: Boolean,
    val hidePrompts: Boolean,
    val hideExtras: Boolean,
    val autoplay: Boolean,
    val textSize: Int,
    val revealNsfw: Boolean = false,
    val blockerInstalled: Boolean = true,
)

internal interface PageEvents {
    fun changed(page: BrowserPage)
    fun scrolled(page: BrowserPage, y: Int) = Unit
    fun linkMenu(page: BrowserPage, url: String)
    fun route(url: String, userGesture: Boolean): Boolean
    fun popup(url: String?): BrowserPage?
    fun closePopup(page: BrowserPage)
    fun fullscreen(view: View?, onExit: () -> Unit = {})
    fun pickFiles(types: Array<String>, multiple: Boolean, result: (Array<Uri>) -> Unit)
}

internal interface BrowserPage {
    val view: View
    val url: String
    val title: String
    val canBack: Boolean
    val canForward: Boolean
    val progress: Int
    val hasPaintedContent: Boolean get() = false
    val failed: Boolean
    val failureMessage: String? get() = null
    val desktop: Boolean
    fun load(url: String)
    fun back()
    fun forward()
    fun scrollToTop(smooth: Boolean) = Unit
    fun reload()
    fun canFindOriginal(link: String): Boolean = false
    fun findOriginal(link: String, report: (String) -> Unit) = Unit
    fun stop() = Unit
    fun snapshot(result: (Bitmap?) -> Unit) = result(null)
    fun savedState(): String? = null
    fun restore(url: String, state: String?) = load(url)
    fun active(visible: Boolean)
    fun appForeground(visible: Boolean) = Unit
    val supportsBackgroundVideo: Boolean get() = false
    val keepsVideoPlaying: Boolean get() = false
    fun toggleBackgroundVideo(report: (String) -> Unit) = Unit
    fun stopBackgroundVideo() = Unit
    fun configure(options: BrowserOptions)
    fun useDesktop(enabled: Boolean)
    fun close()
}

internal interface BrowserEngine {
    val name: String
    val adStatus: String
    val hasBlockerControls: Boolean get() = false
    fun setBlockerInstalled(install: Boolean, done: (Boolean) -> Unit) = done(false)
    fun blockerBadgeText(page: BrowserPage): String = ""
    fun showBlockerPopup(page: BrowserPage): Boolean = false
    fun showBlockerDashboard(filterLists: Boolean): Boolean = false
    val startupMessage: String? get() = null
    fun retryStartup() = Unit
    fun configure(options: BrowserOptions)
    fun applyAppearance(theme: SidefeedTheme) = Unit
    fun create(events: PageEvents): BrowserPage
}

internal fun webUrl(value: String?): String? {
    val entered = value?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val uri = Uri.parse(entered)
    return entered.takeIf {
        uri.scheme.equals("https", true) && !uri.host.isNullOrEmpty() &&
            uri.encodedUserInfo == null && !it.any(Char::isWhitespace)
    }
}

internal fun isReddit(url: String): Boolean {
    val host = Uri.parse(url).host?.lowercase() ?: return false
    return host == "reddit.com" || host.endsWith(".reddit.com") || host == "redd.it"
}

internal fun cleanLink(url: String): String {
    val uri = Uri.parse(url)
    val rawQuery = uri.encodedQuery ?: return url
    val kept = rawQuery.split('&').filter { item ->
        val name = Uri.decode(item.substringBefore('=')).lowercase()
        !name.startsWith("utm_") && name !in setOf("fbclid", "gclid", "dclid", "msclkid", "igshid") &&
            !(isReddit(url) && name in setOf("share_id", "ref_source", "ref_campaign", "rdt"))
    }
    return uri.buildUpon().encodedQuery(kept.joinToString("&").ifEmpty { null }).build().toString()
}

internal fun incomingRedditLink(text: String?): String? =
    Regex("https://[^\\s<>\"]+").findAll(text.orEmpty()).mapNotNull {
        webUrl(it.value.trimEnd('.', ')', ',', ']', '!'))
    }.firstOrNull(::isReddit)
