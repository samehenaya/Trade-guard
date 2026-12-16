package com.tradeguard.app.core

import android.content.Context

/**
 * All editable settings and the live session state, in one place.
 * Later features (glass layer, rating bar) add their settings here too.
 */
/**
 * [ledger]: which account's records to use: [LIVE], [DEMO], or null = the account Quotex shows now.
 * Settings are shared; balance, trades, hours, locks and streak are kept apart per account.
 */
class Prefs(context: Context, private val ledger: String? = null) {
    private val sp = context.applicationContext.getSharedPreferences("trade_guard", Context.MODE_PRIVATE)

    /** Account Quotex shows now (LIVE when the label cannot be read: the safe side). */
    var currentAccount: String
        get() = sp.getString("account", LIVE) ?: LIVE
        set(v) = sp.edit().putString("account", v).apply()

    /** Zoom the Quotex chart out once when a chart opens (a view change only). Per account, default on. */
    var autoZoomOut: Boolean
        get() = sp.getBoolean(lk("auto_zoom_out"), true)
        set(v) = sp.edit().putBoolean(lk("auto_zoom_out"), v).apply()

    /** Accent colour of each account (Setup > App colours): green, yellow, aster, orbit, terra, nova. */
    var accentLive: String
        get() = sp.getString("accent_live", "green") ?: "green"
        set(v) = sp.edit().putString("accent_live", v).apply()
    var accentDemo: String
        get() = sp.getString("accent_demo", "yellow") ?: "yellow"
        set(v) = sp.edit().putString("accent_demo", v).apply()

    /** Which account the app screens show (header dropdown). */
    var viewAccount: String
        get() = sp.getString("view_account", LIVE) ?: LIVE
        set(v) = sp.edit().putString("view_account", v).apply()

    /** The account these records belong to. */
    val account: String get() = ledger ?: currentAccount
    val isDemo: Boolean get() = account == DEMO

    /** Key of a per-account record: live keys are the old names, demo keys get "demo_" in front. */
    private fun lk(k: String) = if (account == DEMO) "demo_$k" else k

    /** Demo only: delete every demo record (settings stay). Live keys are never touched. */
    fun resetDemo() {
        if (!isDemo) return
        val keep = setOf("demo_losses_in_row", "demo_streak_lock_min", "demo_max_stake_pct", "demo_auto_zoom_out")
        val e = sp.edit()
        for (k in sp.all.keys) if (k.startsWith("demo_") && k !in keep) e.remove(k)
        e.apply()
    }

    /** Demo only: lift the lock and clear the losing streak, so the current settings start fresh. */
    fun unlockDemo() {
        if (!isDemo) return
        dayState = dayState.copy(lockUntil = 0L, reason = "", lossStreak = 0)
        hourState = hourState.copy(lockUntil = 0L, reason = "")
        unlockNotified = true
    }

    // ---- Editable settings ----

    /** Profit target in account currency (USD). Alert fires when balance - start >= this. */
    var profitTarget: Double
        get() = getDouble(KEY_TARGET, 30.0)
        set(v) = putDouble(KEY_TARGET, v)

    /** Words (comma separated) that identify Quotex: in the package name, or in the screen text inside a browser. */
    var packageKeyword: String
        get() = sp.getString(KEY_PKG, DEFAULT_KEYWORDS) ?: DEFAULT_KEYWORDS
        set(v) = sp.edit().putString(KEY_PKG, v.trim().ifEmpty { DEFAULT_KEYWORDS }).apply()

