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
 */
class ScreenWatcherService : AccessibilityService() {

    private var lastScanAt = 0L
    private var pendingValue: Double? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        Notifier.ensureChannel(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        val prefs = Prefs(this)
        val keyword = prefs.packageKeyword
        if (!pkg.contains(keyword, ignoreCase = true)) return

        val now = SystemClock.elapsedRealtime()
        if (now - lastScanAt < SCAN_INTERVAL_MS) return
        lastScanAt = now

        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString()?.contains(keyword, ignoreCase = true) != true) return

        val candidates = ArrayList<BalanceParser.Candidate>()
        collect(root, candidates, 0, intArrayOf(0))
        prefs.lastCandidates = candidates.sortedBy { it.top }.take(6)
            .joinToString("\n") { "${it.raw}  (ارتفاع ${it.top})" }

        val screenHeight = resources.displayMetrics.heightPixels
        val picked = BalanceParser.pickBalance(candidates, screenHeight, prefs.topRegionFraction) ?: return

        // Same value twice in a row = stable reading (skips counting animations).
        if (pendingValue != picked.value) {
            pendingValue = picked.value
            return
        }
        onStableBalance(prefs, picked.value)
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

    private fun collect(
        node: AccessibilityNodeInfo?,
        out: MutableList<BalanceParser.Candidate>,
        depth: Int,
        count: IntArray,
    ) {
        if (node == null || depth > MAX_DEPTH || count[0] > MAX_NODES) return
        count[0]++
        val rect = Rect()
        for (text in listOf(node.text, node.contentDescription)) {
            val value = BalanceParser.parseMoney(text) ?: continue
            node.getBoundsInScreen(rect)
            out.add(BalanceParser.Candidate(value, rect.top, rect.left, text.toString().trim()))
            break
        }
        for (i in 0 until node.childCount) {
            collect(node.getChild(i), out, depth + 1, count)
        }
    }

    override fun onInterrupt() = Unit

    companion object {
        private const val SCAN_INTERVAL_MS = 700L
        private const val MAX_DEPTH = 60
        private const val MAX_NODES = 4000

        fun money(v: Double): String = String.format(Locale.US, "%.2f$", v)
    }
}
