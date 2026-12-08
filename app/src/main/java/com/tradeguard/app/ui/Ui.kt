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
    val BG = Color.parseColor("#1D2030")
    val PANEL = Color.parseColor("#262A3C")
    val FIELD = Color.parseColor("#2E3346")
    val STROKE = Color.parseColor("#3D4359")
    val TEXT = Color.parseColor("#FFFFFF")
    val MUTED = Color.parseColor("#9AA1B9")
    val GREEN = Color.parseColor("#0FBF61")
    val RED = Color.parseColor("#E8483A")
    val BLUE = Color.parseColor("#3B8BF6")
    val ORANGE = Color.parseColor("#F5A623")

    fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    fun rounded(c: Context, fill: Int, radiusDp: Int = 10, strokeColor: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(c, radiusDp).toFloat()
            if (strokeColor != null) setStroke(dp(c, 1), strokeColor)
        }

    fun ripple(c: Context, base: Drawable) =
        RippleDrawable(ColorStateList.valueOf(Color.argb(60, 255, 255, 255)), base, null)

    fun text(c: Context, s: String, sizeSp: Float, color: Int = TEXT, bold: Boolean = false) = TextView(c).apply {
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
    fun action(c: Context, label: String, color: Int, onClick: () -> Unit) = TextView(c).apply {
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
    fun outline(c: Context, label: String, color: Int = TEXT, onClick: () -> Unit) = TextView(c).apply {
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
    fun roundIcon(c: Context, label: String, onClick: () -> Unit) = TextView(c).apply {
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
