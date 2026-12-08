package com.tradeguard.app

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.tradeguard.app.core.Prefs
import com.tradeguard.app.profit.Notifier
import com.tradeguard.app.watcher.ScreenWatcherService
import com.tradeguard.app.watcher.ScreenWatcherService.Companion.money

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var serviceStatus: TextView
    private lateinit var notifStatus: TextView
    private lateinit var sessionInfo: TextView
    private lateinit var debugInfo: TextView
    private lateinit var targetInput: EditText
    private lateinit var pkgInput: EditText
    private lateinit var appsBox: LinearLayout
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

        val pad = dp(16)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(pad, pad, pad, pad)
        }

        col.addView(text("حارس التداول", 24f, bold = true))
        col.addView(text("تنبيه هدف الربح. التطبيق بيقرأ الرصيد بس، وما بيفتح ولا بيضغط صفقات.", 14f))

        col.addView(header("١. الصلاحيات"))
        serviceStatus = text("", 15f); col.addView(serviceStatus)
        col.addView(button("فتح إعدادات الوصول") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        notifStatus = text("", 15f); col.addView(notifStatus)
        col.addView(button("السماح بالإشعارات") {
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        })

        col.addView(header("٢. الهدف"))
        col.addView(text("هدف الربح بالدولار:", 15f))
        targetInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(trim(prefs.profitTarget))
        }
        col.addView(targetInput)
        col.addView(text("كلمات بتدل على كيوتكس (لا تغيّرها إلا إذا ما اشتغل):", 13f))
        pkgInput = EditText(this).apply { setText(prefs.packageKeyword) }
        col.addView(pkgInput)
        col.addView(button("حفظ") { save() })

        col.addView(header("٣. الجلسة"))
        col.addView(button("ابدأ جلسة جديدة") { startSession() })
        col.addView(button("أوقف الجلسة") {
            prefs.sessionActive = false
            toast("وقفت الجلسة")
        })
        sessionInfo = text("", 17f, bold = true); col.addView(sessionInfo)

        col.addView(header("٤. وين كيوتكس؟"))
        col.addView(text("افتح كيوتكس، وارجع لهون، واضغط على اسمه من القائمة:", 14f))
        appsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(appsBox)
        col.addView(button("مسح التطبيقات المختارة") {
            prefs.watchedPackages = emptySet()
            shownRecent = "\u0000"
            toast("انمسحوا")
        })

        col.addView(header("فحص"))
        col.addView(button("جرّب الإشعار") {
            if (!Notifier.canNotify(this)) toast("لازم تسمح بالإشعارات أول")
            Notifier.show(this, "تجربة", "إذا شفت هالرسالة، الإشعارات شغالة.")
        })
        col.addView(text("الأرقام اللي شافها التطبيق آخر مرة على شاشة كيوتكس (الأعلى هو الرصيد):", 13f))
        debugInfo = text("", 13f); col.addView(debugInfo)
        col.addView(text("شو شاف بشاشة كيوتكس:", 13f))
        diagInfo = text("", 12f); col.addView(diagInfo)

        setContentView(ScrollView(this).apply { addView(col) })
    }

    override fun onResume() {
        super.onResume()
        handler.post(refresher)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refresher)
    }

    private fun save() {
        val t = targetInput.text.toString().replace(',', '.').toDoubleOrNull()
        if (t == null || t <= 0) {
            toast("اكتب رقم صحيح للهدف"); return
        }
        prefs.profitTarget = t
        prefs.packageKeyword = pkgInput.text.toString()
        toast("انحفظ. الهدف ${money(t)}")
    }

    private fun startSession() {
        save()
        val fresh = System.currentTimeMillis() - prefs.lastSeenAt < 60_000 && !prefs.lastBalance.isNaN()
        prefs.baseline = if (fresh) prefs.lastBalance else Double.NaN
        prefs.alerted = false
        prefs.sessionActive = true
        toast(if (fresh) "بدأت الجلسة من ${money(prefs.lastBalance)}" else "بدأت الجلسة. افتح كيوتكس ليقرأ الرصيد")
    }

    private fun refresh() {
        val on = isServiceEnabled()
        serviceStatus.text = if (on) "مراقب الشاشة: شغّال ✅" else "مراقب الشاشة: مطفي ❌ (شغّله من إعدادات الوصول)"
        serviceStatus.setTextColor(if (on) Color.rgb(46, 125, 50) else Color.rgb(198, 40, 40))
        val n = Notifier.canNotify(this)
        notifStatus.text = if (n) "الإشعارات: مسموحة ✅" else "الإشعارات: ممنوعة ❌"
        notifStatus.setTextColor(if (n) Color.rgb(46, 125, 50) else Color.rgb(198, 40, 40))

        val last = prefs.lastBalance
        val base = prefs.baseline
        val sb = StringBuilder()
        sb.append(if (prefs.sessionActive) "الجلسة: شغّالة\n" else "الجلسة: مش شغّالة\n")
        sb.append("الرصيد الحالي: ").append(if (last.isNaN()) "لسا ما انقرأ" else money(last)).append('\n')
        if (prefs.sessionActive) {
            sb.append("رصيد البداية: ").append(if (base.isNaN()) "بيستنى أول قراءة" else money(base)).append('\n')
            if (!base.isNaN() && !last.isNaN()) {
                sb.append("ربح الجلسة: ").append(money(last - base))
                    .append(" من ").append(money(prefs.profitTarget))
                if (prefs.alerted) sb.append("\nوصلت الهدف ✅")
            }
        }
        sessionInfo.text = sb.toString()
        debugInfo.text = prefs.lastCandidates.ifEmpty { "لسا ولا شي. افتح كيوتكس." }
        diagInfo.text = prefs.lastDiagnostics.ifEmpty { "لسا ما شاف شاشة كيوتكس." }
        refreshApps()
    }

    private fun refreshApps() {
        val key = prefs.recentApps + "#" + prefs.watchedPackages.sorted().joinToString()
        if (key == shownRecent) return
        shownRecent = key
        appsBox.removeAllViews()
        val watched = prefs.watchedPackages
        val lines = prefs.recentApps.lines().filter { it.contains('|') }
        if (lines.isEmpty()) {
            appsBox.addView(text("لسا ما في تطبيقات. افتح كيوتكس أول.", 13f))
        }
        for (line in lines) {
            val pkg = line.substringBefore('|')
            val label = line.substringAfter('|')
            val on = pkg in watched
            appsBox.addView(button(if (on) "✅ $label" else "هذا كيوتكس: $label") {
                prefs.watchedPackages = if (on) watched - pkg else watched + pkg
                toast(if (on) "شلته" else "تمام، رح راقب $label")
            })
        }
        if (watched.isNotEmpty()) {
            appsBox.addView(text("المختار: " + watched.joinToString("، "), 12f))
        }
    }

    private fun isServiceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = ComponentName(this, ScreenWatcherService::class.java)
        return enabled.split(':').any {
            ComponentName.unflattenFromString(it) == me
        }
    }

    // ---- small UI helpers ----
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun text(s: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        gravity = Gravity.START
        textDirection = View.TEXT_DIRECTION_RTL
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun header(s: String) = text(s, 18f, bold = true).apply { setPadding(0, dp(20), 0, dp(6)) }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { onClick() }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun trim(d: Double) = if (d % 1.0 == 0.0) d.toLong().toString() else d.toString()
}
