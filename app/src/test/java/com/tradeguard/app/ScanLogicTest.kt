package com.tradeguard.app

import com.tradeguard.app.scan.BurstRule
import com.tradeguard.app.scan.CandleReader
import com.tradeguard.app.scan.PairList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.GZIPInputStream

class ScanLogicTest {

    private fun chart(name: String): Pair<List<CandleReader.Candle>, Int> {
        // Gzipped binary PPM (P6): no image library needed in the Android unit-test classpath.
        val bytes = GZIPInputStream(javaClass.getResourceAsStream("/charts/$name.ppm.gz")!!).readBytes()
        var pos = 0
        fun token(): String {
            while (bytes[pos].toInt().toChar().isWhitespace()) pos++
            val st = pos
            while (!bytes[pos].toInt().toChar().isWhitespace()) pos++
            return String(bytes, st, pos - st)
        }
        check(token() == "P6")
        val w = token().toInt(); val h = token().toInt(); token(); pos++
        val px = IntArray(w * h) { i ->
            val o = pos + i * 3
            (0xFF shl 24) or ((bytes[o].toInt() and 0xFF) shl 16) or ((bytes[o + 1].toInt() and 0xFF) shl 8) or (bytes[o + 2].toInt() and 0xFF)
        }
        val region = CandleReader.Region(0, 0, (w * 0.86).toInt(), h)
        return CandleReader.read(px, w, region) to region.height
    }

    @Test fun colours() {
        assertEquals(CandleReader.GREEN, CandleReader.classify(0xFF14B25E.toInt()))
        assertEquals(CandleReader.RED, CandleReader.classify(0xFFE8483A.toInt()))
        assertEquals(CandleReader.NONE, CandleReader.classify(0xFF1D2030.toInt()))   // background
        assertEquals(CandleReader.NONE, CandleReader.classify(0xFF3B8BF6.toInt()))   // blue price tag
        assertEquals(CandleReader.NONE, CandleReader.classify(0xFF3A3328.toInt()))   // Bollinger fill
    }

    @Test fun oneMinuteBurstFromSamehIsFound() {
        val (c, h) = chart("m1_burst_up")
        assertTrue("candles ${c.size}", c.size in 35..60)
        val r = BurstRule.judge(c, h, BurstRule.Settings())
        assertTrue(r.why, r.ok)
        assertTrue(r.up)
    }

    @Test fun smallFiveSecondCandlesAreNotABurst() {
        val (c, h) = chart("s5_small")
        assertTrue("candles ${c.size}", c.size > 30)
        assertFalse(BurstRule.judge(c, h, BurstRule.Settings()).ok)
    }

    private fun candle(x: Int, color: Int, body: Int, wick: Int = 0) =
        CandleReader.Candle(x, x + 8, color, 500 - body, 499, wick, 0)

    @Test fun ruleOnSyntheticCandles() {
        val base = (0 until 15).map { candle(it * 14, if (it % 2 == 0) CandleReader.GREEN else CandleReader.RED, 20) }
        val burst = base + (15 until 18).map { candle(it * 14, CandleReader.RED, 60) }
        val r = BurstRule.judge(burst, 1000, BurstRule.Settings())
        assertTrue(r.why, r.ok); assertFalse(r.up); assertEquals(3, r.streak)
        // Long wicks fail.
        val wicky = base + (15 until 18).map { candle(it * 14, CandleReader.RED, 60, wick = 50) }
        assertFalse(BurstRule.judge(wicky, 1000, BurstRule.Settings()).ok)
        // Too late: 10 in a row.
        val late = base + (15 until 25).map { candle(it * 14, CandleReader.RED, 60) }
        assertFalse(BurstRule.judge(late, 1000, BurstRule.Settings()).ok)
        // Only 2 in a row.
        assertFalse(BurstRule.judge(base + (15 until 17).map { candle(it * 14, CandleReader.RED, 60) }, 1000, BurstRule.Settings()).ok)
    }

    @Test fun simpleModeIsThreeSoldiers() {
        val simple = BurstRule.Settings(simple = true)
        val base = (0 until 10).map { candle(it * 14, if (it % 2 == 0) CandleReader.GREEN else CandleReader.RED, 20) }
        // 3 small green in a row pass in simple mode (size and wicks ignored).
        val three = base + (10 until 13).map { candle(it * 14, CandleReader.GREEN, 5, wick = 30) }
        assertTrue(BurstRule.judge(three, 1000, simple).ok)
        assertFalse(BurstRule.judge(three, 1000, BurstRule.Settings()).ok)
        assertFalse(BurstRule.judge(base + (10 until 12).map { candle(it * 14, CandleReader.GREEN, 50) }, 1000, simple).ok)
        // Sameh's 5 s screenshot ends in 4 greens: simple mode says yes (so the 1m timeframe matters).
        val (c, h) = chart("s5_small")
        assertTrue(BurstRule.judge(c, h, simple).ok)
    }

