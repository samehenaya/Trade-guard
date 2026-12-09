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

/** Trades screen: today's summary and a table of every recorded trade (newest first). */
class TradesScreen(private val c: Context) {

    val view = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    private var shown = "\u0000"

    private val timeFmt = DateTimeFormatter.ofPattern("h:mm:ss a", Locale.ENGLISH)

    fun refresh() {
        val log = Prefs(c).tradeLog
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val key = log + "#" + today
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
        sum.addView(Ui.text(c, sign(net), Ui.T.DISPLAY, color(net), bold = true))
        sum.addView(Ui.text(c, L.t("صافي الربح من الصفقات المسكّرة", "Net result of closed trades"), Ui.T.BODY_SM, Ui.MUTED))
        sum.addView(pairRow(stat(L.t("الصفقات", "Trades"), todays.size.toString()),
            stat(L.t("نسبة الفوز", "Win rate"), if (done.isEmpty()) "—" else "${wins * 100 / done.size}%")).apply { setPadding(0, dp(c, Tokens.SPACE_3), 0, 0) })
        sum.addView(pairRow(stat(L.t("رابحة", "Won"), wins.toString(), Ui.GREEN),
            stat(L.t("خاسرة", "Lost"), losses.toString(), Ui.RED)).apply { setPadding(0, dp(c, Tokens.SPACE_2), 0, 0) })
        val evens = done.count { it.status == "even" }
        val other = todays.size - wins - losses
        if (other > 0) {
            val open = todays.count { it.status == "open" }
            val unknown = todays.count { it.status == "unknown" }
            val parts = listOfNotNull(
                if (open > 0) L.t("$open مفتوحة", "$open open") else null,
                if (unknown > 0) L.t("$unknown مش معروفة (صفقتين مع بعض)", "$unknown unknown (two at once)") else null,
                if (evens > 0) L.t("$evens تعادل", "$evens even") else null,
            )
            sum.addView(Ui.text(c, L.t("والباقي: ", "Others: ") + parts.joinToString("، "), Ui.T.CAPTION, Ui.MUTED).apply {
                setPadding(0, dp(c, Tokens.SPACE_3), 0, 0)
            })
        }
        view.addView(sum)

        // ---- Table ----
        val table = Ui.card(c, L.t("كل الصفقات", "All trades"))
        if (all.isEmpty()) {
            table.addView(Ui.text(c, L.t("لسا ما في صفقات. أول ما تضغط شراء أو بيع بكيوتكس بتنسجّل هون.", "No trades yet. Each Buy/Sell press on Quotex is recorded here."), Ui.T.BODY_SM, Ui.MUTED))
        } else {
            table.addView(row(
                listOf(L.t("الوقت", "Time"), L.t("الزوج", "Pair"), L.t("الاتجاه", "Side"), L.t("المدة", "Time"),
                    L.t("المبلغ", "Stake"), "%", L.t("النتيجة", "Result")),
                header = true,
            ))
            var lastDay: LocalDate? = null
            for (t in all.take(200)) {
                val z = Instant.ofEpochMilli(t.openMs).atZone(zone)
                if (z.toLocalDate() != lastDay) {
                    lastDay = z.toLocalDate()
                    table.addView(Ui.text(c, if (lastDay == today) L.t("اليوم", "Today") else lastDay.toString(), Ui.T.CAPTION, Ui.MUTED, bold = true).apply {
                        setPadding(0, dp(c, Tokens.SPACE_3), 0, dp(c, Tokens.SPACE_1))
                    })
                }
                val side = when (t.dir) { "BUY" -> L.t("شراء ▲", "Buy ▲"); "SELL" -> L.t("بيع ▼", "Sell ▼"); else -> "—" }
                val result = when (t.status) {
                    "open" -> L.t("شغّالة", "Open")
                    "unknown" -> "?"
                    else -> sign(t.profit)
                }
                val time = z.format(timeFmt).let { if (L.ar) it.replace("AM", "ص").replace("PM", "م") else it }
                table.addView(row(
                    listOf(time, t.pair.replace(" (OTC)", "\nOTC").replace("(OTC)", "\nOTC"), side, dur(t.sec),
                        if (t.stake > 0) money(t.stake) else "—", if (t.payout > 0) "${t.payout}%" else "—", result),
                    colors = mapOf(
                        2 to (if (t.dir == "BUY") Ui.GREEN else if (t.dir == "SELL") Ui.RED else Ui.MUTED),
                        6 to (if (t.status == "win") Ui.GREEN else if (t.status == "loss") Ui.RED else Ui.MUTED),
                    ),
                ))
            }
        }
        view.addView(table)
        view.addView(Ui.text(c, L.t(
            "النتيجة = الرصيد بعد ما تسكّر الصفقة ناقص الرصيد قبلها. إذا فتحت صفقتين مع بعض، بتطلع \"?\".",
            "Result = balance after the trade closed minus balance before it. Two trades at once show \"?\".",
        ), 12f, Ui.MUTED).apply { setPadding(dp(c, Tokens.SPACE_1), dp(c, Tokens.SPACE_3), dp(c, Tokens.SPACE_1), 0) })
    }

    private val weights = floatArrayOf(1.25f, 1.3f, 1.0f, 0.8f, 0.9f, 0.7f, 1.05f)

    private fun row(cells: List<String>, header: Boolean = false, colors: Map<Int, Int> = emptyMap()) = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(c, Tokens.SPACE_2), 0, dp(c, Tokens.SPACE_2))
        if (header) background = Ui.rounded(c, Ui.FIELD, Tokens.RADIUS_SM)
        cells.forEachIndexed { i, s ->
            addView(Ui.text(c, s, if (header) Ui.T.MICRO else Ui.T.CAPTION, colors[i] ?: if (header) Ui.MUTED else Ui.TEXT, weight = if (header) 500 else if (i == 6) 600 else 400).apply {
                // Amounts line up on the end edge; words stay at the start.
                gravity = if (i >= 3) Gravity.END else Gravity.START
                setPadding(dp(c, Tokens.SPACE_1), 0, dp(c, Tokens.SPACE_1), 0)
            }, LinearLayout.LayoutParams(0, -2, weights[i]))
        }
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

    private fun dur(s: Int) = when {
        s <= 0 -> "—"
        s % 3600 == 0 -> "${s / 3600}h"
        s % 60 == 0 -> "${s / 60}m"
        else -> "${s}s"
    }

    private fun color(v: Double) = if (v > 0.004) Ui.GREEN else if (v < -0.004) Ui.RED else Ui.TEXT

    private fun sign(v: Double) = (if (v > 0.004) "+" else if (v < -0.004) "-" else "") + money(abs(v))
}
