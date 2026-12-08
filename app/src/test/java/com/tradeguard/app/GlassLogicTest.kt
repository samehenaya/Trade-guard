package com.tradeguard.app

import com.tradeguard.app.guard.HourGuard
import com.tradeguard.app.guard.HourGuard.Event
import com.tradeguard.app.guard.TradeScreen
import com.tradeguard.app.guard.TradeScreen.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class GlassLogicTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private fun at(h: Int, m: Int, s: Int = 0) =
        ZonedDateTime.of(2026, 12, 8, h, m, s, 0, zone).toInstant().toEpochMilli()

    @Test fun hourBaselineAndTakeProfit() {
        var (s, e) = HourGuard.evaluate(HourGuard.State(), 100.0, at(14, 10), zone, 7.0, 3.0, true)
        assertTrue(e is Event.NewBaseline)
        assertEquals(100.0, s.baseline, 1e-9)
        assertEquals(at(14, 0), s.hourStart)

        HourGuard.evaluate(s, 106.9, at(14, 20), zone, 7.0, 3.0, true).let { (n, ev) -> s = n; e = ev }
        assertTrue(e is Event.None)

        HourGuard.evaluate(s, 107.0, at(14, 30), zone, 7.0, 3.0, true).let { (n, ev) -> s = n; e = ev }
        assertTrue(e is Event.TakeProfit)
        assertEquals(at(15, 0), s.lockUntil)
        assertTrue(HourGuard.isLocked(s, at(14, 59, 59)))
        assertFalse(HourGuard.isLocked(s, at(15, 0)))

        // Next hour: new baseline from the current balance.
        HourGuard.evaluate(s, 107.0, at(15, 0, 5), zone, 7.0, 3.0, true).let { (n, ev) -> s = n; e = ev }
        assertTrue(e is Event.NewBaseline)
        assertEquals(107.0, s.baseline, 1e-9)
    }

    @Test fun stopLossAndUnsettled() {
        val (s0, _) = HourGuard.evaluate(HourGuard.State(), 200.0, at(9, 0, 1), zone, 7.0, 3.0, true)
        // A trade is open: stake left the balance, not a loss yet.
        val (s1, e1) = HourGuard.evaluate(s0, 190.0, at(9, 5), zone, 7.0, 3.0, false)
        assertTrue(e1 is Event.None)
        assertEquals(s0, s1)
        val (s2, e2) = HourGuard.evaluate(s1, 194.0, at(9, 6), zone, 7.0, 3.0, true)
        assertTrue(e2 is Event.StopLoss)
        assertEquals(at(10, 0), s2.lockUntil)
        assertEquals(HourGuard.SL, s2.reason)
        // While locked nothing changes.
        assertTrue(HourGuard.evaluate(s2, 300.0, at(9, 30), zone, 7.0, 3.0, true).second is Event.None)
    }

    @Test fun durations() {
        assertEquals(5, TradeScreen.parseDuration("00:00:05", false))
        assertEquals(60, TradeScreen.parseDuration("00:01:00", false))
        assertNull(TradeScreen.parseDuration("01:00", false))
        assertEquals(60, TradeScreen.parseDuration("01:00", true))
        assertEquals(5, TradeScreen.parseDuration("5s", false))
        assertEquals(60, TradeScreen.parseDuration("M1", false))
        assertEquals(300, TradeScreen.parseDuration("5 min", false))
        assertNull(TradeScreen.parseDuration("1.08452", true))
        assertNull(TradeScreen.parseDuration("00:00:00", true))
    }

    @Test fun findsButtonsAndTimer() {
        val h = 2400
        val items = listOf(
            Item("00:00:23", 400, 900, 560, 940),       // candle countdown on the chart
            Item("Timer", 60, 1700, 200, 1740),
            Item("00:00:05", 60, 1750, 300, 1810),
            Item("Investment", 600, 1700, 800, 1740),
            Item("$10", 600, 1750, 800, 1810),
            Item("Up", 40, 2000, 520, 2140),
            Item("Down", 560, 2000, 1040, 2140),
            Item("Up", 40, 300, 100, 330),              // top of screen, not a button
        )
        val words = TradeScreen.words(TradeScreen.DEFAULT_BUTTON_WORDS)
        val b = TradeScreen.findButtons(items, h, words)
        assertNotNull(b)
        assertEquals(TradeScreen.Box(40, 2000, 1040, 2140), b)
        assertEquals(5, TradeScreen.findTimerSeconds(items, h, b))
        assertFalse(TradeScreen.isButtonText("Upload", words))
        assertTrue(TradeScreen.isButtonText("SELL", words))
        // Without a label the duration closest to the buttons wins.
        assertEquals(5, TradeScreen.findTimerSeconds(items.filter { it.text != "Timer" }, h, b))
    }
}