    @Test fun indicatorSpec() {
        val l = com.tradeguard.app.scan.IndicatorSpec.parse(com.tradeguard.app.scan.IndicatorSpec.DEFAULT)
        assertEquals(listOf("Bollinger Bands", "Stochastic Oscillator", "RSI"), l.map { it.name })
        assertEquals(3, com.tradeguard.app.scan.IndicatorSpec.labelMatches("Period", "Period"))
        assertEquals(3, com.tradeguard.app.scan.IndicatorSpec.labelMatches("%K Period", "K period"))
        assertEquals(2, com.tradeguard.app.scan.IndicatorSpec.labelMatches("Period K", "K period"))
        assertEquals(0, com.tradeguard.app.scan.IndicatorSpec.labelMatches("Deviation", "Period"))
        assertEquals(listOf("Period" to 20.0, "Deviation" to 2.0), l[0].params)
        assertEquals(listOf("Period" to 7.0), l[2].params)
        assertEquals(15, com.tradeguard.app.scan.IndicatorSpec.taps(5.0, 20.0, 1.0))
        assertEquals(-10, com.tradeguard.app.scan.IndicatorSpec.taps(3.0, 2.0, 0.1))
        assertEquals(listOf("Zig Zag"), com.tradeguard.app.scan.IndicatorSpec.parse("# note\n\nZig Zag").map { it.name })
    }

    @Test fun pairListRows() {
        fun it(t: String, l: Int, top: Int) = PairList.Item(t, l, top, l + 300, top + 50)
        // Quotex "Select trade pair" list (his screenshot): change % on the name line, payouts below.
        val items = listOf(
            it("Sort by: Name", 50, 500),
            it("USD/BRL (OTC)", 230, 610), it("+0.28%", 880, 610), it("Profit 1+ min", 135, 675), it("92%", 305, 675), it("5+ min", 395, 675), it("94%", 490, 675),
            it("NZD/JPY (OTC)", 230, 1070), it("-0.58%", 880, 1070), it("Profit 1+ min 91%   5+ min 91%", 135, 1135),
            it("EUR/JPY", 230, 1380), it("+0.2%", 880, 1380), it("Profit 1+ min", 135, 1440), it("89%", 305, 1440), it("85%", 490, 1440),
            it("USD/DZD (OTC)", 230, 1840), it("+0%", 880, 1840), it("Profit 1+ min", 135, 1900), it("85%", 305, 1900), it("86%", 490, 1900),
        )
        val rows = PairList.rows(items)
        assertEquals(listOf("USD/BRL (OTC)" to 92, "NZD/JPY (OTC)" to 91, "EUR/JPY" to 89, "USD/DZD (OTC)" to 85), rows.map { it.name to it.payout })
        assertEquals("NZD/JPY (OTC)", PairList.next(rows, 90, setOf(PairList.key("USD/BRL (OTC)")), PairList.ALL, "")?.name)
        assertEquals(null, PairList.next(rows, 90, setOf(PairList.key("USD/BRL (OTC)"), PairList.key("NZD/JPY (OTC)")), PairList.ALL, ""))
        assertEquals("EUR/JPY", PairList.next(rows, 85, setOf(PairList.key("USD/BRL (OTC)"), PairList.key("NZD/JPY (OTC)")), PairList.REAL, "")?.name)
        // Trade panel: payout on the same line.
        assertEquals(93, PairList.rows(listOf(it("USD/COP (OTC)", 140, 1720), it("93%", 380, 1720))).single().payout)
        // One node per row (content description with everything).
        val one = PairList.rows(listOf(
            it("NZD/USD (OTC) Profit 1+ min 93% 5+ min 93% -0.06%", 40, 600),
            it("EUR/JPY, Profit 1+ min 89%, 5+ min 85%, +0.18%", 40, 760),
        ))
        assertEquals(listOf("NZD/USD (OTC)" to 93, "EUR/JPY" to 89), one.map { it.name to it.payout })
        // Name and OTC split, payout below.
        val split = PairList.rows(listOf(it("NZD/CAD", 230, 600), it("(OTC)", 420, 600), it("Profit 1+ min", 135, 660), it("91%", 305, 660)))
        assertEquals(listOf("NZD/CAD" to 91), split.map { it.name to it.payout })
        assertTrue(PairList.isPairName("USD/ARS\u00a0(OTC)"))
        assertTrue(PairList.isPairName("USD\u2215ARS (OTC)"))
        // "95" and "%" split.
        val bare = PairList.rows(listOf(it("USD/ARS (OTC)", 230, 600), it("Profit 1+ min", 135, 660), it("95", 305, 660), it("%", 340, 660)))
        assertEquals(listOf("USD/ARS (OTC)" to 95), bare.map { it.name to it.payout })
        assertEquals(listOf(93), PairList.payouts("Profit 1+ min\u00a093%"))
        assertEquals(listOf(92, 94), PairList.payouts("Profit 1+ min 92%  5+ min 94%"))
        assertEquals(emptyList<Int>(), PairList.payouts("+0.28%"))
        assertEquals(emptyList<Int>(), PairList.payouts("+0%"))
    }
}
