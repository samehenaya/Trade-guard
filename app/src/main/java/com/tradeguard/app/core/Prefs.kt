package com.tradeguard.app.core

import android.content.Context

/**
 * All editable settings and the live session state, in one place.
 * Later features (glass layer, rating bar) add their settings here too.
 */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("trade_guard", Context.MODE_PRIVATE)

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
        get() = getDouble(KEY_LAST, Double.NaN)
        set(v) = putDouble(KEY_LAST, v)

    var lastSeenAt: Long
        get() = sp.getLong(KEY_SEEN, 0L)
        set(v) = sp.edit().putLong(KEY_SEEN, v).apply()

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
        get() = sp.getInt("losses_in_row", 2)
        set(v) = sp.edit().putInt("losses_in_row", v.coerceIn(0, 20)).apply()

    /** How long the losing-streak lock lasts, in minutes. */
    var streakLockMinutes: Int
        get() = sp.getInt("streak_lock_min", 60)
        set(v) = sp.edit().putInt("streak_lock_min", v.coerceIn(1, 24 * 60)).apply()

    /** Biggest stake, in percent of the balance. 0 = off. */
    var maxStakePct: Double
        get() = getDouble("max_stake_pct", 2.0)
        set(v) = putDouble("max_stake_pct", v.coerceIn(0.0, 100.0))

    var dayState: com.tradeguard.app.guard.DayGuard.State
        get() = com.tradeguard.app.guard.DayGuard.State(
            dayStart = sp.getLong("dg_start", 0L),
            baseline = getDouble("dg_base", Double.NaN),
            lockUntil = sp.getLong("dg_until", 0L),
            reason = sp.getString("dg_reason", "") ?: "",
            lossStreak = sp.getInt("dg_streak", 0),
        )
        set(v) {
            sp.edit().putLong("dg_start", v.dayStart).putLong("dg_until", v.lockUntil)
                .putString("dg_reason", v.reason).putInt("dg_streak", v.lossStreak).apply()
            putDouble("dg_base", v.baseline)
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
            sp.edit().putBoolean("rules_v3", true).putBoolean("unlock_notified", true).apply()
        }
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
        get() = sp.getLong("last_trade_at", 0L)
        set(v) = sp.edit().putLong("last_trade_at", v).apply()

    var lastTradeLenSec: Int
        get() = sp.getInt("last_trade_len", 0)
        set(v) = sp.edit().putInt("last_trade_len", v).apply()

    /** Stakes of trades still open, see OpenStakes. */
    var openStakes: String
        get() = sp.getString("open_stakes", "") ?: ""
        set(v) = sp.edit().putString("open_stakes", v).apply()

    /** Balance with the stakes of still-open trades counted back in (what the hour is judged on). */
    val effectiveBalance: Double
        get() = lastBalance + com.tradeguard.app.guard.OpenStakes.parse(openStakes).expire(System.currentTimeMillis()).total

    /** Balance readings of the last 2 days for the chart: "ms:value;ms:value". */
    var balancePoints: String
        get() = sp.getString("balance_points", "") ?: ""
        set(v) = sp.edit().putString("balance_points", v).apply()

    fun addBalancePoint(ms: Long, v: Double) {
        val list = parsePoints(balancePoints)
        val last = list.lastOrNull()
        if (last != null && ms - last.first < 60_000L && kotlin.math.abs(last.second - v) < 0.005) return
        val kept = list.filter { ms - it.first < 48 * 3_600_000L }.takeLast(600) + (ms to v)
        balancePoints = kept.joinToString(";") { "${it.first}:${it.second}" }
    }

    /** Every trade, see TradeLog. */
    var tradeLog: String
        get() = sp.getString("trade_log", "") ?: ""
        set(v) = sp.edit().putString("trade_log", v).apply()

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
        get() = sp.getString("hour_log", "") ?: ""
        set(v) = sp.edit().putString("hour_log", v).apply()

    /** The "unlocked" notification for the current lock was sent. */
    var unlockNotified: Boolean
        get() = sp.getBoolean("unlock_notified", true)
        set(v) = sp.edit().putBoolean("unlock_notified", v).apply()

    var hourState: com.tradeguard.app.guard.HourGuard.State
        get() = com.tradeguard.app.guard.HourGuard.State(
            hourStart = sp.getLong("hg_start", 0L),
            baseline = getDouble("hg_base", Double.NaN),
            lockUntil = sp.getLong("hg_until", 0L),
            reason = sp.getString("hg_reason", "") ?: "",
        )
        set(v) {
            sp.edit().putLong("hg_start", v.hourStart).putLong("hg_until", v.lockUntil)
                .putString("hg_reason", v.reason).apply()
            putDouble("hg_base", v.baseline)
        }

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
        const val DEFAULT_KEYWORDS = "quotex,qxbroker,market-qx"
    }
}
