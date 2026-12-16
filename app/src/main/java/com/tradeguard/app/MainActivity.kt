package com.tradeguard.app

import com.tradeguard.app.ui.L
import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageInstaller
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.tradeguard.app.core.Prefs
import com.tradeguard.app.guard.DayGuard
import com.tradeguard.app.guard.HourGuard
import com.tradeguard.app.guard.HourLog
import com.tradeguard.app.profit.Notifier
import com.tradeguard.app.ui.Tokens
import com.tradeguard.app.ui.Ui
import com.tradeguard.app.ui.Ui.dp
import com.tradeguard.app.ui.Ui.startIcon
import com.tradeguard.app.update.Updater
import com.tradeguard.app.watcher.ScreenWatcherService
import com.tradeguard.app.watcher.ScreenWatcherService.Companion.clock
import com.tradeguard.app.watcher.ScreenWatcherService.Companion.money
import java.time.ZoneId
import java.util.Locale

/**
 * One window with a side menu (from the right) and three screens:
 * Home (this hour), Statistics, Settings. Everything is automatic; the only settings
 * that change trading are the hourly profit % and loss %.
 */
class MainActivity : Activity() {

    private enum class Screen(private val ar: String, private val en: String, val icon: Int, val tab: Boolean = true) {
        HOME("الرئيسية", "Home", R.drawable.ic_home),
        TRADES("الصفقات", "Trades", R.drawable.ic_list),
        STATS("الإحصائيات", "Statistics", R.drawable.ic_stats),
        SETTINGS("الضبط", "Setup", R.drawable.ic_tune),
        MENU("القائمة", "Menu", R.drawable.ic_settings),   // opens the menu sheet (language, theme, update...)
        SIGNALS("التوصيات", "Signals", R.drawable.ic_list, tab = false);   // from the Home scan card / a scanner notification   // opens the menu sheet (language, theme, update...)
        val title get() = L.t(ar, en)
    }

    private lateinit var prefs: Prefs
    private val handler = Handler(Looper.getMainLooper())
    private var screen = Screen.HOME

    private lateinit var trades: TradesScreen
    private lateinit var scroll: ScrollView
    private lateinit var barTitle: TextView
    private var logo: android.widget.ImageView? = null
    private lateinit var chipDot: View
    private lateinit var chipText: TextView
    private val tabs = HashMap<Screen, TextView>()
    private val pages = HashMap<Screen, View>()

    private lateinit var alertCard: LinearLayout
    private lateinit var alertText: TextView
    private lateinit var alertAction: TextView
    private lateinit var heroCard: LinearLayout
    private lateinit var hourTitle: TextView
    private lateinit var lockBadge: TextView
    private lateinit var changeText: TextView
    private lateinit var lockBar: LinearLayout
    private lateinit var statusIcon: ImageView
    private lateinit var statusTitle: TextView
    private lateinit var statusSub: TextView
    private lateinit var streakRow: LinearLayout
    private lateinit var streakText: TextView
    private lateinit var streakDots: LinearLayout
    private lateinit var heroDots: LinearLayout
    private lateinit var staleLine: TextView
    private lateinit var glassLine: TextView
    private lateinit var scanStatusLine: TextView
    private lateinit var scanFoundLine: TextView
    private lateinit var scanButton: TextView
    private lateinit var rulesNote: TextView
    private lateinit var homeStats: HomeStats
    private lateinit var balanceValue: TextView
    private lateinit var baseValue: TextView
    private lateinit var stakeValue: TextView
    private lateinit var updateCard: LinearLayout
    private lateinit var updateText: TextView
    private lateinit var updateButton: TextView

    private lateinit var stats: StatsScreen

    private lateinit var serviceDot: View
    private lateinit var serviceText: TextView
    private lateinit var serviceLink: TextView
    private lateinit var notifDot: View
    private lateinit var notifText: TextView
    private lateinit var notifLink: TextView
    private lateinit var advanced: LinearLayout
    private lateinit var pkgInput: EditText
    private lateinit var debugInfo: TextView
    private lateinit var diagInfo: TextView
    private lateinit var glassInfo: TextView

    private var latest: Updater.Release? = null
    private var updating = false

    private val refresher = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs(this).migrateRules()
        // Home, Trades and Statistics are the LIVE account only. Demo has its own page.
        // On open the app shows the account Quotex shows now.
        if (savedInstanceState == null) Prefs(this).let { it.viewAccount = it.currentAccount }
        prefs = Prefs(this, Prefs(this).viewAccount)
        L.load(this)
        Ui.load(this)
        Notifier.ensureChannel(this)
        window.statusBarColor = Ui.BAR
        window.navigationBarColor = Ui.BAR
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (Ui.dark) 0 else
            (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)

        val c = this
        val root = FrameLayout(c).apply {
            setBackgroundColor(Ui.BG)
            fitsSystemWindows = true
            layoutDirection = L.dir
        }

