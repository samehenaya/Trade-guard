package com.tradeguard.app.watcher

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.tradeguard.app.core.Prefs
import com.tradeguard.app.profit.Notifier
import com.tradeguard.app.profit.ProfitLogic
import java.util.Locale

/**
 * Read-only Screen Watcher. It reads text from the Quotex screen and never clicks, types or trades.
 * Feature 1: profit-target alert. Later features (glass layer, rating bar) will hook in here.
 *
 * How it finds Quotex:
 *  - a package the user marked as Quotex in the app, or
 *  - a package whose name contains a keyword (quotex, qxbroker, ...), or
 *  - an app that shows a keyword on screen (the first time; then it is remembered),
 *  - a browser, only while its screen shows a keyword (web version / web app).
 */
class ScreenWatcherService : AccessibilityService() {

    private var lastScanAt = 0L
    private var pendingValue: Double? = null
    private val probed = HashSet<String>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        Notifier.ensureChannel(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg == packageName || pkg in IGNORED) return
        val prefs = Prefs(this)
        val keywords = prefs.keywords

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            rememberRecent(prefs, pkg, event)
        }

        val isBrowser = isBrowser(pkg)
        var watched = pkg in prefs.watchedPackages || keywords.any { pkg.lowercase().contains(it) }

        val now = SystemClock.elapsedRealtime()
        if (!watched && !isBrowser) {
            // One-time probe of a newly opened app: does it show "Quotex" on screen?
            if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || pkg in probed) return
            probed.add(pkg)
            val root = rootInActiveWindow ?: return
            if (root.packageName?.toString() != pkg) return
            if (!treeMentions(root, keywords)) return
            prefs.watchedPackages = prefs.watchedPackages + pkg
            watched = true
        }

        if (now - lastScanAt < SCAN_INTERVAL_MS) return
        lastScanAt = now

        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != pkg) return

        val scan = Scan()
        collect(root, scan, 0)
        if (isBrowser && !watched && !scan.mentionsKeyword(keywords)) return

        val screenHeight = resources.displayMetrics.heightPixels
        val topLimit = (screenHeight * prefs.topRegionFraction).toInt()
        prefs.lastDiagnostics = buildString {
            append("التطبيق: ").append(pkg).append('\n')
            append("عدد العناصر: ").append(scan.nodes).append("، فيها نص: ").append(scan.texts.size).append('\n')
            val topTexts = scan.texts.filter { it.second in 0..topLimit }.take(10).map { it.first.take(24) }
            append("نصوص فوق الشاشة: ").append(if (topTexts.isEmpty()) "ولا شي" else topTexts.joinToString(" | "))
        }
        prefs.lastCandidates = scan.candidates.sortedBy { it.top }.take(6)
            .joinToString("\n") { "${it.raw}  (ارتفاع ${it.top})" }

        val picked = BalanceParser.pickBalance(scan.candidates, screenHeight, prefs.topRegionFraction) ?: return

        // Same value twice in a row = stable reading (skips counting animations).
        if (pendingValue != picked.value) {
            pendingValue = picked.value
            return
        }
        onStableBalance(prefs, picked.value)
    }

    private fun rememberRecent(prefs: Prefs, pkg: String, event: AccessibilityEvent) {
        val label = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            event.text.firstOrNull()?.toString() ?: pkg
        }
        val lines = prefs.recentApps.lines().filter { it.isNotBlank() && !it.startsWith("$pkg|") }
        prefs.recentApps = (listOf("$pkg|${label.replace('|', ' ').take(40)}") + lines).take(6).joinToString("\n")
    }

    private fun onStableBalance(prefs: Prefs, balance: Double) {
        val previous = prefs.lastBalance
        prefs.lastBalance = balance
        prefs.lastSeenAt = System.currentTimeMillis()
        if (!prefs.sessionActive) return
        if (balance == previous && !prefs.baseline.isNaN()) return

        when (val d = ProfitLogic.evaluate(
            baseline = prefs.baseline,
            previous = previous,
            balance = balance,
            target = prefs.profitTarget,
            alreadyAlerted = prefs.alerted,
            jumpResetFraction = prefs.jumpResetFraction,
        )) {
            is ProfitLogic.Decision.SetBaseline -> {
                prefs.baseline = d.baseline
                prefs.alerted = false
            }
            is ProfitLogic.Decision.ResetOnJump -> {
                prefs.baseline = d.to
                prefs.alerted = false
                Notifier.show(
                    this, "الرصيد تغيّر فجأة",
                    "الرصيد صار ${money(d.to)} بدل ${money(d.from)}. يمكن بدّلت الحساب. بلّشت جلسة جديدة من هون.",
                )
            }
            is ProfitLogic.Decision.TargetReached -> {
                prefs.alerted = true
                Notifier.show(
                    this, "وصلت الهدف! وقّف هون",
                    "ربحك بهالجلسة ${money(d.profit)} (الهدف ${money(prefs.profitTarget)}). سكّر التداول وارتاح.",
                )
            }
            ProfitLogic.Decision.Nothing -> Unit
        }
    }

    private class Scan {
        var nodes = 0
        val texts = ArrayList<Pair<String, Int>>()
        val candidates = ArrayList<BalanceParser.Candidate>()
        fun mentionsKeyword(keywords: List<String>) =
            texts.any { (t, _) -> keywords.any { t.lowercase().contains(it) } }
    }

    private fun collect(node: AccessibilityNodeInfo?, scan: Scan, depth: Int) {
        if (node == null || depth > MAX_DEPTH || scan.nodes > MAX_NODES) return
        scan.nodes++
        val rect = Rect()
        var top = -1
        for (text in listOf(node.text, node.contentDescription, node.viewIdResourceName)) {
            if (text.isNullOrBlank()) continue
            if (top < 0) { node.getBoundsInScreen(rect); top = rect.top }
            val s = text.toString().trim()
            scan.texts.add(s to top)
            val money = BalanceParser.parseMoney(s)
            val plain = if (money == null) BalanceParser.parsePlain(s) else null
            val value = money ?: plain ?: continue
            scan.candidates.add(BalanceParser.Candidate(value, top, rect.left, s, hasCurrency = money != null))
        }
        for (i in 0 until node.childCount) collect(node.getChild(i), scan, depth + 1)
    }

    private fun treeMentions(root: AccessibilityNodeInfo, keywords: List<String>): Boolean {
        val scan = Scan()
        collect(root, scan, 0)
        return scan.mentionsKeyword(keywords)
    }

    override fun onInterrupt() = Unit

    companion object {
        private const val SCAN_INTERVAL_MS = 700L
        private const val MAX_DEPTH = 80
        private const val MAX_NODES = 5000

        private val IGNORED = setOf("com.android.systemui", "android", "com.miui.home", "com.google.android.inputmethod.latin")

        val BROWSERS = setOf(
            "com.android.chrome", "com.chrome.beta", "com.mi.globalbrowser", "com.android.browser",
            "com.sec.android.app.sbrowser", "org.mozilla.firefox", "com.opera.browser", "com.opera.mini.native",
            "com.brave.browser", "com.microsoft.emmx", "com.UCMobile.intl", "com.google.android.webview",
        )

        /** Browsers, and web apps installed from Chrome ("Add to Home screen" / WebAPK). */
        fun isBrowser(pkg: String) = pkg in BROWSERS || pkg.startsWith("org.chromium.webapk")

        fun money(v: Double): String = String.format(Locale.US, "%.2f$", v)
    }
}