    val keywords: List<String>
        get() = packageKeyword.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }

    /** Packages the user marked (or the app detected) as Quotex. */
    var watchedPackages: Set<String>
        get() = sp.getStringSet(KEY_WATCHED, emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet(KEY_WATCHED, v).apply()

    /** Recently opened apps, "package|label" per line, newest first. */
    var recentApps: String
        get() = sp.getString(KEY_RECENT, "") ?: ""
        set(v) = sp.edit().putString(KEY_RECENT, v).apply()

    /** Short report of what the watcher saw in the Quotex window. */
    var glassDiag: String
        get() = sp.getString("glass_diag", "") ?: ""
        set(v) = sp.edit().putString("glass_diag", v).apply()

    /** Wall-clock time the service last showed it is alive (written every ~2 s). */
    var heartbeat: Long
        get() = sp.getLong("heartbeat", 0L)
        set(v) = sp.edit().putLong("heartbeat", v).apply()

    var lastDiagnostics: String
        get() = sp.getString(KEY_DIAG, "") ?: ""
        set(v) = sp.edit().putString(KEY_DIAG, v).apply()

    /** Only money values in the top part of the screen count as the balance (0.35 = top 35%). */
    var topRegionFraction: Double
        get() = getDouble(KEY_TOP, 0.35)
        set(v) = putDouble(KEY_TOP, v.coerceIn(0.05, 1.0))

    /** A jump bigger than this fraction of the balance (e.g. switching demo/live) restarts the session. */
    var jumpResetFraction: Double
        get() = getDouble(KEY_JUMP, 0.5)
        set(v) = putDouble(KEY_JUMP, v)

    // ---- Session state ----

    var sessionActive: Boolean
        get() = sp.getBoolean(KEY_ACTIVE, false)
        set(v) = sp.edit().putBoolean(KEY_ACTIVE, v).apply()

    /** Balance at session start. NaN = will be taken from the next reading. */
    var baseline: Double
        get() = getDouble(KEY_BASE, Double.NaN)
        set(v) = putDouble(KEY_BASE, v)

    var alerted: Boolean
        get() = sp.getBoolean(KEY_ALERTED, false)
        set(v) = sp.edit().putBoolean(KEY_ALERTED, v).apply()

    var lastBalance: Double
        get() = getDouble(lk(KEY_LAST), Double.NaN)
        set(v) = putDouble(lk(KEY_LAST), v)

    var lastSeenAt: Long
        get() = sp.getLong(lk(KEY_SEEN), 0L)
        set(v) = sp.edit().putLong(lk(KEY_SEEN), v).apply()

    /** What the watcher saw last time (for checking that it reads the right number). */
    var lastCandidates: String
        get() = sp.getString(KEY_CANDS, "") ?: ""
        set(v) = sp.edit().putString(KEY_CANDS, v).apply()

    // ---- Glass layer (feature 2) ----

    /** Hourly stop: lock Quotex until the next full hour after +tp% or -sl% in the current hour. */
    /** Always on: a discipline tool has no off switch. */
    val hourLockEnabled: Boolean get() = true

    /** Hourly profit / loss locks. 0 = off (default since the day rules, 2026-12-09). */
    var hourTpPct: Double
        get() = getDouble("hour_tp_pct", 0.0)
        set(v) = putDouble("hour_tp_pct", v.coerceIn(0.0, 100.0))

    var hourSlPct: Double
        get() = getDouble("hour_sl_pct", 0.0)
        set(v) = putDouble("hour_sl_pct", v.coerceIn(0.0, 100.0))

    // ---- Day rules (DayGuard) ----

    /** Daily goal in percent of the day's first balance. Reached = locked until the end of the day. 0 = off. */
    var dailyGoalPct: Double
        get() = getDouble("daily_goal_pct", 0.0)
        set(v) = putDouble("daily_goal_pct", v.coerceIn(0.0, 1000.0))

    /** Losing trades in a row that lock Quotex. 0 = off. */
    var lossesInRow: Int
        get() = sp.getInt(lk("losses_in_row"), 2)
        set(v) = sp.edit().putInt(lk("losses_in_row"), v.coerceIn(0, 20)).apply()

    /** How long the losing-streak lock lasts, in minutes. */
    var streakLockMinutes: Int
        get() = sp.getInt(lk("streak_lock_min"), 60)
        set(v) = sp.edit().putInt(lk("streak_lock_min"), v.coerceIn(1, 24 * 60)).apply()

    /** Biggest stake, in percent of the balance. 0 = off. */
    var maxStakePct: Double
        get() = getDouble(lk("max_stake_pct"), 2.0)
        set(v) = putDouble(lk("max_stake_pct"), v.coerceIn(0.0, 100.0))

    var dayState: com.tradeguard.app.guard.DayGuard.State
        get() = com.tradeguard.app.guard.DayGuard.State(
            dayStart = sp.getLong(lk("dg_start"), 0L),
            baseline = getDouble(lk("dg_base"), Double.NaN),
            lockUntil = sp.getLong(lk("dg_until"), 0L),
            reason = sp.getString(lk("dg_reason"), "") ?: "",
            lossStreak = sp.getInt(lk("dg_streak"), 0),
        )
        set(v) {
            sp.edit().putLong(lk("dg_start"), v.dayStart).putLong(lk("dg_until"), v.lockUntil)
                .putString(lk("dg_reason"), v.reason).putInt(lk("dg_streak"), v.lossStreak).apply()
            putDouble(lk("dg_base"), v.baseline)
        }

    /** The lock that is on now (the one that ends last), or null. reason: tp, sl, goal, streak. */
    data class Lock(val until: Long, val reason: String)

    fun activeLock(now: Long = System.currentTimeMillis()): Lock? {
        val h = hourState; val d = dayState
        val a = if (now < h.lockUntil) Lock(h.lockUntil, h.reason) else null
        val b = if (now < d.lockUntil) Lock(d.lockUntil, d.reason) else null
        return listOfNotNull(a, b).maxByOrNull { it.until }
    }

    /** Last time any lock ended (for the "unlocked" notice). */
    val lastLockEnd: Long get() = maxOf(hourState.lockUntil, dayState.lockUntil)

    /** One-time switch to the day rules: the old hourly limits are turned off. */
    fun migrateRules() {
        if (!sp.getBoolean("rules_v2", false)) {
            putDouble("hour_tp_pct", 0.0); putDouble("hour_sl_pct", 0.0)
            sp.edit().putBoolean("rules_v2", true).apply()
        }
        // v3 (Sameh, 2026-12-09): the ONLY lock is the losing streak. No daily goal, no hourly %.
        if (!sp.getBoolean("rules_v3", false)) {
            putDouble("hour_tp_pct", 0.0); putDouble("hour_sl_pct", 0.0); putDouble("daily_goal_pct", 0.0)
            val d = dayState
            if (d.reason == com.tradeguard.app.guard.DayGuard.GOAL) dayState = d.copy(lockUntil = 0L, reason = "")
            val h = hourState
            if (h.lockUntil > 0) hourState = h.copy(lockUntil = 0L, reason = "")
            sp.edit().putBoolean("rules_v3", true).putBoolean(lk("unlock_notified"), true).apply()
        }
        // v5 (Sameh, 2026-12-09): separate LIVE and DEMO records. Everything recorded so far was on the
        // demo account, so it moves to the demo records and LIVE starts from zero.
        if (!sp.getBoolean("rules_v5", false)) {
            val e = sp.edit()
            for ((k, v) in sp.all) {
                if (k !in LEDGER_KEYS) continue
                when (v) {
                    is String -> e.putString("demo_$k", v)
                    is Long -> e.putLong("demo_$k", v)
                    is Int -> e.putInt("demo_$k", v)
                    is Boolean -> e.putBoolean("demo_$k", v)
                }
                e.remove(k)
            }
            e.putBoolean("rules_v5", true).apply()
        }
        // v6: each account has its own rules (start: demo = live = the rules set now).
        // Quotex is only a browser / web app now: forget apps that were once taken for Quotex.
        if (!sp.getBoolean("rules_v6", false)) {
            val e = sp.edit()
            for (k in listOf("losses_in_row", "streak_lock_min", "max_stake_pct")) {
                when (val v = sp.all[k]) { is Int -> e.putInt("demo_$k", v); is Long -> e.putLong("demo_$k", v) }
            }
            e.remove(KEY_WATCHED).putBoolean("rules_v6", true).apply()
        }
        // v8 (Sameh): dark is the main theme again; ivory stays as the light option.
        if (!sp.getBoolean("rules_v8", false)) sp.edit().putBoolean("dark_theme", true).putBoolean("rules_v8", true).apply()
        // v7: the calm ivory theme is the default now (dark stays in the menu).
        // (v7 is replaced by v8.)
        // v4: max stake 2% of the balance.
        if (!sp.getBoolean("rules_v4", false)) {
            putDouble("max_stake_pct", 2.0)
            sp.edit().putBoolean("rules_v4", true).apply()
        }
    }

    /** One press per trade: glass over Buy/Sell for the trade time after each press. */
    val pressLockEnabled: Boolean get() = true

    /** Read the trade time from the Quotex Timer field; otherwise use [manualTradeSeconds]. */
    val useScreenTimer: Boolean get() = true

    var manualTradeSeconds: Int
        get() = sp.getInt("manual_trade_sec", 5)
        set(v) = sp.edit().putInt("manual_trade_sec", v.coerceIn(1, 4 * 3600)).apply()

    /** Words on the Buy/Sell buttons (comma separated). */
    var buttonWords: String
        get() = sp.getString("button_words", null) ?: com.tradeguard.app.guard.TradeScreen.DEFAULT_BUTTON_WORDS
        set(v) = sp.edit().putString("button_words", v.trim().ifEmpty { com.tradeguard.app.guard.TradeScreen.DEFAULT_BUTTON_WORDS }).apply()

    /** Last trade time read from the screen (seconds), 0 = never seen. */
    var lastTimerSeconds: Int
        get() = sp.getInt("last_timer_sec", 0)
        set(v) = sp.edit().putInt("last_timer_sec", v).apply()

    /** Whether the Buy/Sell buttons were found on the last Quotex screen. */
    var buttonsSeenAt: Long
        get() = sp.getLong("buttons_seen_at", 0L)
        set(v) = sp.edit().putLong("buttons_seen_at", v).apply()

    /** Buttons were seen on a Quotex screen in the last 30 minutes (other Quotex pages have none). */
    val buttonsFound: Boolean
        get() = System.currentTimeMillis() - buttonsSeenAt < 30 * 60_000L

    val tradeSeconds: Int
        get() = if (useScreenTimer && lastTimerSeconds > 0) lastTimerSeconds else manualTradeSeconds

    /** Wall-clock time of the last trade press, and its length, to know when no trade is open. */
    var lastTradeAt: Long
        get() = sp.getLong(lk("last_trade_at"), 0L)
        set(v) = sp.edit().putLong(lk("last_trade_at"), v).apply()

    var lastTradeLenSec: Int
        get() = sp.getInt(lk("last_trade_len"), 0)
        set(v) = sp.edit().putInt(lk("last_trade_len"), v).apply()

    /** Stakes of trades still open, see OpenStakes. */
    var openStakes: String
        get() = sp.getString(lk("open_stakes"), "") ?: ""
        set(v) = sp.edit().putString(lk("open_stakes"), v).apply()

    /** Balance with the stakes of still-open trades counted back in (what the hour is judged on). */
    val effectiveBalance: Double
        get() = lastBalance + com.tradeguard.app.guard.OpenStakes.parse(openStakes).expire(System.currentTimeMillis()).total

    /** Balance readings of the last 2 days for the chart: "ms:value;ms:value". */
    var balancePoints: String
        get() = sp.getString(lk("balance_points"), "") ?: ""
        set(v) = sp.edit().putString(lk("balance_points"), v).apply()

    fun addBalancePoint(ms: Long, v: Double) {
        val list = parsePoints(balancePoints)
        val last = list.lastOrNull()
        if (last != null && ms - last.first < 60_000L && kotlin.math.abs(last.second - v) < 0.005) return
        val kept = list.filter { ms - it.first < 48 * 3_600_000L }.takeLast(600) + (ms to v)
        balancePoints = kept.joinToString(";") { "${it.first}:${it.second}" }
    }

    /** Every trade, see TradeLog. */
    var tradeLog: String
        get() = sp.getString(lk("trade_log"), "") ?: ""
        set(v) = sp.edit().putString(lk("trade_log"), v).apply()

    /** "ar" or "en". */
    var language: String
        get() = sp.getString("language", "en") ?: "en"
        set(v) = sp.edit().putString("language", v).apply()

    /** Last versionCode we sent an "update available" notification for. */
    var notifiedUpdateCode: Long
        get() = sp.getLong("notified_update", 0L)
        set(v) = sp.edit().putLong("notified_update", v).apply()

    var darkTheme: Boolean
        get() = sp.getBoolean("dark_theme", true)
        set(v) = sp.edit().putBoolean("dark_theme", v).apply()

    /** Every hour of the last days, see HourLog. */
    var hourLog: String
        get() = sp.getString(lk("hour_log"), "") ?: ""
        set(v) = sp.edit().putString(lk("hour_log"), v).apply()

    /** The "unlocked" notification for the current lock was sent. */
    var unlockNotified: Boolean
        get() = sp.getBoolean(lk("unlock_notified"), true)
        set(v) = sp.edit().putBoolean(lk("unlock_notified"), v).apply()

    var hourState: com.tradeguard.app.guard.HourGuard.State
        get() = com.tradeguard.app.guard.HourGuard.State(
            hourStart = sp.getLong(lk("hg_start"), 0L),
            baseline = getDouble(lk("hg_base"), Double.NaN),
            lockUntil = sp.getLong(lk("hg_until"), 0L),
            reason = sp.getString(lk("hg_reason"), "") ?: "",
        )
        set(v) {
            sp.edit().putLong(lk("hg_start"), v.hourStart).putLong(lk("hg_until"), v.lockUntil)
                .putString(lk("hg_reason"), v.reason).apply()
            putDouble(lk("hg_base"), v.baseline)
        }

    // ---- Pair scanner (Setup > Pair scanner). Shared by both accounts. ----
    private fun int(k: String, d: Int) = sp.getInt(k, d)
    private fun setInt(k: String, v: Int) = sp.edit().putInt(k, v).apply()

    /** Only pairs paying at least this %. */
    var scanMinPayout: Int get() = int("scan_min_payout", 85); set(v) = setInt("scan_min_payout", v.coerceIn(1, 100))
    /** Which pairs: all / otc / real. */
    var scanPairs: String get() = sp.getString("scan_pairs", "all") ?: "all"; set(v) = sp.edit().putString("scan_pairs", v).apply()
    /** Simple mode: only N same-colour candles in a row (3 soldiers). The other numbers are kept but not used. Default on. */
    /** One pair every this many seconds. */
    var scanEverySec: Int get() = int("scan_every_sec", 15); set(v) = setInt("scan_every_sec", v.coerceIn(5, 300))
    /** A pair is checked again only after this many minutes (one round). */
    var scanRoundMin: Int get() = int("scan_round_min", 5); set(v) = setInt("scan_round_min", v.coerceIn(1, 60))
    /** Signals found by the scanner, newest first: time|pair|payout|UP/DOWN|in a row|rule|account|score|round|checked. */
    var scanSignals: String get() = sp.getString("scan_signals", "") ?: ""; set(v) = sp.edit().putString("scan_signals", v).apply()
    fun addSignal(line: String) { scanSignals = (listOf(line) + scanSignals.lines().filter { it.isNotBlank() }).take(300).joinToString("\n") }
    /** "Set burst indicators": one indicator per line, "Name: Label=Value, Label=Value" (scan/IndicatorSpec). */
    var indicatorSpec: String
        get() = sp.getString("ind_spec", com.tradeguard.app.scan.IndicatorSpec.DEFAULT) ?: com.tradeguard.app.scan.IndicatorSpec.DEFAULT
        set(v) = sp.edit().putString("ind_spec", v).apply()
    /** Press "Delete all" in Quotex first, so the chart has only these indicators. */
    var indicatorDeleteFirst: Boolean get() = sp.getBoolean("ind_delete_first", true); set(v) = sp.edit().putBoolean("ind_delete_first", v).apply()
    var indicatorLog: String get() = sp.getString("ind_log", "") ?: ""; set(v) = sp.edit().putString("ind_log", v).apply()
    var scanSimple: Boolean get() = sp.getBoolean("scan_simple", true); set(v) = sp.edit().putBoolean("scan_simple", v).apply()
    var scanCandles: Int get() = int("scan_candles", 3); set(v) = setInt("scan_candles", v.coerceIn(2, 8))
    var scanBigFactor: Double get() = getDouble("scan_big_factor", 1.5); set(v) = putDouble("scan_big_factor", v.coerceIn(1.0, 6.0))
    var scanMinBodyPct: Double get() = getDouble("scan_min_body_pct", 3.0); set(v) = putDouble("scan_min_body_pct", v.coerceIn(0.0, 30.0))
    var scanMaxWickPct: Int get() = int("scan_max_wick_pct", 50); set(v) = setInt("scan_max_wick_pct", v.coerceIn(0, 300))
    var scanMaxStreak: Int get() = int("scan_max_streak", 8); set(v) = setInt("scan_max_streak", v.coerceIn(2, 30))
    var scanCleanPct: Int get() = int("scan_clean_pct", 30); set(v) = setInt("scan_clean_pct", v.coerceIn(0, 100))
    /** Seconds to wait on a pair before the screenshot (chart loading). */
    var scanSettleSec: Int get() = int("scan_settle_sec", 3); set(v) = setInt("scan_settle_sec", v.coerceIn(1, 20))
    var scanMaxMinutes: Int get() = int("scan_max_min", 30); set(v) = setInt("scan_max_min", v.coerceIn(1, 240))
    var scanSetTimeframe: Boolean get() = sp.getBoolean("scan_set_tf", true); set(v) = sp.edit().putBoolean("scan_set_tf", v).apply()
    /** Texts of the 1-minute button in Quotex. */
    var scanTimeframeWords: String
        get() = sp.getString("scan_tf_words", "1m,m1,1 min,1 minute,1min,1 م,1 د") ?: ""
        set(v) = sp.edit().putString("scan_tf_words", v).apply()
    /** Texts of the button that opens the timeframe menu. */
    var scanTfOpenWords: String
        get() = sp.getString("scan_tf_open", "time frame,timeframe,chart settings,الإطار الزمني") ?: ""
        set(v) = sp.edit().putString("scan_tf_open", v).apply()
    var scanStatus: String get() = sp.getString("scan_status", "") ?: ""; set(v) = sp.edit().putString("scan_status", v).apply()
    var scanLog: String get() = sp.getString("scan_log", "") ?: ""; set(v) = sp.edit().putString("scan_log", v).apply()
    /** "time|pair|UP/DOWN|score" of the last clean chart found. */
    var scanLastFound: String get() = sp.getString("scan_last_found", "") ?: ""; set(v) = sp.edit().putString("scan_last_found", v).apply()
    /** The app Quotex last ran in (to open it from "Start scan"). */
    var lastQuotexPkg: String get() = sp.getString("last_quotex_pkg", "") ?: ""; set(v) = sp.edit().putString("last_quotex_pkg", v).apply()

    fun burstSettings() = com.tradeguard.app.scan.BurstRule.Settings(
        simple = scanSimple, candles = scanCandles, bigFactor = scanBigFactor, minBodyPct = scanMinBodyPct,
        maxWickPct = scanMaxWickPct, maxStreak = scanMaxStreak, cleanPct = scanCleanPct,
    )

    private fun getDouble(k: String, def: Double): Double =
        if (sp.contains(k)) java.lang.Double.longBitsToDouble(sp.getLong(k, 0L)) else def

    private fun putDouble(k: String, v: Double) =
        sp.edit().putLong(k, java.lang.Double.doubleToRawLongBits(v)).apply()

    companion object {
        fun parsePoints(t: String): List<Pair<Long, Double>> = t.split(';').mapNotNull { p ->
            val a = p.split(':'); if (a.size != 2) null else a[0].toLongOrNull()?.let { m -> a[1].toDoubleOrNull()?.let { m to it } }
        }
        private const val KEY_TARGET = "profit_target"
        private const val KEY_PKG = "package_keyword"
        private const val KEY_TOP = "top_region_fraction"
        private const val KEY_JUMP = "jump_reset_fraction"
        private const val KEY_ACTIVE = "session_active"
        private const val KEY_BASE = "baseline"
        private const val KEY_ALERTED = "alerted"
        private const val KEY_LAST = "last_balance"
        private const val KEY_SEEN = "last_seen_at"
        private const val KEY_CANDS = "last_candidates"
        private const val KEY_WATCHED = "watched_packages"
        private const val KEY_RECENT = "recent_apps"
        private const val KEY_DIAG = "last_diagnostics"
        const val LIVE = "live"
        const val DEMO = "demo"
        private val LEDGER_KEYS = setOf("dg_start", "dg_base", "dg_until", "dg_reason", "dg_streak", "hg_start", "hg_base",
            "hg_until", "hg_reason", "open_stakes", "balance_points", "trade_log", "hour_log", "unlock_notified",
            "last_trade_at", "last_trade_len", KEY_LAST, KEY_SEEN)
        const val DEFAULT_KEYWORDS = "quotex,qxbroker,market-qx"
    }
}
