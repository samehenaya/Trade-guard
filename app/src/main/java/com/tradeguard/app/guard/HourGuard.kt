package com.tradeguard.app.guard

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Hourly stop. Each clock hour the first settled balance is the baseline. When the balance goes up by
 * [tpPct] percent or down by [slPct] percent from it, trading is locked until the next full hour.
 * Pure Kotlin, unit-tested.
 *
 * "Settled" means no trade is open: on Quotex the stake leaves the balance when a trade opens, so a
 * reading taken while a trade runs would look like a loss.
 */
object HourGuard {

    data class State(
        val hourStart: Long = 0L,
        val baseline: Double = Double.NaN,
        val lockUntil: Long = 0L,
        val reason: String = "",
    )

    sealed class Event {
        object None : Event()
        data class NewBaseline(val baseline: Double) : Event()
        data class TakeProfit(val pct: Double, val until: Long) : Event()
        data class StopLoss(val pct: Double, val until: Long) : Event()
    }

    const val TP = "tp"
    const val SL = "sl"

    fun hourStart(now: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(now).atZone(zone).truncatedTo(ChronoUnit.HOURS).toInstant().toEpochMilli()

    fun nextHour(now: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(now).atZone(zone).truncatedTo(ChronoUnit.HOURS).plusHours(1).toInstant().toEpochMilli()

    fun isLocked(s: State, now: Long) = now < s.lockUntil

    fun changePct(s: State, balance: Double): Double =
        if (s.baseline.isNaN() || s.baseline <= 0) 0.0 else (balance - s.baseline) / s.baseline * 100.0

    fun evaluate(
        s: State,
        balance: Double,
        now: Long,
        zone: ZoneId,
        tpPct: Double,
        slPct: Double,
        settled: Boolean,
    ): Pair<State, Event> {
        if (!settled || balance <= 0) return s to Event.None
        val hs = hourStart(now, zone)
        if (s.hourStart != hs || s.baseline.isNaN()) {
            return s.copy(hourStart = hs, baseline = balance) to Event.NewBaseline(balance)
        }
        if (isLocked(s, now)) return s to Event.None
        val pct = changePct(s, balance)
        val until = nextHour(now, zone)
        if (tpPct > 0 && pct >= tpPct - 1e-9) return s.copy(lockUntil = until, reason = TP) to Event.TakeProfit(pct, until)
        if (slPct > 0 && pct <= -slPct + 1e-9) return s.copy(lockUntil = until, reason = SL) to Event.StopLoss(pct, until)
        return s to Event.None
    }
}
