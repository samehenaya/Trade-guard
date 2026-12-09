package com.tradeguard.app.watcher

import com.tradeguard.app.ui.L
import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.tradeguard.app.core.Prefs
import com.tradeguard.app.guard.GlassOverlay
import com.tradeguard.app.guard.HourGuard
import com.tradeguard.app.guard.HourLog
import com.tradeguard.app.guard.TradeScreen
import com.tradeguard.app.profit.Notifier
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Screen Watcher. It reads text from the Quotex screen and never clicks, types or trades.
 * Feature 1: profit-target alert.
 * Feature 2: glass layer. See-through windows that swallow touches over Quotex:
 *   - hourly stop (+tp% / -sl% from the hour's start balance) locks the whole Quotex screen until the next hour,
 *   - after a Buy/Sell press the buttons are covered for the trade time (one press per trade).
 *   The glass only blocks. It never presses anything.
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
    private var jumpValue: Double? = null
    private var jumpSince = 0L
    private var lastPair = ""
    private var lastPayout = 0
    private var lastStake = Double.NaN
    private val probed = HashSet<String>()

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var overlay: GlassOverlay
    private var quotexPkg: String? = null
    private var buttons: Rect? = null
    private var pressUntil = 0L      // elapsedRealtime
    private var lastPressAt = 0L     // elapsedRealtime
    private var ticking = false
    private var quotexPageAt = 0L     // elapsedRealtime of the last browser scan that showed Quotex
    private var quotexPagePkg: String? = null
    private var lastActiveCheckAt = 0L
    private var lastActiveResult = false
    private val tickRunnable = Runnable { tick() }
    private var testUntil = 0L
    private var lastDiagAt = 0L
    private var lastFrontPkg = ""
    private var lastFrontWhy = ""

    /** Setup button: show the lock glass for 15 s over whatever is on screen. */
    fun startGlassTest() {
        testUntil = SystemClock.elapsedRealtime() + 15_000L
        ensureTicking()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Notifier.ensureChannel(this)
        overlay = GlassOverlay(this)
        instance = this
        Prefs(this).let { p ->
            p.hourLog = HourLog.sanitize(p.hourLog, p.hourTpPct, p.hourSlPct)
            // A misread start balance (below $1) also undoes the lock it caused.
            val hs = p.hourState
            if (!hs.baseline.isNaN() && hs.baseline < 1.0) p.hourState = hs.copy(baseline = Double.NaN, lockUntil = 0L, reason = "")
        }
        ensureTicking()
        scheduleHour()
        handler.postDelayed(updateRunnable, 60_000L)
    }

    // ---------------- Hourly notice and background update ----------------

    private val hourRunnable = Runnable { onNewHour() }
    private val updateRunnable = Runnable { checkUpdateInBackground() }

    private fun scheduleHour() {
        handler.removeCallbacks(hourRunnable)
        val now = System.currentTimeMillis()
        handler.postDelayed(hourRunnable, HourGuard.nextHour(now, ZoneId.systemDefault()) - now + 1500L)
    }

    /** Every new clock hour: tell the user the limits start from zero (or that the lock opened). */
    private fun onNewHour() {
        L.load(this)
        val prefs = Prefs(this)
        val now = System.currentTimeMillis()
        val hs = prefs.hourState
        if (!prefs.unlockNotified && hs.lockUntil in 1..now) {
            prefs.unlockNotified = true
            Notifier.show(this, L.t("انفتح القفل", "Unlocked"), L.t("بلّشت ساعة جديدة. بتقدر ترجع تتداول بانضباط.", "A new hour started. You can trade again, with discipline."))
        } else {
            Notifier.show(
                this, L.t("بلّشت ساعة جديدة", "New hour started"),
                L.t("الحدود رجعت من الصفر: ربح ${pct(prefs.hourTpPct)} وخسارة ${pct(prefs.hourSlPct)}.",
                    "Limits reset: +${pct(prefs.hourTpPct)} profit, -${pct(prefs.hourSlPct)} loss."),
            )
        }
        scheduleHour()
    }

    /** Every 2 hours: if a newer version is out, download it and post a notification whose tap opens the installer. */
    private fun checkUpdateInBackground() {
        Thread {
            try {
                val r = com.tradeguard.app.update.Updater.check()
                val prefs = Prefs(this)
                if (r != null && r.versionCode > com.tradeguard.app.update.Updater.installedCode(this) &&
                    r.versionCode != prefs.notifiedUpdateCode
                ) {
                    val apk = com.tradeguard.app.update.Updater.download(this, r)
                    prefs.notifiedUpdateCode = r.versionCode
                    L.load(this)
                    try {
                        // Silent try first; its result posts the one-tap notification if needed.
                        com.tradeguard.app.update.Updater.trySilent(this, apk)
                    } catch (e: Exception) {
                        Notifier.show(
                            this, L.t("في تحديث جاهز", "Update ready"),
                            L.t("نزّلته. اضغط هون وبعدين تحديث.", "Downloaded. Tap here, then Update."),
                            com.tradeguard.app.update.Updater.installIntent(this),
                        )
                    }
                }
            } catch (e: Exception) { }
        }.start()
        handler.postDelayed(updateRunnable, 2 * 3600_000L)
    }

    override fun onDestroy() {
        handler.removeCallbacks(tickRunnable)
        handler.removeCallbacks(hourRunnable)
        handler.removeCallbacks(updateRunnable)
        if (::overlay.isInitialized) overlay.hideAll()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        L.load(this)
        if (pkg == packageName || pkg in IGNORED) return
        val prefs = Prefs(this)
        val keywords = prefs.keywords

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            rememberRecent(prefs, pkg, event)
            ensureTicking()
        }

        val isBrowser = isBrowser(pkg)
        var watched = pkg in prefs.watchedPackages || keywords.any { pkg.lowercase().contains(it) }

        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            val pageOk = !isBrowser || (pkg == quotexPagePkg && SystemClock.elapsedRealtime() - quotexPageAt < PAGE_FRESH_MS)
            if ((watched || pkg == quotexPkg) && pageOk) onClick(prefs, event)
            return
        }

        val now = SystemClock.elapsedRealtime()
        if (!watched && !isBrowser) {
            // One-time probe of a newly opened app: does it show "Quotex" on screen?
            if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || pkg in probed) return
            probed.add(pkg)
            val root = appRoot() ?: return
            if (root.packageName?.toString() != pkg) return
            if (!treeMentions(root, keywords)) return
            prefs.watchedPackages = prefs.watchedPackages + pkg
            watched = true
        }

        if (now - lastScanAt < SCAN_INTERVAL_MS) return
        lastScanAt = now

        val root = appRoot() ?: return
        if (root.packageName?.toString() != pkg) return

        val scan = Scan()
        collect(root, scan, 0)
        val screenHeight = resources.displayMetrics.heightPixels
        val words = TradeScreen.words(prefs.buttonWords)
        val box = TradeScreen.findButtons(scan.texts, screenHeight, words)
        val timer = TradeScreen.findTimerSeconds(scan.texts, screenHeight, box)

        if (isBrowser) {
            // In a browser only the Quotex page counts: its name on screen, or its trade panel
            // (Buy/Sell buttons + Timer). Any other site: no glass, no balance reading.
            val isQuotexPage = scan.mentionsKeyword(keywords) || (box != null && timer != null)
            quotexPageAt = if (isQuotexPage) now else 0L
            quotexPagePkg = pkg
            if (!isQuotexPage) return
        }
        quotexPkg = pkg

        if (box != null) buttons = Rect(box.left, box.top, box.right, box.bottom)
        if (box != null) prefs.buttonsSeenAt = System.currentTimeMillis()
        TradeScreen.findPair(scan.texts)?.let { pi ->
            lastPair = pi.text.trim()
            TradeScreen.findPayout(scan.texts, pi)?.let { lastPayout = it }
        }
        TradeScreen.findStake(scan.texts, screenHeight)?.let { lastStake = it }
        timer?.let {
            if (it != prefs.lastTimerSeconds) prefs.lastTimerSeconds = it
            // Keep the manual field in step with Quotex, so it is right if reading stops later.
            if (it != prefs.manualTradeSeconds) prefs.manualTradeSeconds = it
        }
        val topLimit = (screenHeight * prefs.topRegionFraction).toInt()
        prefs.lastDiagnostics = buildString {
            append(L.t("التطبيق: ", "App: ")).append(pkg).append('\n')
            append(L.t("عدد العناصر: ", "Nodes: ")).append(scan.nodes).append(L.t("، فيها نص: ", ", with text: ")).append(scan.texts.size).append('\n')
            val topTexts = scan.texts.filter { it.top in 0..topLimit }.take(10).map { it.text.take(24) }
            append(L.t("نصوص فوق الشاشة: ", "Top texts: ")).append(if (topTexts.isEmpty()) L.t("ولا شي", "nothing") else topTexts.joinToString(" | ")).append('\n')
            val low = scan.texts.filter { it.top >= screenHeight / 2 }.take(14).map { it.text.take(16) }
            append(L.t("نصوص تحت: ", "Lower texts: ")).append(if (low.isEmpty()) L.t("ولا شي", "nothing") else low.joinToString(" | ")).append('\n')
            append(L.t("أزرار الشراء والبيع: ", "Buy/Sell buttons: ")).append(if (box != null) L.t("لقيتهم", "found") else L.t("ما لقيتهم", "not found"))
        }
        prefs.lastCandidates = scan.candidates.sortedBy { it.top }.take(6)
            .joinToString("\n") { L.t("${it.raw}  (ارتفاع ${it.top})", "${it.raw}  (height ${it.top})") }

        val picked = BalanceParser.pickBalance(scan.candidates, screenHeight, prefs.topRegionFraction) ?: return

        // Same value twice in a row = stable reading (skips counting animations).
        if (pendingValue != picked.value) {
            pendingValue = picked.value
            return
        }
        // Sanity gate: a tiny value or a big jump (> jumpResetFraction) is only believed if it stays
        // for 20 s (real account switch). One bad reading (e.g. $0.06) can no longer reset the hour.
        val v = picked.value
        if (v < 1.0) return
        val last = prefs.lastBalance
        if (!last.isNaN() && last > 0 && kotlin.math.abs(v - last) / last > prefs.jumpResetFraction) {
            if (jumpValue != v) { jumpValue = v; jumpSince = now; return }
            if (now - jumpSince < 20_000L) return
        }
        jumpValue = null
        onStableBalance(prefs, v)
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
        glassOnBalance(prefs, previous, balance)
    }

    // ---------------- Glass layer ----------------

    /** A click on a Buy/Sell button inside Quotex (the user's own press). */
    private fun onClick(prefs: Prefs, event: AccessibilityEvent) {
        val words = TradeScreen.words(prefs.buttonWords)
        val texts = ArrayList<String>()
        event.text?.forEach { if (it != null) texts.add(it.toString()) }
        event.contentDescription?.let { texts.add(it.toString()) }
        val src = try { event.source } catch (e: Exception) { null }
        src?.text?.let { texts.add(it.toString()) }
        src?.contentDescription?.let { texts.add(it.toString()) }
        var hit = texts.any { TradeScreen.isButtonText(it, words) }
        if (!hit && src != null) {
            val r = Rect(); src.getBoundsInScreen(r)
            val b = buttons
            hit = b != null && !r.isEmpty && Rect.intersects(r, b) && r.height() < b.height() * 2
        }
        if (hit) {
            val dir = texts.firstNotNullOfOrNull { TradeScreen.direction(it) } ?: "?"
            startPressLock(prefs, dir, prefs.lastBalance)
        }
    }

    private fun startPressLock(prefs: Prefs, dir: String, before: Double, droppedBy: Double = Double.NaN) {
        val now = SystemClock.elapsedRealtime()
        if (now < pressUntil) return
        val sec = prefs.tradeSeconds
        pressUntil = now + sec * 1000L
        lastPressAt = now
        prefs.lastTradeAt = System.currentTimeMillis()
        prefs.lastTradeLenSec = sec
        val zone = ZoneId.systemDefault()
        val hs = HourGuard.hourStart(System.currentTimeMillis(), zone)
        val base = prefs.hourState.let { if (it.hourStart == hs && !it.baseline.isNaN()) it.baseline else prefs.lastBalance }
        prefs.hourLog = HourLog.addTrade(prefs.hourLog, hs, zone, base)
        val stake = if (!lastStake.isNaN()) lastStake else droppedBy
        prefs.tradeLog = com.tradeguard.app.guard.TradeLog.open(
            prefs.tradeLog,
            com.tradeguard.app.guard.TradeLog.Trade(
                System.currentTimeMillis(), lastPair.ifEmpty { "?" }, lastPayout, sec, dir,
                if (stake.isNaN()) 0.0 else stake, before, 0.0, "open",
            ),
        )
        ensureTicking()
    }

    private fun glassOnBalance(prefs: Prefs, previous: Double, balance: Double) {
        // On Quotex the stake leaves the balance when a trade opens: a drop = a trade was opened
        // (also catches presses the click event missed).
        val now = System.currentTimeMillis()
        val normalMove = !previous.isNaN() && previous > 0 &&
            kotlin.math.abs(balance - previous) / previous <= prefs.jumpResetFraction
        var stakes = com.tradeguard.app.guard.OpenStakes.parse(prefs.openStakes).expire(now)
        if (normalMove && balance < previous - 0.009) {
            // Stake taken by a new trade: not a loss until the trade's time is over.
            val sec = maxOf(prefs.tradeSeconds, 5)
            stakes = stakes.add(previous - balance, now + sec * 1000L + STAKE_GRACE_MS)
            if (SystemClock.elapsedRealtime() - lastPressAt > 3000) startPressLock(prefs, "?", previous, previous - balance)
        } else if (normalMove && balance > previous + 0.009 && stakes.items.isNotEmpty()) {
            stakes = stakes.closeOldest()   // a trade paid back (win or refund)
        } else if (!normalMove && !previous.isNaN()) {
            stakes = com.tradeguard.app.guard.OpenStakes()   // account switched
        }
        val stakesText = stakes.format()
        if (stakesText != prefs.openStakes) prefs.openStakes = stakesText
        // What the balance really is once open trades are counted back in.
        val effective = balance + stakes.total

        var state = prefs.hourState
        if (!previous.isNaN() && previous > 0 && kotlin.math.abs(balance - previous) / previous > prefs.jumpResetFraction) {
            state = state.copy(baseline = Double.NaN)   // account switched: new hour baseline
        }
        if (!prefs.hourLockEnabled) { if (state != prefs.hourState) prefs.hourState = state; return }

        val settled = now >= prefs.lastTradeAt + prefs.lastTradeLenSec * 1000L + SETTLE_GRACE_MS
        if (settled && com.tradeguard.app.guard.TradeLog.hasOpen(prefs.tradeLog)) {
            prefs.tradeLog = com.tradeguard.app.guard.TradeLog.settle(prefs.tradeLog, balance)
        }
        val zone = ZoneId.systemDefault()
        // Judged on the effective balance, so pressing Buy/Sell can never trigger the loss lock.
        val (next, ev) = HourGuard.evaluate(state, effective, now, zone, prefs.hourTpPct, prefs.hourSlPct, true)
        if (next != prefs.hourState) prefs.hourState = next
        if (!next.baseline.isNaN() && next.hourStart == HourGuard.hourStart(now, zone)) {
            val lockedThisHour = next.lockUntil > next.hourStart && next.lockUntil <= HourGuard.nextHour(next.hourStart, zone)
            prefs.hourLog = HourLog.upsert(prefs.hourLog, next.hourStart, zone, next.baseline, effective, if (lockedThisHour) next.reason else "")
        }
        if (ev is HourGuard.Event.TakeProfit || ev is HourGuard.Event.StopLoss) prefs.unlockNotified = false
        when (ev) {
            is HourGuard.Event.TakeProfit -> {
                Notifier.show(this, L.t("وصلت هدف الساعة", "Hour target reached"), L.t("ربحت ${pct(ev.pct)} بهالساعة. كيوتكس مقفول لحد الساعة ${clock(ev.until)}.", "You made ${pct(ev.pct)} this hour. Quotex is locked until ${clock(ev.until)}."))
                ensureTicking()
            }
            is HourGuard.Event.StopLoss -> {
                Notifier.show(this, L.t("وصلت حد الخسارة", "Loss limit reached"), L.t("خسرت ${pct(-ev.pct)} بهالساعة. كيوتكس مقفول لحد الساعة ${clock(ev.until)}. ارتاح شوي.", "You lost ${pct(-ev.pct)} this hour. Quotex is locked until ${clock(ev.until)}. Take a break."))
                ensureTicking()
            }
            else -> Unit
        }
    }

    private fun ensureTicking() {
        if (ticking || !::overlay.isInitialized) return
        ticking = true
        handler.post(tickRunnable)
    }

    private fun tick() {
        ticking = false
        L.load(this)
        com.tradeguard.app.ui.Ui.load(this)
        val prefs = Prefs(this)
        val now = System.currentTimeMillis()
        val hs = prefs.hourState
        val hourLocked = prefs.hourLockEnabled && HourGuard.isLocked(hs, now)
        val pressLeft = pressUntil - SystemClock.elapsedRealtime()
        val pressActive = prefs.pressLockEnabled && pressLeft > 0
        val testLeft = testUntil - SystemClock.elapsedRealtime()
        if (testLeft > 0) {
            overlay.hidePress()
            overlay.showLock(
                title = L.t("تجربة الزجاج", "Glass test"),
                body = L.t("إذا شايف هاد فوق كيوتكس وما بتقدر تكبس، القفل شغّال.", "If you see this over Quotex and cannot press, the lock works.") + "\n" + ((testLeft + 999) / 1000) + " s",
                titleColor = com.tradeguard.app.ui.Ui.PRIMARY,
                onLeave = { testUntil = 0L; overlay.hideLock() },
            )
            writeGlassDiag(prefs, hourLocked, null)
            ticking = true
            handler.postDelayed(tickRunnable, TICK_MS)
            return
        }
        if (!hourLocked && !prefs.unlockNotified && hs.lockUntil in 1..now) {
            prefs.unlockNotified = true
            Notifier.show(this, L.t("انفتح القفل", "Unlocked"), L.t("بلّشت ساعة جديدة. بتقدر ترجع تتداول بانضباط.", "A new hour started. You can trade again, with discipline."))
        }
        if (!hourLocked && !pressActive) {
            overlay.hideAll()
            writeGlassDiag(prefs, false, null)
            return
        }
        val front = quotexInFront(prefs)
        writeGlassDiag(prefs, hourLocked, front)
        if (hourLocked && front) {
            val left = (hs.lockUntil - now) / 1000
            val tp = hs.reason == HourGuard.TP
            val change = if (prefs.lastBalance.isNaN()) 0.0 else HourGuard.changePct(hs, prefs.effectiveBalance)
            overlay.showLock(
                title = if (tp) L.t("وصلت هدف الساعة ${pct(change)}", "Hour target reached ${pct(change)}") else L.t("وصلت حد الخسارة ${pct(-change)}", "Loss limit reached ${pct(-change)}"),
                body = com.tradeguard.app.ui.L.t("كيوتكس مقفول لحد الساعة ${clock(hs.lockUntil)}", "Quotex is locked until ${clock(hs.lockUntil)}") +
                    "\n" + com.tradeguard.app.ui.L.t("باقي", "Left") + " " + String.format(Locale.US, "%d:%02d", left / 60, left % 60),
                titleColor = if (tp) com.tradeguard.app.ui.Ui.GREEN else com.tradeguard.app.ui.Ui.RED,
                onLeave = { performGlobalAction(GLOBAL_ACTION_HOME) },
            )
        } else overlay.hideLock()

        if (pressActive && front && !hourLocked) {
            val sec = (pressLeft + 999) / 1000
            overlay.showPress(pressArea(), L.t("استنى $sec ث", "Wait $sec s"))
        } else overlay.hidePress()

        ticking = true
        handler.postDelayed(tickRunnable, TICK_MS)
    }

    private fun writeGlassDiag(prefs: Prefs, locked: Boolean, front: Boolean?) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastDiagAt < 1000L) return
        lastDiagAt = now
        prefs.glassDiag = buildString {
            append(clock(System.currentTimeMillis())).append(" · ")
            append(if (locked) "locked" else "open")
            append(" · front=").append(front?.toString() ?: "-")
            append(" · ").append(lastFrontPkg).append(' ').append(lastFrontWhy)
            append(" · glass=").append(if (overlay.lockShowing) "shown" else "none")
            if (overlay.mode.isNotEmpty()) append('(').append(overlay.mode).append(')')
            if (overlay.lastError.isNotEmpty()) append(" · err=").append(overlay.lastError.take(120))
        }
    }

    /** Root of the app window under our glass: never our own overlay windows. */
    private fun appRoot(): AccessibilityNodeInfo? {
        try {
            val ws = windows
            val app = ws.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isActive }
                ?: ws.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            app?.root?.let { return it }
        } catch (e: Exception) { }
        return try { rootInActiveWindow } catch (e: Exception) { null }
    }

    private fun quotexInFront(prefs: Prefs): Boolean {
        val root = appRoot()
        if (root == null) { lastFrontPkg = "?"; lastFrontWhy = "no window"; return overlay.lockShowing }
        val pkg = root.packageName?.toString() ?: return overlay.lockShowing
        lastFrontPkg = pkg
        if (pkg == packageName) { lastFrontWhy = "own app"; return false }
        if (isBrowser(pkg)) {
            val now = SystemClock.elapsedRealtime()
            if (pkg == quotexPagePkg && quotexPageAt > 0 && now - quotexPageAt < PAGE_FRESH_MS) { lastFrontWhy = "page fresh"; return true }
            // Chrome does not always send events (a still page, or our glass on top), so look ourselves.
            if (now - lastActiveCheckAt < ACTIVE_CHECK_MS) return lastActiveResult && pkg == quotexPagePkg
            lastActiveCheckAt = now
            val scan = Scan()
            collect(root, scan, 0)
            val h = resources.displayMetrics.heightPixels
            val box = TradeScreen.findButtons(scan.texts, h, TradeScreen.words(prefs.buttonWords))
            val isQuotex = scan.mentionsKeyword(prefs.keywords) || (box != null && TradeScreen.findTimerSeconds(scan.texts, h, box) != null)
            lastActiveResult = isQuotex
            lastFrontWhy = "scan n=${scan.nodes} kw=${scan.mentionsKeyword(prefs.keywords)} btn=${box != null}"
            quotexPagePkg = pkg
            quotexPageAt = if (isQuotex) now else 0L
            if (isQuotex && box != null) buttons = Rect(box.left, box.top, box.right, box.bottom)
            return isQuotex
        }
        lastFrontWhy = "app"
        return pkg == quotexPkg || pkg in prefs.watchedPackages
    }

    private fun pressArea(): Rect {
        val dm = resources.displayMetrics
        val pad = (8 * dm.density).toInt()
        val b = buttons
        return if (b != null) Rect(b.left - pad, b.top - pad, b.right + pad, b.bottom + pad)
        else Rect(0, (dm.heightPixels * 0.72).toInt(), dm.widthPixels, dm.heightPixels)
    }

    private class Scan {
        var nodes = 0
        val texts = ArrayList<TradeScreen.Item>()
        val candidates = ArrayList<BalanceParser.Candidate>()
        fun mentionsKeyword(keywords: List<String>) =
            texts.any { t -> keywords.any { t.text.lowercase().contains(it) } }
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
            scan.texts.add(TradeScreen.Item(s, rect.left, rect.top, rect.right, rect.bottom))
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

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile var instance: ScreenWatcherService? = null
        private const val SCAN_INTERVAL_MS = 700L
        private const val TICK_MS = 250L
        private const val PAGE_FRESH_MS = 4000L
        private const val ACTIVE_CHECK_MS = 800L
        /** Wait this long after a trade should have closed before trusting the balance. */
        private const val SETTLE_GRACE_MS = 4000L
        /** After a trade's time, wait this long for Quotex to pay before counting the stake as lost. */
        private const val STAKE_GRACE_MS = 6000L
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

        fun pct(v: Double): String = String.format(Locale.US, "%.1f%%", v)

        fun clock(ms: Long): String = com.tradeguard.app.ui.L.clock(ms)
    }
}
