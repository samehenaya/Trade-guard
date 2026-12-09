package com.tradeguard.app

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.tradeguard.app.core.Prefs
import com.tradeguard.app.guard.HourGuard
import com.tradeguard.app.guard.HourLog
import com.tradeguard.app.ui.L
import com.tradeguard.app.ui.Tokens
import com.tradeguard.app.ui.Ui
import com.tradeguard.app.ui.Ui.dp
import com.tradeguard.app.watcher.ScreenWatcherService.Companion.money
import java.time.ZoneId
import java.util.Locale

/** Statistics screen: win rate per pair and previous days (today is on Home). Read-only. */
class StatsScreen(private val c: Context, ledger0: String = Prefs.LIVE) {

    /** Which account to show; changing it redraws. */
    var ledger: String = ledger0
        set(v) { if (field != v) { field = v; shown = "\u0000" } }

    val view = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    private val col get() = view
    private var shown = "\u0000"

    /** Rebuilds only when the record changed. */
    fun refresh() {
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val prefs = Prefs(c, ledger)
        val log = prefs.hourLog
        val key = log + "#" + HourLog.dayOf(now, zone).first + "#" + prefs.balancePoints.length + "#" + prefs.tradeLog.length
        if (key == shown) return
        shown = key
        col.removeAllViews()
        val days = HourLog.days(log)
        val todayKey = HourLog.dayOf(now, zone).first

        // ---- All time ----
        val all = com.tradeguard.app.guard.TradeLog.parse(prefs.tradeLog)
        val done = all.filter { it.status == "win" || it.status == "loss" }
        val total = Ui.card(c, L.t("من الأول لهلأ", "All time"))
        val allNet = done.sumOf { it.profit }
        total.addView(Ui.label(c, L.t("صافي كل الصفقات المسكّرة", "Net of all closed trades")))
        total.addView(Ui.text(c, sign(allNet), Ui.T.NUM_LG, color(allNet), bold = true).apply { setPadding(0, dp(c, Tokens.SPACE_1), 0, dp(c, Tokens.SPACE_4)) })
        val (strip, vals) = Ui.statStrip(c, listOf(L.t("الصفقات", "Trades"), L.t("نسبة الفوز", "Win rate"), L.t("أيام", "Days")))
        val allWins = done.count { it.status == "win" }
        vals[0].text = done.size.toString()
        vals[1].text = if (done.isEmpty()) "—" else "${allWins * 100 / done.size}%"
        vals[2].text = days.size.toString()
        total.addView(strip)
        col.addView(total)

        // ---- Win rate per pair ----
        val pairCard = Ui.card(c, L.t("نسبة الفوز لكل زوج", "Win rate per pair"))
        if (done.isEmpty()) pairCard.addView(Ui.text(c, L.t("لسا ما في صفقات مسكّرة.", "No closed trades yet."), Ui.T.BODY_SM, Ui.MUTED))
        var first = true
        done.groupBy { it.pair }.entries.sortedByDescending { it.value.size }.forEach { (pair, list) ->
            val w = list.count { it.status == "win" }
            val net = list.sumOf { it.profit }
            val rate = w * 100.0 / list.size
            val rc = if (rate >= 55) Ui.GREEN else if (rate < 45) Ui.RED else Ui.ORANGE
            if (!first) pairCard.addView(Ui.divider(c)); first = false
            pairCard.addView(row(
                pair.ifEmpty { "?" },
                L.t("ربح $w من ${list.size}  ·  ${sign(net)}", "won $w of ${list.size}  ·  ${sign(net)}"),
                rate, pctText = String.format(Locale.US, "%.0f%%", rate), colorOverride = rc,
                barPart = (rate / 100).toFloat(),
            ))
        }
        col.addView(pairCard)

        // ---- Last days ----
        val pastCard = Ui.card(c, L.t("الأيام الماضية", "Previous days"))
        val past = days.filter { it.day != todayKey }.reversed()
        if (past.isEmpty()) pastCard.addView(Ui.text(c, L.t("لسا ما في أيام قبل اليوم.", "No days before today yet."), Ui.T.BODY_SM, Ui.MUTED))
        first = true
        for (d in past) {
            if (!first) pastCard.addView(Ui.divider(c)); first = false
            pastCard.addView(row(
                d.day,
                L.t("${sign(d.end - d.start)}  ·  صفقات ${d.trades}", "${sign(d.end - d.start)}  ·  ${d.trades} trades") +
                    if (d.profitLocks + d.lossLocks > 0) L.t("  ·  أقفال ${d.profitLocks + d.lossLocks}", "  ·  ${d.profitLocks + d.lossLocks} locks") else "",
                d.pct,
            ))
        }
        col.addView(pastCard)
        col.addView(Ui.para(c, L.t("ملاحظة: عدد الصفقات تقريبي، بيعدّ كل ضغطة شراء أو بيع شافها.", "Note: the trade count is approximate; it counts every Buy/Sell press it saw."), Ui.TEXT3, Ui.T.CAPTION).apply {
            setPadding(dp(c, Tokens.SPACE_1), dp(c, Tokens.SPACE_3), dp(c, Tokens.SPACE_1), 0)
        })
    }

