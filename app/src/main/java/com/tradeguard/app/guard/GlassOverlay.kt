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
import com.tradeguard.app.ui.Tokens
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

    /** Last reason a glass window could not be added (shown in Setup). */
    var lastError: String = ""
    /** Which window type worked: "a11y" or "app". */
    var mode: String = ""

    /** Adds a window: accessibility overlay first, then the normal "draw over apps" overlay. */
    private fun add(v: View, p: WindowManager.LayoutParams): Boolean {
        try { wm.addView(v, p); mode = "a11y"; lastError = ""; return true } catch (e: Exception) { lastError = "a11y: " + e.javaClass.simpleName + " " + (e.message ?: "") }
        if (Build.VERSION.SDK_INT >= 26 && android.provider.Settings.canDrawOverlays(service)) {
            p.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            try { wm.addView(v, p); mode = "app"; return true } catch (e: Exception) { lastError += " | app: " + e.javaClass.simpleName }
        }
        return false
    }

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
                textSize = Ui.T.TITLE_SM
                setTextColor(Ui.PRIMARY)
                typeface = Ui.face(service, 600)
                // Dark glass with a yellow edge: the buttons stay visible but cannot be pressed.
                background = Ui.rounded(service, Ui.GLASS, Tokens.RADIUS_LG, Ui.PRIMARY)
                isClickable = true
                setOnTouchListener { _, _ -> true }
                text = label
            }
            val p = params(area.width(), area.height()).apply { x = area.left; y = area.top }
            if (add(t, p)) { pressView = t; t.alpha = 0f; t.animate().alpha(1f).setDuration(120).start() } else return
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
    private var lockKey = ""

    /** [extra]: more buttons under Leave (label to action), e.g. "Unlock (demo)". */
    fun showLock(title: String, body: String, titleColor: Int, onLeave: () -> Unit, extra: List<Pair<String, () -> Unit>> = emptyList()) {
        val key = extra.joinToString("|") { it.first }
        if (lockView != null && key != lockKey) hideLock()
        if (lockView == null) {
            lockKey = key
            val c = service
            val root = FrameLayout(c).apply {
                setBackgroundColor(Ui.SCRIM)
                isClickable = true
                setOnTouchListener { _, _ -> true }
            }
            val card = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutDirection = L.dir
                background = Ui.rounded(c, Ui.PANEL, Tokens.RADIUS_XL, Ui.STROKE)
                val p = dp(c, Tokens.SPACE_6)
                setPadding(p, p, p, p)
            }
            card.addView(android.widget.ImageView(c).apply {
                setImageDrawable(Ui.icon(c, com.tradeguard.app.R.drawable.ic_lock, Ui.PRIMARY, Tokens.TOUCH_TARGET))
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            }, LinearLayout.LayoutParams(dp(c, Tokens.SPACE_12), dp(c, Tokens.SPACE_12)))
            val t = Ui.text(c, title, Ui.T.TITLE_MD, titleColor, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(c, Tokens.SPACE_2), 0, dp(c, Tokens.SPACE_2))
            }
            val b = Ui.text(c, body, Ui.T.TITLE_SM).apply { gravity = Gravity.CENTER }
            card.addView(t)
            card.addView(b)
            card.addView(Ui.action(c, L.t("اطلع لبرا", "Leave"), Ui.PRIMARY) { onLeave() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, Tokens.SPACE_4) })
            for ((label, act) in extra) {
                card.addView(Ui.outline(c, label) { act() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, Tokens.SPACE_2) })
            }
            root.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply {
                val m = dp(c, Tokens.SPACE_6); leftMargin = m; rightMargin = m
            })
            if (add(root, params(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT))) {
                // Fade in, card rises a little.
                root.alpha = 0f; root.animate().alpha(1f).setDuration(200).start()
                card.translationY = dp(c, 24).toFloat()
                card.animate().translationY(0f).setDuration(280).setInterpolator(android.view.animation.DecelerateInterpolator(1.5f)).start()
                lockView = root; lockTitle = t; lockBody = b
            } else return
        }
        lockTitle?.apply { text = title; setTextColor(titleColor) }
        lockBody?.text = body
    }

    fun hideLock() {
        lockView?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        lockView = null; lockTitle = null; lockBody = null
    }

    private var plusView: View? = null

    /** Small glass over the stake "+" button (stake reached the limit). */
    fun showPlus(area: Rect) {
        val v = plusView
        if (v == null) {
            val t = View(service).apply {
                background = Ui.rounded(service, Ui.GLASS, Tokens.RADIUS_SM, Ui.PRIMARY)
                isClickable = true
                setOnTouchListener { _, _ -> true }
            }
            val p = params(area.width(), area.height()).apply { x = area.left; y = area.top }
            if (add(t, p)) plusView = t
        } else {
            val p = v.layoutParams as WindowManager.LayoutParams
            if (p.x != area.left || p.y != area.top || p.width != area.width() || p.height != area.height()) {
                p.x = area.left; p.y = area.top; p.width = area.width(); p.height = area.height()
                try { wm.updateViewLayout(v, p) } catch (e: Exception) { }
            }
        }
    }

    fun hidePlus() {
        plusView?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        plusView = null
    }

    private var bannerView: TextView? = null

    /** A note at the top of the screen that does not block touches (e.g. OTC pair). */
    fun showBanner(text: String) {
        val v = bannerView
        if (v == null) {
            val t = TextView(service).apply {
                gravity = Gravity.CENTER
                textSize = Ui.T.BODY_SM
                setTextColor(Ui.ON_PRIMARY)
                typeface = Ui.face(service, 600)
                background = Ui.rounded(service, Ui.PRIMARY, Tokens.RADIUS_PILL)
                val px = dp(service, Tokens.SPACE_3); val py = dp(service, Tokens.SPACE_1)
                setPadding(px, py, px, py)
                this.text = text
            }
            val p = params(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
                flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(service, Tokens.APPBAR_H_PHONE)
            }
            if (add(t, p)) bannerView = t
        } else if (v.text != text) v.text = text
    }

    fun hideBanner() {
        bannerView?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        bannerView = null
    }

    private var armView: View? = null

    /**
     * "Armed" glass over Buy/Sell while no trade runs: it takes the user's own tap and hands it on
     * to the button under it ([onTap] with screen x, y). Nearly invisible: a thin edge only.
     */
    fun showArmed(area: Rect, onTap: (Float, Float) -> Unit) {
        val v = armView
        if (v == null) {
            val t = View(service).apply {
                background = Ui.rounded(service, Color.TRANSPARENT, Tokens.RADIUS_LG, (Tokens.DARK.up and 0x00FFFFFF) or 0x55000000)
                setOnTouchListener { _, e ->
                    if (e.action == android.view.MotionEvent.ACTION_UP) onTap(e.rawX, e.rawY)
                    true
                }
            }
            val p = params(area.width(), area.height()).apply { x = area.left; y = area.top }
            if (add(t, p)) armView = t
        } else {
            val p = v.layoutParams as WindowManager.LayoutParams
            if (p.x != area.left || p.y != area.top || p.width != area.width() || p.height != area.height()) {
                p.x = area.left; p.y = area.top; p.width = area.width(); p.height = area.height()
                try { wm.updateViewLayout(v, p) } catch (e: Exception) { }
            }
        }
    }

    fun hideArmed() {
        armView?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        armView = null
    }

    private var badgeView: TextView? = null

    /** Small pill at the very top of Quotex: shows the guard is watching (touch-through). */
    fun showBadge(text: String, ok: Boolean, y: Int) {
        var v = badgeView
        if (v == null) {
            v = TextView(service).apply {
                textSize = Ui.T.MICRO
                typeface = Ui.face(service, 600)
                val px = dp(service, Tokens.SPACE_2); val py = dp(service, Tokens.SPACE_1 / 2)
                setPadding(px, py, px, py)
                maxLines = 1
            }
            val p = params(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
                flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                this.y = y
            }
            if (!add(v, p)) return
            badgeView = v
        } else {
            val p = v.layoutParams as WindowManager.LayoutParams
            if (p.y != y) { p.y = y; try { wm.updateViewLayout(v, p) } catch (e: Exception) { } }
        }
        if (v.text != text) v.text = text
        // Over Quotex (always dark): fixed dark-theme colours.
        v.setTextColor(if (ok) Tokens.DARK.onColor else Tokens.DARK.onPrimary)
        v.background = Ui.rounded(service, if (ok) Tokens.DARK.up else Tokens.DARK.warn, Tokens.RADIUS_PILL)
    }

    fun hideBadge() {
        badgeView?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        badgeView = null
    }

    // ---------------- Pair scanner bar ----------------
    private var scanView: LinearLayout? = null
    private var scanText: TextView? = null
    private var scanBtn: TextView? = null

    /**
     * Small bar at the very bottom (over Quotex's tab bar, never over Buy/Sell or the chart) while the
     * scanner runs: what it is doing + a Stop button. [found] = green result bar with an OK button.
     */
    fun showScan(text: String, found: Boolean, onButton: () -> Unit) {
        val c = service
        var v = scanView
        if (v == null) {
            val t = TextView(c).apply {
                textSize = Ui.T.BODY_SM; typeface = Ui.face(c, 500); maxLines = 2
                setTextColor(Tokens.DARK.text1)
            }
            val b = TextView(c).apply {
                textSize = Ui.T.BODY_SM; typeface = Ui.face(c, 600)
                val px = dp(c, Tokens.SPACE_3); val py = dp(c, Tokens.SPACE_1)
                setPadding(px, py, px, py)
            }
            v = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val px = dp(c, Tokens.SPACE_3); val py = dp(c, Tokens.SPACE_2)
                setPadding(px, py, dp(c, Tokens.SPACE_2), py)
                addView(t, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(c, Tokens.SPACE_2) })
            }
            val p = params(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.BOTTOM or Gravity.START
                y = dp(c, 24)
            }
            if (!add(v, p)) return
            scanView = v; scanText = t; scanBtn = b
        }
        scanText?.text = text
        scanBtn?.text = if (found) L.t("تمام", "OK") else L.t("وقّف", "Stop")
        scanBtn?.setTextColor(Tokens.DARK.onColor)
        scanBtn?.background = Ui.rounded(c, if (found) Tokens.DARK.up else Tokens.DARK.down, Tokens.RADIUS_PILL)
        scanBtn?.setOnClickListener { onButton() }
        v.background = Ui.rounded(c, Tokens.DARK.surface2, Tokens.RADIUS_LG, if (found) Tokens.DARK.up else Tokens.DARK.border)
    }

    fun hideScan() {
        scanView?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        scanView = null; scanText = null; scanBtn = null
    }

    fun hideAll() { hidePress(); hideLock(); hidePlus(); hideBanner(); hideArmed(); hideScan() }
}
