package com.tradeguard.app.watcher

import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.tradeguard.app.core.Prefs
import com.tradeguard.app.guard.TradeScreen
import com.tradeguard.app.scan.IndicatorSpec
import com.tradeguard.app.scan.PairList
import com.tradeguard.app.ui.L

/**
 * "Set burst indicators": puts the indicators from Setup on the Quotex chart, the way Sameh does it
 * by hand: "..." -> Indicators button (left column, under the timeframe) -> (Delete all) -> tap the
 * name -> set each number with − / + -> Ok. Chart settings only: never Buy/Sell, stake or timer.
 */
class IndicatorSetup(private val svc: ScreenWatcherService) {

    private val handler = Handler(Looper.getMainLooper())
    @Volatile var active = false
        private set
    private var list: List<IndicatorSpec.Indicator> = emptyList()
    private var idx = 0
    private var waitSince = 0L
    private var deleted = false
    private var tries = 0
    private var scrolls = 0
    private var paramIdx = 0
    private var log = StringBuilder()

    private fun prefs() = Prefs(svc)
    private fun now() = SystemClock.elapsedRealtime()
    private fun note(s: String) { log.append(s).append('\n') }
    private fun dm() = svc.resources.displayMetrics

    fun start() {
        if (active) return
        if (svc.scanner.active) svc.scanner.stop("")
        list = IndicatorSpec.parse(prefs().indicatorSpec)
        if (list.isEmpty()) { done(L.t("ما في مؤشرات بالضبط", "No indicators in Setup"), false); return }
        active = true
        idx = 0; deleted = !prefs().indicatorDeleteFirst; tries = 0; scrolls = 0; paramIdx = 0; menuStage = 0; backs = 0; okTries = 0
        log = StringBuilder()
        status(L.t("افتح كوتكس على صفحة التداول…", "Open Quotex on the trade page…"))
        waitSince = now()
        step(::waitQuotex, 600)
    }

    fun stop(why: String) { if (active) done(why, false) }

    private fun done(text: String, ok: Boolean) {
        active = false
        handler.removeCallbacksAndMessages(null)
        prefs().indicatorLog = log.toString().takeLast(3000)
        svc.overlayTask(null) {}
        if (text.isNotEmpty()) {
            val last = if (ok) "" else log.lines().lastOrNull { it.isNotBlank() }?.take(500) ?: ""
            svc.overlayScanFound(text + if (last.isNotEmpty()) "\n" + last else "")
        }
    }

    private fun status(t: String) { if (active) svc.overlayTask(t) { stop(L.t("وقّفت ضبط المؤشرات", "You stopped the indicator setup")) } }

