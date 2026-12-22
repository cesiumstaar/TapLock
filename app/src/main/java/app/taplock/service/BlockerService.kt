package app.taplock.service

import android.accessibilityservice.AccessibilityService
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import app.taplock.R
import app.taplock.core.Actions
import app.taplock.core.AppCatalog
import app.taplock.core.Engine
import app.taplock.core.StrictGuard
import app.taplock.core.Urges
import app.taplock.data.Repository
import app.taplock.ui.BlockActivity

/**
 * Watches which app is in the foreground (via Android's Accessibility API) and covers
 * blocked apps / websites with [BlockActivity]. It reads no text except browser address
 * bars (for website blocking) and, in strict mode, system settings screens that mention TapLock.
 */
class BlockerService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var currentPkg: String? = null
    private var lastBlockPkg: String? = null
    private var lastBlockAt = 0L
    private var lastContentCheck = 0L
    private var lastGrantedReturn = 0L
    private var redirectPkg: String? = null
    private var redirectUntil = 0L

    /** Class of the settings screen in front (dialogs keep the screen under them); see [StrictGuard]. */
    private var settingsScreen: String? = null

    /**
     * What was in front at the last check: a package, or "web:<domain>" in a browser. A block only
     * counts as an urge when the user switched or navigated to the target, not when something
     * they were already allowed into (a break, a temporary open) ran out or a schedule started.
     */
    private var lastTarget: String? = null

    private val ticker = object : Runnable {
        override fun run() {
            onTick()
            handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Repository.init(applicationContext)
        running = true
        instance = this
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onDestroy() {
        running = false
        if (instance === this) instance = null
        handler.removeCallbacks(ticker)
        super.onDestroy()
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val pkg = event.packageName?.toString() ?: return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                if (isTransient(pkg)) return
                if (!isGuardedSystemScreen(pkg)) {
                    settingsScreen = null
                } else {
                    // Only a real activity changes the screen; dialogs and pane changes keep it.
                    val cls = event.className?.toString()
                    if (cls != null && isActivity(pkg, cls)) settingsScreen = cls
                    Log.d(TAG, "Settings window $cls (screen: $settingsScreen)")
                }
                currentPkg = pkg
                evaluate(pkg)
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                if (pkg != currentPkg) return
                if (pkg !in BROWSER_URL_BARS && !isGuardedSystemScreen(pkg)) return
                val now = System.currentTimeMillis()
                if (now - lastContentCheck < CONTENT_THROTTLE_MS) return
                lastContentCheck = now
                evaluate(pkg)
            }
        }
    }

    private fun onTick() {
        Actions.tick()
        val data = Repository.state.value
        Notifications.sync(this, data)
        if (data.sessions.isEmpty()) return
        checkPrivateTabs()
        // Re-check the foreground app so breaks / temporary opens that run out take effect
        // even if the user never switches apps.
        val pkg = try {
            rootInActiveWindow?.packageName?.toString()
        } catch (_: Exception) {
            null
        } ?: currentPkg ?: return
        if (!isTransient(pkg)) currentPkg = pkg
        evaluate(pkg)
    }

    private fun evaluate(pkg: String) {
        if (pkg == packageName) {
            lastTarget = pkg
            return
        }
        val data = Repository.state.value
        if (data.sessions.isEmpty()) {
            if (!isTransient(pkg)) lastTarget = pkg
            return
        }
        val now = System.currentTimeMillis()

        if (Engine.strictActive(data) && isGuardedSystemScreen(pkg) && windowMentionsTapLock()) {
            val verdict = StrictGuard.verdict(
                settingsScreen,
                notificationAccessOn = PrivateTabsListener.isEnabled(this),
                justGranted = now - PrivateTabsListener.connectedAt < JUST_GRANTED_MS,
                justOpenedAccessPage = now - PrivateTabsListener.openedSettingsAt < JUST_OPENED_MS,
            )
            if (verdict != StrictGuard.Verdict.GUARD) Log.d(TAG, "Strict mode lets $settingsScreen through: $verdict")
            if (verdict == StrictGuard.Verdict.ALLOW) return
            if (verdict == StrictGuard.Verdict.GRANTED) {
                if (now - lastGrantedReturn > JUST_GRANTED_MS) {
                    lastGrantedReturn = now
                    Toast.makeText(this, R.string.notification_access_granted_toast, Toast.LENGTH_SHORT).show()
                    // The page was opened on top of TapLock, so Back lands there.
                    performGlobalAction(GLOBAL_ACTION_BACK)
                }
                return
            }
            Log.d(TAG, "Strict mode guards settings screen $settingsScreen")
            performGlobalAction(GLOBAL_ACTION_BACK)
            performGlobalAction(GLOBAL_ACTION_HOME)
            if (now - lastBlockAt > 1500) {
                Toast.makeText(this, R.string.strict_blocked_toast, Toast.LENGTH_SHORT).show()
            }
            lastBlockAt = now
            return
        }

        val hit = Engine.blockingHit(data, pkg, now, AppCatalog.essentials(this))
        if (hit != null) {
            noteBlocked(hit.profile.id, pkg, pkg)
            block(pkg, hit.profile.id, null)
            return
        }
        val urlBars = BROWSER_URL_BARS[pkg] ?: return noteAllowed(pkg)
        if (pkg == redirectPkg && now < redirectUntil) return // already redirecting this tab
        if (Engine.privateBrowsingHit(data, pkg, now) != null && showsPrivateTab(pkg)) {
            handlePrivateTabs(pkg, onScreen = true)
            return
        }
        val host = readBrowserUrl(urlBars) ?: return noteAllowed(pkg)
        val domainHit = Engine.domainHit(data, host, pkg, now)
            ?: return noteAllowed(Engine.normalizeDomain(host)?.let(Urges::webTarget) ?: pkg)
        val domain = domainHit.domain ?: Engine.normalizeDomain(host)
        noteBlocked(domainHit.profile.id, domain?.let(Urges::webTarget) ?: pkg, pkg)
        if (!redirectBlockedTab(pkg, urlBars, domainHit.profile.id, domain)) {
            block(pkg, domainHit.profile.id, domain)
        }
    }

    /**
     * Sends the current tab from the blocked page to the browser's new tab page (or a blank page
     * where there's no typeable new-tab address) by typing into the address bar, so the browser
     * stays usable (apps can't close a browser tab directly). Then shows the block screen on top
     * of the browser. Returns false if this browser/Android version can't be driven this way, in
     * which case the caller falls back to leaving the browser.
     */
    private fun redirectBlockedTab(pkg: String, urlBars: List<String>, profileId: String, domain: String?): Boolean {
        if (Build.VERSION.SDK_INT < 30) return false // ACTION_IME_ENTER needs Android 11
        val root = try {
            rootInActiveWindow
        } catch (_: Exception) {
            null
        } ?: return false
        val bar = urlBars.firstNotNullOfOrNull { id ->
            try {
                root.findAccessibilityNodeInfosByViewId(id).firstOrNull()
            } catch (_: Exception) {
                null
            }
        } ?: return false
        redirectPkg = pkg
        redirectUntil = System.currentTimeMillis() + REDIRECT_WINDOW_MS
        if (!bar.isFocused && !bar.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            bar.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        }
        // The address bar turns into an editable field after the click; give it a moment.
        handler.postDelayed({ finishRedirectingTab(pkg, profileId, domain) }, 350)
        return true
    }

    private fun finishRedirectingTab(pkg: String, profileId: String, domain: String?) {
        var done = false
        if (Build.VERSION.SDK_INT >= 30) {
            done = try {
                val field = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                    ?.takeIf { it.isEditable && it.packageName?.toString() == pkg }
                val text = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, newTabUrl(pkg))
                }
                field != null &&
                    field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, text) &&
                    field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't redirect tab in $pkg", e)
                false
            }
        }
        Log.d(TAG, "Redirect blocked tab in $pkg ($domain): ${if (done) "ok" else "failed, leaving browser"}")
        if (done) {
            handler.postDelayed({
                showBlockScreen(BlockActivity.intent(this, pkg, profileId, domain, returnToApp = true))
            }, 250)
        } else {
            redirectUntil = 0
            block(pkg, profileId, domain)
        }
    }

    private fun noteAllowed(target: String) {
        if (!isTransient(target)) lastTarget = target // the shade or a keyboard doesn't count as switching
    }

    /** A blocked attempt on [target] in [pkg]: counts an urge and says so, once per attempt. */
    private fun noteBlocked(profileId: String, target: String, pkg: String) {
        if (target != lastTarget) {
            Actions.recordUrge(profileId, target)
            Notifications.blocked(this, Repository.state.value, profileId, pkg, target)
        }
        lastTarget = target
    }

    private fun block(pkg: String, profileId: String, domain: String?, privateTabs: Boolean = false) {
        val now = System.currentTimeMillis()
        if (pkg == lastBlockPkg && now - lastBlockAt < 1000) return
        lastBlockPkg = pkg
        lastBlockAt = now
        // Cover the app right away (no trip through the home screen, which looked like a crash).
        val intent = BlockActivity.intent(this, pkg, profileId, domain, privateTabs = privateTabs)
        val startedAt = SystemClock.uptimeMillis()
        showBlockScreen(intent)
        // If the phone refused to open the block screen over the app, leave the app and try again.
        handler.postDelayed({
            if (BlockActivity.resumedAt < startedAt && currentPkg == pkg) {
                Log.d(TAG, "Block screen didn't open over $pkg; going home first")
                performGlobalAction(GLOBAL_ACTION_HOME)
                showBlockScreen(intent)
            }
        }, BLOCK_SCREEN_CHECK_MS)
    }

    /** Opens the block screen with a quick fade, so it reads as TapLock stepping in. */
    private fun showBlockScreen(intent: Intent) {
        val fade = ActivityOptions.makeCustomAnimation(this, android.R.anim.fade_in, android.R.anim.fade_out)
        try {
            startActivity(intent, fade.toBundle())
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't open the block screen", e)
        }
    }

    // ---------------------------------------------------------------- private tabs

    private val privateClosedAt = HashMap<String, Long>()

    /** Called by [PrivateTabsListener] when a browser posts its "close private tabs" notification. */
    fun onPrivateTabs(pkg: String) {
        handler.post { handlePrivateTabs(pkg, onScreen = false) }
    }

    /** Closes private tabs that are open while a profile blocks them (e.g. it just started). */
    fun checkPrivateTabs() {
        handler.post {
            val data = Repository.state.value
            if (data.sessions.isEmpty()) return@post
            PrivateTabsListener.browsersWithPrivateTabs().forEach { handlePrivateTabs(it, onScreen = false) }
        }
    }

    /**
     * Private tabs are open in [pkg] ([onScreen]: one is in front right now). If a profile blocks
     * private browsing, presses the browser's "close private tabs" notification; if the user was
     * in the browser, counts an urge and shows the block screen.
     */
    private fun handlePrivateTabs(pkg: String, onScreen: Boolean) {
        val data = Repository.state.value
        val now = System.currentTimeMillis()
        val hit = Engine.privateBrowsingHit(data, pkg, now) ?: return
        if (now - (privateClosedAt[pkg] ?: 0L) < PRIVATE_RETRY_MS) return
        val closed = PrivateTabsListener.closePrivateTabs(pkg)
        if (closed) privateClosedAt[pkg] = now
        val inFront = onScreen || currentPkg == pkg
        Log.d(TAG, "Private tabs in $pkg (in front: $inFront, closed: $closed)")
        if (!inFront) {
            // Closed in the background (e.g. a profile just started): still say what happened.
            if (closed) Notifications.blocked(this, data, hit.profile.id, pkg, Urges.PRIVATE_TARGET)
            return
        }
        if (!closed && !onScreen) return
        noteBlocked(hit.profile.id, Urges.PRIVATE_TARGET, pkg)
        if (closed) {
            handler.postDelayed({
                showBlockScreen(BlockActivity.intent(this, pkg, hit.profile.id, null, returnToApp = true, privateTabs = true))
            }, 500)
        } else {
            block(pkg, hit.profile.id, null, privateTabs = true)
        }
    }

    /** Whether a private / incognito new-tab page (Chromium) or private tab counter (Firefox) is showing. */
    private fun showsPrivateTab(pkg: String): Boolean {
        val root = try {
            rootInActiveWindow
        } catch (_: Exception) {
            null
        } ?: return false
        return try {
            listOf("new_tab_incognito_container", "new_tab_incognito_icon").any { id ->
                root.findAccessibilityNodeInfosByViewId("$pkg:id/$id").isNotEmpty()
            } || root.findAccessibilityNodeInfosByText("Private Tabs Open").any {
                it.contentDescription?.toString()?.startsWith("Private Tabs Open") == true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun readBrowserUrl(viewIds: List<String>): String? {
        val root = try {
            rootInActiveWindow
        } catch (_: Exception) {
            null
        } ?: return null
        for (id in viewIds) {
            val nodes = try {
                root.findAccessibilityNodeInfosByViewId(id)
            } catch (_: Exception) {
                emptyList()
            }
            val text = nodes.firstNotNullOfOrNull { it.text?.toString()?.takeIf { t -> t.isNotBlank() } }
            if (text != null) return text
        }
        return null
    }

    private fun windowMentionsTapLock(): Boolean {
        val root = try {
            rootInActiveWindow
        } catch (_: Exception) {
            null
        } ?: return false
        val name = getString(R.string.app_name)
        var visited = 0
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        while (stack.isNotEmpty() && visited < 600) {
            val node = stack.removeLast()
            visited++
            val text = node.text?.toString().orEmpty()
            val desc = node.contentDescription?.toString().orEmpty()
            if (text.contains(name, ignoreCase = true) || desc.contains(name, ignoreCase = true)) return true
            for (i in 0 until node.childCount) node.getChild(i)?.let { stack.addLast(it) }
        }
        return false
    }

    private val activityClasses = HashMap<String, Boolean>()

    /** Whether [cls] is an activity of [pkg] (window events also name dialogs and views). */
    private fun isActivity(pkg: String, cls: String): Boolean = activityClasses.getOrPut("$pkg/$cls") {
        try {
            packageManager.getActivityInfo(ComponentName(pkg, cls), 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            // Packages TapLock can't see (e.g. the permission pop-up's) fall back to the name.
            cls.endsWith("Activity") && !cls.startsWith("android.")
        }
    }

    private fun isGuardedSystemScreen(pkg: String) =
        pkg == "com.android.settings" || pkg.endsWith(".settings") || pkg.contains("packageinstaller") ||
            pkg == "com.miui.securitycenter" || pkg.contains("permissioncontroller")

    /** Overlays that shouldn't count as "the app in front" (keyboards, system UI). */
    private fun isTransient(pkg: String) =
        pkg == "com.android.systemui" || pkg in AppCatalog.keyboards(this)

    companion object {
        private const val TAG = "TapLockBlocker"
        private const val TICK_MS = 2_000L
        private const val CONTENT_THROTTLE_MS = 700L
        private const val REDIRECT_WINDOW_MS = 2_500L
        private const val BLANK_PAGE = "about:blank"
        private const val PRIVATE_RETRY_MS = 3_000L
        private const val BLOCK_SCREEN_CHECK_MS = 800L
        private const val JUST_GRANTED_MS = 15_000L
        private const val JUST_OPENED_MS = 5_000L

        /** Chromium-based browsers open their native new tab page for chrome://newtab. */
        private val CHROMIUM_BROWSERS = setOf(
            "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.brave.browser",
            "com.microsoft.emmx", "com.vivaldi.browser", "com.kiwibrowser.browser",
        )

        /** What to load in a blocked tab: the new tab page where the browser has a typeable one. */
        fun newTabUrl(pkg: String) = if (pkg in CHROMIUM_BROWSERS) "chrome://newtab" else BLANK_PAGE

        @Volatile
        var running = false
            private set

        @Volatile
        var instance: BlockerService? = null
            private set

        /** Address-bar view ids of popular browsers, for website blocking. */
        val BROWSER_URL_BARS: Map<String, List<String>> = mapOf(
            "com.android.chrome" to listOf("com.android.chrome:id/url_bar"),
            "com.chrome.beta" to listOf("com.chrome.beta:id/url_bar"),
            "com.chrome.dev" to listOf("com.chrome.dev:id/url_bar"),
            "com.brave.browser" to listOf("com.brave.browser:id/url_bar"),
            "com.microsoft.emmx" to listOf("com.microsoft.emmx:id/url_bar"),
            "com.vivaldi.browser" to listOf("com.vivaldi.browser:id/url_bar"),
            "com.kiwibrowser.browser" to listOf("com.kiwibrowser.browser:id/url_bar"),
            "com.opera.browser" to listOf("com.opera.browser:id/url_field"),
            "org.mozilla.firefox" to listOf(
                "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
                "org.mozilla.firefox:id/url_bar_title",
            ),
            "com.sec.android.app.sbrowser" to listOf("com.sec.android.app.sbrowser:id/location_bar_edit_text"),
            "com.duckduckgo.mobile.android" to listOf("com.duckduckgo.mobile.android:id/omnibarTextInput"),
        )

        fun isEnabled(context: Context): Boolean {
            val expected = ComponentName(context, BlockerService::class.java)
            val enabled = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ) ?: return false
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == expected }
        }

        fun openSettings(context: Context) {
            context.startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
