package com.tradeguard.app

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.tradeguard.app.core.Prefs
import com.tradeguard.app.guard.HourGuard
import com.tradeguard.app.guard.HourLog
import com.tradeguard.app.ui.L
import com.tradeguard.app.ui.Ui
import com.tradeguard.app.ui.Ui.dp
import com.tradeguard.app.watcher.ScreenWatcherService.Companion.money
import java.time.ZoneId
import java.util.Locale

/** Statistics screen: summary of today, today hour by hour, and the last days. Read-only. */
class StatsScreen(private val c: Context) {

    val view = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    private val col get() = view
    private var shown = "\u0000"

    /** Rebuilds only when the record changed. */
    fun refresh() {
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val log = Prefs(c).hourLog
        val key = log + "#" + HourLog.dayOf(now, zone).first
        if (key == shown) return
        shown = key
        col.removeAllViews()
        val days = HourLog.days(log)
        val todayKey = HourLog.dayOf(now, zone).first
        val today = days.firstOrNull { it.day == todayKey }

        // ---- Today summary ----
        val sum = Ui.card(c, L.t("خلاصة اليوم", "Today's summary"))
        if (today == null) {
            sum.addView(Ui.text(c, L.t("لسا ما في إشي اليوم. افتح كيوتكس وبلّش.", "Nothing today yet. Open Quotex to start."), 14f, Ui.MUTED))
        } else {
            val p = today.pct
            sum.addView(Ui.text(c, String.format(Locale.US, "%+.2f%%", p), 38f, color(p), bold = true))
            sum.addView(Ui.text(c, L.t("${sign(today.end - today.start)} من ${money(today.start)} لـ ${money(today.end)}", "${sign(today.end - today.start)} from ${money(today.start)} to ${money(today.end)}"), 14f, Ui.MUTED))
            val grid = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(c, 12), 0, 0) }
            grid.addView(stat(L.t("الصفقات", "Trades"), today.trades.toString()), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(c, 4) })
            grid.addView(stat(L.t("الساعات", "Hours"), today.hours.size.toString()), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, 4); marginEnd = dp(c, 4) })
            col.addView(sum)
            sum.addView(grid)
            val grid2 = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(c, 8), 0, 0) }
            grid2.addView(stat(L.t("قفل ربح", "Profit locks"), today.profitLocks.toString(), Ui.GREEN), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(c, 4) })
            grid2.addView(stat(L.t("قفل خسارة", "Loss locks"), today.lossLocks.toString(), Ui.RED), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, 4) })
            sum.addView(grid2)
            val best = today.hours.maxByOrNull { it.pct }
            val worst = today.hours.minByOrNull { it.pct }
            if (best != null && worst != null && today.hours.size > 1) {
                val line = L.t("أحسن ساعة ", "Best hour ") + L.hour(best.hour) + String.format(Locale.US, " (%+.2f%%)", best.pct) +
                    L.t("، وأسوأ ساعة ", ", worst hour ") + L.hour(worst.hour) + String.format(Locale.US, " (%+.2f%%)", worst.pct)
                sum.addView(Ui.text(c, line, 13f, Ui.MUTED).apply {
                    setPadding(0, dp(c, 10), 0, 0)
                })
            }
        }
        if (sum.parent == null) col.addView(sum)

        // ---- Today hour by hour ----
        val hours = Ui.card(c, L.t("اليوم ساعة بساعة", "Today hour by hour"))
        if (today == null) hours.addView(Ui.text(c, L.t("لسا ما في ساعات.", "No hours yet."), 13f, Ui.MUTED))
        today?.hours?.reversed()?.forEach { h ->
            val mark = when (h.reason) {
                HourGuard.TP -> L.t("  ·  قفل ربح", "  ·  profit lock")
                HourGuard.SL -> L.t("  ·  قفل خسارة", "  ·  loss lock")
                else -> ""
            }
            hours.addView(row(
                L.t("الساعة ", "") + L.hour(h.hour) + mark,
                L.t("${money(h.start)} ← ${money(h.end)}  ·  صفقات ${h.trades}", "${money(h.start)} → ${money(h.end)}  ·  trades ${h.trades}"),
                h.pct,
            ))
        }
        col.addView(hours)

        // ---- Last days ----
        val pastCard = Ui.card(c, L.t("الأيام الماضية", "Previous days"))
        val past = days.filter { it.day != todayKey }.reversed()
        if (past.isEmpty()) pastCard.addView(Ui.text(c, L.t("لسا ما في أيام قبل اليوم.", "No days before today yet."), 13f, Ui.MUTED))
        for (d in past) {
            pastCard.addView(row(
                d.day,
                L.t("${sign(d.end - d.start)}  ·  صفقات ${d.trades}  ·  قفل ربح ${d.profitLocks}  ·  قفل خسارة ${d.lossLocks}", "${sign(d.end - d.start)}  ·  trades ${d.trades}  ·  profit locks ${d.profitLocks}  ·  loss locks ${d.lossLocks}"),
                d.pct,
            ))
        }
        col.addView(pastCard)
        col.addView(Ui.text(c, L.t("ملاحظة: عدد الصفقات تقريبي، بيعدّ كل ضغطة شراء أو بيع شافها.", "Note: the trade count is approximate; it counts every Buy/Sell press it saw."), 12f, Ui.MUTED).apply {
            setPadding(0, dp(c, 12), 0, 0)
        })
    }

    private fun stat(title: String, value: String, color: Int = Ui.TEXT) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        background = Ui.rounded(c, Ui.FIELD, 8, Ui.STROKE)
        val p = dp(c, 10)
        setPadding(p, p, p, p)
        addView(Ui.text(c, title, 12f, Ui.MUTED))
        addView(Ui.text(c, value, 20f, color, bold = true))
    }

    private fun row(title: String, sub: String, p: Double) = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(c, 6), 0, dp(c, 6))
        val texts = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(Ui.text(c, title, 15f))
        texts.addView(Ui.text(c, sub, 12f, Ui.MUTED))
        addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        addView(Ui.text(c, String.format(Locale.US, "%+.2f%%", p), 16f, color(p), bold = true))
    }

    private fun color(p: Double) = if (p > 0) Ui.GREEN else if (p < 0) Ui.RED else Ui.TEXT

    private fun sign(v: Double) = (if (v > 0) "+" else if (v < 0) "-" else "") + money(kotlin.math.abs(v))
}
