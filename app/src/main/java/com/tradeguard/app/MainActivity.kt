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
import com.tradeguard.app.guard.HourGuard
import com.tradeguard.app.guard.HourLog
import com.tradeguard.app.profit.Notifier
import com.tradeguard.app.ui.Tokens
import com.tradeguard.app.ui.Ui
import com.tradeguard.app.ui.Ui.dp
import com.tradeguard.app.ui.Ui.startIcon
import android.widget.PopupWindow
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

    private enum class Screen(private val ar: String, private val en: String, val icon: Int) {
        HOME("الرئيسية", "Home", R.drawable.ic_home),
        TRADES("الصفقات", "Trades", R.drawable.ic_list),
        STATS("الإحصائيات", "Statistics", R.drawable.ic_stats),
        SETTINGS("الضبط", "Setup", R.drawable.ic_tune);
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
    private lateinit var lossFill: View
    private lateinit var lossRest: View
    private lateinit var gainFill: View
    private lateinit var gainRest: View
    private lateinit var lossLabel: TextView
    private lateinit var gainLabel: TextView
    private lateinit var balanceValue: TextView
    private lateinit var baseValue: TextView
    private lateinit var tradeChip: TextView
    private lateinit var buttonsChip: TextView
    private lateinit var todayPct: TextView
    private lateinit var todaySub: TextView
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
    private lateinit var appsBox: LinearLayout
    private lateinit var advanced: LinearLayout
    private lateinit var pkgInput: EditText
    private lateinit var debugInfo: TextView
    private lateinit var diagInfo: TextView
    private lateinit var glassInfo: TextView
    private var shownRecent = "\u0000"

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
        prefs = Prefs(this)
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
        content.addView(topBar())
        content.addView(Ui.divider(c))
        scroll = ScrollView(c).apply { isFillViewport = true }
        val pageHolder = FrameLayout(c)
        scroll.addView(pageHolder)
        content.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(Ui.divider(c))
        content.addView(bottomBar())
        root.addView(content, FrameLayout.LayoutParams(-1, -1))

        pages[Screen.HOME] = homePage()
        stats = StatsScreen(c)
        pages[Screen.STATS] = page().apply { addView(stats.view) }
        trades = TradesScreen(c)
        pages[Screen.TRADES] = page().apply { addView(trades.view) }
        pages[Screen.SETTINGS] = settingsPage()
        for (p in pages.values) pageHolder.addView(p, FrameLayout.LayoutParams(-1, -2))

        setContentView(root)
        show(Screen.HOME)
    }

    // ================= Shell =================

    private fun topBar() = row().apply {
        val c = this@MainActivity
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Ui.BAR)
        minimumHeight = dp(c, Tokens.APPBAR_H_PHONE)
        setPadding(dp(c, Tokens.SPACE_2), 0, dp(c, Tokens.SPACE_2), 0)
        val robot = Ui.robotLogo(c)
        logo = robot
        addView(robot, LinearLayout.LayoutParams(dp(c, Tokens.LOGO_BOX), dp(c, Tokens.LOGO_BOX)).apply { marginStart = dp(c, Tokens.SPACE_2); marginEnd = dp(c, Tokens.SPACE_3) })
        barTitle = Ui.text(c, "", Ui.T.TITLE_SM, bold = true)
        addView(barTitle, LinearLayout.LayoutParams(0, -2, 1f))
        val chip = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(c, Ui.FIELD, Tokens.RADIUS_SM)
            setPadding(dp(c, Tokens.SPACE_2), dp(c, Tokens.SPACE_1), dp(c, Tokens.SPACE_2), dp(c, Tokens.SPACE_1))
        }
        chipDot = Ui.dot(c); chip.addView(chipDot)
        chipText = Ui.text(c, "", Ui.T.CAPTION, Ui.MUTED, weight = 500); chip.addView(chipText)
        addView(chip)
        lateinit var gear: View
        gear = Ui.iconButton(c, R.drawable.ic_settings, Ui.TEXT) { showQuickMenu(gear) }
        addView(gear, LinearLayout.LayoutParams(dp(c, Tokens.TOUCH_TARGET), dp(c, Tokens.TOUCH_TARGET)).apply { marginStart = dp(c, Tokens.SPACE_1) })
    }

    /** Header dropdown: language, theme, update check, test notification. */
    private fun showQuickMenu(anchor: View) {
        val c = this
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L.dir
            background = Ui.rounded(c, Ui.PANEL, Tokens.RADIUS_LG, Ui.STROKE)
            elevation = dp(c, Tokens.SPACE_3).toFloat()
            val p = dp(c, Tokens.SPACE_4)
            setPadding(p, p, p, p)
        }
        val popup = PopupWindow(box, dp(c, Tokens.MENU_WIDTH), LinearLayout.LayoutParams.WRAP_CONTENT, true)
        box.addView(Ui.label(c, L.t("اللغة", "Language")).startIcon(R.drawable.ic_language, Ui.MUTED, Tokens.ICON_SM))
        box.addView(Ui.segment(c, listOf("English", "العربية"), if (L.ar) 1 else 0) { i ->
            popup.dismiss()
            prefs.language = if (i == 0) "en" else "ar"
            recreate()
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, Tokens.SPACE_2); bottomMargin = dp(c, Tokens.SPACE_4) })
        box.addView(Ui.label(c, L.t("الثيم", "Theme")).startIcon(if (Ui.dark) R.drawable.ic_moon else R.drawable.ic_sun, Ui.MUTED, Tokens.ICON_SM))
        box.addView(Ui.segment(c, listOf(L.t("ليلي", "Dark"), L.t("نهاري", "Light")), if (Ui.dark) 0 else 1, listOf(R.drawable.ic_moon, R.drawable.ic_sun)) { i ->
            popup.dismiss()
            prefs.darkTheme = i == 0
            recreate()
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, Tokens.SPACE_2); bottomMargin = dp(c, Tokens.SPACE_3) })
        box.addView(Ui.divider(c))
        fun item(res: Int, label: String, onClick: () -> Unit) = Ui.text(c, label, Ui.T.BODY).startIcon(res, Ui.TEXT).apply {
            setPadding(dp(c, Tokens.SPACE_1), dp(c, Tokens.SPACE_3), dp(c, Tokens.SPACE_1), dp(c, Tokens.SPACE_3))
            isClickable = true
            setOnClickListener { popup.dismiss(); onClick() }
        }
        box.addView(item(R.drawable.ic_refresh, L.t("دوّر على تحديث", "Check for update")) { checkUpdate(manual = true) })
        box.addView(item(R.drawable.ic_bell, L.t("جرّب الإشعار", "Test notification")) {
            if (!Notifier.canNotify(this)) toast(L.t("لازم تسمح بالإشعارات أول", "Allow notifications first"))
            Notifier.show(this, L.t("تجربة", "Test"), L.t("إذا شفت هالرسالة، الإشعارات شغالة.", "If you see this, notifications work."))
        })
        box.addView(Ui.text(c, L.t("النسخة ", "Version ") + versionName(), Ui.T.CAPTION, Ui.MUTED).apply { setPadding(dp(c, Tokens.SPACE_1), dp(c, Tokens.SPACE_2), 0, 0) })
        popup.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        popup.elevation = dp(c, Tokens.SPACE_3).toFloat()
        popup.showAsDropDown(anchor, 0, dp(c, Tokens.SPACE_1), Gravity.END)
    }

    /** Bottom tabs: Home, Trades, Statistics, Setup. */
    private fun bottomBar() = row().apply {
        val c = this@MainActivity
        setBackgroundColor(Ui.BAR)
        minimumHeight = dp(c, Tokens.BOTTOMNAV_H)
        gravity = Gravity.CENTER_VERTICAL
        for (s in Screen.values()) {
            val t = Ui.text(c, s.title, Ui.T.MICRO, Ui.MUTED, weight = 500).apply {
                gravity = Gravity.CENTER
                compoundDrawablePadding = dp(c, Tokens.SPACE_1)
                setPadding(0, dp(c, Tokens.SPACE_2), 0, dp(c, Tokens.SPACE_2))
                background = Ui.ripple(c, Ui.rounded(c, Ui.BAR, Tokens.RADIUS_LG))
                isClickable = true
                setOnClickListener { show(s) }
            }
            tabs[s] = t
            addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun show(s: Screen) {
        screen = s
        for ((k, v) in pages) v.visibility = if (k == s) View.VISIBLE else View.GONE
        barTitle.text = if (s == Screen.HOME) L.t("حارس التداول", "Trade Guard") else s.title
        for ((k, v) in tabs) {
            val on = k == s
            v.setTextColor(if (on) Ui.NAV_ACTIVE else Ui.MUTED)
            v.typeface = Ui.face(this, if (on) 600 else 500)
            v.setCompoundDrawablesRelative(null, Ui.icon(this, k.icon, if (on) Ui.NAV_ACTIVE else Ui.MUTED, Tokens.ICON_LG), null, null)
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
        val top = row().apply { gravity = Gravity.CENTER_VERTICAL }
        hourTitle = Ui.text(c, "", Ui.T.BODY, Ui.MUTED)
        top.addView(hourTitle, LinearLayout.LayoutParams(0, -2, 1f))
        lockBadge = Ui.chip(c)
        top.addView(lockBadge)
        heroCard.addView(top)
        changeText = Ui.text(c, "—", Ui.T.NUM_XL, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(c, Tokens.SPACE_3), 0, dp(c, Tokens.SPACE_2))
        }
        heroCard.addView(changeText, LinearLayout.LayoutParams(-1, -2))

        // Center-zero meter: loss grows to the left, profit to the right.
        val meter = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        val lossBar = LinearLayout(c).apply { background = Ui.rounded(c, Ui.FIELD, Tokens.RADIUS_PILL) }
        lossRest = View(c); lossFill = View(c).apply { background = Ui.rounded(c, Ui.RED, Tokens.RADIUS_PILL) }
        lossBar.addView(lossRest, LinearLayout.LayoutParams(0, -1, 1f))
        lossBar.addView(lossFill, LinearLayout.LayoutParams(0, -1, 0f))
        val gainBar = LinearLayout(c).apply { background = Ui.rounded(c, Ui.FIELD, Tokens.RADIUS_PILL) }
        gainFill = View(c).apply { background = Ui.rounded(c, Ui.GREEN, Tokens.RADIUS_PILL) }
        gainRest = View(c)
        gainBar.addView(gainFill, LinearLayout.LayoutParams(0, -1, 0f))
        gainBar.addView(gainRest, LinearLayout.LayoutParams(0, -1, 1f))
        meter.addView(lossBar, LinearLayout.LayoutParams(0, dp(c, Tokens.SPACE_2), 1f).apply { marginEnd = dp(c, Tokens.SPACE_1 / 2) })
        meter.addView(gainBar, LinearLayout.LayoutParams(0, dp(c, Tokens.SPACE_2), 1f).apply { marginStart = dp(c, Tokens.SPACE_1 / 2) })
        heroCard.addView(meter, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, Tokens.SPACE_2) })
        val ends = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(0, dp(c, Tokens.SPACE_2), 0, 0)
        }
        lossLabel = Ui.text(c, "", Ui.T.CAPTION, Ui.RED, bold = true)
        gainLabel = Ui.text(c, "", Ui.T.CAPTION, Ui.GREEN, bold = true).apply { gravity = Gravity.END }
        ends.addView(lossLabel, LinearLayout.LayoutParams(0, -2, 1f))
        ends.addView(Ui.text(c, "0", Ui.T.CAPTION, Ui.MUTED).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, -2, 1f))
        ends.addView(gainLabel, LinearLayout.LayoutParams(0, -2, 1f))
        heroCard.addView(ends)

        val boxes = row().apply { setPadding(0, dp(c, Tokens.SPACE_4), 0, 0) }
        val (b1, v1) = valueBox(L.t("الرصيد الحالي", "Balance now"))
        val (b2, v2) = valueBox(L.t("بداية الساعة", "Hour start"))
        balanceValue = v1; baseValue = v2
        boxes.addView(b1, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(c, Tokens.SPACE_2) })
        boxes.addView(b2, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, Tokens.SPACE_2) })
        heroCard.addView(boxes)

        val chips = row().apply { setPadding(0, dp(c, Tokens.SPACE_3), 0, 0) }
        tradeChip = chip(); buttonsChip = chip()
        chips.addView(tradeChip)
        chips.addView(buttonsChip, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(c, Tokens.SPACE_2) })
        heroCard.addView(chips)
        col.addView(heroCard)

        val today = Ui.card(c).apply {
            background = Ui.ripple(c, Ui.rounded(c, Ui.PANEL, Tokens.RADIUS_LG, Ui.STROKE))
            isClickable = true
            setOnClickListener { show(Screen.STATS) }
        }
        val tr = row().apply { gravity = Gravity.CENTER_VERTICAL }
        val tt = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        tt.addView(Ui.text(c, L.t("اليوم", "Today"), Ui.T.TITLE_SM, bold = true))
        todaySub = Ui.text(c, "", Ui.T.BODY_SM, Ui.MUTED)
        tt.addView(todaySub)
        tr.addView(tt, LinearLayout.LayoutParams(0, -2, 1f))
        todayPct = Ui.text(c, "—", Ui.T.TITLE_MD, bold = true)
        tr.addView(todayPct)
        tr.addView(android.widget.ImageView(c).apply {
            setImageDrawable(Ui.icon(c, R.drawable.ic_chevron, Ui.MUTED, Tokens.ICON_LG))
            setPadding(dp(c, Tokens.SPACE_2), 0, 0, 0)
        })
        today.addView(tr)
        col.addView(today)

        col.addView(Ui.text(c, L.t("القفل إجباري: إذا وصلت نسبة الربح أو الخسارة بالساعة، كيوتكس بيتسكّر لبداية الساعة الجاية.", "The lock is forced: when the hour's profit or loss % is reached, Quotex is locked until the next hour."), Ui.T.CAPTION, Ui.MUTED).apply {
            setPadding(dp(c, Tokens.SPACE_1), dp(c, Tokens.SPACE_4), dp(c, Tokens.SPACE_1), 0)
        })
        return col
    }

    private fun chip() = Ui.chip(this)

    private fun refreshHome(on: Boolean, now: Long, zone: ZoneId) {
        val hs = prefs.hourState
        val locked = HourGuard.isLocked(hs, now)

        val n = Notifier.canNotify(this)
        when {
            !on -> banner(L.t("مراقب الشاشة مطفي. الحماية مش شغّالة.", "Screen watcher is off. Protection is not working."), L.t("تشغيل", "Turn on")) {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            !n -> banner(L.t("الإشعارات ممنوعة.", "Notifications are blocked."), L.t("سماح", "Allow")) {
                if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            }
            prefs.watchedPackages.isEmpty() -> banner(L.t("لسا ما اخترت وين كيوتكس.", "You have not picked Quotex yet."), L.t("اختار", "Choose")) { show(Screen.SETTINGS) }
            else -> alertCard.visibility = View.GONE
        }

        val hStart = HourGuard.hourStart(now, zone)
        val tp = prefs.hourTpPct
        val sl = prefs.hourSlPct
        lossLabel.text = "-${trim(sl)}%"
        gainLabel.text = "+${trim(tp)}%"
        val last = prefs.lastBalance
        val sameHour = hs.hourStart == hStart && !hs.baseline.isNaN()
        balanceValue.text = if (last.isNaN()) "—" else money(last)
        baseValue.text = if (sameHour) money(hs.baseline) else "—"
        val ch = if (sameHour && !last.isNaN()) HourGuard.changePct(hs, prefs.effectiveBalance) else 0.0

        if (locked) {
            val left = (hs.lockUntil - now) / 1000
            val tpHit = hs.reason == HourGuard.TP
            lockBadge.visibility = View.VISIBLE
            lockBadge.text = L.t("مقفول", "Locked")
            Ui.style(lockBadge, "primary")
            lockBadge.startIcon(R.drawable.ic_lock, Ui.ON_PRIMARY, Tokens.ICON_SM, Tokens.SPACE_1)
            heroCard.background = Ui.rounded(this, Ui.PANEL, Tokens.RADIUS_LG, Ui.PRIMARY)
            hourTitle.text = (if (tpHit) L.t("وصلت ربح الساعة", "Hour profit reached") else L.t("وصلت خسارة الساعة", "Hour loss reached")) + L.t("، بيفتح ${clock(hs.lockUntil)}", ", opens ${clock(hs.lockUntil)}")
            changeText.text = String.format(Locale.US, "%d:%02d", left / 60, left % 60)
            changeText.setTextColor(Ui.ORANGE)
        } else {
            hourTitle.text = L.t("الساعة ${clock(hStart)} - ${clock(HourGuard.nextHour(now, zone))}", "Hour ${clock(hStart)} - ${clock(HourGuard.nextHour(now, zone))}")
            lockBadge.visibility = if (on) View.VISIBLE else View.GONE
            lockBadge.text = L.t("مفتوح", "Open")
            Ui.style(lockBadge, "up")
            lockBadge.startIcon(R.drawable.ic_lock_open, Ui.GREEN, Tokens.ICON_SM, Tokens.SPACE_1)
            heroCard.background = Ui.rounded(this, Ui.PANEL, Tokens.RADIUS_LG, Ui.STROKE)
            if (sameHour && !last.isNaN()) {
                changeText.text = String.format(Locale.US, "%+.2f%%", ch)
                changeText.setTextColor(if (ch > 0) Ui.GREEN else if (ch < 0) Ui.RED else Ui.TEXT)
            } else {
                changeText.text = "—"
                changeText.setTextColor(Ui.MUTED)
            }
        }
        setMeter((ch / tp).coerceIn(0.0, 1.0).toFloat(), (-ch / sl).coerceIn(0.0, 1.0).toFloat())

        val t = prefs.lastTimerSeconds
        tradeChip.text = seconds(prefs.tradeSeconds) + if (t > 0) "" else L.t(" (يدوي)", " (manual)")
        tradeChip.startIcon(R.drawable.ic_timer, Ui.MUTED, Tokens.ICON_SM, Tokens.SPACE_1)
        val bf = prefs.buttonsFound
        buttonsChip.text = L.t("أزرار الشراء والبيع", "Buy/Sell buttons")
        Ui.style(buttonsChip, if (bf) "up" else "")
        buttonsChip.startIcon(if (bf) R.drawable.ic_check_circle else R.drawable.ic_touch, if (bf) Ui.GREEN else Ui.MUTED, Tokens.ICON_SM, Tokens.SPACE_1)

        val day = HourLog.days(prefs.hourLog).firstOrNull { it.day == HourLog.dayOf(now, zone).first }
        if (day == null) {
            todayPct.text = "—"; todayPct.setTextColor(Ui.MUTED)
            todaySub.text = L.t("لسا ما في نتائج. اضغط للإحصائيات.", "No results yet. Tap for statistics.")
        } else {
            todayPct.text = String.format(Locale.US, "%+.2f%%", day.pct)
            todayPct.setTextColor(if (day.pct > 0) Ui.GREEN else if (day.pct < 0) Ui.RED else Ui.TEXT)
            todaySub.text = L.t("صفقات ${day.trades}  ·  ساعات ${day.hours.size}  ·  أقفال ${day.locks}", "trades ${day.trades}  ·  hours ${day.hours.size}  ·  locks ${day.locks}")
        }
    }

    private fun banner(text: String, action: String, onClick: () -> Unit) {
        alertCard.visibility = View.VISIBLE
        alertText.text = text
        alertAction.text = action
        alertAction.setOnClickListener { onClick() }
    }

    private fun setMeter(gain: Float, loss: Float) {
        (gainFill.layoutParams as LinearLayout.LayoutParams).weight = gain
        (gainRest.layoutParams as LinearLayout.LayoutParams).weight = 1f - gain
        (lossFill.layoutParams as LinearLayout.LayoutParams).weight = loss
        (lossRest.layoutParams as LinearLayout.LayoutParams).weight = 1f - loss
        gainFill.requestLayout(); lossFill.requestLayout()
    }

    // ================= Settings =================

    private fun settingsPage(): LinearLayout {
        val c = this
        val col = page()

        val limits = Ui.card(c, L.t("حدود كل ساعة", "Hourly limits"))
        limits.addView(label(L.t("نسبة الربح %", "Profit %")))
        limits.addView(numberStepper(prefs.hourTpPct, 0.5, 0.5) { prefs.hourTpPct = it })
        limits.addView(label(L.t("نسبة الخسارة %", "Loss %")))
        limits.addView(numberStepper(prefs.hourSlPct, 0.5, 0.5) { prefs.hourSlPct = it })
        limits.addView(Ui.text(c, L.t("التغيير ما بيفك قفل شغّال هلأ.", "Changing this does not lift a lock that is on now."), Ui.T.CAPTION, Ui.MUTED).apply {
            setPadding(0, dp(c, Tokens.SPACE_3), 0, 0)
        })
        col.addView(limits)

        val where = Ui.card(c, L.t("وين كيوتكس؟", "Where is Quotex?"))
        where.addView(Ui.text(c, L.t("افتح كيوتكس، ارجع لهون، واختار اسمه:", "Open Quotex, come back here, and pick it:"), Ui.T.BODY_SM, Ui.MUTED))
        appsBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        where.addView(appsBox)
        col.addView(where)

        val perms = Ui.card(c, L.t("الصلاحيات", "Permissions"))
        serviceDot = Ui.dot(c); serviceText = Ui.text(c, "", Ui.T.BODY)
        serviceLink = Ui.link(c, L.t("تشغيل", "Turn on")) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        perms.addView(statusRow(serviceDot, serviceText, serviceLink))
        notifDot = Ui.dot(c); notifText = Ui.text(c, "", Ui.T.BODY)
        notifLink = Ui.link(c, L.t("سماح", "Allow")) {
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        perms.addView(statusRow(notifDot, notifText, notifLink))
        perms.addView(Ui.text(c, L.t("تنبيه: الطبقة بتمنع الضغط بس. إذا طفيت مراقب الشاشة أو فتحت كيوتكس من جهاز تاني، القفل ما بيشتغل.", "Note: the glass only blocks taps. If you turn off the screen watcher or open Quotex on another device, the lock does not work."), Ui.T.CAPTION, Ui.ORANGE).apply {
            setPadding(0, dp(c, Tokens.SPACE_3), 0, 0)
        })
        col.addView(perms)

        val upd = Ui.card(c, L.t("التحديث", "Update"))
        upd.addView(Ui.text(c, L.t("النسخة الحالية ${versionName()}", "Current version ${versionName()}"), Ui.T.BODY))
        upd.addView(Ui.outline(c, L.t("دوّر على تحديث", "Check for update"), Ui.BLUE) { checkUpdate(manual = true) })
        col.addView(upd)

        advanced = Ui.card(c, L.t("فحص", "Diagnostics")).apply { visibility = View.GONE }
        val toggle = Ui.link(c, L.t("إظهار الفحص ▾", "Show diagnostics ▾")) {}
        toggle.setOnClickListener {
            val showIt = advanced.visibility != View.VISIBLE
            advanced.visibility = if (showIt) View.VISIBLE else View.GONE
            toggle.text = if (showIt) L.t("إخفاء الفحص ▴", "Hide diagnostics ▴") else L.t("إظهار الفحص ▾", "Show diagnostics ▾")
        }
        toggle.setPadding(dp(c, Tokens.SPACE_1), dp(c, Tokens.SPACE_4), 0, 0)
        col.addView(Ui.outline(c, L.t("جرّب زجاج القفل (15 ثانية)", "Test the lock glass (15 s)"), Ui.PRIMARY) {
            val s = com.tradeguard.app.watcher.ScreenWatcherService.instance
            if (s == null) toast(L.t("شغّل مراقب الشاشة أول", "Turn on the screen watcher first"))
            else { s.startGlassTest(); toast(L.t("روح هلأ على كيوتكس وجرب تكبس", "Go to Quotex now and try to press")) }
        })
        col.addView(Ui.outline(c, L.t("السماح بالظهور فوق التطبيقات", "Allow display over other apps")) {
            try { startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName"))) } catch (e: Exception) { }
        })
        glassInfo = Ui.text(c, "", Ui.T.CAPTION, Ui.MUTED); col.addView(glassInfo)
        col.addView(toggle)
        advanced.addView(Ui.outline(c, L.t("جرّب الإشعار", "Test notification")) {
            if (!Notifier.canNotify(this)) toast(L.t("لازم تسمح بالإشعارات أول", "Allow notifications first"))
            Notifier.show(this, L.t("تجربة", "Test"), L.t("إذا شفت هالرسالة، الإشعارات شغالة.", "If you see this, notifications work."))
        })
        advanced.addView(Ui.outline(c, L.t("مسح التطبيقات المختارة", "Clear chosen apps"), Ui.RED) {
            prefs.watchedPackages = emptySet()
            shownRecent = "\u0000"
            toast(L.t("انمسحوا", "Cleared"))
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
        refreshApps()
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
        Ui.blink(logo, false)
    }

    private fun refresh() {
        val on = isServiceEnabled()
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val locked = HourGuard.isLocked(prefs.hourState, now)
        Ui.setDot(chipDot, on && !locked)
        chipText.text = when {
            !on -> L.t("مطفي", "Off")
            locked -> L.t("مقفول", "Locked")
            else -> L.t("شغّال", "On")
        }
        when (screen) {
            Screen.HOME -> refreshHome(on, now, zone)
            Screen.STATS -> stats.refresh()
            Screen.TRADES -> trades.refresh()
            Screen.SETTINGS -> refreshSettings(on)
        }
    }

    // ================= In-app update =================

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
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
                    toast(if (r == null) L.t("ما قدرت أفحص. تأكد من الإنترنت.", "Could not check. Check your internet.") else L.t("عندك آخر نسخة", "You have the latest version"))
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

    private fun refreshApps() {
        val key = prefs.recentApps + "#" + prefs.watchedPackages.sorted().joinToString()
        if (key == shownRecent) return
        shownRecent = key
        appsBox.removeAllViews()
        val watched = prefs.watchedPackages
        val lines = prefs.recentApps.lines().filter { it.contains('|') }
        if (lines.isEmpty()) {
            appsBox.addView(Ui.text(this, L.t("لسا ما في تطبيقات. افتح كيوتكس أول.", "No apps yet. Open Quotex first."), Ui.T.BODY_SM, Ui.MUTED).apply {
                setPadding(0, dp(this@MainActivity, Tokens.SPACE_2), 0, 0)
            })
        }
        for (line in lines) {
            val pkg = line.substringBefore('|')
            val name = line.substringAfter('|')
            val on = pkg in watched
            val b = Ui.outline(this, if (on) "✓  $name" else name, if (on) Ui.GREEN else Ui.TEXT) {
                prefs.watchedPackages = if (on) watched - pkg else watched + pkg
                toast(if (on) L.t("شلته", "Removed") else L.t("تمام، رح راقب $name", "OK, watching $name"))
            }
            if (on) b.background = Ui.ripple(this, Ui.rounded(this, Ui.FIELD, Tokens.RADIUS_LG, Ui.GREEN))
            appsBox.addView(b)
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

    private fun valueBox(title: String): Pair<LinearLayout, TextView> {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(this@MainActivity, Ui.FIELD, Tokens.RADIUS_LG)
            val p = dp(this@MainActivity, Tokens.SPACE_3)
            setPadding(p, dp(this@MainActivity, Tokens.SPACE_2), p, dp(this@MainActivity, Tokens.SPACE_3))
        }
        box.addView(Ui.label(this, title))
        val v = Ui.text(this, "—", Ui.T.TITLE_SM, bold = true)
        box.addView(v)
        return box to v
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
}