    private fun step(next: () -> Unit, delayMs: Long) {
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            if (!active) return@postDelayed
            try {
                if (svc.tradeRunning()) { done(L.t("وقف: فتحت صفقة", "Stopped: you opened a trade"), false); return@postDelayed }
                next()
            } catch (e: Throwable) {
                note("error ${e.javaClass.simpleName} ${e.message}")
                done(L.t("وقف ضبط المؤشرات: خطأ", "Indicator setup stopped: error"), false)
            }
        }, delayMs)
    }

    private fun vis(): List<Pair<TradeScreen.Item, AccessibilityNodeInfo>> {
        val h = dm().heightPixels
        return svc.readNodes()?.filter { it.second.isVisibleToUser || it.first.top in 0..h } ?: emptyList()
    }

    private fun find(nodes: List<Pair<TradeScreen.Item, AccessibilityNodeInfo>>, text: String) =
        nodes.firstOrNull { PairList.norm(it.first.text).equals(text, ignoreCase = true) }

    /** Finger tap. Refused on the Buy/Sell buttons while they are on screen. */
    private fun tap(x: Int, y: Int): Boolean {
        val danger = svc.buySellArea()
        if (danger != null && danger.contains(x, y) && svc.buySellVisibleNow()) { note("tap refused near Buy/Sell"); return false }
        svc.markOwnClick()
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(Path().apply { moveTo(x.toFloat(), y.toFloat()) }, 0, 60)).build()
        return try { svc.dispatchGesture(g, null, null) } catch (e: Exception) { false }
    }

    private fun tap(i: TradeScreen.Item) = tap(i.cx, i.cy)

    private val KNOWN = setOf("alligator", "bollinger bands", "envelopes", "fractal", "ichimoku cloud", "keltner channel",
        "donchian channel", "supertrend", "moving average", "parabolic sar", "zig zag", "adx", "aroon", "awesome oscillator",
        "bears power", "bulls power", "cci", "demarker", "atr", "macd", "momentum", "rsi", "rate of change", "stochastic oscillator")

    /** A settings page of one indicator (has Decrease / Increase buttons). */
    private fun settingsOpen(nodes: List<Pair<TradeScreen.Item, AccessibilityNodeInfo>>) =
        nodes.any { PairList.norm(it.first.text).equals("Increase", true) } && nodes.any { PairList.norm(it.first.text).equals("Decrease", true) }

    /** The Indicators list: several indicator names on screen, and not a settings page. */
    private fun indicatorsOpen(nodes: List<Pair<TradeScreen.Item, AccessibilityNodeInfo>>) =
        !settingsOpen(nodes) && nodes.count { PairList.norm(it.first.text).lowercase() in KNOWN } >= 3

    // ---------------- Steps ----------------

    private fun waitQuotex() {
        if (svc.quotexFront()) { step(::openMenu, 700); return }
        if (now() - waitSince > 90_000L) { done(L.t("افتح كوتكس وجرّب مرة تانية", "Open Quotex and try again"), false); return }
        step(::waitQuotex, 500)
    }

    private var dotsY = 0
    private var dotsX = 0
    private var menuStage = 0
    private var backs = 0

    /**
     * "..." then the Indicators button. Quotex's left column (his video, 1080x2400): "..." at y 265,
     * then pencil 395, timeframe 522, chart type 650, Indicators 775 (last), ~46 dp apart. So Indicators =
     * 4 steps below "...". Checked by the "Indicators" page title; what it sees goes to the log.
     */
    private fun openMenu() {
        val nodes = vis()
        if (indicatorsOpen(nodes)) { tries = 0; menuStage = 0; step(::inList, 200); return }
        if (settingsOpen(nodes)) {
            // A settings page we did not mean to open: back to the list.
            val back = nodes.firstOrNull { PairList.norm(it.first.text).equals("back", true) || PairList.norm(it.first.text).equals("Indicators", true) }
            if (++backs > 4) { done(L.t("علقت بصفحة إعدادات مؤشر", "Stuck on an indicator settings page"), false); return }
            note("unexpected settings page: back")
            if (back != null) tap(back.first) else svc.pressBackOnce()
            step(::openMenu, 900); return
        }
        val w = dm().widthPixels; val h = dm().heightPixels; val d = dm().density
        val leftCol = w / 5
        if (menuStage == 0) {
            if (++tries > 3) {
                note("indicators page not found; texts=" + nodes.take(40).joinToString("|") { "${it.first.text.take(14)}@${it.first.left},${it.first.top}" })
                done(L.t("ما قدرت أفتح قائمة المؤشرات", "Could not open the indicator list"), false); return
            }
            // Column already open (timeframe chip in it)? Then go straight to the Indicators button.
            val chip = nodes.firstOrNull { it.first.cx < leftCol && it.first.cy in (h * 0.15).toInt()..(h * 0.3).toInt() && Regex("(?i)^\\d{1,2}\\s?[smhd]$").matches(PairList.norm(it.first.text)) }
            if (chip != null) {
                val gap = (46 * d).toInt()
                dotsX = chip.first.cx; dotsY = chip.first.cy - 2 * gap
                note("column open (chip '${chip.first.text}' at ${chip.first.cy})")
                menuStage = 1; step(::openMenu, 100); return
            }
            // Where Quotex draws "..." on his phone (from his video): a fixed spot works where the node does not.
            dotsX = (w * 0.071).toInt(); dotsY = (h * 0.112).toInt()
            note("tap ... at $dotsX,$dotsY")
            tap(dotsX, dotsY)
            menuStage = 1
            step(::openMenu, 1000); return
        }
        // Stage 1: tap Indicators, 4 buttons below "..." (the last one).
        val x = dotsX; val y = dotsY + 4 * (46 * d).toInt()   // the LAST button of the column (Sameh: 4th is chart type)
        note("tap Indicators at $x,$y")
        tap(x, y)
        menuStage = 0
        step(::openMenu, 1300)
    }

    private fun inList() {
        val nodes = vis()
        if (!indicatorsOpen(nodes)) { step(::openMenu, 400); return }
        if (!deleted) {
            deleted = true
            val del = find(nodes, "Delete all")
            if (del != null) {
                note("delete all")
                tap(del.first)
                step(::confirmDelete, 900); return
            }
        }
        if (idx >= list.size) { finishAll(); return }
        val ind = list[idx]
        val hit = find(nodes, ind.name)
        if (hit == null) {
            if (++scrolls > 8) { note("'${ind.name}' not in the list: skipped"); idx++; scrolls = 0; step(::inList, 300); return }
            val w = dm().widthPixels; val h = dm().heightPixels
            val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(
                Path().apply { moveTo(w * 0.5f, h * 0.70f); lineTo(w * 0.5f, h * 0.30f) }, 0, 450)).build()
            try { svc.dispatchGesture(g, null, null) } catch (e: Exception) { }
            step(::inList, 800); return
        }
        scrolls = 0
        status(L.t("بحط ${ind.name} (${idx + 1}/${list.size})…", "Adding ${ind.name} (${idx + 1}/${list.size})…"))
        note("open ${ind.name}")
        tap(hit.first)
        paramIdx = 0
        step(::setParams, 1200)
    }

    private fun confirmDelete() {
        val nodes = vis()
        val yes = nodes.firstOrNull { n -> PairList.norm(n.first.text).lowercase() in setOf("yes", "delete", "confirm", "ok", "remove", "نعم", "حذف") && find(nodes, "Delete all")?.first?.top != n.first.top }
        if (yes != null && !indicatorsOpen(nodes)) { note("confirm '${yes.first.text}'"); tap(yes.first); step(::inList, 900); return }
        if (yes != null && indicatorsOpen(nodes) && yes.first.text.lowercase() != "delete all") { note("confirm '${yes.first.text}'"); tap(yes.first); step(::inList, 900); return }
        step(::inList, 300)
    }

    // ---------------- Settings page ----------------

    private var stepSize = 0.0
    private var lastValue = Double.NaN

    /** One setting at a time: read the number under its label, tap − / + until it matches. */
    private fun setParams() {
        val ind = list[idx]
        if (paramIdx >= ind.params.size) { pressOk(); return }
        val (label, target) = ind.params[paramIdx]
        val nodes = vis()
        // Best label on the page; "Period" never takes "K period" when the exact one is there.
        val lab = nodes.map { it to IndicatorSpec.labelMatches(PairList.norm(it.first.text), label) }.filter { it.second > 0 }
            .maxWithOrNull(compareBy({ it.second }, { -it.first.first.top }))?.first
        if (lab == null) {
            note("${ind.name}: no '$label' here; texts=" + nodes.take(25).joinToString("|") { it.first.text.take(14) })
            paramIdx++; step(::setParams, 200); return
        }
        val rowH = (70 * dm().density).toInt()
        val value = nodes.filter { it !== lab && it.first.cy > lab.first.cy && it.first.cy - lab.first.cy < rowH && IndicatorSpec.number(it.first.text) != null }
            .minByOrNull { it.first.cy - lab.first.cy }
        if (value == null) { note("${ind.name}: no number under '$label'"); paramIdx++; step(::setParams, 200); return }
        val now = IndicatorSpec.number(value.first.text)!!
        if (Math.abs(now - target) < 1e-6) { note("${ind.name} $label = $now ok"); paramIdx++; stepSize = 0.0; lastValue = Double.NaN; step(::setParams, 200); return }
        // − and + : clickables on the value's row, far left and far right.
        // Quotex names its buttons "Decrease" / "Increase" (seen on his phone); else the row's clickables.
        fun named(t: String) = nodes.filter { PairList.norm(it.first.text).equals(t, true) && Math.abs(it.first.cy - value.first.cy) < rowH / 2 }
            .minByOrNull { Math.abs(it.first.cy - value.first.cy) }?.first?.let { Rect(it.left, it.top, it.right, it.bottom) }
        val row = svc.clickables().filter { (r, _) -> Math.abs(r.centerY() - value.first.cy) < rowH / 2 && r.width() < dm().widthPixels / 3 }
        val minus = named("Decrease") ?: row.minByOrNull { it.first.centerX() }?.first
        val plus = named("Increase") ?: row.maxByOrNull { it.first.centerX() }?.first
        if (minus == null || plus == null || minus == plus) {
            // No buttons: type the number in.
            val args = android.os.Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, fmt(target)) }
            val ok = value.second.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            note("${ind.name} $label: typed ${fmt(target)} ok=$ok"); paramIdx++; step(::setParams, 500); return
        }
        if (!lastValue.isNaN() && stepSize == 0.0) stepSize = Math.abs(now - lastValue)
        val dir = if (target > now) 1 else -1
        val n = if (stepSize > 0) Math.abs(IndicatorSpec.taps(now, target, stepSize)) else 1
        if (n > 80) { note("${ind.name} $label: $now -> ${fmt(target)} needs $n taps, typed instead"); lastValue = Double.NaN; stepSize = 0.0
            val args = android.os.Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, fmt(target)) }
            value.second.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args); paramIdx++; step(::setParams, 500); return }
        if (++tapsDone > 120) { note("${ind.name} $label: too many taps, stopped at $now"); tapsDone = 0; paramIdx++; step(::setParams, 200); return }
        val btn = if (dir > 0) plus else minus
        lastValue = now
        // First tap alone (learns the step), then the rest quickly.
        val count = if (stepSize == 0.0) 1 else n.coerceAtLeast(1)
        for (k in 0 until count) handler.postDelayed({ if (active) tap(btn.centerX(), btn.centerY()) }, k * 140L)
        handler.postDelayed({ if (active) setParams() }, count * 140L + 450L)
    }
    private var tapsDone = 0

    private fun fmt(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()

    private var okTries = 0

    /** The settings page's Ok button (anywhere on the page, also below the screen). */
    private fun okNode() = (svc.readNodes() ?: emptyList())
        .filter { PairList.norm(it.first.text).replace("✓", "").trim().equals("ok", true) }.maxByOrNull { it.first.top }

    /**
     * Close the settings page with Ok. Quotex puts Ok at the very bottom of a long page, often below the
     * screen: bring it into view (scroll), click it, then check the page really closed (Sameh's report:
     * the Bollinger page stayed open). Tries click, finger tap and a scroll+tap before giving up.
     */
    private fun pressOk() {
        stepSize = 0.0; lastValue = Double.NaN; tapsDone = 0
        val ok = okNode()
        if (ok == null) {
            if (okTries > 0) { note("${list[idx].name}: closed"); nextIndicator(); return }
            note("${list[idx].name}: no Ok button"); nextIndicator(); return
        }
        val h = dm().heightPixels; val d = dm().density
        val onScreen = ok.first.top > h * 0.12 && ok.first.bottom < h - 110 * d
        if (++okTries > 6) { note("${list[idx].name}: Ok did not close the page"); done(L.t("ما قدرت أسكّر نافذة ${list[idx].name}", "Could not close the ${list[idx].name} window"), false); return }
        if (!onScreen) {
            note("Ok at ${ok.first.cy}: scroll")
            ok.second.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
            val w = dm().widthPixels
            val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(
                Path().apply { moveTo(w * 0.5f, h * 0.75f); lineTo(w * 0.5f, h * 0.25f) }, 0, 400)).build()
            try { svc.dispatchGesture(g, null, null) } catch (e: Exception) { }
            step(::pressOk, 900); return
        }
        // Odd tries: click the node (or its clickable parent); even: finger tap at its centre.
        var clicked = false
        if (okTries % 2 == 1) {
            var n: AccessibilityNodeInfo? = ok.second; var depth = 0
            while (n != null && !n.isClickable && depth < 4) { n = n.parent; depth++ }
            svc.markOwnClick()
            clicked = n?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
        if (!clicked) tap(ok.first)
        note("${list[idx].name}: Ok (${if (clicked) "click" else "tap"} at ${ok.first.cx},${ok.first.cy})")
        step(::pressOk, 1200)   // comes back here: no Ok on screen = closed
    }

    private fun nextIndicator() {
        okTries = 0
        idx++
        tries = 0
        step(if (idx >= list.size) ::finishAll else ::openMenu, 900)
    }

    private fun finishAll() {
        val names = list.joinToString("، ") { it.name }
        note("done")
        done(L.t("تم ضبط المؤشرات: $names", "Indicators set: $names"), true)
    }
}
