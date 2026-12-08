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
import com.tradeguard.app.guard.HourGuard
import com.tradeguard.app.profit.Notifier
import com.tradeguard.app.ui.Ui
import com.tradeguard.app.ui.Ui.dp
import com.tradeguard.app.update.Updater
import com.tradeguard.app.watcher.ScreenWatcherService
import com.tradeguard.app.watcher.ScreenWatcherService.Companion.clock
import com.tradeguard.app.watcher.ScreenWatcherService.Companion.money
import java.time.ZoneId
import java.util.Locale

/**
 * Main screen. No start/stop: every clock hour is tracked on its own, the lock is forced,
 * and the only settings are the hourly profit % and loss %.
 */
class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var headerDot: View
    private lateinit var headerStatus: TextView
    private lateinit var hourTitle: TextView
    private lateinit var changeText: TextView
    private lateinit var limitsLine: TextView
    private lateinit var lossFill: View
    private lateinit var lossRest: View
    private lateinit var gainFill: View
    private lateinit var gainRest: View
    private lateinit var lockText: TextView
    private lateinit var balanceValue: TextView
    private lateinit var baseValue: TextView
    private lateinit var timerInfo: TextView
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
    private lateinit var updateCard: LinearLayout
    private lateinit var updateText: TextView
    private lateinit var updateButton: TextView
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

        // ---- Update (shown when a newer version is out) ----
        updateCard = Ui.card(c, "التحديث")
        updateText = Ui.text(c, "", 14f)
        updateCard.addView(updateText)
        updateButton = Ui.action(c, "حدّث هلأ", Ui.BLUE) { startUpdate() }
        updateCard.addView(updateButton, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 10) })
        updateCard.visibility = View.GONE
        col.addView(updateCard)

        // ---- This hour ----
        val hero = Ui.card(c)
        hourTitle = Ui.text(c, "", 14f, Ui.MUTED)
        hero.addView(hourTitle)
        changeText = Ui.text(c, "—", 40f, bold = true)
        hero.addView(changeText)
        limitsLine = Ui.text(c, "", 14f, Ui.MUTED)
        hero.addView(limitsLine)
        // Two bars: loss side (red) and profit side (green).
        val bars = row().apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(c, 8)).apply { topMargin = dp(c, 8) }
        }
        val lossBar = row().apply { background = Ui.rounded(c, Ui.FIELD, 4); layoutDirection = View.LAYOUT_DIRECTION_LTR }
        lossRest = View(c); lossFill = View(c).apply { background = Ui.rounded(c, Ui.RED, 4) }
        lossBar.addView(lossRest, LinearLayout.LayoutParams(0, -1, 1f))
        lossBar.addView(lossFill, LinearLayout.LayoutParams(0, -1, 0f))
        val gainBar = row().apply { background = Ui.rounded(c, Ui.FIELD, 4); layoutDirection = View.LAYOUT_DIRECTION_LTR }
        gainFill = View(c).apply { background = Ui.rounded(c, Ui.GREEN, 4) }
        gainRest = View(c)
        gainBar.addView(gainFill, LinearLayout.LayoutParams(0, -1, 0f))
        gainBar.addView(gainRest, LinearLayout.LayoutParams(0, -1, 1f))
        // RTL row: first child on the right. Put loss on the left, profit on the right.
        bars.addView(gainBar, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = 0; marginEnd = dp(c, 2) })
        bars.addView(lossBar, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(c, 2) })
        hero.addView(bars)
        lockText = Ui.text(c, "", 15f, Ui.ORANGE, bold = true).apply { setPadding(0, dp(c, 10), 0, 0) }
        hero.addView(lockText)

        val boxes = row().apply { setPadding(0, dp(c, 14), 0, 0) }
        val (b1, v1) = valueBox("الرصيد الحالي")
        val (b2, v2) = valueBox("بداية الساعة")
        balanceValue = v1; baseValue = v2
        boxes.addView(b1, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(c, 6) })
        boxes.addView(b2, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, 6) })
        hero.addView(boxes)
        timerInfo = Ui.text(c, "", 13f, Ui.MUTED).apply { setPadding(0, dp(c, 10), 0, 0) }
        hero.addView(timerInfo)
        col.addView(hero)
        col.addView(Ui.action(c, "📊  إحصائيات اليوم", Ui.PANEL) {
            startActivity(Intent(this, StatsActivity::class.java))
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, 12) } })

        // ---- The only settings: hourly profit % and loss % ----
        val limits = Ui.card(c, "حدود كل ساعة")
        limits.addView(label("نسبة الربح %"))
        limits.addView(numberStepper(prefs.hourTpPct, 0.5, 0.5) { prefs.hourTpPct = it })
        limits.addView(label("نسبة الخسارة %"))
        limits.addView(numberStepper(prefs.hourSlPct, 0.5, 0.5) { prefs.hourSlPct = it })
        limits.addView(Ui.text(c, "إذا وصلت وحدة منهم، كيوتكس بيتسكّر لبداية الساعة الجاية، وبيوصلك إشعار لما ينفتح. التغيير ما بيفك قفل شغّال.", 13f, Ui.MUTED).apply {
            setPadding(0, dp(c, 10), 0, 0)
        })
        limits.addView(Ui.text(c, "تنبيه: الطبقة بتمنع الضغط بس. إذا طفيت مراقب الشاشة من الإعدادات أو فتحت كيوتكس من جهاز تاني، القفل ما بيشتغل.", 12f, Ui.ORANGE).apply {
            setPadding(0, dp(c, 10), 0, 0)
        })
        col.addView(limits)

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

        col.addView(Ui.outline(c, "دوّر على تحديث") { checkUpdate(manual = true) })

        // ---- Diagnostics (hidden by default) ----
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action != Updater.ACTION_INSTALL_RESULT) return
        when (intent.getIntExtra(android.content.pm.PackageInstaller.EXTRA_STATUS, android.content.pm.PackageInstaller.STATUS_FAILURE)) {
            android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                try { if (confirm != null) startActivity(confirm) else updateFailed("") } catch (e: Exception) { updateFailed(e.message ?: "") }
            }
            android.content.pm.PackageInstaller.STATUS_SUCCESS -> updateText.text = "تم التحديث ✓"
            else -> updateFailed(intent.getStringExtra(android.content.pm.PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "")
        }
    }

    /** In-app install did not work: offer the browser download, which always works. */
    private fun updateFailed(msg: String) {
        updating = false
        updateCard.visibility = View.VISIBLE
        updateText.text = "التحديث من جوّا التطبيق ما زبط. اضغط الزر لتنزّله من المتصفح وركّبه.\n$msg".trim()
        updateButton.text = "نزّل من المتصفح"
        updateButton.visibility = View.VISIBLE
        updateButton.setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Updater.RELEASE_PAGE)))
        }
    }

    override fun onResume() {
        super.onResume()
        handler.post(refresher)
        if (latest == null && !updating) checkUpdate(manual = false)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refresher)
    }

    private fun refresh() {
        val on = isServiceEnabled()
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val hs = prefs.hourState
        val locked = HourGuard.isLocked(hs, now)

        Ui.setDot(headerDot, on && !locked)
        headerStatus.text = when {
            !on -> "المراقب مطفي"
            locked -> "مقفول"
            else -> "شغّال"
        }
        Ui.setDot(serviceDot, on)
        serviceText.text = if (on) "مراقب الشاشة شغّال" else "مراقب الشاشة مطفي"
        serviceLink.visibility = if (on) View.GONE else View.VISIBLE
        val n = Notifier.canNotify(this)
        Ui.setDot(notifDot, n)
        notifText.text = if (n) "الإشعارات مسموحة" else "الإشعارات ممنوعة"
        notifLink.visibility = if (n) View.GONE else View.VISIBLE

        // ---- This hour ----
        val hStart = HourGuard.hourStart(now, zone)
        hourTitle.text = "هالساعة ${clock(hStart)} - ${clock(HourGuard.nextHour(now, zone))}"
        val last = prefs.lastBalance
        val sameHour = hs.hourStart == hStart && !hs.baseline.isNaN()
        val tp = prefs.hourTpPct
        val sl = prefs.hourSlPct
        limitsLine.text = "الربح ${pct(tp)}  ·  الخسارة ${pct(sl)}"
        balanceValue.text = if (last.isNaN()) "—" else money(last)
        baseValue.text = if (sameHour) money(hs.baseline) else "—"
        if (sameHour && !last.isNaN()) {
            val ch = HourGuard.changePct(hs, last)
            changeText.text = String.format(Locale.US, "%+.2f%%", ch)
            changeText.setTextColor(if (ch > 0) Ui.GREEN else if (ch < 0) Ui.RED else Ui.TEXT)
            setBars((ch / tp).coerceIn(0.0, 1.0).toFloat(), (-ch / sl).coerceIn(0.0, 1.0).toFloat())
        } else {
            changeText.text = "—"
            changeText.setTextColor(Ui.TEXT)
            setBars(0f, 0f)
        }
        lockText.visibility = View.VISIBLE
        lockText.text = when {
            locked -> {
                val left = (hs.lockUntil - now) / 1000
                val why = if (hs.reason == HourGuard.TP) "وصلت ربح الساعة" else "وصلت خسارة الساعة"
                "🔒 $why. مقفول لحد ${clock(hs.lockUntil)}، باقي ${String.format(Locale.US, "%d:%02d", left / 60, left % 60)}"
            }
            !on -> "شغّل مراقب الشاشة لتشتغل الحماية."
            !sameHour -> "بستنى أقرأ الرصيد. افتح كيوتكس."
            else -> ""
        }
        lockText.setTextColor(if (locked) Ui.ORANGE else Ui.MUTED)
        if (lockText.text.isEmpty()) lockText.visibility = View.GONE

        val t = prefs.lastTimerSeconds
        timerInfo.text = buildString {
            append("وقت الصفقة: ").append(seconds(prefs.tradeSeconds))
            append(if (t > 0) "، من كيوتكس" else "، لسا ما قرأه من كيوتكس")
            append('\n').append(if (prefs.buttonsFound) "لقى أزرار الشراء والبيع ✓" else "ما لقى الأزرار، بيغطي تحت الشاشة.")
        }

        debugInfo.text = prefs.lastCandidates.ifEmpty { "لسا ولا شي. افتح كيوتكس." }
        diagInfo.text = prefs.lastDiagnostics.ifEmpty { "لسا ما شاف شاشة كيوتكس." }
        refreshApps()
    }

    private fun setBars(gain: Float, loss: Float) {
        (gainFill.layoutParams as LinearLayout.LayoutParams).weight = gain
        (gainRest.layoutParams as LinearLayout.LayoutParams).weight = 1f - gain
        (lossFill.layoutParams as LinearLayout.LayoutParams).weight = loss
        (lossRest.layoutParams as LinearLayout.LayoutParams).weight = 1f - loss
        gainFill.requestLayout(); lossFill.requestLayout()
    }

    // ---- In-app update ----

    private fun checkUpdate(manual: Boolean) {
        Thread {
            val r = try { Updater.check() } catch (e: Exception) { null }
            runOnUiThread {
                val mine = Updater.installedCode(this)
                if (r != null && r.versionCode > mine) {
                    latest = r
                    updateText.text = "في نسخة جديدة. اضغط حدّث، والإعدادات والسجل بيضلوا زي ما هم."
                    updateButton.visibility = View.VISIBLE
                    updateCard.visibility = View.VISIBLE
                } else if (manual) {
                    toast(if (r == null) "ما قدرت أفحص. تأكد من الإنترنت." else "عندك آخر نسخة")
                }
            }
        }.start()
    }

    private fun startUpdate() {
        val r = latest ?: return
        if (updating) return
        if (!packageManager.canRequestPackageInstalls()) {
            toast("اسمح لحارس التداول يركّب تحديثات، وارجع اضغط حدّث")
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:$packageName")))
            return
        }
        updating = true
        updateButton.visibility = View.GONE
        updateText.text = "عم نزّل التحديث..."
        Thread {
            try {
                val apk = Updater.download(this, r)
                runOnUiThread { updateText.text = "عم ركّب التحديث. إذا سألك، اضغط تحديث." }
                Updater.install(this, apk)
            } catch (e: Exception) {
                runOnUiThread {
                    updating = false
                    updateText.text = "التحديث ما زبط. جرّب كمان مرة."
                    updateButton.visibility = View.VISIBLE
                }
            }
        }.start()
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

    /** − value + box for small numbers. */
    private fun numberStepper(start: Double, step: Double, min: Double, onChange: (Double) -> Unit): LinearLayout {
        val box = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(this@MainActivity, Ui.FIELD, 8, Ui.STROKE)
            setPadding(dp(this@MainActivity, 10), dp(this@MainActivity, 4), dp(this@MainActivity, 10), dp(this@MainActivity, 4))
        }
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(trim(start))
            textSize = 18f
            setTextColor(Ui.TEXT)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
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

    /** Outlined box with a small label and a bold value. */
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

    private fun seconds(s: Int) = when {
        s % 3600 == 0 -> "${s / 3600} ساعة"
        s % 60 == 0 -> "${s / 60} دقيقة"
        else -> "$s ثانية"
    }

    private fun pct(v: Double) = String.format(Locale.US, "%s%%", trim(v))

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun trim(d: Double) = if (d % 1.0 == 0.0) d.toLong().toString() else d.toString()
}
