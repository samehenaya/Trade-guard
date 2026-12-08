package com.tradeguard.app.guard

import com.tradeguard.app.ui.L
import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.tradeguard.app.ui.Ui
import com.tradeguard.app.ui.Ui.dp

/**
 * The "glass": see-through windows drawn by the accessibility service on top of Quotex.
 * They only swallow touches. They never press, type or open anything inside Quotex.
 */
class GlassOverlay(private val service: AccessibilityService) {

    private val wm = service.getSystemService(WindowManager::class.java)

    private var pressView: TextView? = null
    private var lockView: View? = null
    private var lockTitle: TextView? = null
    private var lockBody: TextView? = null

    val lockShowing get() = lockView != null

    private fun params(w: Int, h: Int) = WindowManager.LayoutParams(
        w, h,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= 28) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    /** Glass over the Buy/Sell area, with a countdown. */
    fun showPress(area: Rect, label: String) {
        val v = pressView
        if (v == null) {
            val t = TextView(service).apply {
                gravity = Gravity.CENTER
                textSize = 17f
                setTextColor(Color.WHITE)
                setShadowLayer(6f, 0f, 0f, Color.BLACK)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                background = Ui.rounded(service, Color.argb(150, 40, 46, 70), 10, Color.argb(200, 59, 139, 246))
                isClickable = true
                setOnTouchListener { _, _ -> true }
                text = label
            }
            val p = params(area.width(), area.height()).apply { x = area.left; y = area.top }
            try { wm.addView(t, p); pressView = t } catch (e: Exception) { return }
        } else {
            v.text = label
            val p = v.layoutParams as WindowManager.LayoutParams
            if (p.x != area.left || p.y != area.top || p.width != area.width() || p.height != area.height()) {
                p.x = area.left; p.y = area.top; p.width = area.width(); p.height = area.height()
                try { wm.updateViewLayout(v, p) } catch (e: Exception) { }
            }
        }
    }

    fun hidePress() {
        pressView?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        pressView = null
    }

    /** Full-screen glass for the hourly stop. [onLeave] only goes to the home screen. */
    fun showLock(title: String, body: String, titleColor: Int, onLeave: () -> Unit) {
        if (lockView == null) {
            val c = service
            val root = FrameLayout(c).apply {
                setBackgroundColor(Color.argb(205, 15, 17, 28))
                isClickable = true
                setOnTouchListener { _, _ -> true }
            }
            val card = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutDirection = L.dir
                background = Ui.rounded(c, Ui.PANEL, 16, Ui.STROKE)
                val p = dp(c, 22)
                setPadding(p, p, p, p)
            }
            card.addView(android.widget.ImageView(c).apply {
                setImageDrawable(Ui.icon(c, com.tradeguard.app.R.drawable.ic_lock, Ui.ORANGE, 44))
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            }, LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)))
            val t = Ui.text(c, title, 21f, titleColor, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(c, 8), 0, dp(c, 8))
            }
            val b = Ui.text(c, body, 16f).apply { gravity = Gravity.CENTER }
            card.addView(t)
            card.addView(b)
            card.addView(Ui.outline(c, L.t("اطلع لبرا", "Leave"), Ui.BLUE) { onLeave() })
            root.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply {
                val m = dp(c, 24); leftMargin = m; rightMargin = m
            })
            try {
                wm.addView(root, params(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT))
                lockView = root; lockTitle = t; lockBody = b
            } catch (e: Exception) { return }
        }
        lockTitle?.apply { text = title; setTextColor(titleColor) }
        lockBody?.text = body
    }

    fun hideLock() {
        lockView?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        lockView = null; lockTitle = null; lockBody = null
    }

    fun hideAll() { hidePress(); hideLock() }
}
