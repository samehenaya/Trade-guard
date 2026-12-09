package com.tradeguard.app.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.tradeguard.app.R

/**
 * Shared look for every screen and overlay. Every colour and size comes from [Tokens]
 * (generated from design/tokens.css): compact trading-terminal style, yellow primary,
 * green up / red down, flat surfaces separated by 1 dp borders.
 */
object Ui {
    private var p: Tokens.Palette = Tokens.DARK

    // Colour roles (old names kept so every screen picks up the new look).
    val BG get() = p.bg                 // page
    val BAR get() = p.surface1          // top bar, bottom tabs
    val PANEL get() = p.surface2        // cards, menus
    val FIELD get() = p.surface3        // inputs, secondary buttons, nested boxes
    val STROKE get() = p.border         // 1 dp dividers and card borders
    val STROKE_STRONG get() = p.borderStrong
    val TEXT get() = p.text1
    val MUTED get() = p.text2
    val TEXT3 get() = p.text3
    val GREEN get() = p.up
    val RED get() = p.down
    val BLUE get() = p.info
    val ORANGE get() = p.warn
    // Account theme: LIVE = green accent, DEMO = yellow accent (the old primary). Numbers keep up/down.
    var demo = false; private set
    private var accKey = "green"
    /** Choices for Setup > App colours (Live and Demo each pick one). */
    val ACCENTS = listOf("green", "yellow", "aster", "orbit", "terra", "nova")

    /** An accent colour, in the shade that reads well on the current theme. */
    fun accent(key: String): Int = when (key) {
        "yellow" -> if (dark) p.accYellow else p.accYellowL
        "aster" -> if (dark) p.accAster else p.accAsterL
        "orbit" -> if (dark) p.accOrbit else p.accOrbitL
        "terra" -> if (dark) p.accTerra else p.accTerraL
        "nova" -> if (dark) p.accNova else p.accNovaL
        else -> if (dark) p.accGreen else p.accGreenL
    }

