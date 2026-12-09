package com.tradeguard.app.guard

/**
 * Is Quotex really the app in front? The ONLY test for showing the lock / Buy-Sell glass and the badge.
 * All of these must hold:
 *  - the focused window is a normal app window (not the shade, a keyboard, a floating mini window or PiP),
 *  - it fills most of the screen,
 *  - its package showed the Quotex trade panel (Buy/Sell + Timer) in the last few seconds.
 * A package name, a keyword, or an old "this was Quotex once" never counts on its own. Pure Kotlin, tested.
 */
object FrontGate {
    const val PANEL_FRESH_MS = 4_000L
    const val MIN_AREA = 0.6

    data class Win(
        val isApp: Boolean,        // AccessibilityWindowInfo.TYPE_APPLICATION
        val focused: Boolean,      // has input focus (or is the active window)
        val pip: Boolean,
        val areaFraction: Double,  // window area / screen area
        val pkg: String,
    )

    /**
     * Only a browser / installed web app, or an app whose package names Quotex, can ever be Quotex.
     * Other apps (TikTok comments, Messenger...) are never read or locked, whatever they show.
     */
    fun quotexCapable(pkg: String, isBrowser: Boolean, keywords: List<String>): Boolean =
        isBrowser || keywords.any { it.isNotBlank() && pkg.lowercase().contains(it) }

    /** The window itself may be Quotex (before looking at the panel). */
    fun eligible(w: Win?): Boolean =
        w != null && w.isApp && w.focused && !w.pip && w.areaFraction >= MIN_AREA && w.pkg.isNotEmpty()

    fun isQuotexFront(w: Win?, panelPkg: String?, panelAgeMs: Long): Boolean =
        eligible(w) && w!!.pkg == panelPkg && panelAgeMs in 0..PANEL_FRESH_MS
}
