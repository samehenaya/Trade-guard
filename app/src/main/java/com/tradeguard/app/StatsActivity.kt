package com.tradeguard.app

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import com.tradeguard.app.core.Prefs
import com.tradeguard.app.guard.HourGuard
import com.tradeguard.app.guard.HourLog
import com.tradeguard.app.ui.Ui
import com.tradeguard.app.ui.Ui.dp
import com.tradeguard.app.watcher.ScreenWatcherService.Companion.money
import java.time.ZoneId
import java.util.Locale

/** Statistics: summary of today, today hour by hour, and the last days. Read-only. */
class StatsActivity : Activity() {

    private lateinit var col: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG
        col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            val p = dp(this@StatsActivity, 16)
            setPadding(p, p, p, dp(this@StatsActivity, 32))
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            isFillViewport = true
            fitsSystemWindows = true
            addView(col)
        })
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        val c = this
        col.removeAllViews()
        val header = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(Ui.text(c, "الإحصائيات", 22f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(Ui.link(c, "رجوع") { finish() })
        col.addView(header)

        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val days = HourLog.days(Prefs(c).hourLog)
        val todayKey = HourLog.dayOf(now, zone).first
        val today = days.firstOrNull { it.day == todayKey }

        // ---- Today summary ----
        val sum = Ui.card(c, "خلاصة اليوم")
        if (today == null) {
            sum.addView(Ui.text(c, "لسا ما في إشي اليوم. افتح كيوتكس وبلّش.", 14f, Ui.MUTED))
        } else {
            val p = today.pct
            sum.addView(Ui.text(c, String.format(Locale.US, "%+.2f%%", p), 38f, color(p), bold = true))
            sum.addView(Ui.text(c, "${sign(today.end - today.start)} من ${money(today.start)} لـ ${money(today.end)}", 14f, Ui.MUTED))
            val grid = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(c, 12), 0, 0) }
            grid.addView(stat("الصفقات", today.trades.toString()), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(c, 4) })
            grid.addView(stat("الساعات", today.hours.size.toString()), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, 4); marginEnd = dp(c, 4) })
            col.addView(sum)
            sum.addView(grid)
            val grid2 = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(c, 8), 0, 0) }
            grid2.addView(stat("قفل ربح", today.profitLocks.toString(), Ui.GREEN), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(c, 4) })
            grid2.addView(stat("قفل خسارة", today.lossLocks.toString(), Ui.RED), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, 4) })
            sum.addView(grid2)
            val best = today.hours.maxByOrNull { it.pct }
            val worst = today.hours.minByOrNull { it.pct }
            if (best != null && worst != null && today.hours.size > 1) {
                sum.addView(Ui.text(c, String.format(Locale.US, "أحسن ساعة %02d:00 (%+.2f%%)، وأسوأ ساعة %02d:00 (%+.2f%%)", best.hour, best.pct, worst.hour, worst.pct), 13f, Ui.MUTED).apply {
                    setPadding(0, dp(c, 10), 0, 0)
                })
            }
        }
        if (sum.parent == null) col.addView(sum)

        // ---- Today hour by hour ----
        val hours = Ui.card(c, "اليوم ساعة بساعة")
        if (today == null) hours.addView(Ui.text(c, "لسا ما في ساعات.", 13f, Ui.MUTED))
        today?.hours?.reversed()?.forEach { h ->
            val mark = when (h.reason) {
                HourGuard.TP -> "  🔒 ربح"
                HourGuard.SL -> "  🔒 خسارة"
                else -> ""
            }
            hours.addView(row(
                String.format(Locale.US, "الساعة %02d:00", h.hour) + mark,
                "${money(h.start)} ← ${money(h.end)}  ·  صفقات ${h.trades}",
                h.pct,
            ))
        }
        col.addView(hours)

        // ---- Last days ----
        val pastCard = Ui.card(c, "الأيام الماضية")
        val past = days.filter { it.day != todayKey }.reversed()
        if (past.isEmpty()) pastCard.addView(Ui.text(c, "لسا ما في أيام قبل اليوم.", 13f, Ui.MUTED))
        for (d in past) {
            pastCard.addView(row(
                d.day,
                "${sign(d.end - d.start)}  ·  صفقات ${d.trades}  ·  قفل ربح ${d.profitLocks}  ·  قفل خسارة ${d.lossLocks}",
                d.pct,
            ))
        }
        col.addView(pastCard)
        col.addView(Ui.text(c, "ملاحظة: عدد الصفقات تقريبي، بيعدّ كل ضغطة شراء أو بيع شافها.", 12f, Ui.MUTED).apply {
            setPadding(0, dp(c, 12), 0, 0)
        })
    }

    private fun stat(title: String, value: String, color: Int = Ui.TEXT) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Ui.rounded(this@StatsActivity, Ui.FIELD, 8, Ui.STROKE)
        val p = dp(this@StatsActivity, 10)
        setPadding(p, p, p, p)
        addView(Ui.text(this@StatsActivity, title, 12f, Ui.MUTED))
        addView(Ui.text(this@StatsActivity, value, 20f, color, bold = true))
    }

    private fun row(title: String, sub: String, p: Double) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(this@StatsActivity, 6), 0, dp(this@StatsActivity, 6))
        val texts = LinearLayout(this@StatsActivity).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(Ui.text(this@StatsActivity, title, 15f))
        texts.addView(Ui.text(this@StatsActivity, sub, 12f, Ui.MUTED))
        addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        addView(Ui.text(this@StatsActivity, String.format(Locale.US, "%+.2f%%", p), 16f, color(p), bold = true))
    }

    private fun color(p: Double) = if (p > 0) Ui.GREEN else if (p < 0) Ui.RED else Ui.TEXT

    private fun sign(v: Double) = (if (v > 0) "+" else if (v < 0) "-" else "") + money(kotlin.math.abs(v))
}