    /** Dark text on light accents (yellow, green), white on the others. */
    fun onAccent(color: Int): Int {
        val l = (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0
        return if (l > 0.6) p.onPrimary else p.onColor
    }

    fun soft(color: Int, alpha: Int = 0x33) = (color and 0x00FFFFFF) or (alpha shl 24)

    /** Accent of an account ("live" / "demo"), from the saved choice. */
    fun accentFor(c: Context, account: String): Int {
        val pr = com.tradeguard.app.core.Prefs(c)
        return accent(if (account == com.tradeguard.app.core.Prefs.DEMO) pr.accentDemo else pr.accentLive)
    }

    val PRIMARY get() = accent(accKey)
    val ON_PRIMARY get() = onAccent(PRIMARY)
    val ON_COLOR get() = p.onColor
    val PRIMARY_SOFT get() = soft(PRIMARY, if (dark) 0x2E else 0x26)
    val UP_SOFT get() = p.upSoft
    val DOWN_SOFT get() = p.downSoft
    val NAV_ACTIVE get() = PRIMARY
    val GLASS get() = p.glass
    val HERO get() = p.hero             // dark card for the main number (ivory theme)
    val ON_HERO get() = p.onHero
    val ON_HERO_2 get() = p.onHero2
    val SCRIM get() = p.scrimStrong

    /** Type scale (sp), from the tokens. */
    object T {
        const val DISPLAY = Tokens.TYPE_DISPLAY_SIZE
        const val TITLE_LG = Tokens.TYPE_TITLE_LG_SIZE
        const val TITLE_MD = Tokens.TYPE_TITLE_MD_SIZE
        const val TITLE_SM = Tokens.TYPE_TITLE_SM_SIZE
        const val BODY = Tokens.TYPE_BODY_MD_SIZE
        const val BODY_SM = Tokens.TYPE_BODY_SM_SIZE
        const val CAPTION = Tokens.TYPE_CAPTION_SIZE
        const val MICRO = Tokens.TYPE_MICRO_SIZE
        const val BUTTON = Tokens.TYPE_BUTTON_SIZE
        const val NUM_XL = Tokens.TYPE_NUM_XL_SIZE
        const val NUM_LG = Tokens.TYPE_NUM_LG_SIZE
        const val NUM_MD = Tokens.TYPE_NUM_MD_SIZE
        const val NUM_SM = Tokens.TYPE_NUM_SM_SIZE
        const val NAV = Tokens.TYPE_NAV_SIZE
    }

    var dark = true; private set

    /** Dark or light palette, from the saved setting. Call before building views. */
    fun load(c: Context) {
        dark = com.tradeguard.app.core.Prefs(c).darkTheme
        p = if (dark) Tokens.DARK else Tokens.LIGHT
        val pr = com.tradeguard.app.core.Prefs(c)
        demo = pr.viewAccount == com.tradeguard.app.core.Prefs.DEMO
        accKey = if (demo) pr.accentDemo else pr.accentLive
    }

    // ---------------- Fonts: IBM Plex Sans + IBM Plex Sans Arabic, 400 / 500 / 600 ----------------
    private val faces = HashMap<Int, Typeface>()

    fun face(c: Context, weight: Int): Typeface = faces.getOrPut(weight) {
        val w = when { weight >= 600 -> 600; weight >= 500 -> 500; else -> 400 }
        val latin = when (w) { 600 -> R.font.plex_sans_semibold; 500 -> R.font.plex_sans_medium; else -> R.font.plex_sans_regular }
        val arabic = when (w) { 600 -> R.font.plex_arabic_semibold; 500 -> R.font.plex_arabic_medium; else -> R.font.plex_arabic_regular }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val res = c.applicationContext.resources
                fun fam(id: Int) = android.graphics.fonts.FontFamily.Builder(android.graphics.fonts.Font.Builder(res, id).build()).build()
                Typeface.CustomFallbackBuilder(fam(latin)).addCustomFallback(fam(arabic)).setSystemFallback("sans-serif").build()
            } else {
                // Plex Sans Arabic also carries the Latin letters and digits.
                c.applicationContext.resources.getFont(arabic)
            }
        } catch (e: Exception) {
            Typeface.create(Typeface.DEFAULT, if (w >= 600) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    /** Logo yellow. */
    val LOGO get() = p.primary

    /** The robot logo with blinking eyes. Call [blink] from onResume / onPause. */
    fun robotLogo(c: Context) = android.widget.ImageView(c).apply {
        setImageDrawable(c.getDrawable(R.drawable.robot_blink)!!.mutate().apply { setTint(LOGO) })
        // On ivory the yellow robot sits on a dark tile, so it keeps its contrast.
        if (!dark) { background = rounded(c, HERO, Tokens.RADIUS_MD); val g = dp(c, 5); setPadding(g, g, g, g) }
        contentDescription = c.getString(R.string.app_name)
    }

    /** Starts or stops the blink. Stays still when the phone's animations are turned off. */
    fun blink(v: android.widget.ImageView?, on: Boolean) {
        val d = v?.drawable as? android.graphics.drawable.AnimatedVectorDrawable ?: return
        val animOff = android.provider.Settings.Global.getFloat(
            v.context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        if (on && !animOff) d.start() else d.stop()
    }

    /** Tinted vector icon, ready to put next to text or in an ImageView. */
    fun icon(c: Context, res: Int, color: Int, sizeDp: Int = Tokens.ICON_MD): Drawable {
        val d = c.getDrawable(res)!!.mutate()
        d.setTint(color)
        val s = dp(c, sizeDp)
        d.setBounds(0, 0, s, s)
        return d
    }

    /** Puts an icon at the start of a TextView (right side in Arabic, left in English). */
    fun <T : TextView> T.startIcon(res: Int, color: Int, sizeDp: Int = Tokens.ICON_MD, gapDp: Int = Tokens.SPACE_2): T {
        setCompoundDrawablesRelative(icon(context, res, color, sizeDp), null, null, null)
        compoundDrawablePadding = dp(context, gapDp)
        return this
    }

    /** Round icon-only button, 44 dp touch target. */
    fun iconButton(c: Context, res: Int, color: Int, onClick: () -> Unit) = android.widget.ImageView(c).apply {
        setImageDrawable(icon(c, res, color, Tokens.ICON_LG))
        scaleType = android.widget.ImageView.ScaleType.CENTER
        val s = dp(c, Tokens.TOUCH_TARGET)
        layoutParams = LinearLayout.LayoutParams(s, s)
        background = ripple(c, GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.TRANSPARENT) })
        isClickable = true
        setOnClickListener { onClick() }
    }

    fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    fun rounded(c: Context, fill: Int, radiusDp: Int = Tokens.RADIUS_LG, strokeColor: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(c, radiusDp).toFloat()
            if (strokeColor != null) setStroke(dp(c, Tokens.BORDER_W), strokeColor)
        }

    /** Press feedback in the text colour at low strength (works on dark and light). */
    fun ripple(c: Context, base: Drawable) =
        RippleDrawable(ColorStateList.valueOf((TEXT and 0x00FFFFFF) or 0x24000000), base, null)

    /** Text in the app font. [bold] = 600, [weight] for 500. */
    fun text(c: Context, s: String, sizeSp: Float, color: Int = TEXT, bold: Boolean = false, weight: Int = 400) = AText(c).apply {
        text = s
        textSize = sizeSp
        setTextColor(color)
        textDirection = View.TEXT_DIRECTION_ANY_RTL
        typeface = face(c, if (bold) 600 else weight)
        if (sizeSp >= Tokens.TYPE_NUM_XL_SIZE) letterSpacing = Tokens.TYPE_NUM_XL_LS / sizeSp
    }

    /** Small caption above a value or a group. */
    fun label(c: Context, s: String, color: Int = MUTED) = text(c, s, T.CAPTION, color, weight = Tokens.TYPE_CAPTION_WEIGHT)

    /** Card: one topic on a raised surface with a 1 dp border. */
    fun card(c: Context, title: String? = null): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(c, PANEL, Tokens.RADIUS_LG, STROKE)
        if (!dark) { elevation = dp(c, 1).toFloat(); outlineProvider = android.view.ViewOutlineProvider.BACKGROUND }
        val s = dp(c, Tokens.SPACE_4)
        setPadding(s, s, s, s)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, Tokens.SPACE_3) }
        if (title != null) addView(text(c, title, T.TITLE_SM, TEXT, bold = true).apply {
            setPadding(0, 0, 0, dp(c, Tokens.SPACE_3))
        })
    }

    /**
     * Main button, 48 dp. [color] PRIMARY = yellow with dark text (the default call to action);
     * GREEN / RED keep the buy / sell colours with white text.
     */
    fun action(c: Context, label: String, color: Int = PRIMARY, onClick: () -> Unit) = AText(c).apply {
        text = label
        textSize = T.BUTTON
        typeface = face(c, Tokens.TYPE_BUTTON_WEIGHT)
        setTextColor(if (color == PRIMARY) ON_PRIMARY else ON_COLOR)
        gravity = Gravity.CENTER
        minHeight = dp(c, Tokens.CONTROL_H_LG)
        val s = dp(c, Tokens.SPACE_6)
        setPadding(s, 0, s, 0)
        background = ripple(c, rounded(c, color, Tokens.RADIUS_PILL))
        isClickable = true
        setOnClickListener { onClick() }
    }

    /** Secondary button: grey surface, 40 dp. [color] tints the label (red for a risky action). */
    fun outline(c: Context, label: String, color: Int = TEXT, onClick: () -> Unit) = AText(c).apply {
        text = label
        textSize = T.BUTTON
        typeface = face(c, Tokens.TYPE_BUTTON_WEIGHT)
        setTextColor(if (color == BLUE) TEXT else color)
        gravity = Gravity.CENTER
        minHeight = dp(c, Tokens.CONTROL_H_MD)
        val s = dp(c, Tokens.SPACE_4)
        setPadding(s, dp(c, Tokens.SPACE_2), s, dp(c, Tokens.SPACE_2))
        background = ripple(c, rounded(c, FIELD, Tokens.RADIUS_PILL))
        isClickable = true
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, Tokens.SPACE_2) }
    }

    /** Text link in the info colour. */
    fun link(c: Context, label: String, onClick: () -> Unit) = text(c, label, T.BODY, BLUE, weight = 500).apply {
        val s = dp(c, Tokens.SPACE_2)
        setPadding(0, s, 0, s)
        isClickable = true
        setOnClickListener { onClick() }
    }

    /** Square "−" / "+" button for a number box. */
    fun roundIcon(c: Context, label: String, onClick: () -> Unit) = AText(c).apply {
        text = label
        textSize = T.TITLE_MD
        typeface = face(c, 500)
        setTextColor(TEXT)
        gravity = Gravity.CENTER
        background = ripple(c, rounded(c, PANEL, Tokens.RADIUS_SM))
        val s = dp(c, Tokens.CONTROL_H_MD)
        layoutParams = LinearLayout.LayoutParams(s, s)
        isClickable = true
        setOnClickListener { tick(this); onClick() }
    }

    /** Small status tag. kind: "up", "down", "primary", "info" or plain. */
    fun chip(c: Context, s: String = "", kind: String = "") = text(c, s, T.CAPTION, weight = 500).apply {
        style(this, kind)
        val h = dp(c, Tokens.SPACE_2)
        setPadding(h, dp(c, Tokens.SPACE_1), h, dp(c, Tokens.SPACE_1))
        gravity = Gravity.CENTER_VERTICAL
    }

    fun style(chip: TextView, kind: String) {
        val (bg, fg) = when (kind) {
            "up" -> UP_SOFT to GREEN
            "down" -> DOWN_SOFT to RED
            "primary" -> PRIMARY to ON_PRIMARY
            "info" -> p.infoSoft to BLUE
            else -> FIELD to MUTED
        }
        chip.background = rounded(chip.context, bg, Tokens.RADIUS_SM)
        chip.setTextColor(fg)
    }

    /** Two-option segmented control; the chosen one is raised. */
    fun segment(c: Context, labels: List<String>, chosen: Int, icons: List<Int> = emptyList(), onPick: (Int) -> Unit) =
        LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(c, FIELD, Tokens.RADIUS_PILL)
            val g = dp(c, Tokens.SPACE_1)
            setPadding(g, g, g, g)
            labels.forEachIndexed { i, s ->
                val on = i == chosen
                val fg = if (on) NAV_ACTIVE else MUTED
                // Icon and label sit together in the middle of the cell.
                val cell = LinearLayout(c).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    minimumHeight = dp(c, Tokens.CONTROL_H_MD - 4)
                    background = if (on) rounded(c, PRIMARY_SOFT, Tokens.RADIUS_PILL, PRIMARY) else null
                    isClickable = true
                    contentDescription = s
                    setOnClickListener { if (!on) { tick(this); onPick(i) } }
                }
                if (i < icons.size && icons[i] != 0) cell.addView(android.widget.ImageView(c).apply {
                    setImageDrawable(icon(c, icons[i], fg, Tokens.ICON_SM))
                }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(c, Tokens.SPACE_2) })
                cell.addView(text(c, s, T.BODY_SM, fg, weight = if (on) 600 else 500))
                addView(cell, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dp(c, Tokens.SPACE_1) })
            }
        }

    /** Short tap feel for taps that change what is shown (tabs, segments, steppers). */
    fun tick(v: View) {
        v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
    }

    /** Bottom-tab icon: the active one sits on a soft yellow pill. */
    fun navIcon(c: Context, res: Int, color: Int, active: Boolean): Drawable {
        val w = dp(c, Tokens.SPACE_12 + Tokens.SPACE_2); val h = dp(c, Tokens.SPACE_8)
        val ic = c.getDrawable(res)!!.mutate().apply { setTint(color) }
        val pill = GradientDrawable().apply {
            cornerRadius = h / 2f
            setColor(if (active) PRIMARY_SOFT else Color.TRANSPARENT)
        }
        val inset = (h - dp(c, Tokens.ICON_LG)) / 2
        val sideInset = (w - dp(c, Tokens.ICON_LG)) / 2
        return android.graphics.drawable.LayerDrawable(arrayOf(pill, ic)).apply {
            setLayerInset(1, sideInset, inset, sideInset, inset)
            setBounds(0, 0, w, h)
        }
    }

    /** Round soft-coloured badge holding one icon (state of the guard, trade side). */
    fun iconBadge(c: Context, res: Int, fg: Int, bg: Int, sizeDp: Int = Tokens.STATUS_ICON) = android.widget.ImageView(c).apply {
        setImageDrawable(icon(c, res, fg, if (sizeDp >= Tokens.STATUS_ICON) Tokens.ICON_LG else Tokens.ICON_MD))
        scaleType = android.widget.ImageView.ScaleType.CENTER
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(bg) }
        layoutParams = LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp))
    }

    fun setIconBadge(v: android.widget.ImageView, res: Int, fg: Int, bg: Int) {
        v.setImageDrawable(icon(v.context, res, fg, Tokens.ICON_LG))
        (v.background as GradientDrawable).setColor(bg)
    }

    /**
     * A row of numbers side by side with thin dividers: label above, value below.
     * Returns the value views so callers can update them.
     */
    fun statStrip(c: Context, labels: List<String>): Pair<LinearLayout, List<TextView>> {
        val values = ArrayList<TextView>()
        val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
        labels.forEachIndexed { i, l ->
            if (i > 0) row.addView(View(c).apply { setBackgroundColor(STROKE) },
                LinearLayout.LayoutParams(dp(c, Tokens.BORDER_W), -1).apply { marginStart = dp(c, Tokens.SPACE_3); marginEnd = dp(c, Tokens.SPACE_3) })
            val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
            col.addView(label(c, l))
            val v = text(c, "—", T.NUM_MD, bold = true).apply { setPadding(0, dp(c, Tokens.SPACE_1), 0, 0) }
            col.addView(v); values.add(v)
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        }
        return row to values
    }

    /** Thin horizontal bar: [part] of 1 filled with [color] (start side), on a grey track. */
    fun bar(c: Context, part: Float, color: Int, heightDp: Int = Tokens.SPACE_1 + 2) = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        background = rounded(c, FIELD, Tokens.RADIUS_PILL)
        val p = part.coerceIn(0f, 1f)
        addView(View(c).apply { background = rounded(c, color, Tokens.RADIUS_PILL) }, LinearLayout.LayoutParams(0, -1, p))
        addView(View(c), LinearLayout.LayoutParams(0, -1, 1f - p))
        layoutParams = LinearLayout.LayoutParams(-1, dp(c, heightDp))
    }

    /** Body text that wraps comfortably (slightly looser line spacing than labels). */
    fun para(c: Context, s: String, color: Int = MUTED, size: Float = T.BODY_SM) = text(c, s, size, color).apply {
        setLineSpacing(0f, 1.3f)
    }

    /** 1 dp divider line. */
    fun divider(c: Context) = View(c).apply {
        setBackgroundColor(STROKE)
        layoutParams = LinearLayout.LayoutParams(-1, dp(c, Tokens.BORDER_W))
    }

    /** Coloured dot for on/off status. */
    fun dot(c: Context) = View(c).apply {
        val s = dp(c, Tokens.SPACE_2)
        layoutParams = LinearLayout.LayoutParams(s, s).apply { marginEnd = dp(c, Tokens.SPACE_2) }
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(RED) }
    }

    fun setDot(v: View, on: Boolean) {
        (v.background as GradientDrawable).setColor(if (on) GREEN else RED)
    }
}

/**
 * TextView whose alignment follows the screen direction (right in Arabic, left in English),
 * not each line's own text. Gravity CENTER / END still work.
 */
class AText(c: Context) : TextView(c) {
    init {
        textAlignment = TEXT_ALIGNMENT_VIEW_START
        includeFontPadding = false
        setLineSpacing(0f, 1.15f)
    }

    override fun setGravity(gravity: Int) {
        super.setGravity(gravity)
        textAlignment = when (gravity and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK) {
            Gravity.CENTER_HORIZONTAL -> TEXT_ALIGNMENT_CENTER
            Gravity.END, Gravity.RIGHT -> TEXT_ALIGNMENT_VIEW_END
            else -> TEXT_ALIGNMENT_VIEW_START
        }
    }
}
