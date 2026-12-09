package com.tradeguard.app.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Shared look for every screen and overlay (dark trading-platform style):
 * navy background, raised panels, outlined boxes, green/red action buttons, blue accent.
 */
object Ui {
    var BG = Color.parseColor("#1D2030"); private set
    var PANEL = Color.parseColor("#262A3C"); private set
    var FIELD = Color.parseColor("#2E3346"); private set
    var STROKE = Color.parseColor("#3D4359"); private set
    var TEXT = Color.parseColor("#FFFFFF"); private set
    var MUTED = Color.parseColor("#9AA1B9"); private set
    var GREEN = Color.parseColor("#0FBF61"); private set
    var RED = Color.parseColor("#E8483A"); private set
    var BLUE = Color.parseColor("#3B8BF6"); private set
    var ORANGE = Color.parseColor("#F5A623"); private set

    var dark = true; private set

    /** Dark (Quotex-like) or light palette, from the saved setting. Call before building views. */
    fun load(c: Context) {
        dark = com.tradeguard.app.core.Prefs(c).darkTheme
        fun p(d: String, l: String) = Color.parseColor(if (dark) d else l)
        BG = p("#1D2030", "#F3F5FA")
        PANEL = p("#262A3C", "#FFFFFF")
        FIELD = p("#2E3346", "#EEF1F7")
        STROKE = p("#3D4359", "#D5DAE6")
        TEXT = p("#FFFFFF", "#161A2B")
        MUTED = p("#9AA1B9", "#5E667C")
        GREEN = p("#0FBF61", "#0A9A4F")
        RED = p("#E8483A", "#D63A2C")
        BLUE = p("#3B8BF6", "#2B6FDB")
        ORANGE = p("#F5A623", "#C77C00")
    }

    /** Logo yellow (design/tokens.css --c-primary). */
    val LOGO = Color.parseColor("#FCD535")

    /** The robot logo with blinking eyes. Call [blink] from onResume / onPause. */
    fun robotLogo(c: Context) = android.widget.ImageView(c).apply {
        setImageDrawable(c.getDrawable(com.tradeguard.app.R.drawable.robot_blink)!!.mutate().apply { setTint(LOGO) })
        contentDescription = c.getString(com.tradeguard.app.R.string.app_name)
    }

    /** Starts or stops the blink. Stays still when the phone's animations are turned off. */
    fun blink(v: android.widget.ImageView?, on: Boolean) {
        val d = v?.drawable as? android.graphics.drawable.AnimatedVectorDrawable ?: return
        val animOff = android.provider.Settings.Global.getFloat(
            v.context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        if (on && !animOff) d.start() else d.stop()
    }

    /** Tinted vector icon, ready to put next to text or in an ImageView. */
    fun icon(c: Context, res: Int, color: Int, sizeDp: Int = 20): Drawable {
        val d = c.getDrawable(res)!!.mutate()
        d.setTint(color)
        val s = dp(c, sizeDp)
        d.setBounds(0, 0, s, s)
        return d
    }

    /** Puts an icon at the start of a TextView (right side in Arabic, left in English). */
    fun <T : TextView> T.startIcon(res: Int, color: Int, sizeDp: Int = 20, gapDp: Int = 8): T {
        setCompoundDrawablesRelative(icon(context, res, color, sizeDp), null, null, null)
        compoundDrawablePadding = dp(context, gapDp)
        return this
    }

    /** Round icon-only button. */
    fun iconButton(c: Context, res: Int, color: Int, onClick: () -> Unit) = android.widget.ImageView(c).apply {
        setImageDrawable(icon(c, res, color, 24))
        scaleType = android.widget.ImageView.ScaleType.CENTER
        val s = dp(c, 44)
        layoutParams = LinearLayout.LayoutParams(s, s)
        background = ripple(c, GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.TRANSPARENT) })
        isClickable = true
        setOnClickListener { onClick() }
    }

    fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    fun rounded(c: Context, fill: Int, radiusDp: Int = 10, strokeColor: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(c, radiusDp).toFloat()
            if (strokeColor != null) setStroke(dp(c, 1), strokeColor)
        }

    fun ripple(c: Context, base: Drawable) =
        RippleDrawable(ColorStateList.valueOf(Color.argb(60, 255, 255, 255)), base, null)

    fun text(c: Context, s: String, sizeSp: Float, color: Int = TEXT, bold: Boolean = false) = AText(c).apply {
        text = s
        textSize = sizeSp
        setTextColor(color)
        textDirection = View.TEXT_DIRECTION_ANY_RTL
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    /** Raised panel that groups one topic. */
    fun card(c: Context, title: String? = null): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(c, PANEL, 14)
        val p = dp(c, 16)
        setPadding(p, p, p, p)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 12) }
        if (title != null) addView(text(c, title, 15f, MUTED, bold = true).apply {
            setPadding(0, 0, 0, dp(c, 10))
        })
    }

    /** Big filled action button (green = go, red = stop, blue = neutral). */
    fun action(c: Context, label: String, color: Int, onClick: () -> Unit) = AText(c).apply {
        text = label
        textSize = 17f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(TEXT)
        gravity = Gravity.CENTER
        val p = dp(c, 14)
        setPadding(p, p, p, p)
        background = ripple(c, rounded(c, color, 8))
        isClickable = true
        setOnClickListener { onClick() }
    }

    /** Low-key outlined button. */
    fun outline(c: Context, label: String, color: Int = TEXT, onClick: () -> Unit) = AText(c).apply {
        text = label
        textSize = 15f
        setTextColor(color)
        gravity = Gravity.CENTER
        val p = dp(c, 12)
        setPadding(p, p, p, p)
        background = ripple(c, rounded(c, FIELD, 8, STROKE))
        isClickable = true
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 8) }
    }

    /** Blue text link, like a toggle label. */
    fun link(c: Context, label: String, onClick: () -> Unit) = text(c, label, 14f, BLUE, bold = true).apply {
        val p = dp(c, 8)
        setPadding(0, p, 0, p)
        isClickable = true
        setOnClickListener { onClick() }
    }

    /** Small round icon button ("−" / "+"). */
    fun roundIcon(c: Context, label: String, onClick: () -> Unit) = AText(c).apply {
        text = label
        textSize = 20f
        setTextColor(TEXT)
        gravity = Gravity.CENTER
        background = ripple(c, GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(STROKE)
        })
        val s = dp(c, 36)
        layoutParams = LinearLayout.LayoutParams(s, s)
        isClickable = true
        setOnClickListener { onClick() }
    }

    /** Coloured dot for on/off status. */
    fun dot(c: Context) = View(c).apply {
        val s = dp(c, 10)
        layoutParams = LinearLayout.LayoutParams(s, s).apply { marginEnd = dp(c, 8) }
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
    init { textAlignment = TEXT_ALIGNMENT_VIEW_START }

    override fun setGravity(gravity: Int) {
        super.setGravity(gravity)
        textAlignment = when (gravity and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK) {
            Gravity.CENTER_HORIZONTAL -> TEXT_ALIGNMENT_CENTER
            Gravity.END, Gravity.RIGHT -> TEXT_ALIGNMENT_VIEW_END
            else -> TEXT_ALIGNMENT_VIEW_START
        }
    }
}
