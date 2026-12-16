package com.tradeguard.app.watcher

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import com.tradeguard.app.core.Prefs
import com.tradeguard.app.guard.TradeScreen
import com.tradeguard.app.profit.Notifier
import com.tradeguard.app.scan.BurstRule
import com.tradeguard.app.scan.CandleReader
import com.tradeguard.app.scan.PairList
import com.tradeguard.app.ui.L
import java.util.concurrent.Executors

/**
 * Pair scanner ("Start scan"). Goes through the Quotex pair list on the 1-minute chart, takes a
 * screenshot of each chart, and stops on the first clean burst with a notification.
 *
 * It only opens the pair list, taps a pair name, scrolls the list and (once) picks the 1-minute
 * timeframe. It NEVER touches Buy/Sell, the stake or the timer, and never opens a trade:
 * every tap is checked against the Buy/Sell buttons first.
 */
class PairScanner(private val svc: ScreenWatcherService) {

    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    @Volatile var active = false
        private set
    private var startedAt = 0L
    private var deadline = 0L
    /** Pair key -> when it was checked. A pair is checked again only after the round time (5 min). */
    private val visited = HashMap<String, Long>()
    private var pairStartedAt = 0L

    private fun recentlyChecked(): Set<String> {
        val ms = prefs().scanRoundMin * 60_000L
        val t = now()
        return visited.filterValues { t - it < ms }.keys
    }
    private var checked = 0
    private var round = 0
    private var scrolls = 0
    private var target = ""
    private var targetPayout = 0
    private var waitSince = 0L
    private var notFrontSince = 0L
    private var tfDone = false
    private var listFails = 0
    private var lastRowsSig = ""
    private var foundInRound = 0
    private var log = StringBuilder()

    private fun prefs() = Prefs(svc)

    fun start() {
        if (active) return
        if (Build.VERSION.SDK_INT < 30) { finish(L.t("البحث بدو أندرويد 11 أو أحدث", "Scanning needs Android 11 or newer"), false); return }
        active = true
        val p = prefs()
        startedAt = SystemClock.elapsedRealtime()
        deadline = startedAt + p.scanMaxMinutes * 60_000L
        visited.clear(); pairStartedAt = 0L; checked = 0; round = 1; scrolls = 0; tfDone = !p.scanSetTimeframe; listFails = 0; foundInRound = 0
        tfTried.clear(); tfClicks = 0; tfOpener = null; listLogged = false
        log = StringBuilder()
        notFrontSince = 0L
        status(L.t("افتح كوتكس على صفحة التداول…", "Open Quotex on the trade page…"))
        waitSince = now()
        step(::waitQuotex, 600)
    }

    /** Stop button, or the user did something himself (pressed Buy/Sell, left Quotex, a lock came up). */
    fun stop(why: String) {
        if (!active) return
        finish(why, false)
    }

    private fun finish(text: String, found: Boolean) {
        active = false
        handler.removeCallbacksAndMessages(null)
        prefs().scanStatus = text
        prefs().scanLog = log.toString().takeLast(3000)
        svc.overlayScan(null)
        if (found) svc.overlayScanFound(text)
        else if (text.isNotEmpty() && !text.startsWith(L.t("وقّفت", "You stopped"))) {
            // Stopped by itself: leave the reason and the last thing it saw on screen (for a screenshot).
            val last = log.lines().lastOrNull { it.isNotBlank() }?.take(700) ?: ""
            svc.overlayScanFound(text + if (last.isNotEmpty()) "\n" + last else "")
        }
    }

    private fun now() = SystemClock.elapsedRealtime()

