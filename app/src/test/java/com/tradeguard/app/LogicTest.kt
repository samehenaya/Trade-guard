package com.tradeguard.app

import com.tradeguard.app.profit.ProfitLogic
import com.tradeguard.app.profit.ProfitLogic.Decision
import com.tradeguard.app.watcher.BalanceParser
import com.tradeguard.app.watcher.BalanceParser.Candidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    @Test fun parsesCommonFormats() {
        assertEquals(10000.0, BalanceParser.parseMoney("$10,000.00")!!, 1e-9)
        assertEquals(10000.0, BalanceParser.parseMoney("$10 000.00")!!, 1e-9)
        assertEquals(9870.5, BalanceParser.parseMoney("9,870.5 $")!!, 1e-9)
        assertEquals(1234.56, BalanceParser.parseMoney("€1.234,56")!!, 1e-9)
        assertEquals(55.0, BalanceParser.parseMoney("$55")!!, 1e-9)
        assertEquals(10000.0, BalanceParser.parseMoney("10 000.00 USD")!!, 1e-9)
    }

    @Test fun ignoresNonBalanceText() {
        assertNull(BalanceParser.parseMoney("1.08452"))      // chart price, no currency
        assertNull(BalanceParser.parseMoney("+$18"))         // payout
        assertNull(BalanceParser.parseMoney("-$10"))
        assertNull(BalanceParser.parseMoney("Demo account"))
        assertNull(BalanceParser.parseMoney("85%"))
    }

    @Test fun plainNumbers() {
        assertEquals(10000.0, BalanceParser.parsePlain("10,000.00")!!, 1e-9)
        assertEquals(9870.5, BalanceParser.parsePlain("9870.50")!!, 1e-9)
        assertNull(BalanceParser.parsePlain("1.08452"))
        assertNull(BalanceParser.parsePlain("00:59"))
        assertNull(BalanceParser.parsePlain("85"))
    }

    @Test fun currencyBeatsPlain() {
        val c = listOf(
            Candidate(1.10, 50, 0, "1.10", hasCurrency = false),
            Candidate(10000.0, 120, 500, "$10,000.00"),
        )
        assertEquals(10000.0, BalanceParser.pickBalance(c, 2400, 0.35)!!.value, 1e-9)
        assertEquals(1.10, BalanceParser.pickBalance(listOf(c[0]), 2400, 0.35)!!.value, 1e-9)
    }

    @Test fun picksTopmostInRegion() {
        val c = listOf(
            Candidate(10.0, 2000, 0, "$10"),       // trade amount at bottom
            Candidate(10030.0, 120, 500, "$10,030.00"),
        )
        assertEquals(10030.0, BalanceParser.pickBalance(c, 2400, 0.35)!!.value, 1e-9)
        assertNull(BalanceParser.pickBalance(listOf(c[0]), 2400, 0.35))
    }

    @Test fun profitFlow() {
        assertTrue(ProfitLogic.evaluate(Double.NaN, Double.NaN, 10000.0, 30.0, false, 0.5) is Decision.SetBaseline)
        assertTrue(ProfitLogic.evaluate(10000.0, 10000.0, 10020.0, 30.0, false, 0.5) is Decision.Nothing)
        val hit = ProfitLogic.evaluate(10000.0, 10020.0, 10030.0, 30.0, false, 0.5)
        assertTrue(hit is Decision.TargetReached)
        assertEquals(30.0, (hit as Decision.TargetReached).profit, 1e-9)
        assertTrue(ProfitLogic.evaluate(10000.0, 10030.0, 10040.0, 30.0, true, 0.5) is Decision.Nothing)
        assertTrue(ProfitLogic.evaluate(10000.0, 10000.0, 50.0, 30.0, false, 0.5) is Decision.ResetOnJump)
    }
}