class HourLogTest {
    private val zone = java.time.ZoneId.of("Asia/Jerusalem")
    private fun at(d: Int, h: Int) = java.time.ZonedDateTime.of(2026, 12, d, h, 0, 0, 0, zone).toInstant().toEpochMilli()

    @org.junit.Test fun recordsHoursAndDays() {
        var t = ""
        t = com.tradeguard.app.guard.HourLog.upsert(t, at(8, 14), zone, 100.0, 103.0, "")
        t = com.tradeguard.app.guard.HourLog.upsert(t, at(8, 14), zone, 999.0, 107.0, "tp")
        t = com.tradeguard.app.guard.HourLog.upsert(t, at(8, 15), zone, 107.0, 105.0, "")
        t = com.tradeguard.app.guard.HourLog.upsert(t, at(8, 15), zone, 107.0, 106.0, "")
        val days = com.tradeguard.app.guard.HourLog.days(t)
        org.junit.Assert.assertEquals(1, days.size)
        val d = days[0]
        org.junit.Assert.assertEquals("2026-12-08", d.day)
        org.junit.Assert.assertEquals(2, d.hours.size)
        org.junit.Assert.assertEquals(100.0, d.hours[0].start, 1e-9)   // start kept
        org.junit.Assert.assertEquals("tp", d.hours[0].reason)
        org.junit.Assert.assertEquals(6.0, d.pct, 1e-9)
        org.junit.Assert.assertEquals(1, d.locks)
        // Old days are dropped.
        for (day in 1..20) t = com.tradeguard.app.guard.HourLog.upsert(t, java.time.ZonedDateTime.of(2026, 11, day, 10, 0, 0, 0, zone).toInstant().toEpochMilli(), zone, 1.0, 1.0, "")
        org.junit.Assert.assertEquals(com.tradeguard.app.guard.HourLog.KEEP_DAYS, com.tradeguard.app.guard.HourLog.days(t).size)
    }
}

class HourLogTradesTest {
    @org.junit.Test fun countsTrades() {
        val zone = java.time.ZoneId.of("UTC")
        val h = java.time.ZonedDateTime.of(2026, 12, 8, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        var t = com.tradeguard.app.guard.HourLog.addTrade("", h, zone, 100.0)
        t = com.tradeguard.app.guard.HourLog.upsert(t, h, zone, 100.0, 103.0, "")
        t = com.tradeguard.app.guard.HourLog.addTrade(t, h, zone, 103.0)
        val d = com.tradeguard.app.guard.HourLog.days(t).single()
        org.junit.Assert.assertEquals(2, d.trades)
        org.junit.Assert.assertEquals(100.0, d.start, 1e-9)
        org.junit.Assert.assertEquals(103.0, d.end, 1e-9)
        // Old 5-column lines still parse.
        org.junit.Assert.assertEquals(0, com.tradeguard.app.guard.HourLog.parse("2026-12-08|9|1.0|2.0|tp").single().trades)
    }
}
