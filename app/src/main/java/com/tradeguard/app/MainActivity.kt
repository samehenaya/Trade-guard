package com.tradeguard.app

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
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
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.tradeguard.app.core.Prefs
import com.tradeguard.app.profit.Notifier
import com.tradeguard.app.ui.Ui
import com.tradeguard.app.ui.Ui.dp
import com.tradeguard.app.watcher.ScreenWatcherService
import com.tradeguard.app.watcher.ScreenWatcherService.Companion.money
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var headerDot: View
    private lateinit var headerStatus: TextView
    private lateinit var profitText: TextView
    private lateinit var targetLine: TextView
    private lateinit var barFill: View
    private lateinit var barRest: View
    private lateinit var reachedText: TextView
    private lateinit var balanceValue: TextView
    private lateinit var baseValue: TextView
    private lateinit var sessionState: TextView
    private lateinit var targetInput: EditText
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
    private var shownRecent = "\u0000"

    private val refresher = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        Notifier.ensureChannel(this)
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG

        val c = this
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            val p = dp(c, 16)
            setPadding(p, p, p, dp(c, 32))
        }

        // ---- Header ----
        val header = row().apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(Ui.text(c, "حارس التداول", 22f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        val chip = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(c, Ui.PANEL, 20)
            setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6))
        }
        headerDot = Ui.dot(c); chip.addView(headerDot)
        headerStatus = Ui.text(c, "", 13f, Ui.MUTED); chip.addView(headerStatus)
        header.addView(chip)
        col.addView(header)

        // ---- Session hero ----
        val hero = Ui.card(c)
        hero.addView(Ui.text(c, "ربح الجلسة", 14f, Ui.MUTED))
        profitText = Ui.text(c, "—", 40f, bold = true)
        hero.addView(profitText)
        targetLine = Ui.text(c, "", 14f, Ui.MUTED)
        hero.addView(targetLine)
        val bar = row().apply {
            background = Ui.rounded(c, Ui.FIELD, 4)
            layoutParams = LinearLayout.LayoutParams(-1, dp(c, 8)).apply { topMargin = dp(c, 8) }
        }
        barFill = View(c).apply { background = Ui.rounded(c, Ui.GREEN, 4) }
        barRest = View(c)
        bar.addView(barFill, LinearLayout.LayoutParams(0, -1, 0f))
        bar.addView(barRest, LinearLayout.LayoutParams(0, -1, 1f))
        hero.addView(bar)
        reachedText = Ui.text(c, "وصلت الهدف. وقّف هون وارتاح ✅", 15f, Ui.GREEN, bold = true).apply {
            setPadding(0, dp(c, 10), 0, 0)
            visibility = View.GONE
        }
        hero.addView(reachedText)

        val boxes = row().apply { setPadding(0, dp(c, 14), 0, 0) }
        val (b1, v1) = valueBox("الرصيد الحالي")
        val (b2, v2) = valueBox("رصيد البداية")
        balanceValue = v1; baseValue = v2
        boxes.addView(b1, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(c, 6) })
        boxes.addView(b2, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, 6) })
        hero.addView(boxes)

        val actions = row().apply { setPadding(0, dp(c, 14), 0, 0) }
        actions.addView(Ui.action(c, "ابدأ جلسة  ▲", Ui.GREEN) { startSession() },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(c, 6) })
        actions.addView(Ui.action(c, "أوقف  ▼", Ui.RED) {
            prefs.sessionActive = false
            toast("وقفت الجلسة")
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, 6) })
        hero.addView(actions)
        sessionState = Ui.text(c, "", 13f, Ui.MUTED).apply { setPadding(0, dp(c, 10), 0, 0) }
        hero.addView(sessionState)
        col.addView(hero)

        // ---- Target ----
        val targetCard = Ui.card(c, "هدف الربح بالدولار")
        val stepper = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(c, Ui.FIELD, 8, Ui.STROKE)
            setPadding(dp(c, 10), dp(c, 6), dp(c, 10), dp(c, 6))
        }
        stepper.addView(Ui.roundIcon(c, "−") { stepTarget(-1) })
        targetInput = EditText(c).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(trim(prefs.profitTarget))
            textSize = 22f
            setTextColor(Ui.TEXT)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = null
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    val t = s.toString().replace(',', '.').toDoubleOrNull()
                    if (t != null && t > 0) prefs.profitTarget = t
                }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) = Unit
            })
        }
        stepper.addView(targetInput, LinearLayout.LayoutParams(0, -2, 1f))
        stepper.addView(Ui.roundIcon(c, "+") { stepTarget(+1) })
        targetCard.addView(stepper)
        targetCard.addView(Ui.text(c, "بيوصلك إشعار لما ربح الجلسة يوصل هالرقم.", 13f, Ui.MUTED).apply {
            setPadding(0, dp(c, 8), 0, 0)
        })
        col.addView(targetCard)

        // ---- Permissions ----
        val perms = Ui.card(c, "الصلاحيات")
        serviceDot = Ui.dot(c); serviceText = Ui.text(c, "", 15f)
        serviceLink = Ui.link(c, "تشغيل") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        perms.addView(statusRow(serviceDot, serviceText, serviceLink))
        notifDot = Ui.dot(c); notifText = Ui.text(c, "", 15f)
        notifLink = Ui.link(c, "سماح") {
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        perms.addView(statusRow(notifDot, notifText, notifLink))
        col.addView(perms)

        // ---- Which app is Quotex ----
        val where = Ui.card(c, "وين كيوتكس؟")
        where.addView(Ui.text(c, "افتح كيوتكس، ارجع لهون، واختار اسمه:", 13f, Ui.MUTED))
        appsBox = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        where.addView(appsBox)
        col.addView(where)

        // ---- Advanced / diagnostics (hidden by default) ----
        advanced = Ui.card(c, "فحص").apply { visibility = View.GONE }
        val toggle = Ui.link(c, "إظهار الفحص ▾") {}
        toggle.setOnClickListener {
            val show = advanced.visibility != View.VISIBLE
            advanced.visibility = if (show) View.VISIBLE else View.GONE
            toggle.text = if (show) "إخفاء الفحص ▴" else "إظهار الفحص ▾"
        }
        toggle.setPadding(0, dp(c, 16), 0, 0)
        col.addView(toggle)

        advanced.addView(Ui.outline(c, "جرّب الإشعار") {
            if (!Notifier.canNotify(this)) toast("لازم تسمح بالإشعارات أول")
            Notifier.show(this, "تجربة", "إذا شفت هالرسالة، الإشعارات شغالة.")
        })
        advanced.addView(Ui.outline(c, "مسح التطبيقات المختارة", Ui.RED) {
            prefs.watchedPackages = emptySet()
            shownRecent = "\u0000"
            toast("انمسحوا")
        })
        advanced.addView(label("كلمات بتدل على كيوتكس:"))
        pkgInput = field(prefs.packageKeyword)
        advanced.addView(pkgInput)
        advanced.addView(Ui.outline(c, "حفظ الكلمات", Ui.BLUE) {
            prefs.packageKeyword = pkgInput.text.toString()
            toast("انحفظ")
        })
        advanced.addView(label("الأرقام اللي شافها (الأعلى هو الرصيد):"))
        debugInfo = Ui.text(c, "", 13f); advanced.addView(debugInfo)
        advanced.addView(label("شو شاف بالشاشة:"))
        diagInfo = Ui.text(c, "", 12f, Ui.MUTED); advanced.addView(diagInfo)
        col.addView(advanced)

        setContentView(ScrollView(c).apply {
            setBackgroundColor(Ui.BG)
            isFillViewport = true
            fitsSystemWindows = true
            addView(col)
        })
    }

    override fun onResume() {
        super.onResume()
        handler.post(refresher)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refresher)
    }

    private fun stepTarget(dir: Int) {
        val cur = targetInput.text.toString().replace(',', '.').toDoubleOrNull() ?: prefs.profitTarget
        val step = if (cur + dir * 0.001 > 10) 5.0 else 1.0
        val next = (cur + dir * step).coerceAtLeast(1.0)
        targetInput.setText(trim(next))
    }

    private fun startSession() {
        val fresh = System.currentTimeMillis() - prefs.lastSeenAt < 60_000 && !prefs.lastBalance.isNaN()
        prefs.baseline = if (fresh) prefs.lastBalance else Double.NaN
        prefs.alerted = false
        prefs.sessionActive = true
        toast(if (fresh) "بدأت الجلسة من ${money(prefs.lastBalance)}" else "بدأت الجلسة. افتح كيوتكس ليقرأ الرصيد")
    }

    private fun refresh() {
        val on = isServiceEnabled()
        Ui.setDot(headerDot, on && prefs.sessionActive)
        headerStatus.text = when {
            !on -> "المراقب مطفي"
            prefs.sessionActive -> "جلسة شغّالة"
            else -> "جاهز"
        }
        Ui.setDot(serviceDot, on)
        serviceText.text = if (on) "مراقب الشاشة شغّال" else "مراقب الشاشة مطفي"
        serviceLink.visibility = if (on) View.GONE else View.VISIBLE
        val n = Notifier.canNotify(this)
        Ui.setDot(notifDot, n)
        notifText.text = if (n) "الإشعارات مسموحة" else "الإشعارات ممنوعة"
        notifLink.visibility = if (n) View.GONE else View.VISIBLE

        val last = prefs.lastBalance
        val base = prefs.baseline
        val target = prefs.profitTarget
        balanceValue.text = if (last.isNaN()) "—" else money(last)
        baseValue.text = if (!prefs.sessionActive || base.isNaN()) "—" else money(base)

        val active = prefs.sessionActive && !base.isNaN() && !last.isNaN()
        if (active) {
            val p = last - base
            profitText.text = (if (p > 0) "+" else "") + money(p)
            profitText.setTextColor(if (p > 0) Ui.GREEN else if (p < 0) Ui.RED else Ui.TEXT)
            val frac = (p / target).coerceIn(0.0, 1.0).toFloat()
            setBar(frac)
            targetLine.text = "من الهدف ${money(target)}  ·  ${String.format(Locale.US, "%.0f", frac * 100)}%"
        } else {
            profitText.text = "—"
            profitText.setTextColor(Ui.TEXT)
            setBar(0f)
            targetLine.text = "الهدف ${money(target)}"
        }
        reachedText.visibility = if (prefs.sessionActive && prefs.alerted) View.VISIBLE else View.GONE
        sessionState.text = when {
            !prefs.sessionActive -> "الجلسة مش شغّالة. اضغط ابدأ جلسة."
            base.isNaN() -> "بستنى أقرأ الرصيد. افتح كيوتكس."
            else -> "الجلسة شغّالة. بنبّهك لما توصل الهدف."
        }

        debugInfo.text = prefs.lastCandidates.ifEmpty { "لسا ولا شي. افتح كيوتكس." }
        diagInfo.text = prefs.lastDiagnostics.ifEmpty { "لسا ما شاف شاشة كيوتكس." }
        refreshApps()
    }

    private fun setBar(frac: Float) {
        (barFill.layoutParams as LinearLayout.LayoutParams).weight = frac
        (barRest.layoutParams as LinearLayout.LayoutParams).weight = 1f - frac
        barFill.requestLayout()
    }

    private fun refreshApps() {
        val key = prefs.recentApps + "#" + prefs.watchedPackages.sorted().joinToString()
        if (key == shownRecent) return
        shownRecent = key
        appsBox.removeAllViews()
        val watched = prefs.watchedPackages
        val lines = prefs.recentApps.lines().filter { it.contains('|') }
        if (lines.isEmpty()) {
            appsBox.addView(Ui.text(this, "لسا ما في تطبيقات. افتح كيوتكس أول.", 13f, Ui.MUTED).apply {
                setPadding(0, dp(this@MainActivity, 8), 0, 0)
            })
        }
        for (line in lines) {
            val pkg = line.substringBefore('|')
            val name = line.substringAfter('|')
            val on = pkg in watched
            val b = Ui.outline(this, if (on) "✓  $name" else name, if (on) Ui.GREEN else Ui.TEXT) {
                prefs.watchedPackages = if (on) watched - pkg else watched + pkg
                toast(if (on) "شلته" else "تمام، رح راقب $name")
            }
            if (on) b.background = Ui.ripple(this, Ui.rounded(this, Ui.FIELD, 8, Ui.GREEN))
            appsBox.addView(b)
        }
    }

    private fun isServiceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = ComponentName(this, ScreenWatcherService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    // ---- small builders ----
    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

    private fun label(s: String) = Ui.text(this, s, 13f, Ui.MUTED).apply {
        setPadding(0, dp(this@MainActivity, 14), 0, dp(this@MainActivity, 4))
    }

    private fun field(value: String) = EditText(this).apply {
        setText(value)
        textSize = 15f
        setTextColor(Ui.TEXT)
        background = Ui.rounded(this@MainActivity, Ui.FIELD, 8, Ui.STROKE)
        val p = dp(this@MainActivity, 12)
        setPadding(p, p, p, p)
    }

    /** Outlined box with a small label and a bold value, like the Timer / Investment boxes. */
    private fun valueBox(title: String): Pair<LinearLayout, TextView> {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(this@MainActivity, Ui.PANEL, 8, Ui.STROKE)
            val p = dp(this@MainActivity, 12)
            setPadding(p, dp(this@MainActivity, 8), p, dp(this@MainActivity, 10))
        }
        box.addView(Ui.text(this, title, 12f, Ui.MUTED))
        val v = Ui.text(this, "—", 19f, bold = true)
        box.addView(v)
        return box to v
    }

    private fun statusRow(dot: View, text: TextView, link: TextView) = row().apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(this@MainActivity, 4), 0, dp(this@MainActivity, 4))
        addView(dot)
        addView(text, LinearLayout.LayoutParams(0, -2, 1f))
        addView(link)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun trim(d: Double) = if (d % 1.0 == 0.0) d.toLong().toString() else d.toString()
}
