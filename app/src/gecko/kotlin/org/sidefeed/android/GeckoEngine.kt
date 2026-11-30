package org.sidefeed.android

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

internal fun createEngine(activity: Activity): BrowserEngine = GeckoEngine(activity as SidefeedActivity)

private class GeckoEngine(private val activity: SidefeedActivity) : BrowserEngine {
    private val runtime = sharedRuntime ?: createRuntime(activity).also { sharedRuntime = it }
    private val started = SystemClock.elapsedRealtime()
    private var postActions: WebExtension? = null
    private var postActionsRequested = false
    private val pages = java.util.WeakHashMap<GeckoPage, Unit>()
    private val waiting = mutableMapOf<BrowserPage, (String?) -> Unit>()
    private val pendingNavigations = mutableListOf<GeckoResult<AllowOrDeny>>()
    private var installingBlocker = false
    private val handler = Handler(Looper.getMainLooper())
    private val deadline = Runnable { onStartupTimeout() }
    private var restartedOnTimeout = false
    private var gaveBlockerGrace = false
    private var lastBlockerProgress = 0L
    private val blocker = BundledExtension(runtime, "ublock/", "uBlock0@raymondhill.net", ::extensionsChanged)
    private val prompts = BundledExtension(runtime, "hide-prompts/", "prompts@sidefeed.local", ::extensionsChanged)
    private val extras = BundledExtension(runtime, "hide-extras/", "extras@sidefeed.local", ::extensionsChanged)
    private var refreshPhotoPages = false
    private val reveal = BundledExtension(runtime, "reveal-photos/", "photos@sidefeed.local", ::photoSettingChanged)
    private fun photoSettingChanged() {
        if (refreshPhotoPages && reveal.ready && reveal.status != "unavailable") {
            refreshPhotoPages = false
            pages.keys.toList().filter { it.session.isOpen && isReddit(it.url) }.forEach { it.reload() }
        }
        extensionsChanged()
    }
    private var settings: BrowserOptions? = null
    private var defaultBlockerAction: WebExtension.Action? = null
    private val blockerActions = java.util.WeakHashMap<GeckoSession, WebExtension.Action>()
    private val blockerActionDelegate = BlockerActionDelegate()

    private inner class BlockerActionDelegate : WebExtension.ActionDelegate {
        override fun onBrowserAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
            if (session == null) defaultBlockerAction = action else blockerActions[session] = action
        }

        override fun onTogglePopup(extension: WebExtension, action: WebExtension.Action): GeckoResult<GeckoSession> =
            onOpenPopup(extension, action)

