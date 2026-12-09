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

    var hourTpPct: Double
        get() = getDouble("hour_tp_pct", 7.0)
        set(v) = putDouble("hour_tp_pct", v.coerceIn(0.5, 100.0))

    var hourSlPct: Double
        get() = getDouble("hour_sl_pct", 3.0)
        set(v) = putDouble("hour_sl_pct", v.coerceIn(0.5, 100.0))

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
