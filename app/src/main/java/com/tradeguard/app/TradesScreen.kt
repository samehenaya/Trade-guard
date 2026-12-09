package com.tradeguard.app

import android.content.Context
import android.view.Gravity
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
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** Trades screen: today's summary and a card for every recorded trade (newest first). */
class TradesScreen(private val c: Context, ledger0: String = Prefs.LIVE) {

    /** Which account to show; changing it redraws. */
    var ledger: String = ledger0
        set(v) { if (field != v) { field = v; shown = "\u0000" } }

    val view = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    private var shown = "\u0000"
    private var filter = 0       // 0 all, 1 won, 2 lost

    private val timeFmt = DateTimeFormatter.ofPattern("h:mm:ss a", Locale.ENGLISH)

    fun refresh() {
        val log = Prefs(c, ledger).tradeLog
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val key = log + "#" + today + "#" + filter
        if (key == shown) return
        shown = key
        view.removeAllViews()

        val all = TradeLog.parse(log).reversed()
        val todays = all.filter { Instant.ofEpochMilli(it.openMs).atZone(zone).toLocalDate() == today }
        val done = todays.filter { it.status == "win" || it.status == "loss" || it.status == "even" }
        val wins = done.count { it.status == "win" }
        val losses = done.count { it.status == "loss" }
        val net = done.sumOf { it.profit }

        // ---- Summary ----
        val sum = Ui.card(c, L.t("صفقات اليوم", "Today's trades"))
        sum.addView(Ui.label(c, L.t("صافي الربح من الصفقات المسكّرة", "Net result of closed trades")))
        sum.addView(Ui.text(c, sign(net), Ui.T.NUM_LG, color(net), bold = true).apply { setPadding(0, dp(c, Tokens.SPACE_1), 0, dp(c, Tokens.SPACE_4)) })
        val (strip, vals) = Ui.statStrip(c, listOf(L.t("الصفقات", "Trades"), L.t("نسبة الفوز", "Win rate"), L.t("رابحة", "Won"), L.t("خاسرة", "Lost")))
        vals[0].text = todays.size.toString()
        vals[1].text = if (done.isEmpty()) "—" else "${wins * 100 / done.size}%"
        vals[2].text = wins.toString(); vals[2].setTextColor(Ui.GREEN)
        vals[3].text = losses.toString(); vals[3].setTextColor(Ui.RED)
        sum.addView(strip)
        val evens = done.count { it.status == "even" }
        val other = todays.size - wins - losses
        if (other > 0) {
            val open = todays.count { it.status == "open" }
            val unknown = todays.count { it.status == "unknown" }
            val parts = listOfNotNull(
                if (open > 0) L.t("$open مفتوحة", "$open open") else null,
                if (unknown > 0) L.t("$unknown مش معروفة", "$unknown unknown") else null,
                if (evens > 0) L.t("$evens تعادل", "$evens even") else null,
            )
            sum.addView(Ui.label(c, L.t("والباقي: ", "Others: ") + parts.joinToString("، ")).apply {
                setPadding(0, dp(c, Tokens.SPACE_3), 0, 0)
            })
        }
        view.addView(sum)

        // ---- List (newest first), with a filter ----
        val table = Ui.card(c, L.t("كل الصفقات", "All trades"))
        table.addView(Ui.segment(c, listOf(L.t("الكل", "All"), L.t("رابحة", "Won"), L.t("خاسرة", "Lost")), filter) { i ->
            filter = i; shown = "\u0000"; refresh()
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(c, Tokens.SPACE_2) })
        val list = when (filter) { 1 -> all.filter { it.status == "win" }; 2 -> all.filter { it.status == "loss" }; else -> all }
        if (list.isEmpty()) {
            val empty = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(c, Tokens.SPACE_6), 0, dp(c, Tokens.SPACE_6))
            }
            empty.addView(Ui.iconBadge(c, R.drawable.ic_list, Ui.MUTED, Ui.FIELD))
            empty.addView(Ui.para(c, if (all.isEmpty()) L.t("لسا ما في صفقات. أول ما تضغط شراء أو بيع بكيوتكس بتنسجّل هون.", "No trades yet. Each Buy/Sell press on Quotex is recorded here.")
                else L.t("ما في صفقات بهالفلتر.", "No trades for this filter.")).apply {
                gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, dp(c, Tokens.SPACE_3), 0, 0)
            })
            table.addView(empty)
        } else {
            val byDay = all.groupBy { Instant.ofEpochMilli(it.openMs).atZone(zone).toLocalDate() }
            var lastDay: LocalDate? = null
            for (t in list.take(200)) {
                val z = Instant.ofEpochMilli(t.openMs).atZone(zone)
                if (z.toLocalDate() != lastDay) {
                    lastDay = z.toLocalDate()
                    val dayNet = byDay[lastDay].orEmpty().filter { it.status == "win" || it.status == "loss" || it.status == "even" }.sumOf { it.profit }
                    val head = LinearLayout(c).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(c, Tokens.SPACE_4), 0, dp(c, Tokens.SPACE_2))
                    }
                    head.addView(Ui.text(c, if (lastDay == today) L.t("اليوم", "Today") else lastDay.toString(), Ui.T.CAPTION, Ui.MUTED, weight = 600), LinearLayout.LayoutParams(0, -2, 1f))
                    head.addView(Ui.text(c, sign(dayNet), Ui.T.CAPTION, color(dayNet), weight = 600))
                    table.addView(head)
                } else table.addView(Ui.divider(c))
                table.addView(tradeRow(t, z.format(timeFmt).let { if (L.ar) it.replace("AM", "ص").replace("PM", "م") else it }))
            }
        }
        view.addView(table)
        view.addView(Ui.para(c, L.t(
            "النتيجة = الرصيد بعد ما تسكّر الصفقة ناقص الرصيد قبلها.",
            "Result = balance after the trade closed minus balance before it.",
        ), Ui.TEXT3, Ui.T.CAPTION).apply { setPadding(dp(c, Tokens.SPACE_1), dp(c, Tokens.SPACE_3), dp(c, Tokens.SPACE_1), 0) })
    }

    /** One trade row: side badge, pair and details, result on the end. */
    private fun tradeRow(t: TradeLog.Trade, time: String) = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(c, Tokens.ROW_H_PHONE)
        setPadding(0, dp(c, Tokens.SPACE_2), 0, dp(c, Tokens.SPACE_2))
        val buy = t.dir == "BUY"; val sell = t.dir == "SELL"
        addView(Ui.iconBadge(c, if (sell) R.drawable.ic_trend_down else R.drawable.ic_trend_up,
            if (buy) Ui.GREEN else if (sell) Ui.RED else Ui.MUTED, if (buy) Ui.UP_SOFT else if (sell) Ui.DOWN_SOFT else Ui.FIELD, Tokens.SPACE_8 + Tokens.SPACE_1))
        val mid = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(dp(c, Tokens.SPACE_3), 0, dp(c, Tokens.SPACE_2), 0) }
        val top = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val otc = t.pair.uppercase().contains("OTC")
        top.addView(Ui.text(c, t.pair.replace("(OTC)", "").trim().ifEmpty { "?" }, Ui.T.BODY, weight = 600))
        val side = when (t.dir) { "BUY" -> L.t("شراء", "Buy"); "SELL" -> L.t("بيع", "Sell"); else -> "" }
        if (side.isNotEmpty()) top.addView(Ui.chip(c, side, if (buy) "up" else "down").apply {
            textSize = Ui.T.MICRO
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(c, Tokens.SPACE_2) })
        if (otc) top.addView(Ui.chip(c, "OTC", "primary").apply { textSize = Ui.T.MICRO }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(c, Tokens.SPACE_1) })
        mid.addView(top)
        val parts = listOfNotNull(time, dur(t.sec).takeIf { it != "—" }, if (t.stake > 0) money(t.stake) else null)
        mid.addView(Ui.text(c, parts.joinToString("  ·  "), Ui.T.CAPTION, Ui.MUTED).apply { setPadding(0, dp(c, Tokens.SPACE_1), 0, 0) })
        addView(mid, LinearLayout.LayoutParams(0, -2, 1f))
        val end = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
        val result = when (t.status) {
            "open" -> L.t("شغّالة", "Open")
            "unknown" -> L.t("مش معروفة", "Unknown")
            else -> sign(t.profit)
        }
        end.addView(Ui.text(c, result, Ui.T.NUM_MD, if (t.status == "win") Ui.GREEN else if (t.status == "loss") Ui.RED else Ui.MUTED, bold = true).apply { gravity = Gravity.END })
        if (t.payout > 0) end.addView(Ui.text(c, "${t.payout}%", Ui.T.CAPTION, Ui.MUTED).apply { gravity = Gravity.END; setPadding(0, dp(c, Tokens.SPACE_1), 0, 0) })
        addView(end)
    }

    private fun dur(s: Int) = when {
        s <= 0 -> "—"
        s % 3600 == 0 -> "${s / 3600}h"
        s % 60 == 0 -> "${s / 60}m"
        else -> "${s}s"
    }

    private fun color(v: Double) = if (v > 0.004) Ui.GREEN else if (v < -0.004) Ui.RED else Ui.TEXT

    private fun sign(v: Double) = (if (v > 0.004) "+" else if (v < -0.004) "-" else "") + money(abs(v))
}
