package app.taplock.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import app.taplock.R
import app.taplock.core.Actions
import app.taplock.core.AppCatalog
import app.taplock.core.Engine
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
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onDestroy() {
        running = false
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
        if (pkg == packageName) return
        val data = Repository.state.value
        if (data.sessions.isEmpty()) return
        val now = System.currentTimeMillis()

        if (Engine.strictActive(data) && isGuardedSystemScreen(pkg) && windowMentionsTapLock()) {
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
            block(pkg, hit.profile.id, null)
            return
        }
        val urlBars = BROWSER_URL_BARS[pkg] ?: return
        val host = readBrowserUrl(urlBars) ?: return
        val domainHit = Engine.domainHit(data, host, pkg, now) ?: return
        block(pkg, domainHit.profile.id, Engine.normalizeDomain(host))
    }

    private fun block(pkg: String, profileId: String, domain: String?) {
        val now = System.currentTimeMillis()
        if (pkg == lastBlockPkg && now - lastBlockAt < 1000) return
        lastBlockPkg = pkg
        lastBlockAt = now
        performGlobalAction(GLOBAL_ACTION_HOME)
        startActivity(BlockActivity.intent(this, pkg, profileId, domain))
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

    private fun isGuardedSystemScreen(pkg: String) =
        pkg == "com.android.settings" || pkg.endsWith(".settings") || pkg.contains("packageinstaller") ||
            pkg == "com.miui.securitycenter" || pkg.contains("permissioncontroller")

    /** Overlays that shouldn't count as "the app in front" (keyboards, system UI). */
    private fun isTransient(pkg: String) =
        pkg == "com.android.systemui" || pkg in AppCatalog.keyboards(this)

    companion object {
        private const val TICK_MS = 2_000L
        private const val CONTENT_THROTTLE_MS = 700L

        @Volatile
        var running = false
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