        override fun onOpenPopup(extension: WebExtension, action: WebExtension.Action): GeckoResult<GeckoSession> =
            GeckoResult.fromValue(openBlockerScreen("uBlock Origin", extension, popup = true))
    }
    private val blockerMessages = object : WebExtension.MessageDelegate {
        override fun onMessage(app: String, message: Any, sender: WebExtension.MessageSender): GeckoResult<Any>? {
            if (app != "sidefeedStartup" || sender.session != null ||
                sender.webExtension.id != "uBlock0@raymondhill.net" || message !is String) return null
            if (message.startsWith("profile:")) {
                lastBlockerProgress = SystemClock.elapsedRealtime()
                Log.i("SidefeedStartup", message.removePrefix("profile:").take(120))
                return GeckoResult.fromValue(true)
            }
            if (message != "ready") return null
            blockerReady = true
            Log.i("SidefeedExtension", "uBlock network observers ready")
            engines.keys.toList().forEach { it.extensionsChanged() }
            return GeckoResult.fromValue(true)
        }
    }

    override val name = "Mozilla GeckoView"
    override val hasBlockerControls = true
    override fun blockerBadgeText(page: BrowserPage): String =
        if (page is GeckoPage && blocker.status == "on" && blockerReady)
            blockerActions[page.session]?.badgeText.orEmpty() else ""

    override fun showBlockerPopup(page: BrowserPage): Boolean {
        if (blocker.status != "on" || !blockerReady || page !is GeckoPage) return false
        val defaults = defaultBlockerAction
        val specific = blockerActions[page.session]
        val action = if (defaults != null) specific?.withDefault(defaults) ?: defaults
            else specific ?: return false
        action.click()
        return true
    }

    override fun showBlockerDashboard(filterLists: Boolean): Boolean {
        val addon = blocker.extension ?: return false
        if (blocker.status != "on" || !blockerReady) return false
        val dashboard = addon.metaData.optionsPageUrl ?: return false
        val url = if (filterLists) "$dashboard#3p-filters.html" else dashboard
        openBlockerScreen(if (filterLists) "Filter lists" else "uBlock dashboard", addon).loadUri(url)
        return true
    }

    private fun openBlockerScreen(title: String, extension: WebExtension, popup: Boolean = false): GeckoSession {
        val view = GeckoView(activity)
        val session = GeckoSession()
        val origin = android.net.Uri.parse(extension.metaData.optionsPageUrl)?.authority
        session.navigationDelegate = BlockerNavigation(origin)
        session.open(runtime)
        view.setSession(session)
        val dialog = activity.controlsScreen(title, view, pauseBrowser = !popup) {
            view.releaseSession()
            session.close()
        }.first
        dialog.show()
        return session
    }

    private inner class BlockerNavigation(private val origin: String?) : GeckoSession.NavigationDelegate {
        override fun onLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest,
        ): GeckoResult<AllowOrDeny> {
            val uri = android.net.Uri.parse(request.uri)
            val internal = uri.scheme == "moz-extension" && uri.authority == origin
            if (!internal && request.hasUserGesture && uri.scheme == "https") {
                activity.openExtensionLink(request.uri)
            }
            return GeckoResult.fromValue(if (internal) AllowOrDeny.ALLOW else AllowOrDeny.DENY)
        }
    }

    private inner class BlockerTabDelegate : WebExtension.TabDelegate {
        override fun onOpenOptionsPage(extension: WebExtension) {
            showBlockerDashboard(false)
        }
    }
    override fun applyAppearance(theme: SidefeedTheme) {
        runtime.settings.setPreferredColorScheme(when (theme) {
            SidefeedTheme.LIGHT -> GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
            SidefeedTheme.DARK, SidefeedTheme.BLACK -> GeckoRuntimeSettings.COLOR_SCHEME_DARK
            SidefeedTheme.SYSTEM -> GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM
        })
    }
    override val adStatus: String
        get() = "uBlock Origin " + (blocker.extension?.metaData?.version ?: "1.77.4.10") + " · " +
            if (blocker.status == "on" && !blockerReady) "loading filters" else blocker.status
    override val startupMessage: String?
        get() = if (waiting.isNotEmpty()) "Preparing filters…" else null

    override fun configure(options: BrowserOptions) {
        if (settings?.let { it.revealNsfw != options.revealNsfw } == true) refreshPhotoPages = true
        settings = options
        if (options.revealNsfw || refreshPhotoPages || reveal.extension != null) reveal.configure(options.revealNsfw)
        runtime.settings.setFontSizeFactor(options.textSize / 100f)
        if (options.blockerInstalled) blocker.configure(options.hideAds)
        prompts.configure(options.hidePrompts)
        extras.configure(options.hideExtras)
        if (!postActionsRequested) startPostActions()
        extensionsChanged()
    }

    private fun extensionsChanged() {
        if (installingBlocker) return
        val options = settings ?: return
        val required = listOf(blocker to options.hideAds, prompts to options.hidePrompts, extras to options.hideExtras)
        if (required.any { (extension, enabled) -> enabled && extension.status == "unavailable" }) {
            finishWaiting("A filter couldn’t start")
        } else if ((!options.blockerInstalled || blocker.ready) && prompts.ready && (!options.revealNsfw || reveal.ready) && (!options.hideExtras || extras.ready) &&
            (!options.hideAds || blockerReady)) {
            if (waiting.isNotEmpty()) Log.i("SidefeedExtension", "Filters configured; allowing navigation")
            finishWaiting(null)
        }
    }

    override fun setBlockerInstalled(install: Boolean, done: (Boolean) -> Unit) {
        if (installingBlocker) { done(false); return }
        installingBlocker = install
        blocker.setInstalled(install) { success ->
            // Updating the preference and configuring filters happens inside this callback.
            done(success)
            installingBlocker = false
            if (install && !success) finishWaiting("Couldn’t install uBlock Origin")
            else extensionsChanged()
        }
    }

    private fun awaitFilteredNavigation(): GeckoResult<AllowOrDeny>? {
        if (!installingBlocker && (settings?.hideAds != true || blockerReady)) return null
        if (waiting.isEmpty() && pendingNavigations.isEmpty()) handler.postDelayed(deadline, 60_000)
        val result = GeckoResult<AllowOrDeny>()
        pendingNavigations.add(result)
        extensionsChanged()
        return result
    }

    override fun retryStartup() {
        if (settings?.hideAds == true && !blockerReady && blocker.restart()) return
        settings?.let(::configure)
    }

    private fun onStartupTimeout() {
        val now = SystemClock.elapsedRealtime()
        val progressAt = maxOf(lastBlockerProgress, blocker.enabledAt)
        if (!gaveBlockerGrace && settings?.hideAds == true && !blockerReady && progressAt > 0 &&
            now - progressAt < 25_000) {
            gaveBlockerGrace = true
            Log.i("SidefeedStartup", "uBlock is still initializing; allowing one startup grace period")
            handler.postDelayed(deadline, 25_000)
            return
        }
        if (!restartedOnTimeout && settings?.hideAds == true && !blockerReady && blocker.restart()) {
            restartedOnTimeout = true
            Log.w("SidefeedExtension", "Filter startup stalled; restarting uBlock in the background")
            handler.postDelayed(deadline, 45_000)
        } else finishWaiting("Filters are taking too long")
    }

    private fun finishWaiting(error: String?) {
        restartedOnTimeout = false
        gaveBlockerGrace = false
        handler.removeCallbacks(deadline)
        val pending = waiting.values.toList()
        val navigation = pendingNavigations.toList()
        waiting.clear()
        pendingNavigations.clear()
        navigation.forEach { it.complete(if (error == null) AllowOrDeny.ALLOW else AllowOrDeny.DENY) }
        pending.forEach { it(error) }
    }

    override fun create(events: PageEvents): BrowserPage = GeckoPage(activity, runtime, events,
        afterExtensions = { page, load ->
            if (waiting.isEmpty() && pendingNavigations.isEmpty()) handler.postDelayed(deadline, 60_000)
            waiting[page] = load
            extensionsChanged()
        },
        postActions = { postActions },
        awaitFilteredNavigation = ::awaitFilteredNavigation,
        cancelWaiting = { page ->
            waiting.remove(page)
            if (waiting.isEmpty() && pendingNavigations.isEmpty()) {
                handler.removeCallbacks(deadline)
                restartedOnTimeout = false
                gaveBlockerGrace = false
            }
        },
    ).also { page ->
        pages[page] = Unit
        blocker.extension?.let { page.session.webExtensionController.setActionDelegate(it, blockerActionDelegate) }
    }

    init {
        engines[this] = Unit
        blocker.onInstalled = { extension ->
            if (!activity.isDestroyed && !activity.isFinishing) {
                extension.setMessageDelegate(blockerMessages, "sidefeedStartup")
                extension.setActionDelegate(blockerActionDelegate)
                extension.setTabDelegate(BlockerTabDelegate())
            }
            pages.keys.toList().forEach { it.session.webExtensionController.setActionDelegate(extension, blockerActionDelegate) }
        }
        blocker.onDisabled = { blockerReady = false }
    }

    private fun startPostActions() {
        postActionsRequested = true
        runtime.webExtensionController.ensureBuiltIn(
            "resource://android/assets/post-actions/", "post-actions@sidefeed.local",
        ).accept({ installed ->
            postActions = installed
            if (installed != null) pages.keys.toList().forEach { it.bindPostActions(installed) }
            Log.i("SidefeedStartup", "Post actions initialized in " + (SystemClock.elapsedRealtime() - started) + " ms")
        }, { error ->
            Log.w("SidefeedStartup", "Post actions unavailable", error)
        })
    }

    // GeckoRuntime and its built-in extension background survive Activity recreation.
    private companion object {
        var sharedRuntime: GeckoRuntime? = null
        val engines = java.util.WeakHashMap<GeckoEngine, Unit>()

        fun createRuntime(activity: Activity): GeckoRuntime {
            val context = activity.applicationContext
            val settings = GeckoRuntimeSettings.Builder()
            // Start isolated content processes on demand instead of keeping spare processes resident.
            val config = java.io.File(context.cacheDir, "sidefeed-runtime.yaml")
            try {
                config.writeText("prefs:\n  dom.ipc.processPrelaunch.enabled: false\n")
                settings.configFilePath(config.absolutePath)
            } catch (error: java.io.IOException) {
                Log.w("SidefeedStartup", "Using default Gecko process policy", error)
            }
            return GeckoRuntime.create(context, settings.build())
        }

        var blockerReady = false
    }
}

