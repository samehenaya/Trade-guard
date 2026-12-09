package com.tradeguard.app

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import com.tradeguard.app.core.Prefs
import com.tradeguard.app.guard.TradeLog
import com.tradeguard.app.ui.L
import com.tradeguard.app.ui.PerfChart
import com.tradeguard.app.ui.Tokens
import com.tradeguard.app.ui.Ui
import com.tradeguard.app.ui.Ui.dp
import com.tradeguard.app.watcher.ScreenWatcherService.Companion.money
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * Home: today's numbers and the performance chart.
 *  Day   = running profit trade by trade (line, a dot per trade).
 *  Week  = one bar per day for the last 7 days.
 *  Month = one bar per day for the last 30 days.
 * Only how things look changed here; the numbers come from the same trade log as before.
 */
class HomeStats(private val c: Context, ledger0: String = Prefs.LIVE) {

    /** Which account to show; changing it redraws. */
    var ledger: String = ledger0
        set(v) { if (field != v) { field = v; shown = "\u0000" } }

    val view = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    private var range = 0          // 0 day, 1 week, 2 month
    private var shown = "\u0000"
    private val dayFmt = DateTimeFormatter.ofPattern("d/M", Locale.ENGLISH)

    fun refresh() {
        val log = Prefs(c, ledger).tradeLog
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val key = "$log#$today#$range#${L.ar}"
        if (key == shown) return
        shown = key
        view.removeAllViews()
        val all = TradeLog.parse(log)
        fun day(t: TradeLog.Trade) = Instant.ofEpochMilli(t.openMs).atZone(zone).toLocalDate()
        fun closed(t: TradeLog.Trade) = t.status == "win" || t.status == "loss" || t.status == "even"

        // ---- Today: one big number, then a strip of three ----
        val todays = all.filter { day(it) == today }
        val done = todays.filter { closed(it) }
        val wins = done.count { it.status == "win" }
        val losses = done.count { it.status == "loss" }
        val net = done.sumOf { it.profit }
        val card = Ui.card(c, L.t("اليوم", "Today"))
        val head = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Ui.iconBadge(c, if (net < -0.004) R.drawable.ic_trend_down else R.drawable.ic_trend_up,
            color(net).let { if (it == Ui.TEXT) Ui.MUTED else it }, soft(net)))
        val headText = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(dp(c, Tokens.SPACE_3), 0, 0, 0) }
        headText.addView(Ui.label(c, L.t("صافي ربح اليوم", "Today's net profit")))
        headText.addView(Ui.text(c, sign(net), Ui.T.NUM_LG, color(net), bold = true))
        head.addView(headText, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(head)
        val (strip, vals) = Ui.statStrip(c, listOf(L.t("الصفقات", "Trades"), L.t("نسبة الفوز", "Win rate"), L.t("ربح / خسارة", "Won / Lost")))
        vals[0].text = done.size.toString()
        vals[1].text = if (done.isEmpty()) "—" else "${wins * 100 / done.size}%"
        vals[2].text = "$wins / $losses"
        card.addView(Ui.divider(c).apply { (layoutParams as LinearLayout.LayoutParams).setMargins(0, dp(c, Tokens.SPACE_4), 0, dp(c, Tokens.SPACE_4)) })
        card.addView(strip)
        if (done.isNotEmpty()) {
            card.addView(Ui.bar(c, wins.toFloat() / done.size, Ui.GREEN).apply {
                (layoutParams as LinearLayout.LayoutParams).topMargin = dp(c, Tokens.SPACE_3)
                background = Ui.rounded(c, if (losses > 0) Ui.RED else Ui.FIELD, Tokens.RADIUS_PILL)
            })
        }
        val pending = todays.size - done.size
        if (pending > 0) card.addView(Ui.label(c, L.t("$pending صفقة مفتوحة أو مش معروفة، مش محسوبة", "$pending open or unknown, not counted")).apply {
            setPadding(0, dp(c, Tokens.SPACE_2), 0, 0)
        })
        view.addView(card)

        // ---- Performance ----
        val perf = Ui.card(c, L.t("أداء التداول", "Trading performance"))
        perf.addView(Ui.segment(c, listOf(L.t("يوم", "Day"), L.t("أسبوع", "Week"), L.t("شهر", "Month")), range) { i ->
            range = i; refresh()
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(c, Tokens.SPACE_4) })
        val from = when (range) { 0 -> today; 1 -> today.minusDays(6); else -> today.minusDays(29) }
        val inRange = all.filter { closed(it) && !day(it).isBefore(from) }.sortedBy { it.openMs }
        if (inRange.isEmpty()) {
            val empty = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(c, Tokens.SPACE_6), 0, dp(c, Tokens.SPACE_6))
            }
            empty.addView(Ui.iconBadge(c, R.drawable.ic_stats, Ui.MUTED, Ui.FIELD))
            empty.addView(Ui.text(c, L.t("ما في صفقات مسكّرة بهالفترة", "No closed trades in this period"), Ui.T.BODY_SM, Ui.MUTED).apply {
                gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, dp(c, Tokens.SPACE_3), 0, 0)
            })
            perf.addView(empty)
        } else {
            val sum = inRange.sumOf { it.profit }
            val w = inRange.count { it.status == "win" }
            perf.addView(Ui.text(c, sign(sum), Ui.T.NUM_LG, color(sum), bold = true))
            perf.addView(Ui.label(c, L.t("${inRange.size} صفقة  ·  فوز ${w * 100 / inRange.size}%", "${inRange.size} trades  ·  ${w * 100 / inRange.size}% won")).apply {
                setPadding(0, dp(c, Tokens.SPACE_1), 0, dp(c, Tokens.SPACE_3))
            })
            val chart = PerfChart(c)
            var bestRow: LinearLayout? = null
            if (range == 0) {
                val pts = ArrayList<PerfChart.Point>()
                val start = from.atStartOfDay(zone).toInstant().toEpochMilli()
                pts.add(PerfChart.Point(minOf(start, inRange.first().openMs), 0.0, L.clock(minOf(start, inRange.first().openMs))))
                var run = 0.0
                for (t in inRange) {
                    run += t.profit
                    pts.add(PerfChart.Point(t.openMs, run, "${L.clock(t.openMs)} · ${t.pair}", t.status == "win"))
                }
                chart.setData(pts, false) { sign(it) }
            } else {
                val byDay = inRange.groupBy { day(it) }.mapValues { e -> e.value.sumOf { it.profit } }
                val days = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }.toList()
                val pts = days.map { d -> PerfChart.Point(d.toEpochDay(), byDay[d] ?: 0.0, d.format(dayFmt)) }
                chart.setData(pts, true) { sign(it) }
                val best = byDay.maxByOrNull { it.value }; val worst = byDay.minByOrNull { it.value }
                if (best != null && worst != null && byDay.size > 1) {
                    val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
                    row.addView(miniStat(L.t("أحسن يوم", "Best day"), "${best.key.format(dayFmt)}  ${sign(best.value)}", color(best.value)), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(c, Tokens.SPACE_1) })
                    row.addView(miniStat(L.t("أضعف يوم", "Worst day"), "${worst.key.format(dayFmt)}  ${sign(worst.value)}", color(worst.value)), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, Tokens.SPACE_1) })
                    bestRow = row
                }
            }
            perf.addView(chart, LinearLayout.LayoutParams(-1, dp(c, Tokens.CHART_H)))
            perf.addView(Ui.label(c, L.t("المس الشارت واسحب إصبعك لتشوف كل قيمة", "Touch and drag on the chart to read each value"), Ui.TEXT3).apply {
                gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, dp(c, Tokens.SPACE_2), 0, 0)
            })
            bestRow?.let { perf.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(c, Tokens.SPACE_3) }) }
        }
        view.addView(perf)
    }

    private fun miniStat(title: String, value: String, color: Int) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        background = Ui.rounded(c, Ui.FIELD, Tokens.RADIUS_MD)
        val p = dp(c, Tokens.SPACE_3)
        setPadding(p, p, p, p)
        addView(Ui.label(c, title))
        addView(Ui.text(c, value, Ui.T.NUM_SM, color, bold = true).apply { setPadding(0, dp(c, Tokens.SPACE_1), 0, 0) })
    }

    private fun soft(v: Double) = if (v > 0.004) Ui.UP_SOFT else if (v < -0.004) Ui.DOWN_SOFT else Ui.FIELD
    private fun color(v: Double) = if (v > 0.004) Ui.GREEN else if (v < -0.004) Ui.RED else Ui.TEXT
    private fun sign(v: Double) = (if (v > 0.004) "+" else if (v < -0.004) "-" else "") + money(abs(v))
}
