package com.tradeguard.app

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import com.tradeguard.app.core.Prefs
import com.tradeguard.app.guard.TradeLog
import com.tradeguard.app.ui.L
import com.tradeguard.app.ui.Tokens
import com.tradeguard.app.ui.Ui
import com.tradeguard.app.ui.Ui.dp
import com.tradeguard.app.watcher.ScreenWatcherService.Companion.money
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/** Home: today's numbers, and a performance line (closed trades' profit added up) for Day / Week / Month. */
class HomeStats(private val c: Context) {

    val view = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    private var range = 0          // 0 day, 1 week, 2 month
    private var shown = "\u0000"

    fun refresh() {
        val log = Prefs(c).tradeLog
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val key = "$log#$today#$range"
        if (key == shown) return
        shown = key
        view.removeAllViews()
        val all = TradeLog.parse(log)
        fun day(t: TradeLog.Trade) = Instant.ofEpochMilli(t.openMs).atZone(zone).toLocalDate()
        fun closed(t: TradeLog.Trade) = t.status == "win" || t.status == "loss" || t.status == "even"

        // ---- Today ----
        val todays = all.filter { day(it) == today }
        val done = todays.filter { closed(it) }
        val wins = done.count { it.status == "win" }
        val losses = done.count { it.status == "loss" }
        val net = done.sumOf { it.profit }
        val card = Ui.card(c, L.t("اليوم", "Today"))
        card.addView(pairRow(
            stat(L.t("صافي الربح", "Net profit"), sign(net), color(net)),
            stat(L.t("نسبة الفوز", "Win rate"), if (done.isEmpty()) "—" else "${wins * 100 / done.size}%"),
        ))
        card.addView(pairRow(
            stat(L.t("الصفقات", "Trades"), done.size.toString() + if (todays.size > done.size) L.t(" (+${todays.size - done.size} مش محسوبة)", " (+${todays.size - done.size} not counted)") else ""),
            stat(L.t("ربح / خسارة", "Won / Lost"), "$wins / $losses"),
        ).apply { setPadding(0, dp(c, Tokens.SPACE_2), 0, 0) })
        view.addView(card)

        // ---- Performance ----
        val perf = Ui.card(c, L.t("أداء التداول", "Trading performance"))
        perf.addView(Ui.segment(c, listOf(L.t("يوم", "Day"), L.t("أسبوع", "Week"), L.t("شهر", "Month")), range) { i ->
            range = i; refresh()
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(c, Tokens.SPACE_3) })
        val from = when (range) { 0 -> today; 1 -> today.minusDays(6); else -> today.minusDays(29) }
        val inRange = all.filter { closed(it) && !day(it).isBefore(from) }.sortedBy { it.openMs }
        if (inRange.isEmpty()) {
            perf.addView(Ui.text(c, L.t("ما في صفقات مسكّرة بهالفترة.", "No closed trades in this period."), Ui.T.BODY_SM, Ui.MUTED))
        } else {
            val start = from.atStartOfDay(zone).toInstant().toEpochMilli()
            var sum = 0.0
            val pts = ArrayList<Pair<Long, Double>>()
            pts.add(minOf(start, inRange.first().openMs) to 0.0)
            for (t in inRange) { sum += t.profit; pts.add(t.openMs to sum) }
            val big = Ui.text(c, sign(sum), Ui.T.TITLE_MD, color(sum), bold = true)
            perf.addView(big)
            val w = inRange.count { it.status == "win" }
            perf.addView(Ui.text(c, L.t("صفقات ${inRange.size}  ·  فوز ${w * 100 / inRange.size}%", "${inRange.size} trades  ·  ${w * 100 / inRange.size}% won"), Ui.T.CAPTION, Ui.MUTED).apply {
                setPadding(0, 0, 0, dp(c, Tokens.SPACE_2))
            })
            perf.addView(LineChart(c, pts), LinearLayout.LayoutParams(-1, dp(c, 150)))
            if (range > 0) {
                // Day by day: best and worst day of the period.
                val byDay = inRange.groupBy { day(it) }.mapValues { e -> e.value.sumOf { it.profit } }
                val best = byDay.maxByOrNull { it.value }; val worst = byDay.minByOrNull { it.value }
                if (best != null && worst != null && byDay.size > 1) perf.addView(Ui.text(c,
                    L.t("أحسن يوم ${best.key} ${sign(best.value)}  ·  أضعف يوم ${worst.key} ${sign(worst.value)}", "Best day ${best.key} ${sign(best.value)}  ·  Worst ${worst.key} ${sign(worst.value)}"),
                    Ui.T.CAPTION, Ui.MUTED).apply { setPadding(0, dp(c, Tokens.SPACE_2), 0, 0) })
            }
        }
        view.addView(perf)
    }

    private fun pairRow(a: View, b: View) = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(a, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(c, Tokens.SPACE_1) })
        addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(c, Tokens.SPACE_1) })
    }

    private fun stat(title: String, value: String, color: Int = Ui.TEXT) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        background = Ui.rounded(c, Ui.FIELD, Tokens.RADIUS_LG)
        val p = dp(c, Tokens.SPACE_3)
        setPadding(p, p, p, p)
        addView(Ui.label(c, title))
        addView(Ui.text(c, value, Ui.T.TITLE_MD, color, bold = true))
    }

    private fun color(v: Double) = if (v > 0.004) Ui.GREEN else if (v < -0.004) Ui.RED else Ui.TEXT
    private fun sign(v: Double) = (if (v > 0.004) "+" else if (v < -0.004) "-" else "") + money(abs(v))
}