private class BundledExtension(
    runtime: GeckoRuntime,
    private val path: String,
    private val id: String,
    private val changed: () -> Unit,
) {
    private val controller = runtime.webExtensionController
    private var desired = false
    private var updating = false
    var extension: WebExtension? = null
        private set
    private var enabled: Boolean? = null
    var status = "starting"
        private set
    var onInstalled: (WebExtension) -> Unit = {}
    var onDisabled: () -> Unit = {}
    var enabledAt = 0L
        private set
    val ready get() = !updating && (enabled == desired || status == "unavailable")

    fun configure(value: Boolean) {
        desired = value
        sync()
    }

    fun setInstalled(install: Boolean, done: (Boolean) -> Unit) {
        if (updating) { done(false); return }
        val installed = extension
        updating = true
        val failed: (Throwable?) -> Unit = { updating = false; done(false) }
        if (install) {
            controller.ensureBuiltIn("resource://android/assets/$path", id).accept({ result ->
                updating = false
                if (result != null) {
                    extension = result
                    enabled = result.metaData.enabled
                    onInstalled(result)
                }
                done(result != null)
            }, failed)
        } else if (installed != null) {
            controller.uninstall(installed).accept({
                updating = false
                extension = null
                enabled = null
                status = "removed"
                onDisabled()
                done(true)
            }, failed)
        } else {
            updating = false
            done(false)
        }
    }

    fun restart(): Boolean {
        val installed = extension ?: return false
        if (!desired || updating || enabled != true) return false
        updating = true
        status = "starting"
        controller.disable(installed, WebExtensionController.EnableSource.USER).accept({ disabled ->
            extension = disabled ?: installed
            enabled = false
            onDisabled()
            updating = false
            sync()
        }, ::fail)
        return true
    }

    private fun sync() {
        if (updating) return
        val installed = extension
        if (installed == null) {
            updating = true
            controller.ensureBuiltIn("resource://android/assets/$path", id).accept({ result ->
                extension = result
                updating = false
                if (result == null) fail(null) else {
                    onInstalled(result)
                    enabled = result.metaData.enabled
                    sync()
                }
            }, { error -> fail(error) })
            return
        }
        if (enabled == desired) {
            setStatus()
            return
        }
        updating = true
        val requested = desired
        val reason = WebExtensionController.EnableSource.USER
        val result = if (requested) controller.enable(installed, reason) else controller.disable(installed, reason)
        result.accept({ updated ->
            extension = updated ?: installed
            enabled = requested
            if (!requested) onDisabled()
            updating = false
            if (desired != requested) sync() else setStatus()
        }, { error -> fail(error) })
    }

    private fun setStatus() {
        if (enabled == true && status != "on") enabledAt = SystemClock.elapsedRealtime()
        status = if (enabled == true) "on" else "off"
        Log.i("SidefeedExtension", "$id $status")
        changed()
    }

    private fun fail(error: Throwable?) {
        updating = false
        status = "unavailable"
        Log.w("SidefeedExtension", "$id failed", error)
        changed()
    }
}

