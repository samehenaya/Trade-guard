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

    @Test fun readsAccountKind() {
        assertEquals("demo", TradeScreen.accountKind("Demo account"))
        assertEquals("demo", TradeScreen.accountKind("DEMO"))
        assertEquals("demo", TradeScreen.accountKind("QT Demo"))
        assertEquals("live", TradeScreen.accountKind("Live account"))
        assertEquals("live", TradeScreen.accountKind("QT Real"))
        assertNull(TradeScreen.accountKind("Live trading | Quotex"))
        assertNull(TradeScreen.accountKind("Delivery"))
        assertNull(TradeScreen.accountKind("demonstration of the long text here"))
        assertNull(TradeScreen.accountKind("$145.67"))
    }

    @Test fun chromeNewTabIsNotQuotex() {
        val h = 2400
        val words = TradeScreen.words(TradeScreen.DEFAULT_BUTTON_WORDS)
        val newTab = listOf(
            Item("Search Google or type URL", 170, 140, 620, 200),
            Item("e-gaza.com/check", 170, 340, 500, 380),
            Item("Home · Trade...", 60, 600, 260, 640),
            Item("Live trading | Quotex", 370, 600, 560, 640),
            Item("Quotex", 370, 480, 470, 520),
            Item("192.168.168.138", 680, 600, 860, 640),
            Item("Login to", 980, 600, 1080, 640),
            Item("Related to this page", 60, 720, 400, 760),
        )
        assertFalse(TradeScreen.isTradePage(newTab, h, words))
        // The real trade panel is still recognised.
        val panel = listOf(
            Item("Timer", 60, 1700, 200, 1740), Item("00:00:05", 60, 1750, 300, 1810),
            Item("Investment", 600, 1700, 800, 1740), Item("$10", 600, 1750, 800, 1810),
            Item("Up", 40, 2000, 520, 2140), Item("Down", 560, 2000, 1040, 2140),
        )
        assertTrue(TradeScreen.isTradePage(panel, h, words))
        assertTrue(TradeScreen.isTradePage(newTab + panel, h, words))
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
        org.junit.Assert.assertEquals(999.0, d.hours[0].start, 1e-9)   // baseline is the truth
        org.junit.Assert.assertEquals("tp", d.hours[0].reason)
        org.junit.Assert.assertEquals((106.0 - 999.0) / 999.0 * 100, d.pct, 1e-9)
        org.junit.Assert.assertEquals(1, d.locks)
        // Old days are dropped.
        for (day in 1..com.tradeguard.app.guard.HourLog.KEEP_DAYS + 5) t = com.tradeguard.app.guard.HourLog.upsert(t, java.time.ZonedDateTime.of(2026, 9, 1, 10, 0, 0, 0, zone).plusDays(day.toLong()).toInstant().toEpochMilli(), zone, 1.0, 1.0, "")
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


class TradeFeaturesTest {
    private val zone = java.time.ZoneId.of("UTC")

    @org.junit.Test fun sanitizeFixesMisreadStart() {
        val t = "2026-12-08|22|156.47|173.15|tp|4\n2026-12-08|23|0.06|196.43|tp|6"
        val fixed = com.tradeguard.app.guard.HourLog.parse(com.tradeguard.app.guard.HourLog.sanitize(t, 10.0, 5.0))
        org.junit.Assert.assertEquals(173.15, fixed[1].start, 1e-9)
        org.junit.Assert.assertEquals("tp", fixed[1].reason)          // +13.4% is a real profit lock at 10%
        val fixed2 = com.tradeguard.app.guard.HourLog.parse(com.tradeguard.app.guard.HourLog.sanitize(t, 15.0, 5.0))
        org.junit.Assert.assertEquals("", fixed2[1].reason)            // not a lock at 15%
        org.junit.Assert.assertEquals("tp", fixed2[0].reason)          // good hour untouched
    }

    @org.junit.Test fun tradeLogOpenSettle() {
        val L = com.tradeguard.app.guard.TradeLog
        var t = L.open("", com.tradeguard.app.guard.TradeLog.Trade(1L, "EUR/USD", 85, 5, "BUY", 10.0, 100.0, 0.0, "open"))
        org.junit.Assert.assertTrue(L.hasOpen(t))
        t = L.settle(t, 108.5)
        val tr = L.parse(t).single()
        org.junit.Assert.assertEquals("win", tr.status)
        org.junit.Assert.assertEquals(8.5, tr.profit, 1e-9)
        t = L.open(t, com.tradeguard.app.guard.TradeLog.Trade(2L, "EUR/USD", 85, 5, "SELL", 10.0, 108.5, 0.0, "open"))
        t = L.open(t, com.tradeguard.app.guard.TradeLog.Trade(3L, "GBP/USD", 80, 5, "SELL", 10.0, 98.5, 0.0, "open"))
        // Two open at once: each gets its own result, oldest first.
        t = L.settleOldest(t, "loss", -10.0)
        t = L.settleOldest(t, "win", 8.0)
        val all = L.parse(t)
        org.junit.Assert.assertEquals("loss", all[1].status)
        org.junit.Assert.assertEquals("win", all[2].status)
        org.junit.Assert.assertEquals(8.0, all[2].profit, 1e-9)
        // A trade never closed by a stake becomes unknown a minute after its time.
        t = L.open(t, com.tradeguard.app.guard.TradeLog.Trade(10_000L, "X/Y", 0, 5, "BUY", 1.0, 1.0, 0.0, "open"))
        org.junit.Assert.assertEquals("open", L.parse(L.expireOld(t, 20_000L)).last().status)
        org.junit.Assert.assertEquals("unknown", L.parse(L.expireOld(t, 80_000L)).last().status)
    }

    @org.junit.Test fun readsPairPayoutStake() {
        val S = com.tradeguard.app.guard.TradeScreen
        val items = listOf(
            com.tradeguard.app.guard.TradeScreen.Item("EUR/USD (OTC)", 40, 200, 300, 240),
            com.tradeguard.app.guard.TradeScreen.Item("+85%", 320, 200, 400, 240),
            com.tradeguard.app.guard.TradeScreen.Item("Investment", 600, 1700, 800, 1740),
            com.tradeguard.app.guard.TradeScreen.Item("$10", 600, 1750, 800, 1810),
            com.tradeguard.app.guard.TradeScreen.Item("50%", 40, 1300, 100, 1330),
        )
        val p = S.findPair(items)
        org.junit.Assert.assertEquals("EUR/USD (OTC)", p!!.text)
        org.junit.Assert.assertEquals(85, S.findPayout(items, p))
        org.junit.Assert.assertEquals(10.0, S.findStake(items, 2400)!!, 1e-9)
        org.junit.Assert.assertEquals("BUY", S.direction("Up"))
        org.junit.Assert.assertEquals("SELL", S.direction("SELL"))
        org.junit.Assert.assertNull(S.direction("Upload"))
    }
}

class OpenStakesTest {
    @org.junit.Test fun stakeIsNotALossUntilTheTradeEnds() {
        var s = com.tradeguard.app.guard.OpenStakes()
        // Balance 100, press: balance 90 (stake 10 taken). Effective stays 100.
        s = s.add(10.0, 10_000L)
        org.junit.Assert.assertEquals(100.0, 90.0 + s.expire(5_000L).total, 1e-9)
        // Win: balance 108.5, oldest stake closed -> effective 108.5
        org.junit.Assert.assertEquals(108.5, 108.5 + s.closeOldest().total, 1e-9)
        // Loss: nothing comes back; after expiry effective = 90
        org.junit.Assert.assertEquals(90.0, 90.0 + s.expire(10_001L).total, 1e-9)
        val p = com.tradeguard.app.guard.OpenStakes.parse(s.add(5.0, 20_000L).format())
        org.junit.Assert.assertEquals(15.0, p.total, 1e-9)
        org.junit.Assert.assertEquals(0.0, com.tradeguard.app.guard.OpenStakes.parse("").total, 1e-9)
    }
}

class DayGuardTest {
    private val zone = java.time.ZoneId.of("UTC")
    private val t0 = java.time.Instant.parse("2026-12-09T08:00:00Z").toEpochMilli()

    @org.junit.Test fun goalLocksUntilMidnight() {
        var s = com.tradeguard.app.guard.DayGuard.State()
        s = com.tradeguard.app.guard.DayGuard.evaluate(s, 200.0, t0, zone, 50.0, true).first
        org.junit.Assert.assertEquals(200.0, s.baseline, 1e-9)
        val (s2, ev) = com.tradeguard.app.guard.DayGuard.evaluate(s, 300.0, t0 + 60_000, zone, 50.0, true)
        org.junit.Assert.assertTrue(ev is com.tradeguard.app.guard.DayGuard.Event.Goal)
        org.junit.Assert.assertEquals(java.time.Instant.parse("2026-12-10T00:00:00Z").toEpochMilli(), s2.lockUntil)
        org.junit.Assert.assertEquals(35.0, com.tradeguard.app.guard.DayGuard.left(s, 230.0, 50.0), 1e-9)
    }

    @org.junit.Test fun twoLossesLockOneHour() {
        var s = com.tradeguard.app.guard.DayGuard.State(baseline = 100.0)
        s = com.tradeguard.app.guard.DayGuard.onResult(s, "loss", t0, 2, 60).first
        org.junit.Assert.assertEquals(0L, s.lockUntil)
        s = com.tradeguard.app.guard.DayGuard.onResult(s, "win", t0, 2, 60).first
        s = com.tradeguard.app.guard.DayGuard.onResult(s, "loss", t0, 2, 60).first
        org.junit.Assert.assertEquals(0L, s.lockUntil)
        val (s2, ev) = com.tradeguard.app.guard.DayGuard.onResult(s, "loss", t0, 2, 60)
        org.junit.Assert.assertTrue(ev is com.tradeguard.app.guard.DayGuard.Event.Streak)
        org.junit.Assert.assertEquals(t0 + 3_600_000L, s2.lockUntil)
        org.junit.Assert.assertEquals(0, s2.lossStreak)
    }

    @org.junit.Test fun maxStakeFivePercent() {
        org.junit.Assert.assertEquals(11.59, com.tradeguard.app.guard.DayGuard.maxStake(231.93, 5.0), 1e-9)
    }

    @org.junit.Test fun plusButtonNextToStake() {
        val items = listOf(
            com.tradeguard.app.guard.TradeScreen.Item("Investment", 600, 1500, 900, 1540),
            com.tradeguard.app.guard.TradeScreen.Item("$10", 650, 1560, 850, 1620),
            com.tradeguard.app.guard.TradeScreen.Item("-", 560, 1565, 620, 1615),
            com.tradeguard.app.guard.TradeScreen.Item("+", 880, 1565, 940, 1615),
        )
        val st = com.tradeguard.app.guard.TradeScreen.findStakeItem(items, 2400)!!
        org.junit.Assert.assertEquals("$10", st.text)
        org.junit.Assert.assertEquals(880, com.tradeguard.app.guard.TradeScreen.findPlus(items, st)!!.left)
        org.junit.Assert.assertTrue(com.tradeguard.app.guard.TradeScreen.isOtc("EUR/USD (OTC)"))
    }
}

class FrontGateTest {
    private val g = com.tradeguard.app.guard.FrontGate
    private fun win(pkg: String, area: Double = 1.0, app: Boolean = true, focused: Boolean = true, pip: Boolean = false) =
        com.tradeguard.app.guard.FrontGate.Win(app, focused, pip, area, pkg)

    @org.junit.Test fun quotexFullScreenWithFreshPanel() {
        org.junit.Assert.assertTrue(g.isQuotexFront(win("com.android.chrome"), "com.android.chrome", 1_000))
    }

    @org.junit.Test fun tiktokInFrontWithQuotexMiniWindow() {
        // TikTok is focused and full screen; Quotex/Chrome only in a small floating window.
        org.junit.Assert.assertFalse(g.isQuotexFront(win("com.zhiliaoapp.musically"), "com.android.chrome", 500))
        // The small floating window itself never counts, even if it is Quotex.
        org.junit.Assert.assertFalse(g.isQuotexFront(win("com.android.chrome", area = 0.12), "com.android.chrome", 500))
        org.junit.Assert.assertFalse(g.isQuotexFront(win("com.android.chrome", pip = true), "com.android.chrome", 500))
    }

    @org.junit.Test fun onlyBrowsersOrQuotexAppsCanBeQuotex() {
        val kw = listOf("quotex", "qxbroker", "market-qx")
        org.junit.Assert.assertFalse(g.quotexCapable("com.zhiliaoapp.musically", false, kw))   // TikTok comments
        org.junit.Assert.assertFalse(g.quotexCapable("com.facebook.orca", false, kw))          // Messenger
        org.junit.Assert.assertTrue(g.quotexCapable("com.android.chrome", true, kw))
        org.junit.Assert.assertTrue(g.quotexCapable("io.quotex.app", false, kw))
    }

    @org.junit.Test fun stalePanelOrShadeIsNotQuotex() {
        org.junit.Assert.assertFalse(g.isQuotexFront(win("com.android.chrome"), "com.android.chrome", 60_000))
        org.junit.Assert.assertFalse(g.isQuotexFront(win("com.android.chrome"), null, 0))
        org.junit.Assert.assertFalse(g.isQuotexFront(win("", app = false), "com.android.chrome", 0))
        org.junit.Assert.assertFalse(g.isQuotexFront(null, "com.android.chrome", 0))
    }
}

class TradeLogDueTest {
    @org.junit.Test fun winWithoutSeenStakeIsSettled() {
        val tl = com.tradeguard.app.guard.TradeLog
        val t0 = 1_000_000L
        var log = tl.open("", com.tradeguard.app.guard.TradeLog.Trade(t0, "EUR/USD", 85, 5, "BUY", 6.0, 100.0, 0.0, "open"))
        org.junit.Assert.assertFalse(tl.hasOpenDue(log, t0 + 1_000))      // still running
        org.junit.Assert.assertTrue(tl.hasOpenDue(log, t0 + 5_000))       // time over: a rise now is its win
        log = tl.settleOldest(log, "win", 5.1)
        org.junit.Assert.assertEquals("win", tl.parse(log).single().status)
        org.junit.Assert.assertFalse(tl.hasOpenDue(log, t0 + 5_000))
        org.junit.Assert.assertFalse(tl.hasOpenDue(tl.open("", com.tradeguard.app.guard.TradeLog.Trade(t0, "X", 0, 5, "?", 1.0, 1.0, 0.0, "open")), t0 + 120_000))
    }
}