        val content = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        accentStrip = View(c)
        content.addView(accentStrip, LinearLayout.LayoutParams(-1, dp(c, 3)))
        content.addView(topBar())
        accountBar = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Ui.BAR)
            val p = dp(c, Tokens.SPACE_4)
            setPadding(p, 0, p, dp(c, Tokens.SPACE_2))
        }
        content.addView(accountBar)
        content.addView(Ui.divider(c))
        scroll = ScrollView(c).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; isHorizontalScrollBarEnabled = false }
        pageHolder = FrameLayout(c)
        scroll.addView(pageHolder)
        content.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        // Floating tab bar: a rounded card above the page, soft pill on the chosen tab.
        val navWrap = FrameLayout(c).apply {
            setBackgroundColor(Ui.BG)
            val m = dp(c, Tokens.SPACE_3)
            setPadding(m, dp(c, Tokens.SPACE_1), m, m)
        }
        navWrap.addView(bottomBar().apply {
            background = Ui.rounded(c, Ui.PANEL, Tokens.RADIUS_XL, Ui.STROKE)
            elevation = dp(c, 6).toFloat()
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            val g = dp(c, Tokens.SPACE_1); setPadding(g, g, g, g)
        }, FrameLayout.LayoutParams(-1, -2))
        content.addView(navWrap)
        root.addView(content, FrameLayout.LayoutParams(-1, -1))

        pages[Screen.HOME] = homePage()
        stats = StatsScreen(c, prefs.account)
        pages[Screen.STATS] = page().apply { addView(stats.view) }
        trades = TradesScreen(c, prefs.account)
        pages[Screen.TRADES] = page().apply { addView(trades.view) }
        pages[Screen.SETTINGS] = settingsPage()
        pages[Screen.SIGNALS] = signalsPage()
        for (p in pages.values) pageHolder.addView(p, FrameLayout.LayoutParams(-1, -2))

        setContentView(root)
        if (slideIn != 0) {
            // Second half of the Live/Demo slide.
            val w = resources.displayMetrics.widthPixels * 0.35f
            scroll.translationX = slideIn * w; scroll.alpha = 0f
            scroll.animate().translationX(0f).alpha(1f).setDuration(260)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
            accentStrip.scaleX = 0f
            accentStrip.animate().scaleX(1f).setDuration(320).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
            slideIn = 0
        }
        show(reopen?.let { n -> Screen.values().firstOrNull { it.name == n } } ?: if (intent?.getStringExtra("open") == "signals") Screen.SIGNALS else Screen.HOME)
        reopen = null
    }

    // ================= Shell =================

    private fun topBar() = row().apply {
        val c = this@MainActivity
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Ui.BAR)
        minimumHeight = dp(c, Tokens.APPBAR_H_PHONE)
        // Same side margins as the cards and the Live/Demo toggle, so everything lines up.
        setPadding(dp(c, Tokens.SPACE_4), 0, dp(c, Tokens.SPACE_4), 0)
        // Header mark: the guard's shield (Sameh, 2026-12-09); the robot moved into the Home card.
        val shield = Ui.iconBadge(c, R.drawable.ic_shield, Ui.PRIMARY, Ui.PRIMARY_SOFT, Tokens.LOGO_BOX)
        addView(shield, LinearLayout.LayoutParams(dp(c, Tokens.LOGO_BOX), dp(c, Tokens.LOGO_BOX)).apply { marginEnd = dp(c, Tokens.SPACE_3) })
        barTitle = Ui.text(c, "", Ui.T.TITLE_SM, bold = true)
        addView(barTitle, LinearLayout.LayoutParams(0, -2, 1f))
        val chip = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(c, Ui.FIELD, Tokens.RADIUS_SM)
            setPadding(dp(c, Tokens.SPACE_2), dp(c, Tokens.SPACE_1), dp(c, Tokens.SPACE_2), dp(c, Tokens.SPACE_1))
        }
        statusChip = chip
        chipShield = ImageView(c)
        chip.addView(chipShield, LinearLayout.LayoutParams(dp(c, Tokens.ICON_SM), dp(c, Tokens.ICON_SM)).apply { marginEnd = dp(c, Tokens.SPACE_1) })
        chipDot = Ui.dot(c); chip.addView(chipDot)
        chipText = Ui.text(c, "", Ui.T.CAPTION, Ui.MUTED, weight = 500); chip.addView(chipText)
        addView(chip)
    }

    /** Header dropdown: language, theme, update check, test notification. */
    private fun showQuickMenu(anchor: View) {
        val c = this
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L.dir
            // Sheet: only the top corners are round, it sits on the bottom edge.
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Ui.PANEL)
                val r = dp(c, Tokens.RADIUS_SHEET).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            val p = dp(c, Tokens.SPACE_4)
            setPadding(p, dp(c, Tokens.SPACE_3), p, p + dp(c, Tokens.SPACE_4))
        }
        // Bottom sheet: slides up from the bottom, the page behind stays visible.
        val popup = android.app.Dialog(c)
        popup.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        box.addView(View(c).apply { background = Ui.rounded(c, Ui.STROKE_STRONG, Tokens.RADIUS_PILL) },
            LinearLayout.LayoutParams(dp(c, Tokens.SPACE_8 + Tokens.SPACE_2), dp(c, Tokens.SPACE_1)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(c, Tokens.SPACE_3) })

        // Title and a close button.
        val head = row().apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(Ui.text(c, L.t("الإعدادات", "Settings"), Ui.T.TITLE_MD, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(Ui.iconButton(c, R.drawable.ic_close, Ui.MUTED) { popup.dismiss() }.apply {
            setImageDrawable(Ui.icon(c, R.drawable.ic_close, Ui.MUTED, Tokens.ICON_MD))
            background = Ui.ripple(c, android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Ui.FIELD) })
            contentDescription = L.t("سكّر", "Close")
            layoutParams = LinearLayout.LayoutParams(dp(c, Tokens.CONTROL_H_SM), dp(c, Tokens.CONTROL_H_SM))
        })
        box.addView(head)

        fun section(t: String, res: Int) = Ui.label(c, t).startIcon(res, Ui.MUTED, Tokens.ICON_SM).apply {
            setPadding(0, dp(c, Tokens.SPACE_6), 0, dp(c, Tokens.SPACE_2))
        }
        box.addView(section(L.t("اللغة", "Language"), R.drawable.ic_language))
        box.addView(Ui.segment(c, listOf("العربية", "English"), if (L.ar) 0 else 1) { i ->
            popup.dismiss()
            prefs.language = if (i == 0) "ar" else "en"
            recreate()
        })
        box.addView(section(L.t("المظهر", "Theme"), if (Ui.dark) R.drawable.ic_moon else R.drawable.ic_sun))
        box.addView(Ui.segment(c, listOf(L.t("ليلي", "Dark"), L.t("نهاري", "Light")), if (Ui.dark) 0 else 1, listOf(R.drawable.ic_moon, R.drawable.ic_sun)) { i ->
            popup.dismiss()
            prefs.darkTheme = i == 0
            recreate()
        })

        // Actions grouped in one rounded block, each with an icon, a short line under it and an arrow.
        box.addView(section(L.t("أدوات", "Tools"), R.drawable.ic_tune))
        val group = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(c, Ui.FIELD, Tokens.RADIUS_LG)
        }
        fun item(res: Int, title: String, sub: String, onClick: () -> Unit) = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(c, Tokens.ROW_H_PHONE + Tokens.SPACE_2)
            setPadding(dp(c, Tokens.SPACE_3), dp(c, Tokens.SPACE_3), dp(c, Tokens.SPACE_3), dp(c, Tokens.SPACE_3))
            background = Ui.ripple(c, Ui.rounded(c, Ui.FIELD, Tokens.RADIUS_LG))
            isClickable = true
            setOnClickListener { Ui.tick(this); popup.dismiss(); onClick() }
            addView(Ui.iconBadge(c, res, Ui.TEXT, Ui.PANEL, Tokens.SPACE_8 + Tokens.SPACE_2))
            val t = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(dp(c, Tokens.SPACE_3), 0, dp(c, Tokens.SPACE_2), 0) }
            t.addView(Ui.text(c, title, Ui.T.BODY, weight = 500))
            t.addView(Ui.text(c, sub, Ui.T.CAPTION, Ui.MUTED).apply { setPadding(0, dp(c, Tokens.SPACE_1) / 2, 0, 0) })
            addView(t, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ImageView(c).apply { setImageDrawable(Ui.icon(c, R.drawable.ic_chevron, Ui.TEXT3, Tokens.ICON_SM)) })
        }
        group.addView(item(R.drawable.ic_refresh, L.t("دوّر على تحديث", "Check for update"), L.t("النسخة الحالية ${versionName()}", "Current version ${versionName()}")) { checkUpdate(manual = true) })
        group.addView(View(c).apply { setBackgroundColor(Ui.STROKE) }, LinearLayout.LayoutParams(-1, dp(c, Tokens.BORDER_W)).apply {
            marginStart = dp(c, Tokens.SPACE_3 * 2 + Tokens.SPACE_8 + Tokens.SPACE_2); marginEnd = dp(c, Tokens.SPACE_3)
        })
        group.addView(item(R.drawable.ic_bell, L.t("جرّب الإشعار", "Test notification"), L.t("بيبعتلك إشعار تجربة هلأ", "Sends a test notification now")) {
            if (!Notifier.canNotify(this)) toast(L.t("لازم تسمح بالإشعارات أول", "Allow notifications first"))
            Notifier.show(this, L.t("تجربة", "Test"), L.t("إذا شفت هالرسالة، الإشعارات شغالة.", "If you see this, notifications work."))
        })
        box.addView(group)

        // Footer: app name and version, small and centred.
        box.addView(Ui.text(c, L.t("حارس التداول  ·  ", "Trade Guard  ·  ") + versionName(), Ui.T.MICRO, Ui.TEXT3).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setCompoundDrawablesRelative(Ui.icon(c, R.drawable.ic_robot, Ui.TEXT3, Tokens.ICON_SM), null, null, null)
            compoundDrawablePadding = dp(c, Tokens.SPACE_2)
            setPadding(0, dp(c, Tokens.SPACE_4), 0, 0)
        }, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })
        popup.setContentView(box)
        popup.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setLayout(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            attributes = attributes.apply { windowAnimations = android.R.style.Animation_InputMethod }
        }
        popup.show()
    }

    /** Bottom tabs: Home, Trades, Statistics, Setup. */
    private fun bottomBar() = row().apply {
        val c = this@MainActivity
        setBackgroundColor(Ui.BAR)
        minimumHeight = dp(c, Tokens.BOTTOMNAV_H)
        gravity = Gravity.CENTER_VERTICAL
        for (s in Screen.values()) {
            if (!s.tab) continue
            val t = Ui.text(c, s.title, Ui.T.NAV, Ui.MUTED, weight = 500).apply {
                gravity = Gravity.CENTER
                compoundDrawablePadding = dp(c, Tokens.SPACE_1)
                setPadding(0, dp(c, Tokens.SPACE_2), 0, dp(c, Tokens.SPACE_2))
                background = Ui.ripple(c, Ui.rounded(c, Ui.PANEL, Tokens.RADIUS_LG))
                isClickable = true
                contentDescription = s.title
                setOnClickListener {
                    // Small bounce on the tapped tab.
                    scaleX = 0.88f; scaleY = 0.88f
                    animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(android.view.animation.OvershootInterpolator(3f)).start()
                    if (s == Screen.MENU) { Ui.tick(this); showQuickMenu(this) }
                    else { if (screen != s) Ui.tick(this); show(s) }
                }
            }
            tabs[s] = t
            addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun show(s: Screen) {
        val changed = s != screen || !shownOnce
        shownOnce = true
        screen = s
        for ((k, v) in pages) v.visibility = if (k == s) View.VISIBLE else View.GONE
        // Cards rise in one after another.
        if (changed) (pages[s] as? android.view.ViewGroup)?.let { pg ->
            val rise = dp(this, 14).toFloat()
            for (i in 0 until pg.childCount) {
                val ch = pg.getChildAt(i)
                ch.animate().cancel()
                ch.alpha = 0f; ch.translationY = rise
                ch.animate().alpha(1f).translationY(0f).setStartDelay(minOf(i, 8) * 40L).setDuration(240)
                    .setInterpolator(android.view.animation.DecelerateInterpolator(1.5f)).start()
            }
        }
        barTitle.text = if (s == Screen.HOME) L.t("حارس التداول", "Trade Guard") else s.title
        for ((k, v) in tabs) {
            val on = k == s
            v.setTextColor(if (on) Ui.NAV_ACTIVE else Ui.MUTED)
            v.typeface = Ui.face(this, if (on) 600 else 500)
            v.setCompoundDrawablesRelative(null, Ui.navIcon(this, k.icon, if (on) Ui.NAV_ACTIVE else Ui.MUTED, on), null, null)
        }
        scroll.scrollTo(0, 0)
        refresh()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            screen != Screen.HOME -> show(Screen.HOME)
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    private fun page() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = L.dir
        val p = dp(this@MainActivity, Tokens.SPACE_4)
        setPadding(p, 0, p, dp(this@MainActivity, Tokens.SPACE_8))
    }

    // ================= Live / Demo =================

    // Swipe left / right anywhere switches Live <-> Demo. Not when the finger starts on a chart
    // (charts use horizontal drags to read values) and only for a clear, quick horizontal swipe.
    private var shownOnce = false
    private var swX = 0f; private var swY = 0f; private var swT = 0L; private var swBlocked = false

    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                swX = e.rawX; swY = e.rawY; swT = e.eventTime
                swBlocked = touchesChart(window.decorView, e.rawX.toInt(), e.rawY.toInt())
            }
            android.view.MotionEvent.ACTION_UP -> if (!swBlocked) {
                val dx = e.rawX - swX; val dy = e.rawY - swY
                if (kotlin.math.abs(dx) > dp(this, 90) && kotlin.math.abs(dx) > 2.5f * kotlin.math.abs(dy) && e.eventTime - swT < 700) {
                    val rtl = L.dir == View.LAYOUT_DIRECTION_RTL
                    // The toggle shows Live first: swiping toward the second tab opens Demo.
                    val target = if ((dx < 0) != rtl) Prefs.DEMO else Prefs.LIVE
                    if (target != prefs.account) {
                        val cancel = android.view.MotionEvent.obtain(e).apply { action = android.view.MotionEvent.ACTION_CANCEL }
                        super.dispatchTouchEvent(cancel); cancel.recycle()
                        setView(target)
                        return true
                    }
                }
            }
        }
        return super.dispatchTouchEvent(e)
    }

    private fun touchesChart(v: View, x: Int, y: Int): Boolean {
        if (v.visibility != View.VISIBLE) return false
        val r = android.graphics.Rect(); v.getGlobalVisibleRect(r)
        if (!r.contains(x, y)) return false
        if (v is com.tradeguard.app.ui.PerfChart || v is LineChart) return true
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) if (touchesChart(v.getChildAt(i), x, y)) return true
        return false
    }

    private lateinit var pageHolder: FrameLayout
    private lateinit var demoUnlock: TextView

    /** Switch the whole app to Live or Demo: its own colours, records and rules. */
    private fun setView(acc: String) {
        if (acc == prefs.account) return
        prefs.viewAccount = acc
        // Slide: the new account comes in from the side its tab is on (Live first, Demo second).
        val rtl = L.dir == View.LAYOUT_DIRECTION_RTL
        val dir = (if (acc == Prefs.DEMO) 1 else -1) * (if (rtl) -1 else 1)
        slideIn = dir
        val w = resources.displayMetrics.widthPixels * 0.35f
        scroll.animate().translationX(-dir * w).alpha(0f).setDuration(160)
            .setInterpolator(android.view.animation.AccelerateInterpolator())
            .withEndAction { reopen = screen.name; recreate() }.start()
        accentStrip.animate().alpha(0.3f).setDuration(160).start()
    }

    private lateinit var statusChip: LinearLayout
    private lateinit var chipShield: ImageView
    private var pulse: android.animation.ObjectAnimator? = null
    private var chipAlive: Boolean? = null

    /** "Protected": green, shield, and a slow pulsing dot while the guard runs. Grey/red when it does not. */
    private fun styleStatusChip(alive: Boolean) {
        if (chipAlive == alive && (!alive || pulse?.isRunning == true)) return
        chipAlive = alive
        val green = Tokens.DARK.up
        val col = if (alive) green else Ui.RED
        statusChip.background = Ui.rounded(this, if (alive) Ui.UP_SOFT else Ui.DOWN_SOFT, Tokens.RADIUS_PILL, col)
        chipText.setTextColor(col)
        chipText.typeface = Ui.face(this, 600)
        chipShield.setImageDrawable(Ui.icon(this, if (alive) R.drawable.ic_shield else R.drawable.ic_warning, col, Tokens.ICON_SM))
        pulse?.cancel(); chipDot.alpha = 1f
        if (alive) pulse = android.animation.ObjectAnimator.ofFloat(chipDot, "alpha", 1f, 0.2f).apply {
            duration = 900; repeatMode = android.animation.ValueAnimator.REVERSE
            repeatCount = android.animation.ValueAnimator.INFINITE
            start()
        }
    }

    private lateinit var accentStrip: View
    private lateinit var accountBar: LinearLayout
    private var accountKey = ""

    /** Account colour: Live = yellow (real money), Demo = blue. */
    private fun accColor(acc: String) = Ui.accentFor(this, acc)

    /**
     * Live | Demo toggle under the header: one tap switches every tab. A dot marks the account
     * Quotex shows now (the one the guard is applying). A thin strip on top keeps the colour in sight.
     */
    private fun refreshAccountChip() {
        val view = prefs.account
        val watching = Prefs(this).currentAccount
        val key = "$view|$watching|${L.ar}"
        accentStrip.setBackgroundColor(accColor(view))
        if (key == accountKey) return
        accountKey = key
        accountBar.removeAllViews()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = Ui.rounded(this@MainActivity, Ui.FIELD, Tokens.RADIUS_PILL)
            val g = dp(this@MainActivity, Tokens.SPACE_1)
            setPadding(g, g, g, g)
        }
        for ((acc, label) in listOf(Prefs.LIVE to L.t("حقيقي", "Live"), Prefs.DEMO to L.t("ديمو", "Demo"))) {
            val on = acc == view
            val col = accColor(acc)
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                minimumHeight = dp(this@MainActivity, Tokens.CONTROL_H_MD - 4)
                background = if (on) Ui.rounded(this@MainActivity, col, Tokens.RADIUS_PILL) else null
                isClickable = true
                contentDescription = label
                setOnClickListener { if (!on) { Ui.tick(this); setView(acc) } }
            }
            val fg = if (!on) Ui.MUTED else Ui.onAccent(col)
            cell.addView(ImageView(this).apply {
                setImageDrawable(Ui.icon(this@MainActivity, if (acc == Prefs.DEMO) R.drawable.ic_coins else R.drawable.ic_wallet, fg, Tokens.ICON_SM))
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(this@MainActivity, Tokens.SPACE_2) })
            cell.addView(Ui.text(this, label, Ui.T.BODY_SM, fg, weight = if (on) 700 else 500))
            // The account Quotex shows now = the one the guard applies: say it in words.
            if (acc == watching) cell.addView(Ui.text(this, L.t("مفتوح بكيوتكس", "on Quotex"), Ui.T.MICRO, fg, weight = 500).apply {
                background = Ui.rounded(this@MainActivity, if (on) Ui.soft(fg, 0x22) else Ui.soft(col, 0x2E), Tokens.RADIUS_PILL)
                setPadding(dp(this@MainActivity, 6), dp(this@MainActivity, 1), dp(this@MainActivity, 6), dp(this@MainActivity, 1))
            }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(this@MainActivity, Tokens.SPACE_2) })
            box.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
        }
        accountBar.addView(box, LinearLayout.LayoutParams(-1, -2))
    }

    // ================= Home =================

    private fun homePage(): LinearLayout {
        val c = this
        val col = page()

        alertCard = Ui.card(c).apply { background = Ui.rounded(c, Ui.PANEL, Tokens.RADIUS_LG, Ui.ORANGE) }
        val ar = row().apply { gravity = Gravity.CENTER_VERTICAL }
        alertText = Ui.text(c, "", Ui.T.BODY, Ui.ORANGE, bold = true).startIcon(R.drawable.ic_warning, Ui.ORANGE)
        ar.addView(alertText, LinearLayout.LayoutParams(0, -2, 1f))
        alertAction = Ui.link(c, "") {}
        ar.addView(alertAction)
        alertCard.addView(ar)
        col.addView(alertCard)

        updateCard = Ui.card(c).apply { background = Ui.rounded(c, Ui.PANEL, Tokens.RADIUS_LG, Ui.PRIMARY) }
        updateText = Ui.text(c, "", Ui.T.BODY)
        updateCard.addView(updateText)
        updateButton = Ui.action(c, L.t("حدّث هلأ", "Update now"), Ui.PRIMARY) { startUpdate() }
        updateCard.addView(updateButton, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, Tokens.SPACE_3) })
        updateCard.visibility = View.GONE
        col.addView(updateCard)

        heroCard = Ui.card(c)
        // Status: what the guard is doing right now.
        val status = row().apply { gravity = Gravity.CENTER_VERTICAL }
        statusIcon = Ui.iconBadge(c, R.drawable.ic_robot, Ui.LOGO, Ui.UP_SOFT)
        status.addView(statusIcon)
        val st = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(dp(c, Tokens.SPACE_3), 0, dp(c, Tokens.SPACE_2), 0) }
        statusTitle = Ui.text(c, "", Ui.T.TITLE_SM, bold = true)
        statusSub = Ui.text(c, "", Ui.T.CAPTION, Ui.MUTED).apply { setPadding(0, dp(c, Tokens.SPACE_1) / 2, 0, 0) }
        st.addView(statusTitle); st.addView(statusSub)
        status.addView(st, LinearLayout.LayoutParams(0, -2, 1f))
        lockBadge = Ui.chip(c)
        status.addView(lockBadge)
        heroCard.addView(status)
        heroCard.addView(Ui.divider(c).apply { (layoutParams as LinearLayout.LayoutParams).setMargins(0, dp(c, Tokens.SPACE_4), 0, dp(c, Tokens.SPACE_4)) })

        // Big number: today's % (or the time left while locked).
        hourTitle = Ui.label(c, "")
        heroCard.addView(hourTitle)
        changeText = Ui.text(c, "—", Ui.T.NUM_XL, bold = true).apply { setPadding(0, dp(c, Tokens.SPACE_1), 0, 0) }
        val bigRow = row().apply { gravity = Gravity.CENTER_VERTICAL }
        bigRow.addView(changeText, LinearLayout.LayoutParams(0, -2, 1f))
        heroDots = row().apply { gravity = Gravity.CENTER_VERTICAL }
        bigRow.addView(heroDots)
        heroCard.addView(bigRow, LinearLayout.LayoutParams(-1, -2))
        lockBar = Ui.bar(c, 0f, Ui.ORANGE).apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(c, Tokens.SPACE_3) }
        heroCard.addView(lockBar)

        // Balance, day start, stake limit side by side.
        val (strip, vals) = Ui.statStrip(c, listOf(L.t("الرصيد", "Balance"), L.t("اليوم", "Today"), L.t("حد المبلغ", "Max stake")))
        balanceValue = vals[0]; baseValue = vals[1]; stakeValue = vals[2]
        heroCard.addView(strip, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, Tokens.SPACE_4) })
        staleLine = Ui.text(c, "", Ui.T.BODY_SM, Ui.ORANGE, weight = 500).apply {
            background = Ui.rounded(c, Ui.FIELD, Tokens.RADIUS_MD)
            val p = dp(c, Tokens.SPACE_3); setPadding(p, p, p, p)
            visibility = View.GONE
        }
        heroCard.addView(staleLine, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, Tokens.SPACE_3) })

        // Losing streak: one dot per allowed loss, filled red as losses come.
        streakRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(c, Ui.FIELD, Tokens.RADIUS_MD)
            val p = dp(c, Tokens.SPACE_3)
            setPadding(p, p, p, p)
        }
        streakText = Ui.text(c, "", Ui.T.BODY_SM, weight = 500).startIcon(R.drawable.ic_warning, Ui.MUTED, Tokens.ICON_SM, Tokens.SPACE_2)
        streakRow.addView(streakText, LinearLayout.LayoutParams(0, -2, 1f))
        streakDots = row().apply { gravity = Gravity.CENTER_VERTICAL }
        streakRow.addView(streakDots)
        heroCard.addView(streakRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, Tokens.SPACE_4) })
        // Demo only: lift the lock / clear the streak (Live never has this).
        demoUnlock = Ui.action(c, L.t("فك القفل (ديمو)", "Unlock (demo)"), Ui.PRIMARY) {
            if (prefs.isDemo) { prefs.unlockDemo(); toast(L.t("انفتح قفل الديمو", "Demo unlocked")); refresh() }
        }
        demoUnlock.visibility = View.GONE
        heroCard.addView(demoUnlock, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, Tokens.SPACE_3) })
        col.addView(heroCard)

        col.addView(scanCard())

        homeStats = HomeStats(c, prefs.account)
        col.addView(homeStats.view)

        // The rules in one line; tap to change them in Setup.
        val rules = Ui.card(c).apply {
            isClickable = true
            background = Ui.ripple(c, Ui.rounded(c, Ui.PANEL, Tokens.RADIUS_LG, Ui.STROKE))
            setOnClickListener { Ui.tick(this); show(Screen.SETTINGS) }
        }
        val rr = row().apply { gravity = Gravity.CENTER_VERTICAL }
        rr.addView(Ui.text(c, L.t("قواعد الحارس", "Guard rules"), Ui.T.TITLE_SM, bold = true).startIcon(R.drawable.ic_info, Ui.MUTED, Tokens.ICON_MD), LinearLayout.LayoutParams(0, -2, 1f))
        rr.addView(Ui.text(c, L.t("تعديل", "Edit"), Ui.T.BODY_SM, Ui.BLUE, weight = 500))
        rr.addView(ImageView(c).apply { setImageDrawable(Ui.icon(c, R.drawable.ic_chevron, Ui.BLUE, Tokens.ICON_SM)) })
        rules.addView(rr)
        rulesNote = Ui.para(c, "").apply { setPadding(0, dp(c, Tokens.SPACE_2), 0, 0) }
        rules.addView(rulesNote)
        glassLine = Ui.text(c, "", Ui.T.MICRO, Ui.TEXT3).apply { setPadding(0, dp(c, Tokens.SPACE_2), 0, 0) }
        rules.addView(glassLine)
        col.addView(rules)
        return col
    }

    private fun chip() = Ui.chip(this)

    // ================= Pair scanner =================

    /** Home card: Start / Stop scan, what it is doing, the last clean chart found. */
    private fun scanCard(): LinearLayout {
        val c = this
        val card = Ui.card(c)
        card.addView(Ui.text(c, L.t("البحث عن شارت نظيف", "Find a clean chart"), Ui.T.TITLE_SM, bold = true)
            .startIcon(R.drawable.ic_stats, Ui.MUTED, Tokens.ICON_MD))
        card.addView(Ui.para(c, L.t(
            "الحارس بيفتح كوتكس، بيتنقل بين الأزواج على فريم الدقيقة، وبيوقف على أول اندفاع نظيف ويبعتلك إشعار. ما بيكبس شراء ولا بيع أبداً.",
            "The guard opens Quotex, goes through the pairs on the 1-minute chart, stops on the first clean burst and notifies you. It never presses Buy or Sell.",
        )).apply { setPadding(0, dp(c, Tokens.SPACE_2), 0, 0) })
        scanStatusLine = Ui.text(c, "", Ui.T.BODY_SM, Ui.TEXT, weight = 500).apply { setPadding(0, dp(c, Tokens.SPACE_3), 0, 0) }
        card.addView(scanStatusLine)
        scanFoundLine = Ui.text(c, "", Ui.T.CAPTION, Ui.MUTED).apply { setPadding(0, dp(c, Tokens.SPACE_1), 0, 0) }
        card.addView(scanFoundLine)
        scanButton = Ui.action(c, L.t("ابدأ البحث", "Start scan"), Ui.PRIMARY) { toggleScan() }
        card.addView(scanButton, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, Tokens.SPACE_3) })
        card.addView(Ui.outline(c, L.t("ضبط المؤشرات الاندفاعية", "Set burst indicators"), Ui.BLUE) { startIndicators() }.startIcon(R.drawable.ic_stats, Ui.TEXT, Tokens.ICON_SM),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, Tokens.SPACE_2) })
        card.addView(Ui.outline(c, L.t("التوصيات", "Signals")) { show(Screen.SIGNALS) }.startIcon(R.drawable.ic_list, Ui.TEXT, Tokens.ICON_SM),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, Tokens.SPACE_2) })
        return card
    }

    private fun toggleScan() {
        val s = com.tradeguard.app.watcher.ScreenWatcherService.instance
        if (s == null) { toast(L.t("شغّل مراقب الشاشة أول", "Turn on the screen watcher first")); openServiceSettings(); return }
        if (s.scanner.active) { s.scanner.stop(L.t("وقّفت البحث", "You stopped the scan")); refresh(); return }
        if (Build.VERSION.SDK_INT < 30) { toast(L.t("البحث بدو أندرويد 11 أو أحدث", "Scanning needs Android 11 or newer")); return }
        // Quotex installed from Chrome ("Add to home screen") lives inside Chrome's package: opening that
        // package opens Chrome, not Quotex. So then: go to the home screen and he taps the Quotex icon;
        // the guard waits for the trade page. A real Quotex app / WebAPK is opened directly.
        val pkg = prefs.lastQuotexPkg
        s.scanner.start()
        if (pkg.isNotEmpty() && !com.tradeguard.app.watcher.ScreenWatcherService.isBrowser(pkg)) {
            try { packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) } } catch (e: Exception) { }
        } else if (pkg.isNotEmpty() && pkg.startsWith("org.chromium.webapk")) {
            try { packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) } } catch (e: Exception) { }
        } else {
            try { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
            Toast.makeText(this, L.t("افتح كوتكس من أيقونته، والبحث بيبلّش لحاله", "Open Quotex from its icon, the scan starts by itself"), Toast.LENGTH_LONG).show()
        }
    }

    /** Puts the indicators from Setup on the Quotex chart (chart settings only). */
    private fun startIndicators() {
        val s = com.tradeguard.app.watcher.ScreenWatcherService.instance
        if (s == null) { toast(L.t("شغّل مراقب الشاشة أول", "Turn on the screen watcher first")); openServiceSettings(); return }
        if (s.indicators.active) { s.indicators.stop(L.t("وقّفت ضبط المؤشرات", "You stopped the indicator setup")); return }
        s.indicators.start()
        val pkg = prefs.lastQuotexPkg
        if (pkg.isNotEmpty() && !com.tradeguard.app.watcher.ScreenWatcherService.isBrowser(pkg)) {
            try { packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) } } catch (e: Exception) { }
        } else if (pkg.startsWith("org.chromium.webapk")) {
            try { packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) } } catch (e: Exception) { }
        } else {
            try { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
            Toast.makeText(this, L.t("افتح كوتكس من أيقونته، والضبط بيبلّش لحاله", "Open Quotex from its icon, the setup starts by itself"), Toast.LENGTH_LONG).show()
        }
    }

    private fun refreshScan() {
        val active = com.tradeguard.app.watcher.ScreenWatcherService.instance?.scanner?.active == true
        scanButton.text = if (active) L.t("وقّف البحث", "Stop scan") else L.t("ابدأ البحث", "Start scan")
        scanStatusLine.text = prefs.scanStatus.ifEmpty { L.t("جاهز. نسبة الدفع ${prefs.scanMinPayout}% أو أكثر.", "Ready. Payout ${prefs.scanMinPayout}% or more.") }
        val f = prefs.scanLastFound.split('|')
        scanFoundLine.text = if (f.size >= 4) {
            val t = f[0].toLongOrNull()?.let { L.clock(it) } ?: ""
            val dir = if (f[2] == "UP") L.t("صاعد", "up") else L.t("هابط", "down")
            L.t("آخر شارت نظيف: ${f[1]} $dir، الساعة $t", "Last clean chart: ${f[1]} $dir at $t")
        } else ""
        scanFoundLine.visibility = if (scanFoundLine.text.isEmpty()) View.GONE else View.VISIBLE
    }

    // ================= Signals page =================
    private lateinit var signalsList: LinearLayout

    private fun signalsPage(): LinearLayout {
        val c = this
        val col = page()
        val head = Ui.card(c)
        head.addView(Ui.text(c, L.t("التوصيات", "Signals"), Ui.T.TITLE_SM, bold = true).startIcon(R.drawable.ic_list, Ui.MUTED, Tokens.ICON_MD))
        head.addView(Ui.para(c, L.t("كل مرة البحث بيلاقي 3 جنود، بتنحفظ هون: الوقت والزوج والنسبة والاتجاه.", "Every time the scan finds 3 soldiers it is saved here: time, pair, payout and direction.")).apply { setPadding(0, dp(c, Tokens.SPACE_2), 0, 0) })
        col.addView(head)
        signalsList = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(signalsList)
        return col
    }

    private fun refreshSignals() {
        val c = this
        val lines = prefs.scanSignals.lines().filter { it.isNotBlank() }
        if (signalsList.tag == prefs.scanSignals) return
        signalsList.tag = prefs.scanSignals
        signalsList.removeAllViews()
        if (lines.isEmpty()) {
            signalsList.addView(Ui.card(c).apply { addView(Ui.para(c, L.t("لسا ما في توصيات.", "No signals yet."))) }); return
        }
        val df = java.text.SimpleDateFormat("d/M", Locale.US)
        for (ln in lines.take(100)) {
            val f = ln.split('|')
            if (f.size < 7) continue
            val t = f[0].toLongOrNull() ?: continue
            val up = f[3] == "UP"
            val col = if (up) Ui.GREEN else Ui.RED
            val card = Ui.card(c)
            val top = row().apply { gravity = Gravity.CENTER_VERTICAL }
            top.addView(Ui.text(c, f[1], Ui.T.TITLE_SM, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            top.addView(Ui.text(c, if (up) L.t("صاعد · شراء", "UP · Buy") else L.t("هابط · بيع", "DOWN · Sell"), Ui.T.BODY, col, weight = 600))
            card.addView(top)
            val acc = if (f[6] == Prefs.DEMO) L.t("ديمو", "Demo") else L.t("حقيقي", "Live")
            val rule = if (f[5] == "simple") L.t("3 جنود", "3 soldiers") else L.t("متقدم", "advanced")
            card.addView(Ui.text(c, L.t(
                "الساعة ${L.clock(t)}، ${df.format(java.util.Date(t))}\nنسبة الدفع ${f[2]}%، ${f[4]} شمعات دقيقة ورا بعض\nالصفقة المقترحة 5 أو 10 ثواني\nالحساب $acc، القاعدة $rule",
                "${L.clock(t)}, ${df.format(java.util.Date(t))}\nPayout ${f[2]}%, ${f[4]} one-minute candles in a row\nSuggested trade 5 or 10 seconds\nAccount $acc, rule $rule",
            ), Ui.T.BODY_SM, Ui.MUTED).apply { setPadding(0, dp(c, Tokens.SPACE_2), 0, 0) })
            signalsList.addView(card)
        }
    }

    /** Setup card: every scanner number, editable. */
    private fun scanSettingsCard(): LinearLayout {
        val c = this
        val card = Ui.card(c, L.t("البحث عن شارت نظيف", "Clean chart scanner"))
        fun hint(t: String) = Ui.label(c, t, Ui.TEXT3).apply { setPadding(0, dp(c, Tokens.SPACE_1), 0, 0) }
        card.addView(label(L.t("أقل نسبة دفع %", "Lowest payout %")))
        card.addView(numberStepper(prefs.scanMinPayout.toDouble(), 1.0, 1.0) { prefs.scanMinPayout = it.toInt() })
        card.addView(label(L.t("أي أزواج", "Which pairs")))
        val opts = listOf(com.tradeguard.app.scan.PairList.ALL, com.tradeguard.app.scan.PairList.OTC, com.tradeguard.app.scan.PairList.REAL)
        card.addView(Ui.segment(c, listOf(L.t("الكل", "All"), "OTC", L.t("حقيقي", "Real")), opts.indexOf(prefs.scanPairs).coerceAtLeast(0)) { i ->
            prefs.scanPairs = opts[i]; reopen = screen.name; recreate()
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, Tokens.SPACE_2) })
        card.addView(label(L.t("كم شمعة ورا بعض بنفس اللون", "Candles in a row, same colour")))
        card.addView(numberStepper(prefs.scanCandles.toDouble(), 1.0, 2.0) { prefs.scanCandles = it.toInt() })
        card.addView(label(L.t("طريقة البحث", "Search mode")))
        card.addView(Ui.segment(c, listOf(L.t("بسيط: 3 جنود", "Simple: 3 soldiers"), L.t("متقدم", "Advanced")), if (prefs.scanSimple) 0 else 1) { i ->
            prefs.scanSimple = i == 0; reopen = screen.name; recreate()
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, Tokens.SPACE_2) })
        card.addView(hint(L.t("البسيط: بس شمعات دقيقة بنفس اللون ورا بعض. الأرقام المتقدمة محفوظة وموقفة.", "Simple: only same-colour 1-minute candles in a row. The advanced numbers are kept but off.")))
        val adv = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; visibility = if (prefs.scanSimple) View.GONE else View.VISIBLE }
        card.addView(adv)
        adv.addView(label(L.t("الشمعة أكبر من العادي بكم مرة", "Candle bigger than usual, times")))
        adv.addView(numberStepper(prefs.scanBigFactor, 0.1, 1.0) { prefs.scanBigFactor = it })
        adv.addView(hint(L.t("بيقارن مع الشمعات اللي قبل الاندفاع", "Compared with the candles before the burst")))
        adv.addView(label(L.t("أقل طول للشمعة % من طول الشارت", "Smallest candle, % of chart height")))
        adv.addView(numberStepper(prefs.scanMinBodyPct, 0.5, 0.0) { prefs.scanMinBodyPct = it })
        adv.addView(label(L.t("أكبر ذيول % من جسم الشمعات", "Largest wicks, % of the bodies")))
        adv.addView(numberStepper(prefs.scanMaxWickPct.toDouble(), 5.0, 0.0) { prefs.scanMaxWickPct = it.toInt() })
        adv.addView(label(L.t("متأخر إذا صار فيه أكتر من كم شمعة", "Too late after this many candles")))
        adv.addView(numberStepper(prefs.scanMaxStreak.toDouble(), 1.0, 2.0) { prefs.scanMaxStreak = it.toInt() })
        adv.addView(label(L.t("نظافة الشارت % (صفر = بلا شرط)", "Chart cleanness % (0 = off)")))
        adv.addView(numberStepper(prefs.scanCleanPct.toDouble(), 5.0, 0.0) { prefs.scanCleanPct = it.toInt() })
        adv.addView(hint(L.t("كم بالمية من آخر 20 شمعة ذيولها صغيرة", "Share of the last 20 candles with small wicks")))
        return scanSettingsTail(card)
    }

    private fun scanSettingsTail(card: LinearLayout): LinearLayout {
        val c = this
        fun hint(t: String) = Ui.label(c, t, Ui.TEXT3).apply { setPadding(0, dp(c, Tokens.SPACE_1), 0, 0) }
        card.addView(label(L.t("زوج جديد كل كم ثانية", "A new pair every (seconds)")))
        card.addView(numberStepper(prefs.scanEverySec.toDouble(), 5.0, 5.0) { prefs.scanEverySec = it.toInt() })
        card.addView(label(L.t("ما يرجع يفحص نفس الزوج قبل (دقيقة)", "Same pair again only after (minutes)")))
        card.addView(numberStepper(prefs.scanRoundMin.toDouble(), 1.0, 1.0) { prefs.scanRoundMin = it.toInt() })
        card.addView(label(L.t("انتظار على كل زوج (ثانية)", "Wait on each pair (seconds)")))
        card.addView(numberStepper(prefs.scanSettleSec.toDouble(), 1.0, 1.0) { prefs.scanSettleSec = it.toInt() })
        card.addView(label(L.t("أطول مدة للبحث (دقيقة)", "Longest scan (minutes)")))
        card.addView(numberStepper(prefs.scanMaxMinutes.toDouble(), 5.0, 1.0) { prefs.scanMaxMinutes = it.toInt() })
        card.addView(label(L.t("يحط فريم الدقيقة لحاله", "Set the 1-minute timeframe itself")))
        card.addView(Ui.segment(c, listOf(L.t("شغّال", "On"), L.t("مطفي", "Off")), if (prefs.scanSetTimeframe) 0 else 1) { i ->
            prefs.scanSetTimeframe = i == 0; reopen = screen.name; recreate()
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, Tokens.SPACE_2) })
        card.addView(label(L.t("المؤشرات الاندفاعية (مؤشر بكل سطر، من فوق لتحت)", "Burst indicators (one per line, top to bottom)")))
        val spec = field(prefs.indicatorSpec).apply { setSingleLine(false); minLines = 3; textSize = Ui.T.BODY_SM }
        card.addView(spec)
        card.addView(hint(L.t("الشكل: الاسم: الإعداد=الرقم. الاسم متل ما هو بقائمة كوتكس.", "Form: Name: Setting=Number, as named in Quotex's list.")))
        card.addView(Ui.outline(c, L.t("حفظ المؤشرات", "Save indicators"), Ui.BLUE) {
            prefs.indicatorSpec = spec.text.toString().trim().ifEmpty { com.tradeguard.app.scan.IndicatorSpec.DEFAULT }
            toast(L.t("انحفظ", "Saved"))
        })
        card.addView(label(L.t("يمسح المؤشرات القديمة أول", "Delete old indicators first")))
        card.addView(Ui.segment(c, listOf(L.t("نعم", "Yes"), L.t("لا", "No")), if (prefs.indicatorDeleteFirst) 0 else 1) { i ->
            prefs.indicatorDeleteFirst = i == 0; reopen = screen.name; recreate()
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, Tokens.SPACE_2) })
        card.addView(label(L.t("آخر ضبط مؤشرات (للفحص):", "Last indicator setup (diagnostics):")))
        card.addView(Ui.text(c, prefs.indicatorLog.lines().takeLast(15).joinToString("\n").ifEmpty { "-" }, Ui.T.MICRO, Ui.TEXT3))
        card.addView(label(L.t("آخر بحث (للفحص):", "Last scan (diagnostics):")))
        card.addView(Ui.text(c, prefs.scanLog.lines().takeLast(25).joinToString("\n").ifEmpty { "-" }, Ui.T.MICRO, Ui.TEXT3))
        return card
    }

    /** Hero card is dark on ivory: plain text colours become the light ones (red/green/orange stay). */
    private fun heroize(v: View) {
        if (Ui.dark) return
        if (v === heroCard) {
            staleLine.background = Ui.rounded(this, 0x1FFFFFFF, Tokens.RADIUS_MD)
            staleLine.setTextColor(0xFFF0B90B.toInt())
            for (i in 0 until heroDots.childCount) {
                val d = heroDots.getChildAt(i).background as android.graphics.drawable.GradientDrawable
                d.setColor(if (i < (prefs.dayState.lossStreak)) Ui.RED else 0x33FFFFFF)
            }
        }
        when (v) {
            is TextView -> when (v.currentTextColor) {
                Ui.TEXT -> v.setTextColor(Ui.ON_HERO)
                Ui.MUTED, Ui.TEXT3 -> v.setTextColor(Ui.ON_HERO_2)
            }
            is android.view.ViewGroup -> for (i in 0 until v.childCount) heroize(v.getChildAt(i))
        }
    }

    private fun refreshHome(on: Boolean, now: Long, zone: ZoneId) {
        val lock = prefs.activeLock(now)
        demoUnlock.visibility = if (prefs.isDemo && (lock != null || prefs.dayState.lossStreak > 0)) View.VISIBLE else View.GONE
        refreshScan()
        val locked = lock != null

        val n = Notifier.canNotify(this)
        when {
            !on -> banner(L.t("مراقب الشاشة مطفي. الحماية مش شغّالة.", "Screen watcher is off. Protection is not working."), L.t("تشغيل", "Turn on")) {
                openServiceSettings()
            }
            now - prefs.heartbeat > 6_000L -> banner(L.t("الخدمة مفعّلة بس واقفة. طفّيها وشغّلها من جديد.", "The service is on but not running. Turn it off and on again."), L.t("فتح", "Open")) {
                openServiceSettings()
            }
            !n -> banner(L.t("الإشعارات ممنوعة.", "Notifications are blocked."), L.t("سماح", "Allow")) {
                if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            }
            else -> alertCard.visibility = View.GONE
        }

        val ds = prefs.dayState
        val today = ds.dayStart == DayGuard.dayStart(now, zone) && !ds.baseline.isNaN()
        val last = prefs.lastBalance
        val made = if (today && !last.isNaN()) DayGuard.pct(ds, prefs.effectiveBalance) else 0.0
        balanceValue.text = if (last.isNaN()) "—" else money(last)
        // Today = closed trades of today (same number as the chart). Deposits/withdrawals never count.
        val dayNow = java.time.LocalDate.now(zone)
        val todayNet = com.tradeguard.app.guard.TradeLog.parse(prefs.tradeLog)
            .filter { (it.status == "win" || it.status == "loss" || it.status == "even") &&
                java.time.Instant.ofEpochMilli(it.openMs).atZone(zone).toLocalDate() == dayNow }
            .sumOf { it.profit }
        val startBal = prefs.effectiveBalance - todayNet
        val todayPct = if (startBal > 0.0) todayNet / startBal * 100 else 0.0
        baseValue.text = if (kotlin.math.abs(todayNet) < 0.005) "0.00$" else
            String.format(Locale.US, "%s%.2f$ (%+.1f%%)", if (todayNet > 0) "+" else "-", kotlin.math.abs(todayNet), todayPct)
        baseValue.setTextColor(if (todayNet > 0.004) Ui.GREEN else if (todayNet < -0.004) Ui.RED else Ui.TEXT)
        // Old balance: say so plainly, the numbers here are not current.
        val staleSec = (now - prefs.lastSeenAt) / 1000
        val stale = !last.isNaN() && prefs.lastSeenAt > 0 && staleSec > 60
        staleLine.visibility = if (stale) View.VISIBLE else View.GONE
        if (stale) staleLine.text = L.t("⚠ الرصيد قديم، آخر قراءة ${ago(staleSec)}. افتح كيوتكس ليتحدّث.", "⚠ Balance is old, last read ${ago(staleSec)}. Open Quotex to update it.")
        balanceValue.setTextColor(if (stale) Ui.MUTED else Ui.TEXT)
        val maxStake = DayGuard.maxStake(prefs.effectiveBalance, prefs.maxStakePct)
        stakeValue.text = if (maxStake.isNaN()) "—" else money(maxStake)
        val alive = on && now - prefs.heartbeat < 6_000L

        if (locked) {
            val l = lock!!
            val left = ((l.until - now) / 1000).coerceAtLeast(0)
            lockBadge.visibility = View.VISIBLE
            lockBadge.text = L.t("مقفول", "Locked")
            Ui.style(lockBadge, "primary")
            lockBadge.startIcon(R.drawable.ic_lock, Ui.ON_PRIMARY, Tokens.ICON_SM, Tokens.SPACE_1)
            heroCard.background = Ui.rounded(this, Ui.HERO, Tokens.RADIUS_XL, Ui.ORANGE)
            Ui.setIconBadge(statusIcon, R.drawable.ic_lock, Ui.ORANGE, Ui.PRIMARY_SOFT)
            val why = when (l.reason) {
                HourGuard.TP -> L.t("وصلت ربح الساعة", "Hour profit reached")
                HourGuard.SL -> L.t("وصلت خسارة الساعة", "Hour loss reached")
                DayGuard.GOAL -> L.t("وصلت هدف اليوم", "Daily goal reached")
                else -> L.t("خسارتين ورا بعض", "Losses in a row")
            }
            statusTitle.text = L.t("كيوتكس مقفول", "Quotex is locked")
            statusSub.text = why
            hourTitle.text = L.t("بيفتح الساعة ${clock(l.until)}، باقي", "Opens at ${clock(l.until)}, time left")
            changeText.text = String.format(Locale.US, "%d:%02d:%02d", left / 3600, left / 60 % 60, left % 60)
            changeText.setTextColor(Ui.ORANGE)
            val total = prefs.streakLockMinutes * 60_000L
            val part = if (total > 0) ((l.until - now).toFloat() / total).coerceIn(0f, 1f) else 0f
            lockBar.visibility = View.VISIBLE
            (lockBar.getChildAt(0).layoutParams as LinearLayout.LayoutParams).weight = part
            (lockBar.getChildAt(1).layoutParams as LinearLayout.LayoutParams).weight = 1f - part
            lockBar.requestLayout()
        } else {
            lockBar.visibility = View.GONE
            lockBadge.visibility = if (on) View.VISIBLE else View.GONE
            lockBadge.text = L.t("مفتوح", "Open")
            Ui.style(lockBadge, "up")
            lockBadge.startIcon(R.drawable.ic_lock_open, Ui.GREEN, Tokens.ICON_SM, Tokens.SPACE_1)
            heroCard.background = Ui.rounded(this, Ui.HERO, Tokens.RADIUS_XL, if (Ui.dark) Ui.STROKE else Ui.HERO)
            if (alive) {
                Ui.setIconBadge(statusIcon, R.drawable.ic_robot, Ui.LOGO, Ui.soft(Ui.LOGO, 0x2E))
                statusTitle.text = L.t("الحارس عم يراقب", "Guard is watching")
                val age = (now - prefs.lastSeenAt) / 1000
                statusSub.text = if (last.isNaN() || prefs.lastSeenAt <= 0L) L.t("افتح كيوتكس ليقرا الرصيد", "Open Quotex so it can read the balance")
                    else L.t("آخر قراءة للرصيد ${ago(age)}", "Balance read ${ago(age)}")
            } else {
                Ui.setIconBadge(statusIcon, R.drawable.ic_warning, Ui.RED, Ui.DOWN_SOFT)
                statusTitle.text = if (on) L.t("الخدمة واقفة", "Service not running") else L.t("الحماية مطفية", "Protection is off")
                statusSub.text = L.t("شغّل مراقب الشاشة من الضبط", "Turn on the screen watcher in Setup")
            }
            // The main rule is the big number: losses in a row.
            val st = if (today) ds.lossStreak else 0
            hourTitle.text = L.t("خسارات ورا بعض (القاعدة الأساسية)", "Losses in a row (the main rule)")
            val newText = if (prefs.lossesInRow > 0) "$st / ${prefs.lossesInRow}" else L.t("مطفي", "Off")
            if (changeText.text.toString() != newText && changeText.text.toString() != "—") {
                // The main number pops when it changes.
                changeText.scaleX = 1.18f; changeText.scaleY = 1.18f
                changeText.pivotX = 0f
                changeText.animate().scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
            }
            changeText.text = newText
            changeText.setTextColor(if (st > 0) Ui.RED else Ui.TEXT)
        }
        val nDots = if (locked) 0 else prefs.lossesInRow.coerceAtMost(10)
        val stNow = if (today) ds.lossStreak else 0
        if (heroDots.childCount != nDots) {
            heroDots.removeAllViews()
            repeat(nDots) {
                heroDots.addView(View(this).apply { background = Ui.rounded(this@MainActivity, Ui.STROKE_STRONG, Tokens.RADIUS_PILL) },
                    LinearLayout.LayoutParams(dp(this, 18), dp(this, 18)).apply { marginStart = dp(this@MainActivity, Tokens.SPACE_2) })
            }
        }
        for (i in 0 until heroDots.childCount) {
            (heroDots.getChildAt(i).background as android.graphics.drawable.GradientDrawable).setColor(if (i < stNow) Ui.RED else Ui.STROKE_STRONG)
        }

        val nLoss = prefs.lossesInRow
        val streak = if (today) ds.lossStreak else 0
        streakRow.visibility = View.GONE   // now the hero's big number
        streakText.text = L.t("خسارات ورا بعض $streak من $nLoss", "Losses in a row $streak of $nLoss")
        streakText.startIcon(R.drawable.ic_warning, if (streak > 0) Ui.RED else Ui.MUTED, Tokens.ICON_SM, Tokens.SPACE_2)
        if (streakDots.childCount != nLoss.coerceAtMost(10)) {
            streakDots.removeAllViews()
            repeat(nLoss.coerceAtMost(10)) {
                streakDots.addView(View(this).apply { background = Ui.rounded(this@MainActivity, Ui.STROKE_STRONG, Tokens.RADIUS_PILL) },
                    LinearLayout.LayoutParams(dp(this, Tokens.SPACE_3), dp(this, Tokens.SPACE_3)).apply { marginStart = dp(this@MainActivity, Tokens.SPACE_1) })
            }
        }
        for (i in 0 until streakDots.childCount) {
            (streakDots.getChildAt(i).background as android.graphics.drawable.GradientDrawable).setColor(if (i < streak) Ui.RED else Ui.STROKE_STRONG)
        }

        heroize(heroCard)
        homeStats.refresh()
        rulesNote.text = L.t(
            "$nLoss خسارات ورا بعض بتقفل كيوتكس ${prefs.streakLockMinutes} دقيقة. المبلغ ما بيزيد عن ${trim(prefs.maxStakePct)}% من الرصيد، وصفقة وحدة بنفس الوقت.",
            "$nLoss losses in a row lock Quotex for ${prefs.streakLockMinutes} min. Stake at most ${trim(prefs.maxStakePct)}% of the balance, one trade at a time.",
        )
        glassLine.visibility = if (locked) View.VISIBLE else View.GONE
        glassLine.text = L.t("فحص الزجاج: ", "Glass check: ") + prefs.glassDiag.ifEmpty { "-" }
    }

    private fun ago(sec: Long) = when {
        sec < 60 -> L.t("من $sec ثانية", "${sec}s ago")
        sec < 3600 -> L.t("من ${sec / 60} دقيقة", "${sec / 60} min ago")
        else -> L.t("من ${sec / 3600} ساعة", "${sec / 3600} h ago")
    }

    private fun pctS(v: Double) = String.format(Locale.US, "%.1f%%", v)

    private fun banner(text: String, action: String, onClick: () -> Unit) {
        alertCard.visibility = View.VISIBLE
        alertText.text = text
        alertAction.text = action
        alertAction.setOnClickListener { onClick() }
    }

    // ================= Settings =================

    private fun settingsPage(): LinearLayout {
        val c = this
        val col = page()

        // App colours: the accent of Live and of Demo, each from the same six choices.
        val colours = Ui.card(c, L.t("ألوان التطبيق", "App colours"))
        for ((acc, title) in listOf(Prefs.LIVE to L.t("لون الحقيقي", "Live colour"), Prefs.DEMO to L.t("لون الديمو", "Demo colour"))) {
            colours.addView(label(title))
            val chosen = if (acc == Prefs.DEMO) Prefs(c).accentDemo else Prefs(c).accentLive
            val rowSw = row().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(c, Tokens.SPACE_2), 0, dp(c, Tokens.SPACE_3)) }
            for (key in Ui.ACCENTS) {
                val col = Ui.accent(key)
                val sw = View(c).apply {
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(col)
                        if (key == chosen) setStroke(dp(c, 3), Ui.TEXT)
                    }
                    contentDescription = key
                    isClickable = true
                    setOnClickListener {
                        Ui.tick(this)
                        if (acc == Prefs.DEMO) Prefs(c).accentDemo = key else Prefs(c).accentLive = key
                        reopen = screen.name; recreate()
                    }
                }
                rowSw.addView(sw, LinearLayout.LayoutParams(dp(c, 36), dp(c, 36)).apply { marginEnd = dp(c, Tokens.SPACE_3) })
            }
            colours.addView(rowSw)
        }

        // Demo only: wipe the demo records to try a new strategy from zero. Live is never touched.
        if (prefs.isDemo) {
            val reset = Ui.card(c, L.t("تصفير الديمو", "Reset demo"))
            reset.addView(Ui.para(c, L.t("بيمسح كل سجلات الديمو: الصفقات والإحصائيات والساعات والرصيد والخسارات والقفل. إعدادات الديمو بتضل. الحقيقي ما بينلمس.",
                "Wipes all demo records: trades, statistics, hours, balance, losing streak and lock. Demo settings stay. Live is never touched.")))
            reset.addView(Ui.outline(c, L.t("صفّر الديمو وابدأ من جديد", "Reset demo and start fresh"), Ui.RED) {
                android.app.AlertDialog.Builder(c)
                    .setTitle(L.t("تصفير الديمو؟", "Reset demo?"))
                    .setMessage(L.t("كل سجلات الديمو رح تنمسح وما بترجع.", "All demo records will be deleted. This cannot be undone."))
                    .setNegativeButton(L.t("لا", "Cancel"), null)
                    .setPositiveButton(L.t("صفّر", "Reset")) { _, _ ->
                        Prefs(c, Prefs.DEMO).resetDemo()
                        toast(L.t("انصفّر الديمو", "Demo reset"))
                        reopen = screen.name; recreate()
                    }.show()
            })
            col.addView(reset)
        }

        val rules = Ui.card(c, L.t("قواعد الحارس", "Guard rules"))
        fun hint(t: String) = Ui.label(c, t, Ui.TEXT3).apply { setPadding(0, dp(c, Tokens.SPACE_1), 0, 0) }
        rules.addView(label(L.t("خسارات ورا بعض بتقفل", "Losses in a row that lock")).startIcon(R.drawable.ic_lock, Ui.MUTED, Tokens.ICON_SM))
        rules.addView(numberStepper(prefs.lossesInRow.toDouble(), 1.0, 0.0) { prefs.lossesInRow = it.toInt() })
        rules.addView(hint(L.t("صفر يعني بلا قفل", "0 means no lock")))
        rules.addView(label(L.t("مدة القفل (دقيقة)", "Lock length (minutes)")).startIcon(R.drawable.ic_timer, Ui.MUTED, Tokens.ICON_SM))
        rules.addView(numberStepper(prefs.streakLockMinutes.toDouble(), 15.0, 1.0) { prefs.streakLockMinutes = it.toInt() })
        rules.addView(label(L.t("أكبر مبلغ للصفقة % من الرصيد", "Max stake, % of balance")).startIcon(R.drawable.ic_coins, Ui.MUTED, Tokens.ICON_SM))
        rules.addView(numberStepper(prefs.maxStakePct, 0.5, 0.0) { prefs.maxStakePct = it })
        rules.addView(label(L.t("تصغير الشارت تلقائياً", "Auto zoom-out of the chart")).startIcon(R.drawable.ic_stats, Ui.MUTED, Tokens.ICON_SM))
        rules.addView(Ui.segment(c, listOf(L.t("شغّال", "On"), L.t("مطفي", "Off")), if (prefs.autoZoomOut) 0 else 1) { i ->
            prefs.autoZoomOut = i == 0; reopen = screen.name; recreate()
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, Tokens.SPACE_2) })
        rules.addView(hint(L.t("أول ما تفتح شارت، الحارس بيصغّره بإصبعين، وبعدين بيسحب شريط السعر من فوق للنص ليصغّره بالطول. ما بيكبس ولا زر.", "When a chart opens, the guard pinches it out, then drags the price strip from the top to the middle to squeeze it vertically. It never presses a button.")))
        rules.addView(hint(L.t("إذا المبلغ أكبر، بتتغطى أزرار الشراء والبيع", "If the stake is bigger, Buy and Sell get covered")))
        rules.addView(Ui.para(c, L.t("التغيير ما بيفك قفل شغّال هلأ. كيوتكس بكروم بينعرف لحاله.", "Changing this does not lift a lock that is on now. Quotex in Chrome is found by itself.")).apply {
            setPadding(0, dp(c, Tokens.SPACE_4), 0, 0)
        })
        col.addView(rules)
        col.addView(scanSettingsCard())

        val perms = Ui.card(c, L.t("الصلاحيات", "Permissions"))
        serviceDot = Ui.dot(c); serviceText = Ui.text(c, "", Ui.T.BODY)
        serviceLink = Ui.link(c, L.t("تشغيل", "Turn on")) { openServiceSettings() }
        perms.addView(statusRow(serviceDot, serviceText, serviceLink))
        notifDot = Ui.dot(c); notifText = Ui.text(c, "", Ui.T.BODY)
        notifLink = Ui.link(c, L.t("سماح", "Allow")) {
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        perms.addView(statusRow(notifDot, notifText, notifLink))
        perms.addView(Ui.para(c, L.t("تنبيه: الطبقة بتمنع الضغط بس. إذا طفيت مراقب الشاشة أو فتحت كيوتكس من جهاز تاني، القفل ما بيشتغل.", "Note: the glass only blocks taps. If you turn off the screen watcher or open Quotex on another device, the lock does not work."), Ui.ORANGE, Ui.T.CAPTION).apply {
            setPadding(0, dp(c, Tokens.SPACE_3), 0, 0)
        })
        col.addView(perms)

        val upd = Ui.card(c, L.t("التحديث", "Update"))
        upd.addView(Ui.text(c, L.t("النسخة الحالية ${versionName()}", "Current version ${versionName()}"), Ui.T.BODY_SM, Ui.MUTED))
        upd.addView(Ui.outline(c, L.t("دوّر على تحديث", "Check for update"), Ui.BLUE) { checkUpdate(manual = true) }.startIcon(R.drawable.ic_refresh, Ui.TEXT, Tokens.ICON_SM))
        col.addView(upd)

        advanced = Ui.card(c, L.t("فحص", "Diagnostics")).apply { visibility = View.GONE }
        val toggle = Ui.link(c, L.t("إظهار الفحص ▾", "Show diagnostics ▾")) {}
        toggle.setOnClickListener {
            val showIt = advanced.visibility != View.VISIBLE
            advanced.visibility = if (showIt) View.VISIBLE else View.GONE
            toggle.text = if (showIt) L.t("إخفاء الفحص ▴", "Hide diagnostics ▴") else L.t("إظهار الفحص ▾", "Show diagnostics ▾")
        }
        toggle.setPadding(dp(c, Tokens.SPACE_1), dp(c, Tokens.SPACE_4), 0, 0)
        val tools = Ui.card(c, L.t("أدوات", "Tools"))
        tools.addView(Ui.outline(c, L.t("جرّب زجاج القفل (15 ثانية)", "Test the lock glass (15 s)"), Ui.PRIMARY) {
            val s = com.tradeguard.app.watcher.ScreenWatcherService.instance
            if (s == null) toast(L.t("شغّل مراقب الشاشة أول", "Turn on the screen watcher first"))
            else { s.startGlassTest(); toast(L.t("روح هلأ على كيوتكس وجرب تكبس", "Go to Quotex now and try to press")) }
        }.startIcon(R.drawable.ic_touch, Ui.PRIMARY, Tokens.ICON_SM))
        tools.addView(Ui.outline(c, L.t("السماح بالظهور فوق التطبيقات", "Allow display over other apps")) {
            try { startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName"))) } catch (e: Exception) { }
        }.startIcon(R.drawable.ic_shield, Ui.TEXT, Tokens.ICON_SM))
        glassInfo = Ui.text(c, "", Ui.T.MICRO, Ui.TEXT3).apply { setPadding(0, dp(c, Tokens.SPACE_3), 0, 0) }
        tools.addView(glassInfo)
        col.addView(tools)
        col.addView(toggle)
        advanced.addView(Ui.outline(c, L.t("جرّب الإشعار", "Test notification")) {
            if (!Notifier.canNotify(this)) toast(L.t("لازم تسمح بالإشعارات أول", "Allow notifications first"))
            Notifier.show(this, L.t("تجربة", "Test"), L.t("إذا شفت هالرسالة، الإشعارات شغالة.", "If you see this, notifications work."))
        })
        advanced.addView(label(L.t("كلمات بتدل على كيوتكس:", "Words that identify Quotex:")))
        pkgInput = field(prefs.packageKeyword)
        advanced.addView(pkgInput)
        advanced.addView(Ui.outline(c, L.t("حفظ الكلمات", "Save words"), Ui.BLUE) {
            prefs.packageKeyword = pkgInput.text.toString()
            toast(L.t("انحفظ", "Saved"))
        })
        advanced.addView(label(L.t("الأرقام اللي شافها (الأعلى هو الرصيد):", "Numbers seen (top one is the balance):")))
        debugInfo = Ui.text(c, "", Ui.T.BODY_SM); advanced.addView(debugInfo)
        advanced.addView(label(L.t("شو شاف بالشاشة:", "What it saw on screen:")))
        diagInfo = Ui.text(c, "", Ui.T.CAPTION, Ui.MUTED); advanced.addView(diagInfo)
        col.addView(advanced)
        col.addView(colours)   // last: matters less than the rules (Sameh)
        return col
    }

    private fun refreshSettings(on: Boolean) {
        Ui.setDot(serviceDot, on)
        serviceText.text = if (on) L.t("مراقب الشاشة شغّال", "Screen watcher on") else L.t("مراقب الشاشة مطفي", "Screen watcher off")
        serviceLink.visibility = if (on) View.GONE else View.VISIBLE
        val n = Notifier.canNotify(this)
        Ui.setDot(notifDot, n)
        notifText.text = if (n) L.t("الإشعارات مسموحة", "Notifications allowed") else L.t("الإشعارات ممنوعة", "Notifications blocked")
        notifLink.visibility = if (n) View.GONE else View.VISIBLE
        debugInfo.text = prefs.lastCandidates.ifEmpty { L.t("لسا ولا شي. افتح كيوتكس.", "Nothing yet. Open Quotex.") }
        glassInfo.text = L.t("فحص الزجاج: ", "Glass check: ") + prefs.glassDiag.ifEmpty { "-" }
        diagInfo.text = prefs.lastDiagnostics.ifEmpty { L.t("لسا ما شاف شاشة كيوتكس.", "Has not seen the Quotex screen yet.") }
    }

    // ================= Lifecycle / refresh =================

    override fun onResume() {
        super.onResume()
        handler.post(refresher)
        if (latest == null && !updating) checkUpdate(manual = false)
        Ui.blink(logo, true)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refresher)
        pulse?.cancel(); chipAlive = null   // no animation in the background (battery)
        Ui.blink(logo, false)
    }

    private fun refresh() {
        val on = isServiceEnabled()
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        // "On" in settings is not enough: the service must also be alive (heartbeat in the last 6 s).
        val alive = on && now - prefs.heartbeat < 6_000L
        Ui.setDot(chipDot, alive)
        styleStatusChip(alive)
        chipText.text = when {
            alive -> L.t("الحماية شغّالة", "Protected")
            on -> L.t("الخدمة واقفة", "Not running")
            else -> L.t("مطفي", "Off")
        }
        refreshAccountChip()
        when (screen) {
            Screen.HOME -> refreshHome(on, now, zone)
            Screen.STATS -> stats.refresh()
            Screen.TRADES -> trades.refresh()
            Screen.SETTINGS -> refreshSettings(on)
            Screen.MENU -> Unit
            Screen.SIGNALS -> refreshSignals()
        }
    }

    // ================= In-app update =================

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getStringExtra("open") == "signals") { show(Screen.SIGNALS); return }
        if (intent.action != Updater.ACTION_INSTALL_RESULT) return
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                try { if (confirm != null) startActivity(confirm) else updateFailed("") } catch (e: Exception) { updateFailed(e.message ?: "") }
            }
            PackageInstaller.STATUS_SUCCESS -> updateText.text = L.t("تم التحديث ✓", "Updated ✓")
            else -> updateFailed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "")
        }
    }

    /** In-app install did not work: offer the browser download, which always works. */
    private fun updateFailed(msg: String) {
        updating = false
        show(Screen.HOME)
        updateCard.visibility = View.VISIBLE
        updateText.text = L.t("التحديث من جوّا التطبيق ما زبط. اضغط الزر لتنزّله من المتصفح وركّبه.\n$msg", "In-app update failed. Tap the button to download it in the browser and install.\n$msg").trim()
        updateButton.text = L.t("نزّل من المتصفح", "Download in browser")
        updateButton.visibility = View.VISIBLE
        updateButton.setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Updater.RELEASE_PAGE)))
        }
    }

    private fun checkUpdate(manual: Boolean) {
        Thread {
            val r = try { Updater.check() } catch (e: Exception) { null }
            runOnUiThread {
                val mine = Updater.installedCode(this)
                if (r != null && r.versionCode > mine) {
                    latest = r
                    updateText.text = L.t("في نسخة جديدة. اضغط حدّث، والإعدادات والسجل بيضلوا زي ما هم.", "A new version is out. Tap Update; your settings and records stay.")
                    updateButton.text = L.t("حدّث هلأ", "Update now")
                    updateButton.setOnClickListener { startUpdate() }
                    updateButton.visibility = View.VISIBLE
                    updateCard.visibility = View.VISIBLE
                    if (manual) show(Screen.HOME)
                    // Automatic: download and open the installer right away, no extra tap here.
                    if (!manual && prefs.notifiedUpdateCode != r.versionCode) {
                        prefs.notifiedUpdateCode = r.versionCode
                        startUpdate()
                    }
                } else if (manual) {
                    toast(if (r == null) L.t("ما قدرت أفحص التحديث", "Could not check for updates") + (if (Updater.lastError.isNotEmpty()) " (${Updater.lastError.take(60)})" else "")
                        else L.t("عندك آخر نسخة", "You have the latest version"))
                }
            }
        }.start()
    }

    private fun startUpdate() {
        val r = latest ?: return
        if (updating) return
        if (!packageManager.canRequestPackageInstalls()) {
            toast(L.t("اسمح لحارس التداول يركّب تحديثات، وارجع اضغط حدّث", "Allow Trade Guard to install updates, then tap Update again"))
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:$packageName")))
            return
        }
        updating = true
        updateButton.visibility = View.GONE
        updateText.text = L.t("عم نزّل التحديث...", "Downloading update...")
        Thread {
            try {
                val apk = Updater.download(this, r)
                runOnUiThread {
                    try {
                        Updater.install(this, apk)
                        updating = false
                        updateText.text = L.t("اضغط تحديث بالشاشة اللي طلعت. إذا علّق، طفّي فحص حماية جوجل وجرّب كمان مرة.", "Tap Update on the screen that opened. If it hangs, turn off Play Protect scanning and try again.")
                        updateButton.text = L.t("ركّب كمان مرة", "Install again")
                        updateButton.setOnClickListener { Updater.install(this, apk) }
                        updateButton.visibility = View.VISIBLE
                    } catch (e: Exception) {
                        updateFailed(e.message ?: "")
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { updateFailed(e.message ?: "") }
            }
        }.start()
    }

    // ================= Helpers =================

    /** Opens the guard's own accessibility page (the one Settings search finds), else the accessibility list. */
    private fun openServiceSettings() {
        toast(L.t("شغّل المفتاح. إذا طلعت شاشة تحذير، استنى العداد واكبس موافق.", "Turn the switch on. If a warning screen shows, wait for the countdown and tap OK."))
        val comp = ComponentName(this, ScreenWatcherService::class.java).flattenToString()
        val tries = listOf(
            Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS").putExtra(Intent.EXTRA_COMPONENT_NAME, comp),
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).putExtra(":settings:fragment_args_key", comp),
        )
        for (i in tries) {
            try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (e: Exception) { }
        }
    }

    private fun isServiceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = ComponentName(this, ScreenWatcherService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (e: Exception) { "" }

    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

    /** Two-option switch; [onPick] gets true for the first option. */
    private fun choice(
        first: String, second: String, firstOn: Boolean, firstIcon: Int = 0, secondIcon: Int = 0, onPick: (Boolean) -> Unit,
    ) = row().apply {
        val c = this@MainActivity
        fun btn(label: String, on: Boolean, isFirst: Boolean) = Ui.text(c, label, Ui.T.BODY, if (on) Ui.GREEN else Ui.TEXT, bold = on).apply {
            val res = if (isFirst) firstIcon else secondIcon
            if (res != 0) startIcon(res, if (on) Ui.GREEN else Ui.MUTED, Tokens.ICON_SM, Tokens.SPACE_1)
            gravity = Gravity.CENTER
            val p = dp(c, Tokens.SPACE_3)
            setPadding(p, p, p, p)
            background = Ui.ripple(c, Ui.rounded(c, Ui.FIELD, Tokens.RADIUS_LG, if (on) Ui.GREEN else Ui.STROKE))
            isClickable = true
            setOnClickListener { if (!on) onPick(isFirst) }
        }
        addView(btn(first, firstOn, true), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(c, Tokens.SPACE_2) })
        addView(btn(second, !firstOn, false), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, Tokens.SPACE_2) })
    }

    private fun label(s: String) = Ui.label(this, s).apply {
        setPadding(0, dp(this@MainActivity, Tokens.SPACE_4), 0, dp(this@MainActivity, Tokens.SPACE_1))
    }

    private fun field(value: String) = EditText(this).apply {
        setText(value)
        textSize = Ui.T.BODY
        typeface = Ui.face(this@MainActivity, 400)
        setTextColor(Ui.TEXT)
        setHintTextColor(Ui.TEXT3)
        minHeight = dp(this@MainActivity, Tokens.CONTROL_H_LG)
        background = Ui.rounded(this@MainActivity, Ui.FIELD, Tokens.RADIUS_SM)
        val p = dp(this@MainActivity, Tokens.SPACE_3)
        setPadding(p, p, p, p)
    }

    /** − value + box for small numbers. */
    private fun numberStepper(start: Double, step: Double, min: Double, onChange: (Double) -> Unit): LinearLayout {
        val box = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(this@MainActivity, Ui.FIELD, Tokens.RADIUS_SM)
            minimumHeight = dp(this@MainActivity, Tokens.CONTROL_H_LG)
            setPadding(dp(this@MainActivity, Tokens.SPACE_1), dp(this@MainActivity, Tokens.SPACE_1), dp(this@MainActivity, Tokens.SPACE_1), dp(this@MainActivity, Tokens.SPACE_1))
        }
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(trim(start))
            textSize = Ui.T.TITLE_MD
            setTextColor(Ui.TEXT)
            typeface = Ui.face(this@MainActivity, 600)
            gravity = Gravity.CENTER
            background = null
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    val v = s.toString().replace(',', '.').toDoubleOrNull()
                    if (v != null && v >= min) onChange(v)
                }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
            })
        }
        fun bump(dir: Int) {
            val cur = input.text.toString().replace(',', '.').toDoubleOrNull() ?: start
            input.setText(trim((cur + dir * step).coerceAtLeast(min)))
        }
        box.addView(Ui.roundIcon(this, "−") { bump(-1) })
        box.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(Ui.roundIcon(this, "+") { bump(+1) })
        return box
    }

    private fun statusRow(dot: View, text: TextView, link: TextView) = row().apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(this@MainActivity, Tokens.SPACE_1), 0, dp(this@MainActivity, Tokens.SPACE_1))
        addView(dot)
        addView(text, LinearLayout.LayoutParams(0, -2, 1f))
        addView(link)
    }

    private fun seconds(s: Int) = when {
        s % 3600 == 0 -> L.t("${s / 3600} ساعة", "${s / 3600} h")
        s % 60 == 0 -> L.t("${s / 60} دقيقة", "${s / 60} min")
        else -> L.t("$s ثانية", "$s sec")
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun trim(d: Double) = if (d % 1.0 == 0.0) d.toLong().toString() else d.toString()

    companion object {
        /** Tab to show again after the screen is rebuilt for new colours / account. */
        private var reopen: String? = null
        /** Live/Demo slide in progress: side the new account comes in from (1 right, -1 left). */
        private var slideIn = 0
    }
}
