package com.tradeguard.app.guard

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Day rules (Sameh, 2026-12-09). Pure Kotlin, unit-tested.
 *  - Daily goal: the first settled balance of the day is the baseline. When the balance is up by
 *    [goalPct] percent from it, Quotex is locked until the end of the day.
 *  - Losing streak: after [lossesInRow] losing trades in a row, Quotex is locked for [lockMinutes].
 * The balance used is the "effective" one (open stakes counted back in), so a press never counts as a loss.
 */
object DayGuard {

    const val GOAL = "goal"
    const val STREAK = "streak"

    data class State(
        val dayStart: Long = 0L,
        val baseline: Double = Double.NaN,
        val lockUntil: Long = 0L,
        val reason: String = "",
        val lossStreak: Int = 0,
    )

    sealed class Event {
        object None : Event()
        data class NewDay(val baseline: Double) : Event()
        data class Goal(val pct: Double, val until: Long) : Event()
        data class Streak(val losses: Int, val until: Long) : Event()
    }

    fun dayStart(now: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(now).atZone(zone).truncatedTo(ChronoUnit.DAYS).toInstant().toEpochMilli()

    fun nextDay(now: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(now).atZone(zone).truncatedTo(ChronoUnit.DAYS).plusDays(1).toInstant().toEpochMilli()

    fun isLocked(s: State, now: Long) = now < s.lockUntil

    fun pct(s: State, balance: Double): Double =
        if (s.baseline.isNaN() || s.baseline <= 0 || balance.isNaN()) 0.0 else (balance - s.baseline) / s.baseline * 100.0

    /** What is left to the daily goal, in percent (never below 0). */
    fun left(s: State, balance: Double, goalPct: Double): Double = (goalPct - pct(s, balance)).coerceAtLeast(0.0)

    fun evaluate(s: State, balance: Double, now: Long, zone: ZoneId, goalPct: Double, settled: Boolean): Pair<State, Event> {
        if (!settled || balance <= 0 || balance.isNaN()) return s to Event.None
        val ds = dayStart(now, zone)
        if (s.dayStart != ds || s.baseline.isNaN()) {
            // New day: fresh baseline, no streak. A streak lock still running is kept.
            val keep = if (isLocked(s, now) && s.reason == STREAK) s.lockUntil else 0L
            return State(ds, balance, keep, if (keep > 0) STREAK else "", 0) to Event.NewDay(balance)
        }
        if (s.reason == GOAL && isLocked(s, now)) return s to Event.None
        val p = pct(s, balance)
        if (goalPct > 0 && p >= goalPct - 1e-9) {
            val until = nextDay(now, zone)
            return s.copy(lockUntil = until, reason = GOAL) to Event.Goal(p, until)
        }
        return s to Event.None
    }

    /** A trade closed with [status] ("win", "loss", "even", "unknown"). */
    fun onResult(s: State, status: String, now: Long, lossesInRow: Int, lockMinutes: Int): Pair<State, Event> = when (status) {
        "loss" -> {
            val n = s.lossStreak + 1
            if (lossesInRow > 0 && n >= lossesInRow) {
                val until = maxOf(s.lockUntil, now + lockMinutes * 60_000L)
                val reason = if (s.reason == GOAL && isLocked(s, now)) GOAL else STREAK
                s.copy(lossStreak = 0, lockUntil = until, reason = reason) to Event.Streak(n, until)
            } else s.copy(lossStreak = n) to Event.None
        }
        "win" -> s.copy(lossStreak = 0) to Event.None
        else -> s to Event.None
    }

    /** Biggest stake allowed: [maxPct] percent of the balance. */
    fun maxStake(balance: Double, maxPct: Double): Double =
        if (balance.isNaN() || balance <= 0 || maxPct <= 0) Double.NaN else Math.floor(balance * maxPct) / 100.0
}
