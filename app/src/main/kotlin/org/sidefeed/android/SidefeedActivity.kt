package org.sidefeed.android

import android.app.Activity
import android.graphics.Bitmap
import android.animation.ValueAnimator
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.ContextThemeWrapper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.ImageButton
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import android.widget.ImageView
import androidx.core.widget.NestedScrollView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDragHandleView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.snackbar.Snackbar

internal class SidefeedActivity : Activity(), PageEvents {
    private val prefs by lazy { getSharedPreferences("sidefeed", MODE_PRIVATE) }
    private val library by lazy { Library(prefs) }
    // A thread temporarily occupies its feed's slot. Keep at most one suspended feed.
    private var feedReturn: Pair<BrowserPage, BrowserPage>? = null
    private val tabs = mutableListOf<BrowserPage>()
    private val openedFrom = mutableMapOf<BrowserPage, BrowserPage>()
    private val thumbnails = mutableMapOf<BrowserPage, Bitmap>()
    private lateinit var engine: BrowserEngine
    private lateinit var root: FrameLayout
    private lateinit var surface: FrameLayout
    private lateinit var frame: FrameLayout
    private lateinit var controls: LinearLayout
    private lateinit var dockBack: ChromeAction
    private lateinit var dockContext: ChromeAction
    private lateinit var dockTabs: ChromeAction
    private var pendingShare: String? = null
    private val dockHeight get() = dp(if (resources.configuration.fontScale >= 1.5f) 72 else 60)
    private var openSheets = 0
    private var controlScreens = 0
    private var foreground = false
    private lateinit var statusCard: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var progressRing: ProgressBar
    private lateinit var pullIndicator: RefreshIndicator
    private lateinit var topButton: ImageButton
    private var topVisible = false
    private var returningToTop = false
    private val endReturn = Runnable { returningToTop = false }
    private lateinit var progress: ProgressBar
    private lateinit var error: MaterialButton
    private lateinit var recoverHome: MaterialButton
    private lateinit var recoverBrowser: MaterialButton
    private var selected: BrowserPage? = null
    private var fullscreen: View? = null
    private var onFullscreenExit: (() -> Unit)? = null
    private var fileResult: ((Array<Uri>) -> Unit)? = null
    private var predictiveBack: android.window.OnBackInvokedCallback? = null
    private var previousScroll = 0
    private var chromeHidden = false
    private var dockTarget = Float.NaN
    private var imeVisible = false
    private var themeChoice = SidefeedTheme.SYSTEM
    private var resolvedTheme = SidefeedTheme.LIGHT
    private var accentChoice = SidefeedAccent.ANDROID
    private var palette = SidefeedPalette.of(resolvedTheme)
    private val ink get() = palette.ink
    private val muted get() = palette.muted
    private val paper get() = palette.paper
    private val accent get() = palette.accent