    private fun step(next: () -> Unit, delayMs: Long) {
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            if (!active) return@postDelayed
            try {
                if (!guardOk()) return@postDelayed
                next()
            } catch (e: Throwable) {
                note("error ${e.javaClass.simpleName} ${e.message}")
                finish(L.t("وقف البحث: خطأ ", "Scan stopped: error ") + e.javaClass.simpleName, false)
            }
        }, delayMs)
    }

    /** Checks before every step. */
    private fun guardOk(): Boolean {
        val p = prefs()
        if (now() > deadline) { finish(L.t("خلص وقت البحث (${p.scanMaxMinutes} دقيقة)", "Scan time is over (${p.scanMaxMinutes} min)"), false); return false }
        if (p.activeLock() != null) { finish(L.t("وقف البحث: كوتكس مقفول", "Scan stopped: Quotex is locked"), false); return false }
        if (svc.tradeRunning()) { finish(L.t("وقف البحث: فتحت صفقة", "Scan stopped: you opened a trade"), false); return false }
        return true
    }

    private fun status(text: String) {
        prefs().scanStatus = text
        if (active) svc.overlayScan(text)
    }

    private fun note(s: String) { log.append(s).append('\n'); if (log.length > 6000) log.delete(0, 2000) }

    // ---------------- Steps ----------------

    private fun waitQuotex() {
        if (svc.quotexFront()) { step(if (tfDone) ::openList else ::setTimeframe, 800); return }
        if (now() - waitSince > 90_000L) {
            finish(L.t("افتح كوتكس على صفحة التداول وجرّب مرة تانية", "Open Quotex on the trade page and try again"), false); return
        }
        step(::waitQuotex, 500)
    }

    /** Leaving Quotex for more than 4 s stops the scan (the user took over). */
    private fun stillOnQuotex(): Boolean {
        if (svc.quotexFront() || svc.quotexAppFront() || svc.listOpen()) { notFrontSince = 0L; return true }
        if (notFrontSince == 0L) notFrontSince = now()
        if (now() - notFrontSince > 4_000L) { finish(L.t("وقف البحث: طلعت من كوتكس", "Scan stopped: you left Quotex"), false); return false }
        return true
    }

    private var tfStage = 0
    private var tfOpener: Rect? = null
    private val tfTried = HashSet<String>()
    private var tfClicks = 0

    private fun tfWords() = prefs().scanTimeframeWords.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }

    /** Timeframe chips like "5s", "10s", "1m", "M1", "1h": seeing several means the timeframe menu is open. */
    private val tfChip = Regex("(?i)^(\\d{1,2}\\s?[smhd]|[smhd]\\d{1,2}|\\d{1,2}\\s?(sec|min|hour)s?)$")

    /**
     * First thing of every scan: make sure the chart is on 1 minute, whatever it is now (5 s, 10 s...).
     * Clicking "1m" is harmless when it is already 1m. Tries, in order, up to 5 taps: a visible "1m";
     * a button that says "time frame"; the round button at the top-left of the chart (its menu), and
     * any "time frame" entry inside that menu. Everything it sees goes to the scan log.
     */
    private fun setTimeframe() {
        val p = prefs()
        if (tfClicks == 0) status(L.t("بحط فريم الدقيقة…", "Setting the 1-minute timeframe…"))
        val words = tfWords()
        val nodes = svc.readNodes() ?: run { step(::setTimeframe, 600); return }
        val vis = nodes.filter { it.second.isVisibleToUser }
        val dm0 = svc.resources.displayMetrics
        val leftCol = dm0.widthPixels / 5
        val tf = vis.firstOrNull { (t, _) -> PairList.norm(t.text).lowercase() in words }
        // Quotex: "..." opens a column on the left; its timeframe button shows the current one ("5s").
        // "1m" there = already on 1 minute: nothing to change.
        if (tf != null && tf.first.cx < leftCol) {
            note("timeframe: already 1m")
            status(L.t("الفريم دقيقة", "Timeframe is 1 minute"))
            tfDone = true
            step(::closeTfMenu, 300)
            return
        }
        if (tf != null) {
            val ok = safeClick(tf.second, tf.first)
            note("timeframe: clicked '${tf.first.text}' ok=$ok")
            status(L.t("حطيت فريم الدقيقة", "Set the 1-minute timeframe"))
            tfDone = true
            step(::closeTfMenu, 900)
            return
        }
        val chips = vis.filter { tfChip.matches(PairList.norm(it.first.text)) }.map { it.first.text.trim() }
        if (chips.isNotEmpty()) note("timeframe chips seen: " + chips.take(20).joinToString(" "))
        if (tfClicks < 6) {
            // The current-timeframe button in the left column ("5s"): opens the grid with 1m.
            val cur = vis.firstOrNull { (t, _) -> tfChip.matches(PairList.norm(t.text)) && t.cx < leftCol && "c:" + t.text !in tfTried }
            if (cur != null) {
                tfTried.add("c:" + cur.first.text); tfClicks++
                note("timeframe: open grid from '${cur.first.text}'")
                safeClick(cur.second, cur.first)
                step(::setTimeframe, 1000); return
            }
            // A visible "time frame" button / menu entry not tried yet.
            val openWords = p.scanTfOpenWords.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            val opener = vis.firstOrNull { (t, _) -> t.text.length < 40 && openWords.any { w -> t.text.lowercase().contains(w) } && "t:" + t.text !in tfTried }
            if (opener != null) {
                tfTried.add("t:" + opener.first.text); tfClicks++
                note("timeframe: open '${opener.first.text}'")
                if (tfOpener == null) tfOpener = Rect(opener.first.left, opener.first.top, opener.first.right, opener.first.bottom)
                safeClick(opener.second, opener.first)
                step(::setTimeframe, 1100); return
            }
            // The round menu button at the top-left of the chart (no text), once.
            if ("place" !in tfTried) {
                tfTried.add("place"); tfClicks++
                val dm = svc.resources.displayMetrics
                val d = dm.density
                val btn = svc.clickables().filter { (r, _) ->
                    r.centerX() < dm.widthPixels * 0.2 && r.centerY() in (dm.heightPixels * 0.06).toInt()..(dm.heightPixels * 0.16).toInt() &&
                        r.width() in (20 * d).toInt()..(90 * d).toInt() && r.height() in (20 * d).toInt()..(90 * d).toInt()
                }.minByOrNull { it.first.top }
                if (btn != null) {
                    note("timeframe: open top-left button ${btn.first.toShortString()}")
                    tfOpener = Rect(btn.first)
                    val r = btn.first
                    safeClick(btn.second, TradeScreen.Item("", r.left, r.top, r.right, r.bottom))
                    step(::setTimeframe, 1100); return
                }
                // Not exposed as a button: tap where Quotex draws "..." (top-left of the chart).
                val x = (dm.widthPixels * 0.071).toInt(); val y = (dm.heightPixels * 0.112).toInt()
                note("timeframe: no top-left button, tap at $x,$y")
                tfOpener = Rect(x - 10, y - 10, x + 10, y + 10)
                safeClick(null, TradeScreen.Item("", x - 10, y - 10, x + 10, y + 10))
                step(::setTimeframe, 1100); return
            }
        }
        note("timeframe: no 1-minute button. visible texts=" + vis.take(70).joinToString("|") { it.first.text.take(16) })
        tfDone = true
        status(L.t("ما لقيت زر فريم الدقيقة: حطه بإيدك مرة وحدة", "No 1-minute button found: set it yourself once"))
        step(::closeTfMenu, 300)
    }

    /** Close the timeframe menu if one was opened: tap its button again while our menu shows, else Back. */
    private fun closeTfMenu() {
        val words = tfWords()
        val stillOpen = svc.readNodes()?.any { (t, n) -> n.isVisibleToUser && PairList.norm(t.text).lowercase() in words } == true
        val o = tfOpener
        if (tfClicks > 0 && (stillOpen || !svc.quotexFront())) {
            if (stillOpen && o != null) safeClick(null, TradeScreen.Item("", o.left, o.top, o.right, o.bottom)) else svc.pressBackOnce()
            note("timeframe menu closed (${if (stillOpen && o != null) "button" else "back"})")
        }
        tfStage = 0; tfOpener = null; tfTried.clear(); tfClicks = 0
        step(::openList, 900)
    }

    private fun openList() {
        if (!stillOnQuotex()) return
        if (svc.listOpen()) { step(::pickFromList, 300); return }
        val nodes = svc.readNodes() ?: run { step(::openList, 600); return }
        val pair = nodes.filter { (t, n) -> PairList.isPairName(t.text) && n.isVisibleToUser }.maxByOrNull { it.first.top }
        if (pair == null) {
            listFails++
            if (listFails > 6) { finish(L.t("ما لقيت اسم الزوج على الشاشة", "Could not find the pair name on screen"), false); return }
            step(::openList, 800); return
        }
        safeClick(pair.second, pair.first)
        status(L.t("بفتح قائمة الأزواج…", "Opening the pair list…"))
        waitSince = now()
        step(::pickFromList, 1200)
    }

    private var listLogged = false

    private fun pickFromList() {
        val p = prefs()
        val nodes = svc.readNodes() ?: run { step(::pickFromList, 600); return }
        val items = nodes.map { PairList.Item(it.first.text, it.first.left, it.first.top, it.first.right, it.first.bottom) }
        val screenH = svc.resources.displayMetrics.heightPixels
        val allRows = PairList.rows(items)
        var rows = allRows.filter { r -> nodes.first { it.first.text == r.item.text && it.first.top == r.item.top }.second.isVisibleToUser }
        // Chrome sometimes marks list rows "not visible": then trust their place on screen.
        if (rows.size < 2) rows = allRows.filter { it.item.top in 0..screenH && it.item.bottom > 0 }
        if (rows.size < 2) {
            if (now() - waitSince < 3_000L) { step(::pickFromList, 500); return }
            listFails++
            val slash = nodes.filter { it.first.text.contains('/') && !it.first.text.contains(':') }.take(5).joinToString("|") { "${it.first.text.take(22)}@${it.first.top},v=${if (it.second.isVisibleToUser) 1 else 0}" }
            val pct = nodes.filter { it.first.text.contains('%') || it.first.text.matches(Regex("\\d{2,3}")) }.take(5).joinToString("|") { "${it.first.text.take(16)}@${it.first.left},${it.first.top}" }
            note("list rows 0 (all ${allRows.size}, nodes ${nodes.size}); names: $slash ;; pct: $pct")
            if (listFails > 4) { finish(L.t("ما قدرت أفتح قائمة الأزواج", "Could not open the pair list"), false); return }
            step(::openList, 600); return
        }
        listFails = 0
        if (!listLogged) {
            listLogged = true
            note("list rows: " + rows.take(8).joinToString(" | ") { "${it.name} ${it.payout}%" })
        }
        val pick = PairList.next(rows, p.scanMinPayout, recentlyChecked(), p.scanPairs, "")
        if (pick == null) {
            val sig = rows.joinToString(",") { it.name }
            if (sig == lastRowsSig || scrolls >= 25) { newRound(rows); return }
            lastRowsSig = sig
            scrolls++
            if (!scrollList(rows, forward = true)) { newRound(rows); return }
            step(::pickFromList, 800); return
        }
        lastRowsSig = ""
        visited[PairList.key(pick.name)] = now(); pairStartedAt = now()
        val node = nodes.first { it.first.text == pick.item.text && it.first.top == pick.item.top }
        target = pick.name; targetPayout = pick.payout
        targetRect = Rect(pick.item.left, pick.item.top, pick.item.right, pick.item.bottom); tapRetried = false
        checked++; foundInRound++
        status(L.t("بفحص ${pick.name} ${pick.payout}% (رقم $checked)", "Checking ${pick.name} ${pick.payout}% (#$checked)"))
        if (!safeClick(node.second, node.first)) { note("click refused ${pick.name}"); step(::pickFromList, 400); return }
        waitSince = now()
        step(::waitChart, 900)
    }

    /**
     * Every pair at the payout or more was checked in the last round time: back to the top of the list
     * and look again after [Prefs.scanEverySec] (payouts change all the time; a pair is due again 5 min after its check).
     */
    private fun newRound(rows: List<PairList.Row>) {
        note("all due pairs checked ($checked so far, round $round)")
        if (foundInRound > 0) round++
        scrolls = 0; foundInRound = 0; lastRowsSig = ""
        val p = prefs()
        status(L.t("فحصت كل الأزواج ${p.scanMinPayout}% وأكتر. برجع بعد ${p.scanEverySec} ثانية…", "Checked every pair at ${p.scanMinPayout}%+. Again in ${p.scanEverySec} s…"))
        backRows = rows; backLeft = 25; lastRowsSig = ""; backThen = p.scanEverySec * 1000L
        step(::scrollBack, 300)
    }
    private var backThen = 600L

    private var backRows: List<PairList.Row> = emptyList()
    private var backLeft = 0
    /** Back to the top of the list, one scroll at a time, until the rows stop changing. */
    private fun scrollBack() {
        val nodes = svc.readNodes()
        val rows = nodes?.let { n -> PairList.rows(n.map { PairList.Item(it.first.text, it.first.left, it.first.top, it.first.right, it.first.bottom) }) } ?: backRows
        val sig = rows.joinToString(",") { it.name }
        if (rows.size < 2 || backLeft <= 0 || sig == lastRowsSig || !scrollList(rows, forward = false)) {
            lastRowsSig = ""
            val wait = backThen; backThen = 600L
            step(if (rows.size < 2) ::openList else ::pickFromList, wait); return
        }
        lastRowsSig = sig; backLeft--
        step(::scrollBack, 600)
    }

    private var targetRect: Rect? = null
    private var tapRetried = false

    private fun waitChart() {
        val open = svc.listOpen()
        // The list ignored the click (web list): tap the pair name itself, once.
        if (open && !tapRetried && now() - waitSince > 1_500L) {
            tapRetried = true
            targetRect?.let { r ->
                note("list still open: tap on $target")
                val x = r.left + minOf(r.width(), 300) / 2f; val y = r.exactCenterY()
                svc.markOwnClick()
                val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(Path().apply { moveTo(x, y) }, 0, 60)).build()
                try { svc.dispatchGesture(g, null, null) } catch (e: Exception) { }
            }
            waitSince = now()
            step(::waitChart, 1200); return
        }
        if (open && now() - waitSince < 4_000L) { step(::waitChart, 400); return }
        if (open) { note("list did not close after picking $target"); }
        if (!stillOnQuotex()) return
        val cur = svc.currentPair()
        if (PairList.key(cur) != PairList.key(target) && now() - waitSince < 5_000L) { step(::waitChart, 400); return }
        val p = prefs()
        val settle = p.scanSettleSec * 1000L + (if (p.autoZoomOut) 2_500L else 0L)
        step(::shoot, settle)
    }

    private fun shoot() {
        if (!stillOnQuotex()) return
        if (svc.listOpen()) { step(::pickFromList, 300); return }
        val region = svc.chartRegion() ?: run { note("no chart region"); step(::openList, 500); return }
        svc.hideBadgeFor(1500)
        handler.postDelayed({ if (active) capture(region) }, 150)
    }

    @android.annotation.TargetApi(30)
    private fun capture(region: CandleReader.Region) {
        svc.takeScreenshot(Display.DEFAULT_DISPLAY, worker, object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(shot: AccessibilityService.ScreenshotResult) {
                var verdict: BurstRule.Result? = null
                var candles = 0
                try {
                    val hb = shot.hardwareBuffer
                    val bmp = Bitmap.wrapHardwareBuffer(hb, shot.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                    hb.close()
                    if (bmp != null) {
                        val w = bmp.width; val h = bmp.height
                        val px = IntArray(w * h)
                        bmp.getPixels(px, 0, w, 0, 0, w, h)
                        bmp.recycle()
                        val c = CandleReader.read(px, w, region)
                        candles = c.size
                        verdict = BurstRule.judge(c, region.height, prefs().burstSettings())
                    }
                } catch (e: Throwable) { note("shot error ${e.javaClass.simpleName}") }
                handler.post { onVerdict(verdict, candles) }
            }
            override fun onFailure(errorCode: Int) {
                handler.post { note("screenshot failed $errorCode"); if (active) step(::openList, 1200) }
            }
        })
    }

    private fun onVerdict(v: BurstRule.Result?, candles: Int) {
        if (!active) return
        note("$target ${targetPayout}%: candles=$candles ${v?.why ?: "no reading"} score=${v?.score}")
        if (v != null && v.ok) {
            val dir = if (v.up) L.t("صاعد", "UP") else L.t("هابط", "DOWN")
            val side = if (v.up) L.t("شراء", "Buy") else L.t("بيع", "Sell")
            val text = L.t(
                "اندفاع $dir على $target ($targetPayout%). جرّب صفقة 5 أو 10 ثواني $side.",
                "$dir burst on $target ($targetPayout%). Try a 5 or 10 second $side.",
            )
            val p = prefs()
            val nowMs = System.currentTimeMillis()
            p.scanLastFound = "$nowMs|$target|${if (v.up) "UP" else "DOWN"}|${v.score}"
            // Full record for the Signals page: time|pair|payout|UP/DOWN|candles in a row|rule|account|score|round|checked
            val rule = if (p.scanSimple) "simple" else "advanced"
            p.addSignal(listOf(nowMs, target.replace('|', ' '), targetPayout, if (v.up) "UP" else "DOWN", v.streak, rule, p.currentAccount, v.score, round, checked).joinToString("|"))
            val open = android.content.Intent(svc, com.tradeguard.app.MainActivity::class.java)
                .putExtra("open", "signals").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
            Notifier.show(svc, L.t("لقيت 3 جنود", "3 soldiers found"), text, open)
            finish(text, true)
            return
        }
        status(L.t("$target: ما في 3 جنود، الزوج الجاي…", "$target: no 3 soldiers, next pair…"))
        // One pair every scanEverySec seconds (counted from when this pair was picked).
        val wait = maxOf(400L, prefs().scanEverySec * 1000L - (now() - pairStartedAt))
        step(::openList, wait)
    }

    // ---------------- Safe actions ----------------

    /**
     * Click a list row / pair name / timeframe. Refused if the node or the tap point touches the
     * Buy/Sell buttons, or its text is a Buy/Sell word. Prefers the node's own click; a tap only as a fallback.
     */
    private fun safeClick(node: AccessibilityNodeInfo?, item: TradeScreen.Item): Boolean {
        val words = TradeScreen.words(prefs().buttonWords)
        if (TradeScreen.isButtonText(item.text, words)) return false
        val danger = svc.buySellArea()
        val x = item.cx.toFloat(); val y = item.cy.toFloat()
        if (danger != null && danger.contains(x.toInt(), y.toInt()) && !svc.listOpen()) { note("tap refused near Buy/Sell"); return false }
        // Quotex is a web page: a real finger tap on the text itself works where the accessibility
        // "click" of a big parent box lands somewhere else (that is why 1m and the pair rows failed).
        svc.markOwnClick()
        val path = Path().apply { moveTo(x, y) }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 60)).build()
        val tapped = try { svc.dispatchGesture(g, null, null) } catch (e: Exception) { false }
        if (tapped) return true
        var n: AccessibilityNodeInfo? = node
        var depth = 0
        while (n != null && !n.isClickable && depth < 6) { n = n.parent; depth++ }
        if (n != null && n.isClickable) {
            val r = Rect(); n.getBoundsInScreen(r)
            val txt = (n.text ?: n.contentDescription)?.toString() ?: ""
            val hitsButtons = danger != null && Rect.intersects(r, danger) && !svc.listOpen()
            if (!hitsButtons && !TradeScreen.isButtonText(txt, words) && r.height() < svc.resources.displayMetrics.heightPixels / 3) {
                return n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
        }
        return false
    }

    private fun scrollList(rows: List<PairList.Row>, forward: Boolean): Boolean {
        val nodes = svc.readNodes() ?: return false
        val first = rows.firstOrNull() ?: return false
        var n: AccessibilityNodeInfo? = nodes.firstOrNull { it.first.text == first.item.text && it.first.top == first.item.top }?.second
        var depth = 0
        while (n != null && !n.isScrollable && depth < 12) { n = n.parent; depth++ }
        if (n != null && n.isScrollable) {
            return n.performAction(if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
        }
        // No scrollable node (web list): a slow swipe inside the list, between its first and last rows.
        val top = rows.minOf { it.item.top }; val bottom = rows.maxOf { it.item.bottom }
        if (bottom - top < 200) return false
        val x = rows.first().item.cx.toFloat()
        val a = top + (bottom - top) * 0.8f; val b = top + (bottom - top) * 0.2f
        val danger = svc.buySellArea()
        if (danger != null && !svc.listOpen() && (danger.contains(x.toInt(), a.toInt()) || danger.contains(x.toInt(), b.toInt()))) return false
        val path = Path().apply { if (forward) { moveTo(x, a); lineTo(x, b) } else { moveTo(x, b); lineTo(x, a) } }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 500)).build()
        return try { svc.dispatchGesture(g, null, null) } catch (e: Exception) { false }
    }
}
