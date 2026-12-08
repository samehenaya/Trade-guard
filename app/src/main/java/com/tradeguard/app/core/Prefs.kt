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
