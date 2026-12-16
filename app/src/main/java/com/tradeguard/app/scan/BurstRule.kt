package com.tradeguard.app.scan

import com.tradeguard.app.scan.CandleReader.Candle
import kotlin.math.roundToInt

/**
 * "Clean burst" on the 1-minute chart, judged from the candles read off the screen. Pure Kotlin, unit-tested.
 * Every number is a setting (Setup > Pair scanner).
 */
object BurstRule {

    data class Settings(
        /** Simple mode (Sameh, first tests): only "3 soldiers" = the last [candles] candles the same colour. Every other number is ignored. */
        val simple: Boolean = false,
        /** Candles in a row, same colour, all big. */
        val candles: Int = 3,
        /** Burst bodies on average >= this many times the usual body (median of the candles before); none below 0.6x the usual. */
        val bigFactor: Double = 1.5,
        /** Burst bodies on average >= this % of the chart height (so tiny charts never pass). */
        val minBodyPct: Double = 3.0,
        /** Wicks of the burst together <= this % of its bodies together. */
        val maxWickPct: Int = 50,
        /** Too late: more than this many same-colour candles in a row already. */
        val maxStreak: Int = 8,
        /** Clean chart: at least this % of the last 20 candles have small wicks. 0 = off. */
        val cleanPct: Int = 30,
    )

    data class Result(
        val ok: Boolean,
        val up: Boolean,
        val score: Int,          // 0..100, for the status line
        val streak: Int,
        val why: String,         // short English reason (diagnostics)
    )

    fun judge(all: List<Candle>, chartHeight: Int, s: Settings): Result {
        val c = all
        val n = s.candles.coerceAtLeast(2)
        if (c.size < n + 3) return Result(false, true, 0, 0, "few candles (${c.size})")
        val last = c.last()
        if (last.color == CandleReader.NONE) {
            // Forming candle too small to see: judge the closed ones.
            return judge(c.dropLast(1), chartHeight, s)
        }
        val color = last.color
        if (s.simple) {
            var run = 0
            for (i in c.indices.reversed()) { if (c[i].color == color) run++ else break }
            val ok = run >= n
            val why = if (ok) "$run soldiers in a row" else "only $run in a row"
            return Result(ok, color == CandleReader.GREEN, minOf(100, run * 100 / n), run, why)
        }
        var streak = 0
        for (i in c.indices.reversed()) { if (c[i].color == color) streak++ else break }
        val tail = c.takeLast(n)
        val before = c.dropLast(streak).takeLast(20).filter { it.body > 0 }
        val usual = median(before.map { it.body }) ?: median(c.map { it.body }.filter { it > 0 }) ?: 1.0
        val minAbs = chartHeight * s.minBodyPct / 100.0
        val avgBig = tail.sumOf { it.body } / n / usual
        // Big: each body at least the usual size, and the bodies together bigFactor x usual on average.
        val eachOk = tail.count { it.color == color && it.body >= usual * 0.6 && it.body >= minAbs / 2 }
        val bigOk = eachOk == n && avgBig >= s.bigFactor && tail.sumOf { it.body } / n >= minAbs
        // Wicks of the burst together <= maxWickPct of its bodies together.
        val wickPct = tail.sumOf { it.wicks } * 100 / maxOf(1, tail.sumOf { it.body })
        val wickOk = wickPct <= s.maxWickPct
        val recent = c.takeLast(20).filter { it.body > 0 }
        val clean = if (recent.isEmpty()) 0 else recent.count { it.wicks * 100 <= it.body * s.maxWickPct } * 100 / recent.size
        val score = (
            minOf(streak, n) * 30.0 / n +
                (if (bigOk) 30.0 else eachOk * 15.0 / n) +
                (if (wickOk) 20.0 else 0.0) +
                minOf(avgBig / (s.bigFactor * 1.5), 1.0) * 10 +
                minOf(clean / 100.0, 1.0) * 10
            ).roundToInt().coerceIn(0, 100)
        val why = when {
            streak < n -> "only $streak in a row"
            streak > s.maxStreak -> "late: $streak in a row"
            !bigOk -> "small bodies (x${fmt(avgBig)}, $eachOk/$n, usual ${usual.toInt()}px)"
            !wickOk -> "long wicks ($wickPct%)"
            s.cleanPct > 0 && clean < s.cleanPct -> "messy chart ($clean% clean)"
            else -> "clean burst x${fmt(avgBig)}"
        }
        val ok = streak in n..s.maxStreak && bigOk && wickOk && (s.cleanPct <= 0 || clean >= s.cleanPct)
        return Result(ok, color == CandleReader.GREEN, score, streak, why)
    }

    private fun fmt(v: Double) = String.format(java.util.Locale.US, "%.1f", v)

    private fun median(v: List<Int>): Double? {
        if (v.isEmpty()) return null
        val s = v.sorted()
        return if (s.size % 2 == 1) s[s.size / 2].toDouble() else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
    }
}