    override fun onCreate(state: Bundle?) {
        themeChoice = SidefeedTheme.fromPreference(prefs.getString("theme", null))
        if (SidefeedPalette.of(themeChoice.resolve(resources.configuration)).night) setTheme(R.style.SidefeedThemeNight)
        super.onCreate(state)
        accentChoice = SidefeedAccent.fromPreference(prefs.getString("accent", null))
        updatePalette()
        buildSurface()
        if (Build.VERSION.SDK_INT >= 33) {
            predictiveBack = android.window.OnBackInvokedCallback { handleBack() }.also {
                onBackInvokedDispatcher.registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, it,
                )
            }
        }
        statusText.text = "Starting Sidefeed…"
        statusCard.visibility = View.VISIBLE
        error.visibility = View.GONE
        recoverHome.visibility = View.GONE
        recoverBrowser.visibility = View.GONE
        root.postOnAnimation {
            root.post {
                if (isDestroyed || isFinishing) return@post
                val began = android.os.SystemClock.elapsedRealtime()
                engine = createEngine(this)
                engine.configure(options())
                engine.applyAppearance(themeChoice)
                android.util.Log.i("SidefeedStartup", "Engine attached in " +
                    (android.os.SystemClock.elapsedRealtime() - began) + " ms")
                restoreTabs(state)
                pendingShare?.let { openTab(it, select = true) }
                pendingShare = null
            }
        }
    }

    private fun restoreTabs(state: Bundle?) {
        val incoming = sharedLink(intent)
        val restored = state?.getStringArrayList("tabs").orEmpty()
        if (restored.isEmpty()) {
            openTab(incoming ?: startPage(), select = true)
        } else {
            val desktopTabs = state?.getBooleanArray("desktopTabs")
            val histories = state?.getStringArrayList("histories")
            val origins = state?.getIntArray("origins")
            restored.take(MAX_TABS).forEachIndexed { index, url ->
                webUrl(url)?.let {
                    openTab(it, select = false, desktop = desktopTabs?.getOrNull(index) == true,
                        history = histories?.getOrNull(index)?.takeIf(String::isNotEmpty))
                }
            }
            tabs.forEachIndexed { index, page ->
                val origin = origins?.getOrNull(index)?.let(tabs::getOrNull)
                if (origin != null && origin !== page) openedFrom[page] = origin
            }
            val index = state?.getInt("selected", 0) ?: 0
            tabs.getOrNull(index)?.let(::select) ?: tabs.firstOrNull()?.let(::select)
            if (selected == null) openTab(startPage(), select = true)
        }
    }

    private fun buildSurface() {
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        root = FrameLayout(this).apply { setBackgroundColor(paper) }
        surface = FrameLayout(this)
        frame = FrameLayout(this)
        root.addView(surface, FrameLayout.LayoutParams(MATCH, MATCH))
        surface.addView(frame, FrameLayout.LayoutParams(MATCH, MATCH))
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            progressTintList = ColorStateList.valueOf(accent)
            visibility = View.GONE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        statusCard = column().apply {
            gravity = Gravity.CENTER
            minimumWidth = dp(214)
            setPadding(dp(20), dp(20), dp(20), dp(16))
            visibility = View.GONE
            isClickable = true
        }
        statusCard.addView(ImageView(this).apply { setImageResource(R.drawable.sidefeed_icon) },
            LinearLayout.LayoutParams(dp(46), dp(46)))
        statusText = label("", 16, bold = true).apply {
            gravity = Gravity.CENTER
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        statusCard.addView(statusText, LinearLayout.LayoutParams(MATCH, WRAP))
        progressRing = ProgressBar(themed())
        statusCard.addView(progressRing, LinearLayout.LayoutParams(dp(24), dp(24)))
        error = action("Retry") {
            selected?.let { page ->
                if (page.failureMessage != null) engine.retryStartup()
                page.reload()
            }
        }
        recoverHome = action("Go Home") { selected?.load(HOME) }
        recoverBrowser = action("Open in browser") { selected?.url?.let(::externalBrowser) }
        for (button in listOf(error, recoverHome, recoverBrowser)) {
            statusCard.addView(button, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        surface.addView(statusCard, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        controls = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            elevation = dp(3).toFloat()
            setPadding(dp(10), 0, dp(10), 0)
        }
        surface.addView(controls, FrameLayout.LayoutParams(MATCH, dockHeight, Gravity.BOTTOM))
        progress.elevation = dp(4).toFloat()
        surface.addView(progress, FrameLayout.LayoutParams(MATCH, dp(2), Gravity.BOTTOM).apply {
            bottomMargin = dockHeight - dp(2)
        })
        pullIndicator = RefreshIndicator(this)
        surface.addView(pullIndicator, FrameLayout.LayoutParams(dp(42), dp(42), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        topButton = ImageButton(this).apply {
            contentDescription = "Back to top"
            setImageResource(R.drawable.sf_top)
            elevation = dp(5).toFloat()
            visibility = View.GONE
            setOnClickListener { selected?.let(::goToTop) }
        }
        surface.addView(topButton, FrameLayout.LayoutParams(dp(48), dp(48)))
        placeControls()
        root.setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val insetTypes = if (fullscreen != null) WindowInsets.Type.ime() else
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime()
                val padding = insets.getInsets(insetTypes)
                surface.setPadding(padding.left, padding.top, padding.right, padding.bottom)
                imeVisible = insets.isVisible(WindowInsets.Type.ime())
                updateDock(false)
            }
            insets
        }
        setContentView(root)
        applyChromeColors()
    }

    private fun updatePalette() {
        resolvedTheme = themeChoice.resolve(resources.configuration)
        palette = SidefeedPalette.of(resolvedTheme).withAccent(this, accentChoice)
    }

    private fun placeControls() {
        val nav = listOf(
            Triple("Back", R.drawable.sf_back, ::dockBackAction),
            Triple("Page", R.drawable.sf_globe, ::menu),
            Triple("Tabs", R.drawable.sf_tabs, ::showTabs),
            Triple("Menu", R.drawable.sf_menu, ::mainMenu),
        )
        controls.removeAllViews()
        controls.background = android.graphics.drawable.LayerDrawable(arrayOf(
            rounded(palette.hairline, 0),
            rounded(paper, 0),
        )).apply { setLayerInset(1, 0, dp(1), 0, 0) }
        val mirrored = prefs.getBoolean("left_thumb", false)
        pullIndicator.colors(palette.surfaceElevated, accent)
        topButton.imageTintList = ColorStateList.valueOf(palette.onAccent)
        topButton.background = RippleDrawable(ColorStateList.valueOf(palette.outline), rounded(accent, 24), null)
        topButton.layoutParams = (topButton.layoutParams as FrameLayout.LayoutParams).apply {
            gravity = Gravity.BOTTOM or (if (mirrored) Gravity.LEFT else Gravity.RIGHT)
            setMargins(dp(16), 0, dp(16), dockHeight + dp(14))
        }
        for ((title, icon, click) in if (mirrored) nav.reversed() else nav) {
            val action = ChromeAction(title, icon, android.graphics.Color.TRANSPARENT, click)
            when (title) {
                "Back" -> dockBack = action
                "Page" -> {
                    dockContext = action
                    action.setOnLongClickListener {
                        selected?.url?.let(::copy)
                        true
                    }
                }
                "Menu" -> Unit
                else -> {
                    dockTabs = action
                    action.setOnLongClickListener {
                        openTab(HOME, select = true)
                        true
                    }
                }
            }
            controls.addView(action, LinearLayout.LayoutParams(0, MATCH, 1f).apply {
                marginStart = dp(2); marginEnd = dp(2)
            })
        }
        refreshDock()
    }

    internal fun openThread(feed: BrowserPage, target: String): Boolean {
        if (selected !== feed || feedReturn != null || isFinishing || isDestroyed) return false
        if (feed !in tabs) return false
        val thread = engine.create(this)
        thread.configure(options())
        thread.useDesktop(feed.desktop)
        feedReturn = thread to feed
        replacePage(feed, thread)
        thread.load(target)
        return true
    }

    private fun replacePage(from: BrowserPage, to: BrowserPage) {
        tabs[tabs.indexOf(from)] = to
        openedFrom.remove(from)?.let { openedFrom[to] = it }
        openedFrom.entries.forEach { if (it.value === from) it.setValue(to) }
        thumbnails.remove(from)
        select(to)
    }

    private fun returnToFeed(page: BrowserPage): Boolean {
        val (thread, feed) = feedReturn ?: return false
        if (thread !== page) return false
        android.util.Log.i("SidefeedNavigation", "Restoring retained feed")
        feedReturn = null
        replacePage(thread, feed)
        thread.close()
        return true
    }

    private fun dockBackAction() {
        val page = selected ?: return
        val origin = openedFrom[page]
        when {
            page.canBack -> page.back()
            returnToFeed(page) -> Unit
            origin != null -> select(origin)
        }
    }

    private fun refreshDock() {
        dockTabs.text = if (tabs.size == 1) "1 tab" else tabs.size.toString() + " tabs"
        dockTabs.contentDescription = dockTabs.text
        val page = selected
        val returnsToTab = page != null && !page.canBack && feedReturn?.first !== page && openedFrom[page] != null
        dockBack.text = if (returnsToTab) "Return" else "Back"
        dockBack.contentDescription = if (returnsToTab) "Return to previous tab" else "Back"
        dockBack.setIcon(if (returnsToTab) R.drawable.sf_return_feed else R.drawable.sf_back)
        dockBack.isEnabled = returnsToTab || page?.canBack == true || (page != null && feedReturn?.first === page)
        val context = page?.url?.let(::siteLabel).orEmpty().ifBlank { "Reddit" }
        dockContext.text = if (page?.desktop == true) "Desktop" else "Page"
        dockContext.contentDescription = "Page actions, " + dockContext.text
    }

    private fun motion() = ValueAnimator.areAnimatorsEnabled()

    private fun updateDock(animate: Boolean) {
        val hide = fullscreen != null || imeVisible || chromeHidden
        if (hide) showTop(false)
        progress.visibility = if (!hide && selected?.let { !it.failed && it.progress in 0..99 } == true) View.VISIBLE else View.GONE
        val lp = frame.layoutParams as FrameLayout.LayoutParams
        val inset = if (hide) 0 else dockHeight
        if (lp.bottomMargin != inset) {
            lp.bottomMargin = inset
            frame.layoutParams = lp
        }
        if (fullscreen != null || imeVisible) {
            controls.animate().cancel()
            dockTarget = Float.NaN
            controls.visibility = View.GONE
            return
        }
        val offset = if (hide) dockHeight.toFloat() else 0f
        controls.visibility = View.VISIBLE
        if (offset != dockTarget) {
            dockTarget = offset
            controls.animate().cancel()
            if (animate && motion()) controls.animate().translationY(offset).setDuration(180).start()
            else controls.translationY = offset
        }
        controls.importantForAccessibility = if (hide)
            View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    }

    @Suppress("DEPRECATION")
    private fun applyChromeColors() {
        if (::engine.isInitialized) engine.applyAppearance(themeChoice)
        controls.layoutParams = controls.layoutParams.apply { height = dockHeight }
        dockTarget = Float.NaN
        (progress.layoutParams as FrameLayout.LayoutParams).also {
            it.bottomMargin = dockHeight - dp(2)
            progress.layoutParams = it
        }
        root.setBackgroundColor(paper)
        placeControls()
        updateDock(false)
        progress.progressTintList = ColorStateList.valueOf(accent)
        statusCard.background = rounded(palette.card, 24)
        statusText.setTextColor(ink)
        progressRing.indeterminateTintList = ColorStateList.valueOf(accent)
        error.setTextColor(palette.onAccent)
        error.backgroundTintList = ColorStateList.valueOf(accent)
        for (button in listOf(recoverHome, recoverBrowser)) {
            button.backgroundTintList = ColorStateList.valueOf(paper)
            button.strokeColor = ColorStateList.valueOf(palette.outline)
            button.strokeWidth = dp(1)
            button.setTextColor(ink)
        }
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        setBarAppearance(window)
        window.navigationBarColor = paper
        window.statusBarColor = paper
        if (Build.VERSION.SDK_INT < 30) {
            root.systemUiVisibility = if (palette.night) 0 else
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updatePalette()
        applyChromeColors()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        sharedLink(intent)?.let { if (::engine.isInitialized) openTab(it, select = true) else pendingShare = it }
    }

    private fun sharedLink(intent: Intent): String? = when (intent.action) {
        Intent.ACTION_SEND -> incomingRedditLink(intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString())
            ?.let(::cleanLink)
        else -> null
    }

    private fun startPage(): String {
        if (prefs.getBoolean("resume", false)) {
            webUrl(prefs.getString("last", null))?.let { return it }
        }
        return when (prefs.getInt("start", 0)) {
            1 -> POPULAR
            2 -> webUrl(prefs.getString("favorite", null)) ?: HOME
            else -> HOME
        }
    }

    private fun options() = BrowserOptions(
        prefs.getBoolean("ads", true) && prefs.getBoolean("blocker_installed", true),
        prefs.getBoolean("prompts", true),
        prefs.getBoolean("extras", false),
        prefs.getBoolean("autoplay", false),
        prefs.getInt("text_size", 100).coerceIn(85, 160),
        prefs.getBoolean("reveal_nsfw", false),
        prefs.getBoolean("blocker_installed", true),
    )

    private fun openTab(
        url: String?, select: Boolean, desktop: Boolean = false, source: BrowserPage? = selected,
        history: String? = null,
    ): BrowserPage? {
        if (tabs.size >= MAX_TABS) {
            toast("Close a tab before opening another.")
            return null
        }
        val page = engine.create(this)
        tabs.add(page)
        if (source != null) openedFrom[page] = source
        page.configure(options())
        page.useDesktop(desktop)
        if (select) select(page) else page.active(false)
        if (url != null) page.restore(url, history)
        refreshDock()
        return page
    }

    private fun select(page: BrowserPage) {
        if (page === selected) return
        clearGestures()
        val animate = selected != null && motion()
        exitFullscreen()
        selected?.stopBackgroundVideo()
        selected?.active(false)
        frame.removeAllViews()
        selected = page
        (page.view.parent as? ViewGroup)?.removeView(page.view)
        frame.addView(page.view, FrameLayout.LayoutParams(MATCH, MATCH))
        page.appForeground(foreground)
        page.active(foreground && controlScreens == 0)
        previousScroll = 0
        chromeHidden = false
        updateDock(false)
        if (animate) {
            val veil = View(this).apply {
                setBackgroundColor(paper)
                alpha = 0.24f
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            frame.addView(veil, FrameLayout.LayoutParams(MATCH, MATCH))
            veil.animate().alpha(0f).setDuration(145).withEndAction { frame.removeView(veil) }.start()
        }
        changed(page)
    }

    override fun changed(page: BrowserPage) {
        if (page !== selected) return
        refreshDock()
        progress.progress = page.progress
        val showLoading = !page.hasPaintedContent && page.progress < 25 && thumbnails[page] == null
        statusCard.visibility = if (openSheets == 0 && (page.failed || showLoading)) View.VISIBLE else View.GONE
        frame.alpha = if (page.failed || showLoading) 0f else 1f
        statusText.text = if (page.failed) page.failureMessage ?: "Page couldn’t load\n${pageDomain(page.url)}"
            else engine.startupMessage ?: "Loading ${pageDomain(page.url).ifBlank { "reddit.com" }}…"
        progressRing.visibility = if (showLoading && !page.failed) View.VISIBLE else View.GONE
        error.visibility = if (page.failed) View.VISIBLE else View.GONE
        recoverHome.visibility = error.visibility
        recoverBrowser.visibility = error.visibility
        if (page.progress == 5 || page.failed) chromeHidden = false
        updateDock(false)
    }

    private fun clearGestures() {
        showTop(false)
        pullIndicator.dismiss()
        topButton.removeCallbacks(endReturn)
        returningToTop = false
    }

    private fun showTop(show: Boolean) {
        if (show == topVisible) return
        topVisible = show
        topButton.animate().cancel()
        topButton.isEnabled = show
        if (show) {
            topButton.alpha = 0f
            topButton.translationY = dp(10).toFloat()
            topButton.visibility = View.VISIBLE
        }
        topButton.animate().alpha(if (show) 1f else 0f)
            .translationY(if (show) 0f else dp(10).toFloat())
            .setDuration(if (motion()) 160L else 0L)
            .withEndAction { if (!topVisible) topButton.visibility = View.GONE }.start()
    }

    internal fun goToTop(page: BrowserPage) {
        if (selected !== page || !foreground || fullscreen != null || imeVisible) return
        tick(topButton)
        returningToTop = true
        topButton.removeCallbacks(endReturn)
        topButton.postDelayed(endReturn, 1200)
        showTop(false)
        page.scrollToTop(motion())
    }

    internal fun pull(page: BrowserPage, distance: Int, release: Boolean) {
        if (selected !== page || !foreground || fullscreen != null || imeVisible ||
            openSheets != 0 || controlScreens != 0 || pullIndicator.refreshing) return
        if (!release) {
            pullIndicator.drag(distance)
        } else if (page.progress < 100 || page.failed) {
            pullIndicator.dismiss()
        } else if (pullIndicator.release(distance)) {
            page.reload()
        }
    }

    internal fun finishPull(page: BrowserPage) {
        if (selected === page && pullIndicator.refreshing) pullIndicator.dismiss()
    }

    override fun scrolled(page: BrowserPage, y: Int) {
        if (page !== selected || fullscreen != null || imeVisible) return
        val delta = y - previousScroll
        if (kotlin.math.abs(delta) < 18 && y > 14) return
        previousScroll = y
        if (y <= 14) returningToTop = false
        showTop(!returningToTop && delta < 0 && y > frame.height && isReddit(page.url))
        val hide = y > 36 && delta > 0
        if (hide == chromeHidden) return
        chromeHidden = hide
        updateDock(true)
    }

    private fun captureThumbnail(page: BrowserPage, done: () -> Unit = {}) {
        page.snapshot { bitmap ->
            if (bitmap != null && page in tabs && bitmap.width > 0 && bitmap.height > 0) {
                val scaled = Bitmap.createScaledBitmap(bitmap, 240,
                    (bitmap.height.toLong() * 240 / bitmap.width).toInt().coerceIn(1, 460), true)
                // Views in an open tab sheet can still reference the prior bitmap.
                thumbnails[page] = scaled
                if (scaled !== bitmap) bitmap.recycle()
            } else bitmap?.recycle()
            done()
        }
    }

    private fun pageDomain(url: String): String = Uri.parse(url).host.orEmpty().removePrefix("www.")
    private fun siteLabel(url: String): String {
        val uri = Uri.parse(url)
        val parts = uri.pathSegments
        return if (isReddit(url) && parts.firstOrNull() == "r" && parts.size >= 2) "r/${parts[1]}"
            else pageDomain(url)
    }

    private fun externalBrowser(url: String): Boolean {
        val target = webUrl(url) ?: return false
        return try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)).addCategory(Intent.CATEGORY_BROWSABLE))
            true
        } catch (_: ActivityNotFoundException) {
            toast("No browser is available.")
            false
        }
    }

    override fun linkMenu(page: BrowserPage, url: String) {
        if (page !== selected || webUrl(url) == null) return
        val body = column()
        val dialog = sheet("Link actions", body)
        body.addView(label(cleanLink(url), 14).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        })
        body.addView(settingGroup(
            *if (page.canFindOriginal(url)) arrayOf(listAction("Find original media", R.drawable.sf_search) {
                leave(dialog) {
                    MaterialAlertDialogBuilder(themed()).setTitle("Find original media?")
                        .setMessage("Send this Reddit post ID to Arctic Shift to look up and open its original Imgur or Streamable link?")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Look up") { _, _ -> page.findOriginal(url, ::toast) }.show()
                }
            }) else emptyArray(),
            listAction("Open in background tab", R.drawable.sf_add) {
                leave(dialog) {
                    openTab(url, select = false, desktop = page.desktop)?.let { opened ->
                        Snackbar.make(themed(), root, "Opened in a background tab", Snackbar.LENGTH_LONG)
                            .setAction("Switch") { if (opened in tabs) select(opened) }.show()
                    }
                }
            },
            listAction("Open in new tab", R.drawable.sf_tabs) {
                leave(dialog) { openTab(url, select = true, desktop = page.desktop) }
            },
            listAction("Save to Up Next", R.drawable.sf_bookmark) { leave(dialog) { save(url, "") } },
            listAction("Copy clean link", R.drawable.sf_copy) { leave(dialog) { copy(url) } },
            listAction("Share clean link", R.drawable.sf_share) { leave(dialog) { share(url) } },
        ))
    }

    override fun route(url: String, userGesture: Boolean): Boolean {
        if (!userGesture || isReddit(url) || !prefs.getBoolean("external", false)) return false
        return externalBrowser(url)
    }

    override fun popup(url: String?): BrowserPage? =
        openTab(url, select = true, desktop = selected?.desktop == true)

    override fun closePopup(page: BrowserPage) {
        val index = tabs.indexOf(page)
        if (index == -1) return
        if (feedReturn?.first === page) {
            feedReturn?.second?.close()
            feedReturn = null
        }
        val origin = openedFrom.remove(page)
        for (child in openedFrom.filterValues { it === page }.keys.toList()) {
            if (origin != null && origin !== child) openedFrom[child] = origin else openedFrom.remove(child)
        }
        thumbnails.remove(page)
        if (page === selected) {
            exitFullscreen()
            frame.removeAllViews()
            selected = null
        }
        tabs.removeAt(index)
        refreshDock()
        page.close()
        if (selected == null) {
            (origin ?: tabs.getOrNull((index - 1).coerceAtLeast(0)))?.let(::select)
                ?: openTab(startPage(), select = true)
        }
    }

    private fun menu() {
        val page = selected ?: return
        val body = column()
        val dialog = sheet("Page actions", body, showMark = true)
        val context = column().apply {
            background = rounded(palette.surfaceElevated, 20)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            addView(label(page.title.ifBlank { siteLabel(page.url).ifBlank { "Reddit" } }, 18, bold = true)
                .apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
            if (page.title.isNotBlank() && page.title != siteLabel(page.url)) addView(label(siteLabel(page.url), 13))
        }
        val utilities = column().apply { setPadding(0, 0, 0, 0) }
        val actionsPerRow = if (resources.configuration.fontScale >= 1.5f) 2 else 4
        val saved = library.all().any { it.url == cleanLink(page.url) }
        val loading = page.progress in 0..99
        val actions = listOf<Triple<String, Int, () -> Unit>>(
            Triple(if (saved) "Edit save" else "Save", R.drawable.sf_bookmark, { save(page.url, page.title) }),
            Triple("Share", R.drawable.sf_share, { share(page.url) }),
            Triple("Copy link", R.drawable.sf_copy, { copy(page.url) }),
            Triple(if (loading) "Stop" else "Reload", if (loading) R.drawable.sf_stop else R.drawable.sf_reload,
                { if (loading) page.stop() else page.reload() }),
        )
        for (group in actions.chunked(actionsPerRow)) {
            val row = LinearLayout(this)
            for ((text, icon, run) in group) {
                val control = if (actionsPerRow == 2) listAction(text, icon) { leave(dialog, run) }
                    else dockAction(text, icon) { leave(dialog, run) }
                row.addView(control, LinearLayout.LayoutParams(0, WRAP, 1f))
            }
            utilities.addView(row)
        }
        context.addView(utilities)
        body.addView(context)
        gap(body, 10)
        val navigation = mutableListOf<View>()
        if (page.supportsBackgroundVideo) {
            val label = if (page.keepsVideoPlaying) "Stop background playback" else "Play in background"
            navigation += listAction(label, android.R.drawable.ic_media_play) {
                leave(dialog) { page.toggleBackgroundVideo(::toast) }
            }
        }
        if (page.canForward) {
            navigation += listAction("Forward", R.drawable.sf_forward) { leave(dialog, page::forward) }
        }
        if (page.canBack) openedFrom[page]?.let { origin ->
            navigation += listAction("Return to previous tab", R.drawable.sf_return_feed) {
                leave(dialog) { select(origin) }
            }
        }
        val desktop = themedSwitch("Desktop site", page.desktop) { enabled ->
            leave(dialog) { page.useDesktop(enabled); page.reload() }
        }
        navigation += desktop
        body.addView(settingGroup(*navigation.toTypedArray()))
    }

    private fun mainMenu() {
        val page = selected ?: return
        val body = column()
        val dialog = sheet("Menu", body, showImmediately = false)
        val rows = mutableListOf(
            settingsRow("Home", iconId = R.drawable.sf_home) { leave(dialog) { page.load(HOME) } },
            settingsRow("Global Popular", iconId = R.drawable.sf_globe) { leave(dialog) { page.load(POPULAR) } },
        )
        val favorite = webUrl(prefs.getString("favorite", null))
        if (favorite != null && favorite != HOME && favorite != POPULAR) {
            rows += settingsRow("Favorite", siteLabel(favorite), iconId = R.drawable.sf_bookmark) {
                leave(dialog) { page.load(favorite) }
            }
        }
        rows += settingsRow("Up Next", library.all().size.toString(), iconId = R.drawable.sf_bookmark) {
            leave(dialog, ::showLibrary)
        }
        if (engine.hasBlockerControls && options().blockerInstalled) {
            rows += settingsRow("uBlock Origin", iconId = R.drawable.sf_shield) {
                leave(dialog, ::showBlocker)
            }
        }
        rows += settingsRow("Settings", iconId = R.drawable.sf_settings) { leave(dialog, ::settings) }
        body.addView(settingGroup(*rows.toTypedArray()))
        dialog.show()
    }

    private fun showBlocker() {
        val body = column()
        val dialog = sheet("uBlock Origin", body, showImmediately = false)
        body.addView(label(engine.adStatus, 14))
        gap(body, 12)
        body.addView(settingGroup(
            settingsRow("Blocked on this page", selected?.let(engine::blockerBadgeText).orEmpty(),
                iconId = R.drawable.sf_shield) {
                leave(dialog) {
                    if (selected?.let(engine::showBlockerPopup) != true) toast("uBlock popup is unavailable")
                }
            },
            settingsRow("Filter lists", iconId = R.drawable.sf_preferences) {
                leave(dialog) { if (!engine.showBlockerDashboard(true)) toast("uBlock is unavailable") }
            },
            settingsRow("Open dashboard", iconId = R.drawable.sf_settings) {
                leave(dialog) { if (!engine.showBlockerDashboard(false)) toast("uBlock is unavailable") }
            },
        ))
        dialog.show()
    }

    private fun showTabs() {
        val body = column()
        val title = "Tabs · ${tabs.size}"
        val dialog = sheet(title, body, fixedHeight = true, showImmediately = false)
        val deck = column().apply { setPadding(0, 0, 0, 0) }
        val previews = mutableMapOf<BrowserPage, ImageView>()
        body.addView(listAction("New tab", R.drawable.sf_add) {
            if (openTab(HOME, select = true) != null) dialog.dismiss()
        })
        gap(body, 8)
        body.addView(deck)
        fun refresh() {
            deck.removeAllViews()
            previews.clear()
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
                ?.findViewWithTag<TextView>("sidefeed_sheet_title")?.text = "Tabs · ${tabs.size}"
            for (pair in tabs.toList().chunked(2)) {
                val row = LinearLayout(this)
                for (page in pair) {
                    val current = page === selected
                    val card = SwipeCard(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(10), dp(4), dp(10), dp(10))
                        background = rounded(if (current) palette.selected else palette.card, 20).apply {
                            setStroke(dp(if (current) 2 else 1), if (current) accent else palette.hairline)
                        }
                    }
                    fun discard() {
                        val previous = page.url
                        val desktop = page.desktop
                        val origin = openedFrom[page]
                        val history = page.savedState()
                        closePopup(page)
                        refresh()
                        Snackbar.make(themed(), body, "Tab closed", Snackbar.LENGTH_LONG)
                            .setAction("Undo") {
                                openTab(previous, select = false, desktop = desktop,
                                    source = origin?.takeIf { it in tabs }, history = history)
                                refresh()
                            }.show()
                    }
                    val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
                    bar.addView(label(siteLabel(page.url).ifBlank { "Reddit" }, 12, bold = true).apply {
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    }, LinearLayout.LayoutParams(0, WRAP, 1f))
                    bar.addView(iconButton("Close tab", click = ::discard).apply {
                        backgroundTintList = ColorStateList.valueOf(if (current) palette.card else paper)
                    }, LinearLayout.LayoutParams(dp(48), dp(48)))
                    card.addView(bar)
                    val preview = ImageView(this).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        background = rounded(palette.surfaceElevated, 12)
                        clipToOutline = true
                        contentDescription = "Tab preview"
                        thumbnails[page]?.let(::setImageBitmap) ?: setImageResource(R.drawable.sf_tabs)
                        if (thumbnails[page] == null) {
                            scaleType = ImageView.ScaleType.CENTER_INSIDE
                            imageTintList = ColorStateList.valueOf(accent)
                            setPadding(dp(24), dp(24), dp(24), dp(24))
                        }
                    }
                    previews[page] = preview
                    card.addView(preview, LinearLayout.LayoutParams(MATCH, dp(93)))
                    val pageTitle = page.title.takeUnless { it.equals(siteLabel(page.url), ignoreCase = true) }.orEmpty()
                    card.addView(label(pageTitle, 15, bold = true).apply {
                        if (pageTitle.isBlank()) visibility = View.INVISIBLE
                        minLines = 2
                        maxLines = 2
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    })
                    val originLabel = openedFrom[page]?.let { siteLabel(it.url) }?.takeIf { it.isNotBlank() }
                    val details = listOfNotNull("Active".takeIf { current },
                        originLabel?.let { "From $it" }, "Desktop".takeIf { page.desktop })
                    card.addView(label(details.joinToString(" · "), 12).apply {
                        minLines = 2
                        maxLines = 2
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        if (details.isEmpty()) visibility = View.INVISIBLE
                    })
                    card.isFocusable = true
                    card.isSelected = current
                    if (Build.VERSION.SDK_INT >= 30 && current) card.stateDescription = "Active tab"
                    card.setOnClickListener { leave(dialog) { select(page) } }
                    card.animateMotion = motion()
                    card.onDismiss = ::discard
                    row.addView(card, weighted())
                }
                if (pair.size == 1) row.addView(View(this), weighted())
                deck.addView(row)
            }
        }
        refresh()
        dialog.show()
        selected?.let { page ->
            captureThumbnail(page) {
                if (dialog.isShowing) thumbnails[page]?.let { bitmap ->
                    previews[page]?.apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        imageTintList = null
                        setPadding(0, 0, 0, 0)
                        setImageBitmap(bitmap)
                    }
                }
            }
        }
    }

    private fun save(raw: String, pageTitle: String) {
        val url = webUrl(raw)?.let(::cleanLink) ?: return
        val previous = library.all().firstOrNull { it.url == url }
        val title = previous?.title ?: pageTitle.trim().take(180).ifEmpty {
            Uri.parse(url).pathSegments.lastOrNull()?.replace('_', ' ')
                ?.take(120)?.ifBlank { null } ?: siteLabel(url)
        }
        val body = column()
        val titleInput = field("Title", title, single = true)
        val note = field("Note (optional)", previous?.note.orEmpty(), single = false).apply { maxLines = 3 }
        body.addView(label("Title", 13, bold = true))
        body.addView(titleInput)
        body.addView(label(url, 13).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            background = rounded(palette.card, 12)
            setTextIsSelectable(true)
        })
        body.addView(label("Note", 13, bold = true))
        body.addView(note)
        val dialog = sheet(if (previous == null) "Save to Up Next" else "Edit saved link", body)
        val actions = LinearLayout(this)
        actions.addView(action("Cancel") { dialog.dismiss() }, weighted())
        actions.addView(action(if (previous == null) "Save" else "Update") {
            library.put(SavedLink(url, titleInput.text.toString().trim().take(180).ifBlank { title },
                note.text.toString().trim().take(500)))
            dialog.dismiss()
            toast("Saved to Up Next")
        }.apply {
            backgroundTintList = ColorStateList.valueOf(accent)
            setTextColor(palette.onAccent)
        }, weighted())
        body.addView(actions)
    }

    private fun showLibrary() {
        val body = column()
        val search = field("Search saved links", "", single = true)
        val searchRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(palette.card, 20)
        }
        search.background = null
        val searchIcon = getDrawable(R.drawable.sf_search)?.mutate()?.apply {
            setBounds(0, 0, dp(20), dp(20)); setTint(accent)
        }
        search.setCompoundDrawablesRelative(searchIcon, null, null, null)
        search.compoundDrawablePadding = dp(8)
        searchRow.addView(search, LinearLayout.LayoutParams(0, WRAP, 1f))
        val clearSearch = iconButton("Clear search", R.drawable.sf_close) { search.text.clear() }.apply {
            visibility = View.GONE
        }
        searchRow.addView(clearSearch, LinearLayout.LayoutParams(dp(48), dp(48)))
        body.addView(searchRow)
        val list = column().apply { setPadding(0, 0, 0, 0) }
        body.addView(list)
        val dialog = sheet("Up Next", body)
        fun render(value: String) {
            list.removeAllViews()
            val all = library.all()
            searchRow.visibility = if (all.isEmpty()) View.GONE else View.VISIBLE
            val matching = all.filter {
                it.title.contains(value, true) || it.note.contains(value, true) || it.url.contains(value, true)
            }
            if (matching.isEmpty()) {
                list.addView(label(if (value.isBlank() || all.isEmpty()) "Your reading queue is empty"
                    else "No matching links", 18, bold = true))
                if (all.isEmpty()) list.addView(label("Long-press a Reddit link or choose Save in Page actions.", 14))
            }
            for (item in matching) {
                val card = SwipeCard(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(13), dp(9), dp(13), dp(4))
                    background = rounded(palette.card, 20)
                }
                fun discard() {
                    val index = library.all().indexOfFirst { it.url == item.url }
                    if (index < 0) return
                    library.remove(item.url)
                    render(search.text.toString())
                    Snackbar.make(themed(), body, "Saved link removed", Snackbar.LENGTH_LONG)
                        .setAction("Undo") {
                            library.insert(item, index)
                            render(search.text.toString())
                        }.show()
                }
                card.addView(label(siteLabel(item.url), 12, bold = true).apply { setTextColor(accent) })
                val title = label(item.title, 16, bold = true).apply {
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(dp(5), dp(3), dp(5), dp(5))
                    includeFontPadding = false
                }
                card.isFocusable = true
                card.setOnClickListener {
                    if (openTab(item.url, select = true) != null) dialog.dismiss()
                }
                card.addView(title)
                if (item.note.isNotBlank()) card.addView(label(item.note, 13).apply {
                    background = rounded(paper, 10)
                })
                val actions = LinearLayout(this).apply { gravity = Gravity.END }
                actions.addView(iconButton("Edit ${item.title}", R.drawable.sf_edit) {
                    leave(dialog) { save(item.url, item.title) }
                }, LinearLayout.LayoutParams(dp(48), dp(48)))
                actions.addView(iconButton("Share ${item.title}", R.drawable.sf_share) { share(item.url) },
                    LinearLayout.LayoutParams(dp(48), dp(48)))
                actions.addView(iconButton("Remove ${item.title}", R.drawable.sf_remove, ::discard),
                    LinearLayout.LayoutParams(dp(48), dp(48)))
                card.addView(actions)
                card.animateMotion = motion()
                card.onDismiss = ::discard
                list.addView(card, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(10) })
            }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                clearSearch.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                render(s.toString())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        render("")
    }

    private fun settings() {
        val content = column()
        val scroller = NestedScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        val screen = controlsScreen("Sidefeed settings", scroller)
        val dialog = screen.first
        val repaint = screen.second
        fun render() {
            content.removeAllViews()
            section(content, "Appearance")
            val appearance = settingGroup(
                settingsRow("Theme", themeChoice.title) {
                    val themes = SidefeedTheme.entries
                    MaterialAlertDialogBuilder(themed()).setTitle("Theme")
                        .setSingleChoiceItems(themes.map { it.title }.toTypedArray(), themes.indexOf(themeChoice)) { picker, index ->
                            themeChoice = themes[index]
                            prefs.edit().putString("theme", themeChoice.name).apply()
                            picker.dismiss()
                            updatePalette()
                            applyChromeColors()
                            repaint()
                            render()
                        }.setNegativeButton("Cancel", null).show()
                },
                settingsRow("Accent color", accentChoice.title, swatch = accent) {
                    val choices = SidefeedAccent.entries
                    MaterialAlertDialogBuilder(themed()).setTitle("Accent color")
                        .setSingleChoiceItems(choices.map { it.title }.toTypedArray(), choices.indexOf(accentChoice)) { picker, i ->
                            accentChoice = choices[i]
                            prefs.edit().putString("accent", accentChoice.name).apply()
                            updatePalette()
                            applyChromeColors()
                            repaint()
                            render()
                            picker.dismiss()
                        }.setNegativeButton("Cancel", null).show()
                },
                settingsRow("Text size", "${options().textSize}%") {
                    val sizes = intArrayOf(85, 100, 115, 130, 160)
                    MaterialAlertDialogBuilder(themed()).setTitle("Text size")
                        .setSingleChoiceItems(sizes.map { "$it%" }.toTypedArray(), sizes.indexOf(options().textSize)) { picker, i ->
                            prefs.edit().putInt("text_size", sizes[i]).apply()
                            applyOptions()
                            render()
                            picker.dismiss()
                        }.setNegativeButton("Cancel", null).show()
                },
                toggle("Left-handed controls", "left_thumb", false),
            )
            content.addView(appearance)
            section(content, "Browsing")
            val starts = arrayOf("Reddit home", "Global Popular", "Favorite community")
            val start = prefs.getInt("start", 0).coerceIn(0, 2)
            content.addView(settingGroup(
                settingsRow("Start page", starts[start]) {
                    MaterialAlertDialogBuilder(themed()).setTitle("Start page").setItems(starts) { _, index ->
                        prefs.edit().putInt("start", index).apply()
                        render()
                        if (index == 2) favorite()
                    }.show()
                },
                toggle("Resume last page", "resume", false),
                toggle("Autoplay media", "autoplay", false),
                toggle("Open external links in browser", "external", false),
                toggle("Confirm before exiting", "confirm_exit", false),
            ))
            section(content, "Content filters")
            content.addView(settingGroup(
                *if (options().blockerInstalled) arrayOf(toggle("Block ads with uBlock Origin", "ads", true)) else emptyArray(),
                toggle("Hide Reddit app prompts", "prompts", true),
                *if (packageName.endsWith(".gecko")) arrayOf(toggle("Show NSFW media", "reveal_nsfw", false)) else emptyArray(),
                toggle("Hide games and trending cards", "extras", false),
            ))
            content.addView(label("Reddit pages refresh when you leave settings after changing a filter. Other tabs refresh when opened.", 13).apply {
                setTextColor(muted)
                setPadding(dp(14), dp(10), dp(14), dp(4))
            })
            if (engine.hasBlockerControls) {
                gap(content, 16)
                val install = !options().blockerInstalled
                val title = if (install) "Install uBlock Origin" else "Remove uBlock Origin"
                fun changeInstallation() {
                    engine.setBlockerInstalled(install) { success ->
                        if (success) {
                            prefs.edit().putBoolean("blocker_installed", install).apply()
                            applyOptions()
                            if (dialog.isShowing) render()
                        } else toast("Couldn’t change uBlock Origin. Try again.")
                    }
                }
                content.addView(settingGroup(settingsRow(title) {
                    if (install) changeInstallation() else MaterialAlertDialogBuilder(themed())
                        .setTitle("Remove uBlock Origin?").setMessage("This deletes its saved rules and settings. You can reinstall it here.")
                        .setNegativeButton("Cancel", null).setPositiveButton("Remove") { _, _ -> changeInstallation() }.show()
                }))
            }
            gap(content, 12)
            val name = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
            content.addView(settingGroup(
                settingsRow("Reddit settings", "Desktop site") {
                    leave(dialog) { openTab(REDDIT_PREFERENCES, select = true, desktop = true) }
                }
            ))
            content.addView(label("Sidefeed " + name, 13).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(20), 0, dp(8))
                setTextColor(muted)
            })
        }
        render()
        dialog.show()
    }

    internal fun openExtensionLink(url: String) {
        webUrl(url)?.let(::externalBrowser)
    }

    internal fun controlsScreen(
        title: String,
        body: View,
        pauseBrowser: Boolean = true,
        close: () -> Unit = {},
    ): Pair<Dialog, () -> Unit> {
        val dialog = Dialog(this, if (palette.night) R.style.SidefeedThemeNight else R.style.SidefeedTheme)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val toolbar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(4), dp(18), dp(4))
        }
        val back = iconButton("Back", R.drawable.sf_back) { dialog.dismiss() }
        val heading = label(title, 24, bold = true).apply {
            if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
            setPadding(dp(12), 0, 0, 0)
        }
        toolbar.addView(back, LinearLayout.LayoutParams(dp(48), dp(48)))
        toolbar.addView(heading, LinearLayout.LayoutParams(0, WRAP, 1f))
        layout.addView(toolbar, LinearLayout.LayoutParams(MATCH, WRAP))
        layout.addView(body, LinearLayout.LayoutParams(MATCH, 0, 1f))
        dialog.setContentView(layout)
        val repaint = {
            layout.setBackgroundColor(paper)
            toolbar.setBackgroundColor(palette.surfaceElevated)
            heading.setTextColor(ink)
            back.iconTint = ColorStateList.valueOf(ink)
            back.backgroundTintList = ColorStateList.valueOf(palette.surfaceElevated)
            dialog.window?.let { window ->
                window.statusBarColor = paper
                window.navigationBarColor = paper
                setBarAppearance(window)
            }
            Unit
        }
        dialog.setOnShowListener {
            if (pauseBrowser) {
                controlScreens++
                selected?.active(false)
            }
            dialog.window?.setLayout(MATCH, MATCH)
            repaint()
        }
        dialog.setOnDismissListener {
            if (pauseBrowser) controlScreens--
            close()
            if (!isFinishing && !isDestroyed) selected?.active(foreground && controlScreens == 0)
        }
        repaint()
        return dialog to repaint
    }

    private fun favorite() {
        val entry = EditText(themed()).apply {
            hint = "Community name"
            setSingleLine()
            setText(prefs.getString("favorite", "")?.substringAfter("/r/")?.trim('/'))
        }
        val content = column().apply { addView(entry) }
        val dialog = MaterialAlertDialogBuilder(themed()).setTitle("Favorite community").setView(content)
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create()
        dialog.show()
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val name = entry.text.toString().trim().removePrefix("r/")
            if (!name.matches(Regex("[A-Za-z0-9_]{2,30}"))) {
                entry.error = "Enter a community name"
                return@setOnClickListener
            }
            prefs.edit().putString("favorite", "${HOME}r/$name/").apply()
            dialog.dismiss()
        }
    }

    private fun toggle(title: String, key: String, fallback: Boolean) = MaterialSwitch(themed()).apply {
        text = title
        setTextColor(ink)
        minHeight = dp(56)
        setPadding(dp(14), dp(5), dp(12), dp(5))
        isChecked = prefs.getBoolean(key, fallback)
        tintSwitch(this)
        setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean(key, checked).apply()
            if (key == "left_thumb") placeControls() else applyOptions()
        }
    }

    private fun tintSwitch(control: MaterialSwitch) {
        val state = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        control.thumbTintList = ColorStateList(state, intArrayOf(palette.onAccent, muted))
        control.trackTintList = ColorStateList(state, intArrayOf(accent, palette.surfaceElevated))
        control.trackDecorationTintList = ColorStateList(state, intArrayOf(accent, palette.outline))
    }

    private fun themedSwitch(title: String, checked: Boolean, change: (Boolean) -> Unit) =
        MaterialSwitch(themed()).apply {
            text = title
            setTextColor(ink)
            setPadding(dp(14), dp(5), dp(12), dp(5))
            minHeight = dp(56)
            isChecked = checked
            tintSwitch(this)
            setOnCheckedChangeListener { _, value -> change(value) }
        }

    private fun applyOptions() {
        val current = options()
        tabs.forEach { it.configure(current) }
        feedReturn?.second?.configure(current)
        engine.configure(current)
    }

    private fun copy(raw: String) {
        val url = webUrl(raw)?.let(::cleanLink) ?: return
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Link", url))
        toast("Clean link copied")
    }

    private fun share(raw: String) {
        val url = webUrl(raw)?.let(::cleanLink) ?: return
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, url), null))
    }

    override fun pickFiles(types: Array<String>, multiple: Boolean, result: (Array<Uri>) -> Unit) {
        fileResult?.invoke(emptyArray())
        fileResult = result
        val compatibility = types.filter { it.matches(Regex("[A-Za-z0-9.+_-]+/[A-Za-z0-9.+_*-]+")) }
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(compatibility.singleOrNull() ?: "*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
        if (compatibility.size > 1) picker.putExtra(Intent.EXTRA_MIME_TYPES, compatibility.toTypedArray())
        try {
            startActivityForResult(picker, FILE_PICKER)
        } catch (_: ActivityNotFoundException) {
            fileResult = null
            result(emptyArray())
        }
    }

    override fun onActivityResult(request: Int, code: Int, data: Intent?) {
        super.onActivityResult(request, code, data)
        if (request != FILE_PICKER) return
        val result = fileResult ?: return
        fileResult = null
        val files = if (code == RESULT_OK && data != null) {
            val clip = data.clipData
            if (clip == null) listOfNotNull(data.data) else
                (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
        } else emptyList()
        result(files.filter {
            it.scheme == "content" && checkUriPermission(it, android.os.Process.myPid(),
                android.os.Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        }.toTypedArray())
    }

    override fun fullscreen(view: View?, onExit: () -> Unit) {
        if (view == null) { exitFullscreen(); return }
        exitFullscreen()
        clearGestures()
        fullscreen = view
        onFullscreenExit = onExit
        if (view !== frame) {
            surface.visibility = View.INVISIBLE
            root.addView(view, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        updateDock(false)
        systemBars(false)
        root.requestApplyInsets()
    }

    private fun exitFullscreen() {
        val view = fullscreen ?: return
        fullscreen = null
        if (view !== frame) root.removeView(view)
        surface.visibility = View.VISIBLE
        chromeHidden = false
        updateDock(false)
        systemBars(true)
        root.requestApplyInsets()
        val callback = onFullscreenExit
        onFullscreenExit = null
        callback?.invoke()
    }

    internal fun browserFullscreen(active: Boolean, onExit: () -> Unit) {
        fullscreen(if (active) frame else null, onExit)
    }

    @Suppress("DEPRECATION")
    private fun systemBars(show: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            val controller = window.insetsController ?: return
            if (show) controller.show(WindowInsets.Type.systemBars()) else {
                controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsets.Type.systemBars())
            }
        } else if (show) {
            applyChromeColors()
        } else {
            root.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() = handleBack()

    private fun handleBack() {
        val page = selected
        when {
            fullscreen != null -> exitFullscreen()
            page?.canBack == true -> page.back()
            page != null && returnToFeed(page) -> Unit
            page != null && tabs.size > 1 -> closePopup(page)
            prefs.getBoolean("confirm_exit", false) -> MaterialAlertDialogBuilder(themed()).setTitle("Close Sidefeed?")
                .setNegativeButton("Cancel", null).setPositiveButton("Close") { _, _ -> finish() }.show()
            else -> finish()
        }
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        state.putStringArrayList("tabs", ArrayList(tabs.map { webUrl(it.url) ?: HOME }))
        state.putBooleanArray("desktopTabs", tabs.map { it.desktop }.toBooleanArray())
        state.putInt("selected", tabs.indexOf(selected).coerceAtLeast(0))
        state.putIntArray("origins", tabs.map { tabs.indexOf(openedFrom[it]) }.toIntArray())
        state.putStringArrayList("histories", ArrayList(tabs.map {
            it.savedState()?.takeIf { value -> value.length <= 34_000 }.orEmpty()
        }))
    }

    override fun onPause() {
        super.onPause()
        clearGestures()
        foreground = false
        if (prefs.getBoolean("resume", false)) {
            webUrl(selected?.url)?.let { prefs.edit().putString("last", it).apply() }
        }
        selected?.appForeground(false)
        selected?.active(false)
    }

    override fun onResume() {
        super.onResume()
        foreground = true
        selected?.appForeground(true)
        selected?.active(controlScreens == 0)
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 33) predictiveBack?.let(onBackInvokedDispatcher::unregisterOnBackInvokedCallback)
        fileResult?.invoke(emptyArray())
        fileResult = null
        exitFullscreen()
        frame.removeAllViews()
        feedReturn?.second?.close()
        feedReturn = null
        tabs.forEach { it.close() }
        tabs.clear()
        openedFrom.clear()
        thumbnails.clear()
        super.onDestroy()
    }

    private fun column() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(4), dp(18), dp(18))
    }
    private fun themed() = ContextThemeWrapper(this, when (resolvedTheme) {
        SidefeedTheme.BLACK -> R.style.SidefeedControlsBlack
        SidefeedTheme.DARK -> R.style.SidefeedControlsDark
        else -> R.style.SidefeedControlsLight
    })

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun field(hintText: String, value: String, single: Boolean) = EditText(themed()).apply {
        hint = hintText
        setText(value)
        setSingleLine(single)
        setTextColor(ink)
        setHintTextColor(muted)
        setPadding(dp(14), dp(10), dp(14), dp(10))
        background = rounded(palette.card, 15)
        minHeight = dp(48)
    }

    private fun tick(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun weighted() = LinearLayout.LayoutParams(0, WRAP, 1f).apply {
        setMargins(dp(4), dp(3), dp(4), dp(3))
    }

    private fun gap(parent: LinearLayout, height: Int) {
        parent.addView(View(this), LinearLayout.LayoutParams(MATCH, dp(height)))
    }

    private fun section(parent: LinearLayout, title: String) {
        gap(parent, 12)
        parent.addView(label(title, 16, bold = true).apply {
            setTextColor(accent)
            if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        })
    }

    private fun settingGroup(vararg rows: View) = column().apply {
        background = rounded(palette.card, 21)
        setPadding(dp(4), dp(4), dp(4), dp(4))
        rows.forEachIndexed { index, row ->
            if (index > 0) addView(View(this@SidefeedActivity).apply { setBackgroundColor(palette.hairline) },
                LinearLayout.LayoutParams(MATCH, dp(1)))
            addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        }
    }

    private fun settingsRow(
        title: String,
        detail: String = "",
        iconId: Int? = null,
        swatch: Int? = null,
        click: () -> Unit,
    ): View = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(56)
        setPadding(dp(14), dp(4), dp(12), dp(4))
        background = RippleDrawable(ColorStateList.valueOf(palette.selected), null, rounded(paper, 12))
        isFocusable = true
        contentDescription = if (detail.isEmpty()) title else "$title, $detail"
        setOnClickListener { tick(this); click() }
        fun caption(value: String, size: Int, color: Int) = label(value, size).apply {
            setTextColor(color)
            setPadding(0, dp(6), 0, dp(6))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        if (iconId != null) {
            addView(ImageView(this@SidefeedActivity).apply {
                setImageResource(iconId)
                imageTintList = ColorStateList.valueOf(accent)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(10) })
        }
        addView(caption(title, 15, ink), LinearLayout.LayoutParams(0, WRAP, 1f))
        if (swatch != null) {
            addView(View(this@SidefeedActivity).apply { background = rounded(swatch, 12) },
                LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(10) })
        }
        if (detail.isNotEmpty()) {
            addView(caption(detail, 13, muted).apply {
                maxLines = 2
                maxWidth = dp(115)
                gravity = Gravity.END
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(10) })
        }
        addView(caption("›", 21, muted), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(10) })
    }

    private fun listAction(title: String, iconId: Int, detail: String = "", click: () -> Unit) =
        action(if (detail.isBlank()) title else "$title  ·  $detail", click).apply {
            icon = getDrawable(iconId)
            iconSize = dp(20)
            iconTint = ColorStateList.valueOf(accent)
            iconPadding = dp(10)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(10), dp(8))
            minHeight = dp(53)
            insetTop = 0
            insetBottom = 0
            cornerRadius = dp(12)
            contentDescription = title + if (detail.isBlank()) "" else ", $detail"
        }

    private fun dockAction(title: String, iconId: Int, click: () -> Unit) =
        ChromeAction(title, iconId, palette.card, click)

    private inner class ChromeAction(title: String, iconId: Int, fill: Int, click: () -> Unit) :
        LinearLayout(this@SidefeedActivity) {
        private var drawableId = 0
        private val icon = ImageView(this@SidefeedActivity).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            imageTintList = ColorStateList.valueOf(accent)
        }
        private val caption = TextView(this@SidefeedActivity).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            textSize = 11f
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = false
            setTextColor(ink)
        }
        var text: CharSequence
            get() = caption.text
            set(value) {
                if (caption.text.toString() == value.toString()) return
                caption.text = value
                contentDescription = value
            }

        init {
            gravity = Gravity.CENTER
            orientation = VERTICAL
            minimumHeight = dp(54)
            setPadding(dp(4), dp(5), dp(4), dp(5))
            background = RippleDrawable(ColorStateList.valueOf(palette.outline), rounded(fill, 19), null)
            isFocusable = true
            addView(icon, LayoutParams(dp(20), dp(20)))
            addView(caption, LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })
            setIcon(iconId)
            text = title
            setOnClickListener { tick(this); click() }
        }

        fun setIcon(resource: Int) {
            if (resource == drawableId) return
            drawableId = resource
            icon.setImageResource(resource)
        }
    }

    private fun sheetShape() = rounded(paper, 0).apply {
        val r = dp(28).toFloat()
        cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
    }

    private fun repaintSheet(dialog: BottomSheetDialog) {
        val container = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
        container?.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        val panel = container?.findViewWithTag<LinearLayout>("sidefeed_sheet")
        panel?.background = sheetShape()
        panel?.findViewWithTag<TextView>("sidefeed_sheet_title")?.setTextColor(ink)
        panel?.findViewWithTag<MaterialButton>("sidefeed_sheet_close")?.apply {
            iconTint = ColorStateList.valueOf(ink)
            backgroundTintList = ColorStateList.valueOf(palette.card)
        }
        dialog.window?.apply {
            if (Build.VERSION.SDK_INT >= 29) isNavigationBarContrastEnforced = false
            @Suppress("DEPRECATION")
            navigationBarColor = paper
            setBarAppearance(this)
        }
    }

    private fun setBarAppearance(target: android.view.Window) {
        val darkIcons = !palette.night
        androidx.core.view.WindowCompat.getInsetsController(target, target.decorView).apply {
            isAppearanceLightStatusBars = darkIcons
            isAppearanceLightNavigationBars = darkIcons
        }
        if (Build.VERSION.SDK_INT >= 30) {
            val navigation = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            target.insetsController?.setSystemBarsAppearance(if (darkIcons) navigation else 0, navigation)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && ::root.isInitialized) setBarAppearance(window)
    }

    private fun sheet(
        title: String,
        body: View,
        showMark: Boolean = false,
        fixedHeight: Boolean = false,
        showImmediately: Boolean = true,
    ): BottomSheetDialog {
        val context = themed()
        val dialog = BottomSheetDialog(context, when (resolvedTheme) {
            SidefeedTheme.BLACK -> R.style.SidefeedSheetBlack
            SidefeedTheme.DARK -> R.style.SidefeedSheetDark
            else -> R.style.SidefeedSheetLight
        })
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = sheetShape()
            tag = "sidefeed_sheet"
            isFocusableInTouchMode = true
        }
        val grip = BottomSheetDragHandleView(context)
        var gripDown = 0f
        grip.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    gripDown = event.rawY
                    view.parent.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_UP -> {
                    view.parent.requestDisallowInterceptTouchEvent(false)
                    if (event.rawY - gripDown >= dp(48)) dialog.dismiss()
                    else view.performClick()
                }
                MotionEvent.ACTION_CANCEL -> view.parent.requestDisallowInterceptTouchEvent(false)
            }
            true
        }
        panel.addView(grip, LinearLayout.LayoutParams(MATCH, dp(32)))
        val header = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), 0, dp(14), dp(8))
        }
        if (showMark) {
            val mark = ImageView(context).apply {
                setImageResource(R.drawable.sidefeed_icon)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            header.addView(mark, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(9) })
        }
        header.addView(label(title, 27, bold = true).apply {
            tag = "sidefeed_sheet_title"
            letterSpacing = -0.03f
            if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        header.addView(iconButton("Close $title") { dialog.dismiss() }.apply { tag = "sidefeed_sheet_close" },
            LinearLayout.LayoutParams(dp(48), dp(48)))
        panel.addView(header)
        val scroller = NestedScrollView(context).apply {
            clipToPadding = false
            isNestedScrollingEnabled = !fixedHeight
            addView(body)
        }
        panel.addView(scroller, if (fixedHeight) LinearLayout.LayoutParams(MATCH, 0, 1f)
            else LinearLayout.LayoutParams(MATCH, WRAP))
        if (fixedHeight) {
            val height = root.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
            dialog.setContentView(panel, FrameLayout.LayoutParams(MATCH, (height * 0.64f).toInt()))
        } else {
            dialog.setContentView(panel)
        }
        dialog.setDismissWithAnimation(motion() && !fixedHeight)
        dialog.behavior.apply {
            maxHeight = (resources.displayMetrics.heightPixels * 0.88f).toInt()
            maxWidth = dp(620)
            skipCollapsed = true
            if (fixedHeight) isDraggable = false
            state = BottomSheetBehavior.STATE_EXPANDED
        }
        dialog.setOnShowListener {
            openSheets++
            statusCard.visibility = View.GONE
            dialog.window?.decorView?.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(view: View) = Unit
                override fun onViewDetachedFromWindow(view: View) {
                    openSheets--
                    selected?.let(::changed)
                }
            })
            repaintSheet(dialog)
            dialog.window?.decorView?.post { if (dialog.isShowing) repaintSheet(dialog) }
            dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            panel.requestFocus()
        }
        if (showImmediately) dialog.show()
        return dialog
    }

    private fun leave(dialog: BottomSheetDialog, run: () -> Unit) {
        dialog.setOnDismissListener { if (!isFinishing && !isDestroyed) run() }
        dialog.dismiss()
    }

    private fun leave(dialog: Dialog, run: () -> Unit) {
        dialog.dismiss()
        if (!isFinishing && !isDestroyed) run()
    }

    private fun iconButton(description: String, iconId: Int = R.drawable.sf_close, click: () -> Unit) = action("", click).apply {
        contentDescription = description
        icon = getDrawable(iconId)
        iconTint = ColorStateList.valueOf(ink)
        iconSize = dp(21)
        iconPadding = 0
        iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
        minWidth = 0
        minimumWidth = 0
        setPadding(0, 0, 0, 0)
        insetTop = dp(4)
        insetBottom = dp(4)
        cornerRadius = dp(16)
    }

    private fun label(value: String, size: Int, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(if (bold) ink else muted)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(5), dp(8), dp(5), dp(8))
    }
    private fun action(title: String, onClick: () -> Unit) = MaterialButton(themed()).apply {
        text = title
        isAllCaps = false
        setTextColor(ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
            intArrayOf(muted, ink),
        ))
        backgroundTintList = ColorStateList.valueOf(palette.card)
        minHeight = dp(48)
        setOnClickListener { tick(this); onClick() }
    }
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    private fun dp(size: Int) = (size * resources.displayMetrics.density + 0.5f).toInt()

    private companion object {
        const val FILE_PICKER = 21
        const val MAX_TABS = 8
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}
