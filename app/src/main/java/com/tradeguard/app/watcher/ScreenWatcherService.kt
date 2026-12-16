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
import com.tradeguard.app.guard.DayGuard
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
    private val probed = HashMap<String, Long>()   // package -> last probe time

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
    private var lastEventPkg = ""
    private var lastEventAt = 0L
    private var lastSeen = ""
    private var lastQuotexAt = 0L
    private var lastBalanceAt = 0L
    private var pollTick = 0
    private val pollRunnable = Runnable { poll() }
    private var demoSwitchUntil = 0L     // live lock: full glass off for a moment so he can switch to demo (Buy/Sell stay covered)
    private var leaveUntil = 0L          // after "Leave": no lock glass for a moment, so it can never trap the phone
    private val homeApps: Set<String> by lazy {
        try {
            packageManager.queryIntentActivities(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME), 0)
                .map { it.activityInfo.packageName }.toSet()
        } catch (e: Exception) { emptySet() }
    }

    /** Home screen, settings, system UI, keyboards, our own app: never Quotex, never locked. */
    private fun neverLock(pkg: String) = pkg == packageName || pkg in IGNORED || pkg in homeApps ||
        pkg == "com.android.settings" || pkg.contains("launcher") || pkg.contains("inputmethod") || pkg.startsWith("com.android.systemui")
    private var lockFrontSince = 0L      // when Quotex was first seen while locked (kick out after a moment)
    private var kickNoticeFor = 0L       // lock end we already told about
    private var stakeValue: Double = Double.NaN
    private var plusRect: Rect? = null   // the stake "+" button
    private var stakeSeenAt = 0L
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
            p.migrateRules()
            p.watchedPackages = p.watchedPackages.filterNot { neverLock(it) }.toSet()
            val ds = p.dayState
            if (!ds.baseline.isNaN() && ds.baseline < 1.0) p.dayState = ds.copy(baseline = Double.NaN)
            // First run of the day rules: the day starts from the first hour recorded today.
            val nowMs = System.currentTimeMillis(); val z = ZoneId.systemDefault()
            val dayKey = HourLog.dayOf(nowMs, z).first
            val todayLog = HourLog.days(p.hourLog).firstOrNull { it.day == dayKey }
            if (p.dayState.dayStart != DayGuard.dayStart(nowMs, z) && todayLog != null && todayLog.start >= 1.0) {
                p.dayState = DayGuard.State(DayGuard.dayStart(nowMs, z), todayLog.start, 0L, "", 0)
            }
            p.hourLog = HourLog.sanitize(p.hourLog, p.hourTpPct, p.hourSlPct)
            // A misread start balance (below $1) also undoes the lock it caused.
            val hs = p.hourState
            if (!hs.baseline.isNaN() && hs.baseline < 1.0) p.hourState = hs.copy(baseline = Double.NaN, lockUntil = 0L, reason = "")
        }
        ensureTicking()
        handler.post(pollRunnable)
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
        if (!prefs.unlockNotified && prefs.activeLock(now) == null && prefs.lastLockEnd in 1..now) {
            prefs.unlockNotified = true
            Notifier.show(this, L.t("انفتح القفل", "Unlocked"), L.t("بتقدر ترجع تتداول بانضباط.", "You can trade again, with discipline."))
        }
        // No hourly reminder any more (Sameh, 2026-12-09): only the unlock notice.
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
        if (instance === this) instance = null
        scanner.stop("")
        indicators.stop("")
        handler.removeCallbacks(tickRunnable)
        handler.removeCallbacks(pollRunnable)
        handler.removeCallbacks(hourRunnable)
        handler.removeCallbacks(updateRunnable)
        if (::overlay.isInitialized) overlay.hideAll()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            handler.removeCallbacks(frontRunnable); handler.post(frontRunnable)
        }
        val pkg = event.packageName?.toString() ?: return
        L.load(this)
        if (neverLock(pkg)) return
        lastEventPkg = pkg
        lastEventAt = SystemClock.elapsedRealtime()
        val prefs = Prefs(this)
        val keywords = prefs.keywords

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            rememberRecent(prefs, pkg, event)
            ensureTicking()
        }

        val isBrowser = isBrowser(pkg)
        // Quotex can only be a browser / installed web app, or an app whose package names Quotex.
        // Any other app (TikTok, Messenger...) is never read and never locked.
        val watched = com.tradeguard.app.guard.FrontGate.quotexCapable(pkg, isBrowser, keywords)

        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            val pageOk = !isBrowser || (pkg == quotexPagePkg && SystemClock.elapsedRealtime() - quotexPageAt < PAGE_FRESH_MS)
            if (watched && pkg == quotexPkg && pageOk) onClick(prefs, event)
            return
        }

        // Screen reading happens only in poll() (throttled). Reading the whole Quotex page on every
        // content change made Chrome stutter: the chart froze and pinch/drag stopped working.
    }

    private val frontRunnable = Runnable { frontCheck() }

    /** Another app came to the front: take every glass and the badge off at once (no waiting for the poll). */
    private fun frontCheck() {
        try {
            val pkg = appRoot()?.packageName?.toString()
            val quotexish = pkg != null && !neverLock(pkg) && quotexFrontNow()
            if (pkg != null && isBrowser(pkg)) lastScanAt = 0L   // tab may have changed: full read on the next poll
            if (!quotexish) { overlay.hidePress(); overlay.hidePlus(); overlay.hideBadge(); overlay.hideLock(); overlay.hideArmed() }
        } catch (e: Throwable) { }
    }

    /** Reads one Quotex screen: page check, buttons, pair, stake, timer, balance. From events and from the 0.5 s poll. */
    private fun processScreen(prefs: Prefs, pkg: String, root: AccessibilityNodeInfo, isBrowser: Boolean, now: Long) {
        if (!com.tradeguard.app.guard.FrontGate.quotexCapable(pkg, isBrowser, prefs.keywords)) return
        val keywords = prefs.keywords
        val scan = Scan()
        collect(root, scan, 0)
        lastSeen = "n=${scan.nodes}"
        val screenHeight = resources.displayMetrics.heightPixels
        val words = TradeScreen.words(prefs.buttonWords)
        val box = TradeScreen.findButtons(scan.texts, screenHeight, words)
        val timer = TradeScreen.findTimerSeconds(scan.texts, screenHeight, box)

        if (isBrowser) {
            // In a browser only the Quotex page counts: its name on screen, or its trade panel
            // (Buy/Sell buttons + Timer). Any other site: no glass, no balance reading.
            // ONLY the real trade panel counts. Words like "Quotex" or "trading" (new-tab tiles,
            // history, search) never do: that put the lock on Chrome's new-tab page.
            val isQuotexPage = TradeScreen.isTradePage(scan.texts, screenHeight, words)
            quotexPageAt = if (isQuotexPage) now else 0L
            quotexPagePkg = pkg
            if (!isQuotexPage) { lastSeen += " not-quotex"; return }
        }
        // Any app (browser or not) is Quotex only while its trade panel is on screen.
        if (box == null || timer == null) {
            lastSeen += " no-panel"
            if (pkg != quotexPkg) return
        } else {
            panelPkg = pkg; panelSeenAt = now
            if (prefs.lastQuotexPkg != pkg) prefs.lastQuotexPkg = pkg
        }
        quotexPkg = pkg
        lastQuotexAt = now
        lastSeen += " btn=${box != null} timer=${timer ?: "-"}"
        detectAccount(prefs, scan, screenHeight)
        if (prefs.activeLock() != null) ensureTicking()

        if (box != null) buttons = Rect(box.left, box.top, box.right, box.bottom)
        if (box != null) prefs.buttonsSeenAt = System.currentTimeMillis()
        TradeScreen.findPair(scan.texts)?.let { pi ->
            lastPair = pi.text.trim()
            pairBottom = pi.bottom
            pairTop = pi.top
            TradeScreen.findPayout(scan.texts, pi)?.let { lastPayout = it }
        }
        TradeScreen.findStake(scan.texts, screenHeight)?.let { lastStake = it }
        val si = TradeScreen.findStakeItem(scan.texts, screenHeight)
        stakeNode = si?.let { item -> scan.texts.indexOfFirst { it === item }.takeIf { it >= 0 }?.let { scan.textNodes[it] } }
        if (si != null) {
            stakeValue = TradeScreen.parseStake(si.text) ?: Double.NaN
            stakeSeenAt = now
            plusRect = TradeScreen.findPlus(scan.texts, si)?.let { Rect(it.left, it.top, it.right, it.bottom) }
        }
        if (stakeRuleActive(prefs) || TradeScreen.isOtc(lastPair)) ensureTicking()
        if (box != null && timer != null) maybeZoomOut(prefs, pkg, box, si, now)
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

        val picked = BalanceParser.pickBalance(scan.candidates, screenHeight, prefs.topRegionFraction)
        if (picked == null) { balanceNode = null; return }
        balanceNode = scan.candidates.indexOfFirst { it === picked }.takeIf { it >= 0 }?.let { scan.candNodes[it] }
        onBalanceReading(prefs, picked.value, now)
    }

    /**
     * Demo or live, from the label next to the balance at the top of Quotex. The visible label
     * nearest the balance wins. No label = LIVE (strict rules, no unlock): the safe side.
     */
    private fun detectAccount(prefs: Prefs, scan: Scan, screenHeight: Int) {
        val top = (screenHeight * 0.3).toInt()
        val bal = BalanceParser.pickBalance(scan.candidates, screenHeight, prefs.topRegionFraction)
        val near = scan.accountLabels.filter { it.second.top in 0..top }
            .minByOrNull { l -> if (bal == null) l.second.top else kotlin.math.abs(l.second.top - bal.top) + kotlin.math.abs(l.second.left - bal.left) / 2 }
        val acc = if (near?.first == Prefs.DEMO) Prefs.DEMO else Prefs.LIVE
        if (acc != prefs.currentAccount) {
            prefs.currentAccount = acc
            pendingValue = null; jumpValue = null
            demoSwitchUntil = 0L
            ensureTicking()
        }
    }

    // Nodes found by the last full read. Between full reads only these few are refreshed
    // (one small request each), so the guard reacts in ~0.3 s without slowing Quotex down.
    private var balanceNode: AccessibilityNodeInfo? = null
    private var stakeNode: AccessibilityNodeInfo? = null
    private var pairBottom = -1
    private var pairTop = -1

    // ---------------- Auto zoom-out ----------------
    private var zoomKey = ""          // pkg|pair of the chart already zoomed out
    private var zoomSeenAt = 0L       // when the trade page was last seen (a long gap = a fresh page)
    private var zoomPendingKey = ""
    private var zoomPendingSince = 0L

    /**
     * Once per chart (new pair, or the trade page opened again after 30 s away): one two-finger
     * pinch in the middle of the chart, like the user's own zoom-out. View only, never a tap on
     * anything. Waits 1.5 s on the same chart first, and never while glass is up or a trade is starting.
     */
    private fun maybeZoomOut(prefs: Prefs, pkg: String, box: TradeScreen.Box, stake: TradeScreen.Item?, now: Long) {
        if (now - zoomSeenAt > 30_000L) zoomKey = ""
        zoomSeenAt = now
        if (!prefs.autoZoomOut) return
        val key = "$pkg|$lastPair"
        if (key == zoomKey) return
        if (key != zoomPendingKey) { zoomPendingKey = key; zoomPendingSince = now; return }
        if (now - zoomPendingSince < 1_500L) return
        if (prefs.activeLock() != null || overlay.lockShowing || now < pressUntil + 2_000L || now - lastPressAt < 5_000L) return
        if (!quotexFrontNow()) return
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat(); val h = dm.heightPixels
        // Chart = between the header and the pair row / trade panel, away from every control.
        val top = (h * 0.16f)
        val panelTop = listOfNotNull(box.top, stake?.top, pairTop.takeIf { it > h / 2 }).minOrNull() ?: box.top
        val bottom = panelTop - 40 * dm.density
        if (bottom - top < 200 * dm.density) return
        val cy = (top + bottom) / 2f
        val path1 = android.graphics.Path().apply { moveTo(w * 0.20f, cy); lineTo(w * 0.38f, cy) }
        val path2 = android.graphics.Path().apply { moveTo(w * 0.72f, cy); lineTo(w * 0.48f, cy) }
        val g = android.accessibilityservice.GestureDescription.Builder()
            .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path1, 0, 350))
            .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path2, 0, 350))
            .build()
        zoomKey = key
        // Step 2 (his hand move): after the pinch, drag the right price strip from near its top to
        // the middle of the chart. That squeezes the chart about 50% vertically. Pure vertical stroke,
        // far from Buy/Sell; skipped if a lock or a press came up meanwhile.
        val axisX = w - 36 * dm.density
        val step2 = Runnable {
            if (overlay.lockShowing || prefs.activeLock() != null || System.currentTimeMillis() - lastPressAt < 5_000L) return@Runnable
            if (!quotexFrontNow()) return@Runnable
            val from = top + (bottom - top) * 0.12f
            val path = android.graphics.Path().apply { moveTo(axisX, from); lineTo(axisX, from + (cy - from) * 0.9f) }
            val g2 = android.accessibilityservice.GestureDescription.Builder()
                .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 450))
                .build()
            try { dispatchGesture(g2, null, null) } catch (e: Exception) { }
        }
        val cb = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(d: android.accessibilityservice.GestureDescription?) {
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(step2, 600)
            }
        }
        try { dispatchGesture(g, cb, null) } catch (e: Exception) { }
    }

    /** Fast read: refresh only the balance and stake nodes. false = they are gone, do a full read. */
    private fun fastRead(prefs: Prefs, now: Long): Boolean {
        val bn = balanceNode ?: return false
        val ok = try { bn.refresh() } catch (e: Exception) { false }
        if (!ok || !bn.isVisibleToUser) { balanceNode = null; return false }
        val raw = bn.text ?: bn.contentDescription
        val v = BalanceParser.parseMoney(raw) ?: BalanceParser.parsePlain(raw)
        if (v == null) { balanceNode = null; return false }
        lastQuotexAt = now
        stakeNode?.let { sn ->
            val sOk = try { sn.refresh() } catch (e: Exception) { false }
            val st = if (sOk) (sn.text ?: sn.contentDescription)?.toString()?.let { TradeScreen.parseStake(it) } else null
            if (st == null) stakeNode = null
            else {
                stakeValue = st; lastStake = st; stakeSeenAt = now
                if (stakeRuleActive(prefs)) ensureTicking()
            }
        }
        onBalanceReading(prefs, v, now)
        return true
    }

    private fun onBalanceReading(prefs: Prefs, value: Double, now: Long) {
        // Same value twice in a row = stable reading (skips counting animations).
        if (pendingValue != value) {
            pendingValue = value
            return
        }
        // Sanity gate: a tiny value or a big jump (> jumpResetFraction) is only believed if it stays
        // for 20 s (real account switch). One bad reading (e.g. $0.06) can no longer reset the hour.
        val v = value
        if (v <= 0.0) return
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

    /**
     * Every 0.5 s: read the app on screen ourselves. Quotex (Chrome / web app) does not always send
     * accessibility events, so the guard must not depend on them. Also drives the on-screen badge.
     */
    private fun poll() {
        try {
            val prefs = Prefs(this)
            val now = SystemClock.elapsedRealtime()
            pollTick++
            if (pollTick % 4 == 0) prefs.heartbeat = System.currentTimeMillis()
            val root = appRoot()
            val pkg = root?.packageName?.toString()
            if (root == null || pkg == null || neverLock(pkg)) {
                overlay.hideBadge()
            } else {
                val isB = isBrowser(pkg)
                val candidate = com.tradeguard.app.guard.FrontGate.quotexCapable(pkg, isB, prefs.keywords)
                val every = if (now < pressUntil + STAKE_GRACE_MS || prefs.openStakes.isNotBlank()) SCAN_BUSY_MS else SCAN_IDLE_MS
                if (candidate) {
                    val fresh = pkg == quotexPkg && now - lastQuotexAt < 4_000L
                    val fastOk = fresh && now - lastScanAt < every && fastRead(prefs, now)
                    if (!fastOk && now - lastScanAt >= MIN_FULL_MS) {
                        lastScanAt = now
                        processScreen(prefs, pkg, root, isB, now)
                    }
                }
                val onQuotex = pkg == quotexPkg && now - lastQuotexAt < 4_000L && quotexFrontNow()
                if (onQuotex) ensureTicking()
                when {
                    onQuotex && (scanner.active || indicators.active || now < badgeOffUntil) -> overlay.hideBadge()
                    onQuotex -> {
                        val lock = prefs.activeLock()
                        val bal = if (prefs.lastBalance.isNaN()) "—" else money(prefs.lastBalance)
                        val ago = if (lastBalanceAt == 0L) "-" else "${(now - lastBalanceAt) / 1000}s"
                        val st = if (lock != null) L.t("مقفول", "LOCKED") else L.t("خسارات ${prefs.dayState.lossStreak}/${prefs.lossesInRow}", "losses ${prefs.dayState.lossStreak}/${prefs.lossesInRow}")
                        val acc = if (prefs.isDemo) L.t("ديمو", "DEMO") else L.t("حقيقي", "LIVE")
                        overlay.showBadge("● " + L.t("الحارس يراقب", "Guard watching") + " · $acc · $bal ($ago) · $st", true, badgeY())
                    }
                    else -> overlay.hideBadge()
                }
            }
        } catch (e: Throwable) {
            try { Prefs(this).glassDiag = "poll error: " + e.javaClass.simpleName + " " + (e.message ?: "").take(120) } catch (x: Throwable) { }
        }
        handler.removeCallbacks(pollRunnable)
        handler.postDelayed(pollRunnable, POLL_MS)
    }

    private fun onStableBalance(prefs: Prefs, balance: Double) {
        lastBalanceAt = SystemClock.elapsedRealtime()
        val previous = prefs.lastBalance
        prefs.lastBalance = balance
        prefs.lastSeenAt = System.currentTimeMillis()
        glassOnBalance(prefs, previous, balance)
    }

    // ---------------- Glass layer ----------------

    /** A click on a Buy/Sell button inside Quotex (the user's own press). */
    private fun onClick(prefs: Prefs, event: AccessibilityEvent) {
        if (SystemClock.elapsedRealtime() - ownClickAt < 2_000L) return   // the scanner's own tap on a pair, not a trade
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
        val before = com.tradeguard.app.guard.OpenStakes.parse(prefs.openStakes)
        // Results, one per trade: time over with nothing back = loss; money back = win (or even).
        val results = ArrayList<Pair<String, Double>>()
        before.items.filter { it.second <= now }.forEach { results.add("loss" to -it.first) }
        var stakes = before.expire(now)
        if (normalMove && balance < previous - 0.009) {
            // Stake taken by a new trade: not a loss until the trade's time is over.
            val sec = maxOf(prefs.tradeSeconds, 5)
            stakes = stakes.add(previous - balance, now + sec * 1000L + STAKE_GRACE_MS)
            if (SystemClock.elapsedRealtime() - lastPressAt > 3000) startPressLock(prefs, "?", previous, previous - balance)
        } else if (normalMove && balance > previous + 0.009 && stakes.items.isNotEmpty()) {
            val stake = stakes.items.first().first
            val profit = (balance - previous) - stake
            results.add((if (profit > 0.004) "win" else if (profit < -0.004) "loss" else "even") to profit)
            stakes = stakes.closeOldest()   // a trade paid back (win or refund)
        } else if (normalMove && balance > previous + 0.009 && stakes.items.isEmpty() &&
            com.tradeguard.app.guard.TradeLog.hasOpenDue(prefs.tradeLog, now)) {
            // The stake drop was never seen (opened and paid between two readings): the rise is the win.
            results.add("win" to (balance - previous))
        } else if (!normalMove && !previous.isNaN()) {
            stakes = com.tradeguard.app.guard.OpenStakes()   // account switched
        }
        val stakesText = stakes.format()
        if (stakesText != prefs.openStakes) prefs.openStakes = stakesText
        // What the balance really is once open trades are counted back in.
        val effective = balance + stakes.total
        prefs.addBalancePoint(now, effective)

        var state = prefs.hourState
        if (!previous.isNaN() && previous > 0 && kotlin.math.abs(balance - previous) / previous > prefs.jumpResetFraction) {
            state = state.copy(baseline = Double.NaN)   // account switched: new hour baseline
        }
        if (!prefs.hourLockEnabled) { if (state != prefs.hourState) prefs.hourState = state; return }

        val settled = now >= prefs.lastTradeAt + prefs.lastTradeLenSec * 1000L + SETTLE_GRACE_MS
        val zone = ZoneId.systemDefault()
        var day = prefs.dayState
        for ((status, profit) in results) {
            prefs.tradeLog = com.tradeguard.app.guard.TradeLog.settleOldest(prefs.tradeLog, status, profit)
            val (d2, dev) = DayGuard.onResult(day, status, now, prefs.lossesInRow, prefs.streakLockMinutes)
            day = d2
            if (dev is DayGuard.Event.Streak) {
                prefs.unlockNotified = false
                Notifier.show(this, (if (prefs.isDemo) L.t("ديمو: ", "Demo: ") else "") + L.t("خسرت ${dev.losses} صفقات ورا بعض", "${dev.losses} losses in a row"),
                    L.t("كيوتكس مقفول لحد الساعة ${clock(dev.until)}. ارتاح وارجع بعقل صافي.", "Quotex is locked until ${clock(dev.until)}. Take a break."))
                ensureTicking()
            }
        }
        com.tradeguard.app.guard.TradeLog.expireOld(prefs.tradeLog, now).let { if (it != prefs.tradeLog) prefs.tradeLog = it }
        val settledNow = now >= prefs.lastTradeAt + prefs.lastTradeLenSec * 1000L + SETTLE_GRACE_MS
        if (!previous.isNaN() && previous > 0 && kotlin.math.abs(balance - previous) / previous > prefs.jumpResetFraction) {
            day = day.copy(baseline = Double.NaN)   // account switched
        }
        val (d3, gev) = DayGuard.evaluate(day, effective, now, zone, prefs.dailyGoalPct, settledNow)
        day = d3
        if (day != prefs.dayState) prefs.dayState = day
        if (gev is DayGuard.Event.Goal) {
            prefs.unlockNotified = false
            Notifier.show(this, L.t("وصلت هدف اليوم ${pct(gev.pct)}", "Daily goal reached ${pct(gev.pct)}"),
                L.t("ممتاز. كيوتكس مقفول لآخر اليوم. خلّي الربح بجيبتك.", "Well done. Quotex is locked for the rest of the day. Keep the profit."))
            ensureTicking()
        }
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

    /** Never let one bad tick stop the glass: log the error and keep going. */
    private fun tick() {
        try { tickInner() } catch (e: Throwable) {
            try {
                Prefs(this).glassDiag = clock(System.currentTimeMillis()) + " · tick error: " + e.javaClass.simpleName + " " + (e.message ?: "").take(150)
                lastDiagAt = SystemClock.elapsedRealtime()
            } catch (x: Throwable) { }
            ticking = true
            handler.postDelayed(tickRunnable, 1000L)
        }
    }

    private fun tickInner() {
        ticking = false
        L.load(this)
        com.tradeguard.app.ui.Ui.load(this)
        val prefs = Prefs(this)
        val now = System.currentTimeMillis()
        val lock = prefs.activeLock(now)
        val locked = lock != null
        val pressLeft = pressUntil - SystemClock.elapsedRealtime()
        val prearmed = prefs.lossesInRow > 0 && prefs.dayState.lossStreak >= prefs.lossesInRow - 1 &&
            prefs.openStakes.isNotBlank()
        val waitResult = prefs.pressLockEnabled && pressLeft <= 0 && prearmed
        val pressActive = prefs.pressLockEnabled && (pressLeft > 0 || prearmed)
        val testLeft = testUntil - SystemClock.elapsedRealtime()
        if (testLeft > 0) {
            overlay.hidePress()
            overlay.showLock(
                title = L.t("تجربة الزجاج", "Glass test"),
                body = L.t("إذا شايف هاد فوق كيوتكس وما بتقدر تكبس، القفل شغّال.", "If you see this over Quotex and cannot press, the lock works.") + "\n" + ((testLeft + 999) / 1000) + " s",
                titleColor = com.tradeguard.app.ui.Ui.PRIMARY,
                onLeave = { testUntil = 0L; overlay.hideLock() },
            )
            writeGlassDiag(prefs, locked, null)
            ticking = true
            handler.postDelayed(tickRunnable, TICK_MS)
            return
        }
        for (lp in listOf(Prefs(this, Prefs.LIVE), Prefs(this, Prefs.DEMO))) {
            if (lp.activeLock(now) == null && !lp.unlockNotified && lp.lastLockEnd in 1..now) {
                lp.unlockNotified = true
                Notifier.show(this, (if (lp.isDemo) L.t("ديمو: ", "Demo: ") else "") + L.t("انفتح القفل", "Unlocked"), L.t("بتقدر ترجع تتداول بانضباط.", "You can trade again, with discipline."))
            }
        }
        val stakeRule = stakeRuleActive(prefs)
        // LIVE and the balance is not read (or old): cover Buy/Sell until it is. Safe side.
        val balUnknown = !prefs.isDemo && SystemClock.elapsedRealtime() - lastQuotexAt < 4_000L &&
            (prefs.lastBalance.isNaN() || now - prefs.lastSeenAt > 15_000L)
        val onQuotexNow = ARMED_GLASS && SystemClock.elapsedRealtime() - lastQuotexAt < 2_500L && buttons != null
        if (!locked && !pressActive && !stakeRule && !onQuotexNow && !balUnknown) {
            overlay.hideAll()
            lockFrontSince = 0L
            writeGlassDiag(prefs, false, null)
            return
        }
        val front = quotexInFront(prefs)
        writeGlassDiag(prefs, locked, front)

        // 1) Lock: full-screen glass, and if Quotex stays open anyway, send the user to the home screen.
        val switching = locked && !prefs.isDemo && SystemClock.elapsedRealtime() < demoSwitchUntil
        if (locked && front && !switching) {
            val l = lock!!
            val left = (l.until - now) / 1000
            val title = when (l.reason) {
                HourGuard.TP -> L.t("وصلت ربح الساعة", "Hour profit reached")
                HourGuard.SL -> L.t("وصلت خسارة الساعة", "Hour loss limit reached")
                DayGuard.GOAL -> L.t("وصلت هدف اليوم", "Daily goal reached")
                else -> L.t("خسارتين ورا بعض", "Losses in a row")
            }
            val good = l.reason == HourGuard.TP || l.reason == DayGuard.GOAL
            overlay.showLock(
                title = title,
                body = L.t("كيوتكس مقفول لحد الساعة ${clock(l.until)}", "Quotex is locked until ${clock(l.until)}") +
                    "\n" + L.t("باقي", "Left") + " " + String.format(Locale.US, "%d:%02d:%02d", left / 3600, left / 60 % 60, left % 60),
                titleColor = if (good) com.tradeguard.app.ui.Ui.GREEN else com.tradeguard.app.ui.Ui.RED,
                onLeave = { leaveNow() },
                extra = if (prefs.isDemo) listOf(L.t("فك القفل (ديمو)", "Unlock (demo)") to {
                    Prefs(this, Prefs.DEMO).unlockDemo(); overlay.hideLock(); ensureTicking()
                }) else listOf(L.t("روح عالديمو", "Switch to demo") to {
                    demoSwitchUntil = SystemClock.elapsedRealtime() + DEMO_SWITCH_MS; lockFrontSince = 0L; overlay.hideLock(); ensureTicking()
                }),
            )
            if (lockFrontSince == 0L) lockFrontSince = now
            if (now - lockFrontSince > KICK_AFTER_MS) {
                lockFrontSince = 0L
                leaveNow()
                if (kickNoticeFor != l.until) {
                    kickNoticeFor = l.until
                    Notifier.show(this, L.t("كيوتكس مقفول", "Quotex is locked"), L.t("رجعتك للشاشة الرئيسية. بيفتح الساعة ${clock(l.until)}.", "Sent you to the home screen. It opens at ${clock(l.until)}."))
                }
            }
        } else {
            overlay.hideLock()
            lockFrontSince = 0L
        }

        // 2) Buy/Sell glass: a trade is running, or the stake is above the limit.
        val over = stakeRule && stakeValue > maxStakeNow(prefs) + 0.004
        if (switching && front) {
            val sec = (demoSwitchUntil - SystemClock.elapsedRealtime() + 999) / 1000
            overlay.showPress(pressArea(), L.t("الحقيقي مقفول · بدّل للديمو ($sec ث)", "Live is locked · switch to demo ($sec s)"))
        } else if (!locked && front && pressActive) {
            val sec = (pressLeft + 999) / 1000
            overlay.showPress(pressArea(), if (waitResult) L.t("استنى النتيجة", "Waiting for the result") else L.t("استنى $sec ث", "Wait $sec s"))
        } else if (!locked && front && balUnknown) {
            overlay.showPress(pressArea(), L.t("الحارس عم يقرأ الرصيد…", "Guard is reading the balance…"))
        } else if (!locked && front && over) {
            overlay.showPress(pressArea(), L.t("المبلغ أكبر من الحد ${money(maxStakeNow(prefs))}", "Stake above limit ${money(maxStakeNow(prefs))}"))
        } else overlay.hidePress()

        // 3) Stake "+" glass: one more step would pass the limit.
        val pr = plusRect
        if (!locked && front && stakeRule && pr != null && stakeValue + 1.0 > maxStakeNow(prefs) + 0.004) {
            val pad = (4 * resources.displayMetrics.density).toInt()
            overlay.showPlus(Rect(pr.left - pad, pr.top - pad, pr.right + pad, pr.bottom + pad))
        } else overlay.hidePlus()

        // 4) Armed glass (pass on ONE tap) is OFF: Sameh found it slow (2026-12-09). The glass comes after the press.
        if (ARMED_GLASS && !locked && front && !pressActive && !over && !forwarding && buttons != null) overlay.showArmed(pressArea()) { x, y -> forwardTap(x, y) }
        else overlay.hideArmed()
        overlay.hideBanner()

        ticking = true
        handler.postDelayed(tickRunnable, TICK_MS)
    }

    private var forwarding = false

    /**
     * The user tapped the armed glass. Start the one-trade lock FIRST (so a second tap hits the locked
     * glass), then hand this one tap to the Quotex button under the finger. The guard never taps by itself.
     */
    private fun forwardTap(x: Float, y: Float) {
        val prefs = Prefs(this)
        if (SystemClock.elapsedRealtime() < pressUntil || prefs.activeLock() != null || forwarding) return
        val root = appRoot() ?: return
        val hit = nodeAt(root, x.toInt(), y.toInt(), 0)
        var target = hit
        while (target != null && !target.isClickable) target = target.parent
        val texts = ArrayList<String>()
        fun gather(n: AccessibilityNodeInfo?, d: Int) {
            if (n == null || d > 6) return
            n.text?.let { texts.add(it.toString()) }; n.contentDescription?.let { texts.add(it.toString()) }
            for (i in 0 until n.childCount) gather(n.getChild(i), d + 1)
        }
        gather(target ?: hit, 0)
        // Buy is on the left, Sell on the right (Quotex layout) when the label can't be read.
        val b = buttons
        val dir = texts.firstNotNullOfOrNull { TradeScreen.direction(it) }
            ?: if (b != null) (if (x < (b.left + b.right) / 2f) "BUY" else "SELL") else "?"
        startPressLock(prefs, dir, prefs.lastBalance)
        val clicked = try { target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true } catch (e: Exception) { false }
        if (clicked) { handler.post(tickRunnable); return }
        // Fallback: a real tap at the same point. Glass steps aside for that one tap only.
        forwarding = true
        overlay.hideArmed(); overlay.hidePress()
        val path = android.graphics.Path().apply { moveTo(x, y) }
        val g = android.accessibilityservice.GestureDescription.Builder()
            .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 60)).build()
        val done = object : GestureResultCallback() {
            override fun onCompleted(d: android.accessibilityservice.GestureDescription?) { forwarding = false; ensureTicking() }
            override fun onCancelled(d: android.accessibilityservice.GestureDescription?) { forwarding = false; ensureTicking() }
        }
        if (!dispatchGesture(g, done, null)) { forwarding = false; ensureTicking() }
    }

    /** Deepest node whose bounds hold (x, y). */
    private fun nodeAt(n: AccessibilityNodeInfo?, x: Int, y: Int, depth: Int): AccessibilityNodeInfo? {
        if (n == null || depth > MAX_DEPTH) return null
        val r = Rect(); n.getBoundsInScreen(r)
        if (!r.contains(x, y)) return null
        for (i in n.childCount - 1 downTo 0) nodeAt(n.getChild(i), x, y, depth + 1)?.let { return it }
        return n
    }

    /** Stake rule applies: a limit is set, a balance is known, and the stake field was seen just now. */
    private fun stakeRuleActive(prefs: Prefs): Boolean =
        prefs.maxStakePct > 0 && !prefs.lastBalance.isNaN() && !stakeValue.isNaN() &&
            SystemClock.elapsedRealtime() - stakeSeenAt < 5_000L

    private fun maxStakeNow(prefs: Prefs): Double = DayGuard.maxStake(prefs.effectiveBalance, prefs.maxStakePct)
    private fun leaveNow() {
        leaveUntil = SystemClock.elapsedRealtime() + 2_000L
        overlay.hideLock(); overlay.hidePress(); overlay.hidePlus()
        performGlobalAction(GLOBAL_ACTION_HOME)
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
            append(" · ev=").append(lastEventPkg).append(" q=").append(quotexPkg ?: "-")
            append(" · glass=").append(if (overlay.lockShowing) "shown" else "none")
            if (overlay.mode.isNotEmpty()) append('(').append(overlay.mode).append(')')
            if (overlay.lastError.isNotEmpty()) append(" · err=").append(overlay.lastError.take(120))
        }
    }

    // ---------------- Pair scanner hooks ----------------
    val scanner: PairScanner by lazy { PairScanner(this) }
    private var ownClickAt = 0L
    private var badgeOffUntil = 0L

    fun markOwnClick() { ownClickAt = SystemClock.elapsedRealtime() }
    fun hideBadgeFor(ms: Long) { badgeOffUntil = SystemClock.elapsedRealtime() + ms; overlay.hideBadge() }
    fun tradeRunning() = SystemClock.elapsedRealtime() < pressUntil
    /** The app Quotex runs in is the focused full-screen app (any page of it, e.g. the pair list). */
    fun quotexAppFront(): Boolean {
        val fw = frontWindow() ?: return false
        val pkg = Prefs(this).lastQuotexPkg
        return pkg.isNotEmpty() && fw.first.pkg == pkg && com.tradeguard.app.guard.FrontGate.eligible(fw.first)
    }
    fun quotexFront(): Boolean = try { quotexInFront(Prefs(this)) } catch (e: Exception) { false }
    fun pressBackOnce() { performGlobalAction(GLOBAL_ACTION_BACK) }

    /** Opens the app Quotex last ran in (the Quotex web app, or the browser it lives in). */
    fun launchQuotex(): Boolean {
        val pkg = Prefs(this).lastQuotexPkg.ifEmpty { quotexPkg ?: "" }
        if (pkg.isEmpty()) return false
        if (pkg in BROWSERS) return false   // Quotex from "Add to home screen": opening Chrome is not Quotex
        return try {
            val i = packageManager.getLaunchIntentForPackage(pkg) ?: return false
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i); true
        } catch (e: Exception) { false }
    }

    /** Every text on screen now (visible or not) with its node. Null if no app window. */
    fun readNodes(): List<Pair<TradeScreen.Item, AccessibilityNodeInfo>>? {
        val root = appRoot() ?: return null
        val pkg = root.packageName?.toString() ?: return null
        if (neverLock(pkg)) return null
        val scan = Scan()
        collect(root, scan, 0)
        return scan.texts.zip(scan.textNodes)
    }

    /** Visible clickable nodes of the app on screen (also those without text), with their bounds. */
    fun clickables(): List<Pair<Rect, AccessibilityNodeInfo>> {
        val root = appRoot() ?: return emptyList()
        val out = ArrayList<Pair<Rect, AccessibilityNodeInfo>>()
        fun walk(n: AccessibilityNodeInfo?, d: Int) {
            if (n == null || d > MAX_DEPTH || out.size > 400) return
            if (n.isClickable && n.isVisibleToUser) { val r = Rect(); n.getBoundsInScreen(r); if (!r.isEmpty) out.add(r to n) }
            for (i in 0 until n.childCount) walk(n.getChild(i), d + 1)
        }
        walk(root, 0)
        return out
    }

    /** The Quotex pair list is open: 2+ visible pair names with a payout % beside them. */
    fun listOpen(): Boolean {
        val n = readNodes() ?: return false
        val vis = n.filter { it.second.isVisibleToUser }
            .map { com.tradeguard.app.scan.PairList.Item(it.first.text, it.first.left, it.first.top, it.first.right, it.first.bottom) }
        return com.tradeguard.app.scan.PairList.rows(vis).size >= 2
    }

    /** Pair shown in the trade panel now (the lowest visible pair name). */
    fun currentPair(): String {
        val n = readNodes() ?: return lastPair
        return n.filter { it.second.isVisibleToUser && com.tradeguard.app.scan.PairList.isPairName(it.first.text) }
            .maxByOrNull { it.first.top }?.first?.text?.trim() ?: lastPair
    }

    /** Buy/Sell buttons with a safety margin: the scanner never taps inside. */
    fun buySellArea(): Rect? {
        val b = buttons ?: return null
        val pad = (16 * resources.displayMetrics.density).toInt()
        return Rect(b.left - pad, b.top - pad, b.right + pad, b.bottom + pad)
    }

    /** Chart area in screenshot pixels: under the header, above the time axis and pair row, left of the price strip. */
    fun chartRegion(): com.tradeguard.app.scan.CandleReader.Region? {
        val wm = getSystemService(android.view.WindowManager::class.java)
        val full = if (android.os.Build.VERSION.SDK_INT >= 30) wm.maximumWindowMetrics.bounds
            else Rect(0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        val w = full.width(); val h = full.height()
        val pairRowTop = readNodes()?.filter { it.second.isVisibleToUser && com.tradeguard.app.scan.PairList.isPairName(it.first.text) }
            ?.maxByOrNull { it.first.top }?.first?.top ?: -1
        val bottom = if (pairRowTop > h / 2) pairRowTop - (h * 0.045).toInt() else (h * 0.62).toInt()
        val top = (h * 0.12).toInt()
        if (bottom - top < h / 5) return null
        return com.tradeguard.app.scan.CandleReader.Region(0, top, (w * 0.86).toInt(), bottom)
    }

    fun overlayScan(text: String?) {
        if (text == null) { overlay.hideScan(); return }
        overlay.showScan(text, found = false) { scanner.stop(L.t("وقّفت البحث", "You stopped the scan")) }
    }

    /** Bottom bar with a Stop button for any guard task (indicator setup). null = hide. */
    fun overlayTask(text: String?, onStop: () -> Unit) {
        if (text == null) { overlay.hideScan(); return }
        overlay.showScan(text, found = false) { onStop() }
    }

    val indicators: IndicatorSetup by lazy { IndicatorSetup(this) }

    /** Buy/Sell are on screen right now (not hidden under a Quotex page like the pair or indicator list). */
    fun buySellVisibleNow(): Boolean {
        val n = readNodes() ?: return false
        val vis = n.filter { it.second.isVisibleToUser }.map { it.first }
        return TradeScreen.findButtons(vis, resources.displayMetrics.heightPixels, TradeScreen.words(Prefs(this).buttonWords)) != null
    }

    fun overlayScanFound(text: String) {
        overlay.showScan(text, found = true) { overlay.hideScan() }   // stays until OK (so it can be screenshotted)
    }

    /** Root of the app window under our glass: never our own overlay windows. */
    private var panelPkg: String? = null
    private var panelSeenAt = 0L   // elapsedRealtime when the trade panel was last seen

    /** The focused window (input focus, else active). Our own glass never takes focus. */
    private fun frontWindow(): Pair<com.tradeguard.app.guard.FrontGate.Win, AccessibilityNodeInfo?>? {
        return try {
            val ws = windows
            val w = ws.firstOrNull { it.isFocused } ?: ws.firstOrNull { it.isActive } ?: return null
            val r = Rect(); w.getBoundsInScreen(r)
            val dm = resources.displayMetrics
            val area = r.width().toDouble() * r.height() / (dm.widthPixels.toDouble() * dm.heightPixels)
            val root = if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION) w.root else null
            val pip = android.os.Build.VERSION.SDK_INT >= 26 && w.isInPictureInPictureMode
            com.tradeguard.app.guard.FrontGate.Win(
                isApp = w.type == AccessibilityWindowInfo.TYPE_APPLICATION, focused = true, pip = pip,
                areaFraction = area, pkg = root?.packageName?.toString() ?: "",
            ) to root
        } catch (e: Exception) { null }
    }

    /** Quotex is the focused, full-screen app and its trade panel is fresh. */
    private fun quotexFrontNow(): Boolean {
        val fw = frontWindow() ?: return false
        return com.tradeguard.app.guard.FrontGate.isQuotexFront(fw.first, panelPkg, SystemClock.elapsedRealtime() - panelSeenAt)
    }

    private fun appRoot(): AccessibilityNodeInfo? {
        // Read only the focused full-screen app (never a floating mini window, PiP, dialog of another app or the shade).
        frontWindow()?.let { (w, root) -> return if (com.tradeguard.app.guard.FrontGate.eligible(w)) root else null }
        try {
            val dm = resources.displayMetrics
            val screenArea = dm.widthPixels.toLong() * dm.heightPixels
            val r = Rect()
            for (w in windows.sortedByDescending { it.layer }) {
                if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION && w.type != AccessibilityWindowInfo.TYPE_SYSTEM) continue
                if (android.os.Build.VERSION.SDK_INT >= 26 && w.isInPictureInPictureMode) continue
                w.getBoundsInScreen(r)
                val small = r.width().toLong() * r.height() < screenArea / 4
                val root = w.root ?: continue
                val p = root.packageName?.toString() ?: continue
                if (p == packageName) continue                       // our own glass (app-overlay mode)
                if (w.type == AccessibilityWindowInfo.TYPE_SYSTEM && small) continue  // status / navigation bar
                return root                                          // top window: another app, a dialog, the shade...
            }
        } catch (e: Exception) { }
        return try { rootInActiveWindow } catch (e: Exception) { null }
    }

    private fun quotexInFront(prefs: Prefs): Boolean {
        val fw = frontWindow()
        if (fw == null) { lastFrontPkg = "?"; lastFrontWhy = "no window"; return false }
        val (win, root0) = fw
        lastFrontPkg = win.pkg
        if (!com.tradeguard.app.guard.FrontGate.eligible(win)) { lastFrontWhy = "not a full focused app"; return false }
        val root = root0 ?: return false
        val pkg = win.pkg
        if (neverLock(pkg)) { lastFrontWhy = "system/home"; return false }
        if (!com.tradeguard.app.guard.FrontGate.quotexCapable(pkg, isBrowser(pkg), prefs.keywords)) { lastFrontWhy = "not a browser/Quotex app"; return false }
        if (SystemClock.elapsedRealtime() < leaveUntil) { lastFrontWhy = "just left"; return false }
        run {
            val now = SystemClock.elapsedRealtime()
            // Quotex ONLY when its trade panel (Buy/Sell + Timer) was seen in this same app a moment ago.
            if (com.tradeguard.app.guard.FrontGate.isQuotexFront(win, panelPkg, now - panelSeenAt)) { lastFrontWhy = "panel seen"; return true }
            if (now - lastActiveCheckAt < ACTIVE_CHECK_MS) return false
            lastActiveCheckAt = now
            val scan = Scan()
            collect(root, scan, 0)
            val h = resources.displayMetrics.heightPixels
            val box = TradeScreen.findButtons(scan.texts, h, TradeScreen.words(prefs.buttonWords))
            val isQuotex = box != null && TradeScreen.findTimerSeconds(scan.texts, h, box) != null
            lastActiveResult = isQuotex
            lastFrontWhy = "scan n=${scan.nodes} kw=${scan.mentionsKeyword(prefs.keywords)} btn=${box != null}"
            quotexPagePkg = pkg
            quotexPageAt = if (isQuotex) now else 0L
            if (isQuotex) { panelPkg = pkg; panelSeenAt = now }
            if (isQuotex && box != null) buttons = Rect(box.left, box.top, box.right, box.bottom)
            return isQuotex
        }
    }

    /** Badge height on screen: at the top of the chart (under the pair row), never behind the camera. */
    private fun badgeY(): Int {
        val d = resources.displayMetrics.density
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        val bar = if (id > 0) resources.getDimensionPixelSize(id) else (28 * d).toInt()
        val floor = bar + (48 * d).toInt()
        val h = resources.displayMetrics.heightPixels
        return if (pairBottom in floor..(h / 2)) pairBottom + (4 * d).toInt() else floor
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
        val textNodes = ArrayList<AccessibilityNodeInfo>()   // same order as texts
        val candNodes = ArrayList<AccessibilityNodeInfo>()   // same order as candidates
        val accountLabels = ArrayList<Pair<String, Rect>>()   // visible "Demo" / "Live" words: account kind + place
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
            scan.textNodes.add(node)
            TradeScreen.accountKind(s)?.let { kind -> if (node.isVisibleToUser) scan.accountLabels.add(kind to Rect(rect)) }
            val money = BalanceParser.parseMoney(s)
            val plain = if (money == null) BalanceParser.parsePlain(s) else null
            val value = money ?: plain ?: continue
            scan.candidates.add(BalanceParser.Candidate(value, top, rect.left, s, hasCurrency = money != null))
            scan.candNodes.add(node)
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
        @Volatile var instance: ScreenWatcherService? = null
        private const val SCAN_IDLE_MS = 3000L
        private const val SCAN_BUSY_MS = 2000L
        private const val MIN_FULL_MS = 800L
        private const val POLL_MS = 300L
        private const val TICK_MS = 250L
        private const val PAGE_FRESH_MS = 4000L
        private const val ACTIVE_CHECK_MS = 1000L
        private const val KICK_AFTER_MS = 3000L
        private const val DEMO_SWITCH_MS = 30_000L
        private const val ARMED_GLASS = false
        /** Wait this long after a trade should have closed before trusting the balance. */
        private const val SETTLE_GRACE_MS = 4000L
        /** After a trade's time, wait this long for Quotex to pay before counting the stake as lost. */
        private const val STAKE_GRACE_MS = 3500L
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