    private fun row(title: String, sub: String, p: Double, pctText: String? = null, colorOverride: Int? = null, barPart: Float? = null) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        minimumHeight = dp(c, Tokens.ROW_H_PHONE)
        setPadding(0, dp(c, Tokens.SPACE_3), 0, dp(c, Tokens.SPACE_3))
        val line = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val texts = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(Ui.text(c, title, Ui.T.BODY, weight = 600))
        texts.addView(Ui.text(c, sub, Ui.T.CAPTION, Ui.MUTED).apply { setPadding(0, dp(c, Tokens.SPACE_1), 0, 0) })
        line.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        val col = colorOverride ?: color(p)
        line.addView(Ui.text(c, pctText ?: String.format(Locale.US, "%+.2f%%", p), Ui.T.NUM_MD, col, bold = true))
        addView(line)
        if (barPart != null) addView(Ui.bar(c, barPart, col).apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(c, Tokens.SPACE_2) })
    }

    private fun color(p: Double) = if (p > 0) Ui.GREEN else if (p < 0) Ui.RED else Ui.TEXT

    private fun sign(v: Double) = (if (v > 0) "+" else if (v < 0) "-" else "") + money(kotlin.math.abs(v))
}

/** Simple line of the balance through the day. Green if above the first point, red if below. */
class LineChart(c: Context, private val pts: List<Pair<Long, Double>>) : View(c) {
    private val line = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = 2.5f * c.resources.displayMetrics.density
        strokeJoin = android.graphics.Paint.Join.ROUND
    }
    private val base = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = 1f * c.resources.displayMetrics.density
        color = Ui.STROKE
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(8f, 8f), 0f)
    }

    init { layoutDirection = LAYOUT_DIRECTION_LTR }

    override fun onDraw(canvas: android.graphics.Canvas) {
        if (pts.size < 2) return
        val pad = 6f * resources.displayMetrics.density
        val w = width - 2 * pad; val h = height - 2 * pad
        val t0 = pts.first().first; val t1 = maxOf(pts.last().first, t0 + 1)
        var lo = pts.minOf { it.second }; var hi = pts.maxOf { it.second }
        if (hi - lo < 0.01) { lo -= 1; hi += 1 }
        fun x(t: Long) = pad + w * (t - t0) / (t1 - t0).toFloat()
        fun y(v: Double) = pad + h * (1f - ((v - lo) / (hi - lo)).toFloat())
        val start = pts.first().second
        canvas.drawLine(pad, y(start), pad + w, y(start), base)
        line.color = if (pts.last().second >= start) Ui.GREEN else Ui.RED
        val path = android.graphics.Path()
        pts.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(p.first), y(p.second)) else path.lineTo(x(p.first), y(p.second)) }
        canvas.drawPath(path, line)
    }
}