private class GeckoPage(
    private val activity: SidefeedActivity,
    private val runtime: GeckoRuntime,
    private val events: PageEvents,
    private val afterExtensions: (BrowserPage, (String?) -> Unit) -> Unit,
    private val postActions: () -> WebExtension?,
    private val awaitFilteredNavigation: () -> GeckoResult<AllowOrDeny>?,
    private val cancelWaiting: (BrowserPage) -> Unit,
) : BrowserPage {
    private val geckoView = GeckoView(activity)
    private val column = android.widget.LinearLayout(activity).apply {
        orientation = android.widget.LinearLayout.VERTICAL
        addView(geckoView, android.widget.LinearLayout.LayoutParams(-1, 0, 1f))
    }
    private var discussion: GeckoView? = null
    private var discussionClosed: GeckoResult<Any>? = null
    private var originalMedia: GeckoView? = null
    private var lookupSerial = 0
    val session = GeckoSession()
    override val view: View get() = column
    override var url = ""
        private set
    override var title = ""
        private set
    private var historyBack = false
    override val canBack: Boolean get() = discussion != null || historyBack
    override var canForward = false
        private set
    override var progress = 100
        private set
    override var failed = false
        private set
    override var failureMessage: String? = null
        private set
    override var desktop = false
        private set
    private var autoplay = false
    private var active = false
    private var closed = false
    private var requestId = 0
    private var latestState: GeckoSession.SessionState? = null
    private var manuallyStopped = false
    private var awaitingFilters = false
    private var awaitingPaint = false
    override var hasPaintedContent = false
        private set
    private var lastLinkMenu = 0L
    private val postMenuDelegate = object : WebExtension.MessageDelegate {
        override fun onMessage(app: String, message: Any, sender: WebExtension.MessageSender): GeckoResult<Any>? {
            if (app != "sidefeedPostActions" || sender.session !== session || !sender.isTopLevel ||
                sender.webExtension.id != "post-actions@sidefeed.local" || message !is String) return null
            val source = webUrl(sender.url)?.let(android.net.Uri::parse) ?: return null
            if (message == "waitForDiscussionClose") return discussionClosed
            val tagged = message.startsWith("taggedDiscussion:")
            val split = tagged || message.startsWith("discussion:")
            val target = webUrl(if (split) message.substringAfter(':') else message)?.let(android.net.Uri::parse) ?: return null
            if (!redditPostPath.matches(target.path.orEmpty()) ||
                !isReddit(source.toString()) || source.host != target.host || source.port != target.port) return null
            if (split) {
                if (closed || !active || awaitingFilters || failed || discussion != null) return null
                discussion = addPane(target.buildUpon().fragment("sidefeed-discussion").build().toString(), desktopThread = tagged)
                discussionClosed = GeckoResult()
                events.changed(this@GeckoPage)
            } else showLinkMenu(target.toString())
            return GeckoResult.fromValue(true)
        }
    }

    init {
        session.navigationDelegate = Navigation()
        session.progressDelegate = Progress()
        session.contentDelegate = Content()
        session.promptDelegate = Prompts()
        session.permissionDelegate = Permissions()
        session.scrollDelegate = object : GeckoSession.ScrollDelegate {
            override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) {
                events.scrolled(this@GeckoPage, scrollY)
            }
        }
        geckoView.setSession(session)
    }

    override fun load(url: String) = restore(url, null)

    override fun restore(url: String, state: String?) {
        val target = webUrl(url) ?: return
        this.url = target
        val requested = ++requestId
        manuallyStopped = false
        failed = false
        failureMessage = null
        progress = 3
        awaitingFilters = true
        if (active && !session.isOpen) session.open(runtime)
        afterExtensions(this) { error ->
            if (!closed && requestId == requested) {
                awaitingFilters = false
                if (error != null) {
                    failureMessage = error
                    failed = true
                    progress = 100
                    events.changed(this)
                    return@afterExtensions
                }
                if (!session.isOpen) session.open(runtime)
                postActions()?.let(::bindPostActions)
                active(active)
                val restored = state?.let { runCatching { GeckoSession.SessionState.fromString(it) }.getOrNull() }
                if (restored == null) session.loadUri(target) else session.restoreState(restored)
            }
        }
        events.changed(this)
    }
    override fun canFindOriginal(link: String): Boolean {
        val source = android.net.Uri.parse(url)
        val target = android.net.Uri.parse(link)
        return active && discussion == null && isReddit(url) && source.pathSegments.lastOrNull() == "search" &&
            source.host == target.host && redditPostPath.matches(target.path.orEmpty())
    }

    override fun findOriginal(link: String, report: (String) -> Unit) {
        if (!canFindOriginal(link)) return
        val id = android.net.Uri.parse(link).pathSegments.getOrNull(3) ?: return
        val pageUrl = url
        val ticket = ++lookupSerial
        report("Looking up original link…")
        Thread {
            val result = runCatching { OriginalMediaLookup.find(id) }
            activity.runOnUiThread {
                if (closed || ticket != lookupSerial || url != pageUrl || !canFindOriginal(link)) return@runOnUiThread
                val original = result.getOrNull()
                if (original == null) {
                    report(if (result.isFailure) "Lookup failed. Try again later." else "No supported original link found.")
                    return@runOnUiThread
                }
                geckoView.visibility = View.GONE
                originalMedia = addPane(original)
                discussion = addPane(android.net.Uri.parse(link).buildUpon().fragment("sidefeed-discussion").build().toString(), desktopThread = true)
                events.changed(this)
            }
        }.start()
    }

    private fun addPane(address: String, desktopThread: Boolean = false): GeckoView {
        val pane = GeckoView(activity)
        val reader = GeckoSession()
        if (desktopThread) {
            // Tagged posts need Reddit's desktop thread; ordinary replies use the feed's mobile layout.
            reader.settings.userAgentMode = GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
        }
        reader.permissionDelegate = Permissions()
        reader.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? {
                val target = webUrl(request.uri) ?: return GeckoResult.fromValue(AllowOrDeny.DENY)
                if (events.route(target, request.hasUserGesture && !request.isRedirect)) {
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                return awaitFilteredNavigation()
            }
            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                if (webUrl(uri) == null) return null
                val page = events.popup(null) as? GeckoPage ?: return null
                return GeckoResult.fromValue(page.session)
            }
        }
        reader.open(runtime)
        pane.setSession(reader)
        val weight = if (android.net.Uri.parse(address).fragment == "sidefeed-discussion") 1.55f else 1f
        column.addView(pane, android.widget.LinearLayout.LayoutParams(-1, 0, weight))
        reader.loadUri(address)
        return pane
    }

    private fun closeDiscussion() {
        lookupSerial++
        val pane = discussion ?: return
        discussion = null
        val readers = listOfNotNull(pane, originalMedia).mapNotNull { view ->
            val reader = view.session
            reader?.stop()
            reader?.setActive(false)
            column.removeView(view)
            view.releaseSession()
        }
        originalMedia = null
        geckoView.visibility = View.VISIBLE
        if (active && !closed && session.isOpen) {
            geckoView.requestFocus()
            session.setActive(true)
        }
        discussionClosed?.complete(true)
        discussionClosed = null
        // Let the feed reclaim input and the full viewport before disposing of the readers.
        Handler(Looper.getMainLooper()).post { readers.forEach { it.close() } }
    }
    override fun back() {
        if (discussion == null) session.goBack() else {
            closeDiscussion()
            events.changed(this)
        }
    }
    fun bindPostActions(extension: WebExtension) {
        if (!closed && session.isOpen) {
            session.webExtensionController.setMessageDelegate(extension, postMenuDelegate, "sidefeedPostActions")
        }
    }
    override fun forward() = session.goForward()
    override fun reload() {
        manuallyStopped = false
        if (session.isOpen && !awaitingFilters && failureMessage == null) session.reload() else load(url)
    }
    override fun stop() {
        requestId++
        cancelWaiting(this)
        manuallyStopped = true
        awaitingFilters = false
        if (session.isOpen) session.stop()
        progress = 100
        events.changed(this)
    }
    override fun snapshot(result: (Bitmap?) -> Unit) {
        if (!session.isOpen || !view.isAttachedToWindow || progress < 25) {
            result(null)
            return
        }
        geckoView.capturePixels().accept({ result(it) }, { result(null) })
    }
    override fun savedState(): String? = latestState?.toString()
    override fun active(visible: Boolean) {
        active = visible
        if (!visible) lookupSerial++
        originalMedia?.session?.setActive(visible)
        discussion?.session?.setActive(visible)
        if (session.isOpen) {
            session.setActive(visible)
            runtime.webExtensionController.setTabActive(session, visible)
        }
    }
    override fun configure(options: BrowserOptions) {
        autoplay = options.autoplay
    }
    override fun useDesktop(enabled: Boolean) {
        desktop = enabled
        session.settings.userAgentMode = if (enabled) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
            else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
        session.settings.viewportMode = if (enabled) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
            else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
    }
    override fun close() {
        if (closed) return
        closed = true
        closeDiscussion()
        cancelWaiting(this)
        geckoView.releaseSession()
        if (session.isOpen) session.close()
    }

    private inner class Navigation : GeckoSession.NavigationDelegate {
        override fun onLocationChange(
            session: GeckoSession,
            location: String?,
            permissions: List<GeckoSession.PermissionDelegate.ContentPermission>,
            hasUserGesture: Boolean,
        ) {
            webUrl(location)?.let { url = it }
            events.changed(this@GeckoPage)
        }
        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
            historyBack = canGoBack
            events.changed(this@GeckoPage)
        }
        override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
            this@GeckoPage.canForward = canGoForward
            events.changed(this@GeckoPage)
        }
        override fun onLoadRequest(
            session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest,
        ): GeckoResult<AllowOrDeny>? {
            val target = webUrl(request.uri)
            return if (target == null || events.route(target, request.hasUserGesture && !request.isRedirect))
                GeckoResult.fromValue(AllowOrDeny.DENY) else awaitFilteredNavigation()
        }
        override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
            if (webUrl(uri) == null) return null
            val page = events.popup(null) as? GeckoPage ?: return null
            return GeckoResult.fromValue(page.session)
        }
    }

    private inner class Progress : GeckoSession.ProgressDelegate {
        override fun onPageStart(session: GeckoSession, url: String) {
            if (awaitingFilters || webUrl(url) == null) return
            closeDiscussion()
            awaitingPaint = true
            failed = false
            progress = 5
            events.changed(this@GeckoPage)
        }
        override fun onProgressChange(session: GeckoSession, value: Int) {
            if (awaitingFilters) return
            progress = value
            events.changed(this@GeckoPage)
        }
        override fun onPageStop(session: GeckoSession, success: Boolean) {
            if (awaitingFilters) return
            failed = !success && !manuallyStopped
            progress = 100
            events.changed(this@GeckoPage)
        }
        override fun onSessionStateChange(session: GeckoSession, sessionState: GeckoSession.SessionState) {
            latestState = sessionState
        }
    }

    private fun showLinkMenu(link: String) {
        val now = SystemClock.elapsedRealtime()
        if (!active || closed || now - lastLinkMenu < 300) return
        lastLinkMenu = now
        events.linkMenu(this, link)
    }

    private val redditPostPath = Regex("/r/[^/]+/comments/[a-zA-Z0-9]+(?:/.*)?")

    private inner class Content : GeckoSession.ContentDelegate {
        override fun onFirstContentfulPaint(session: GeckoSession) {
            if (!awaitingPaint || awaitingFilters) return
            awaitingPaint = false
            hasPaintedContent = true
            if (active) Log.i("SidefeedStartup", "Active page first contentful paint")
            events.changed(this@GeckoPage)
        }
        override fun onTitleChange(session: GeckoSession, title: String?) {
            this@GeckoPage.title = title.orEmpty()
        }
        override fun onContextMenu(
            session: GeckoSession, screenX: Int, screenY: Int, element: GeckoSession.ContentDelegate.ContextElement,
        ) {
            val link = webUrl(element.linkUri) ?: webUrl(element.srcUri) ?: return
            if (isReddit(url) && postActions() != null) {
                activity.window.decorView.postDelayed({ showLinkMenu(link) }, 120)
            } else showLinkMenu(link)
        }
        override fun onFullScreen(session: GeckoSession, fullscreen: Boolean) {
            discussion?.visibility = if (fullscreen) View.GONE else View.VISIBLE
            if (active) activity.browserFullscreen(fullscreen, session::exitFullScreen)
        }
        override fun onCloseRequest(session: GeckoSession) = events.closePopup(this@GeckoPage)
        override fun onCrash(session: GeckoSession) = events.closePopup(this@GeckoPage)
        override fun onKill(session: GeckoSession) = events.closePopup(this@GeckoPage)
    }

    private inner class Prompts : GeckoSession.PromptDelegate {
        override fun onFilePrompt(
            session: GeckoSession, prompt: GeckoSession.PromptDelegate.FilePrompt,
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
            val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            events.pickFiles(prompt.mimeTypes ?: emptyArray(),
                prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE) { files ->
                result.complete(when {
                    files.isEmpty() -> prompt.dismiss()
                    prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE ->
                        prompt.confirm(activity, files)
                    else -> prompt.confirm(activity, files.first())
                })
            }
            return result
        }
    }

    private inner class Permissions : GeckoSession.PermissionDelegate {
        override fun onContentPermissionRequest(
            session: GeckoSession, permission: GeckoSession.PermissionDelegate.ContentPermission,
        ): GeckoResult<Int> {
            val media = permission.permission == GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE ||
                permission.permission == GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE
            return GeckoResult.fromValue(
                if (media && autoplay) GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                else GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY,
            )
        }
    }
}
