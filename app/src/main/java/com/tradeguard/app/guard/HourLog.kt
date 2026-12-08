package com.tradeguard.app.guard

import java.time.Instant
import java.time.ZoneId

/**
 * Record of every hour: start balance, last settled balance, and whether it was locked (tp/sl).
 * Kept as text lines "yyyy-MM-dd|HH|start|end|reason|trades", newest last, last [KEEP_DAYS] days. Pure Kotlin.
 */
object HourLog {
    const val KEEP_DAYS = 14

    data class Entry(
        val day: String, val hour: Int, val start: Double, val end: Double, val reason: String, val trades: Int = 0,
    ) {
        val pct get() = if (start > 0) (end - start) / start * 100.0 else 0.0
        fun line() = "$day|$hour|$start|$end|$reason|$trades"
    }

    data class Day(val day: String, val hours: List<Entry>) {
        val start get() = hours.first().start
        val end get() = hours.last().end
        val pct get() = if (start > 0) (end - start) / start * 100.0 else 0.0
        val locks get() = hours.count { it.reason.isNotEmpty() }
        val profitLocks get() = hours.count { it.reason == "tp" }
        val lossLocks get() = hours.count { it.reason == "sl" }
        val trades get() = hours.sumOf { it.trades }
    }

    fun parse(text: String): List<Entry> = text.lines().mapNotNull { l ->
        val p = l.split('|')
        if (p.size < 5) return@mapNotNull null
        val h = p[1].toIntOrNull() ?: return@mapNotNull null
        val s = p[2].toDoubleOrNull() ?: return@mapNotNull null
        val e = p[3].toDoubleOrNull() ?: return@mapNotNull null
        Entry(p[0], h, s, e, p[4], p.getOrNull(5)?.toIntOrNull() ?: 0)
    }

    fun format(entries: List<Entry>) = entries.joinToString("\n") { it.line() }

    fun dayOf(ms: Long, zone: ZoneId): Pair<String, Int> {
        val z = Instant.ofEpochMilli(ms).atZone(zone)
        return z.toLocalDate().toString() to z.hour
    }

    /** Add or update the entry of the hour that starts at [hourStart]. Keeps the start balance once set. */
    fun upsert(text: String, hourStart: Long, zone: ZoneId, start: Double, end: Double, reason: String): String {
        val (day, hour) = dayOf(hourStart, zone)
        val list = parse(text).toMutableList()
        val i = list.indexOfFirst { it.day == day && it.hour == hour }
        if (i >= 0) {
            val old = list[i]
            // The hour's baseline is the truth (it can be corrected after a bad reading).
            list[i] = old.copy(start = start, end = end, reason = reason.ifEmpty { old.reason })
        } else {
            list.add(Entry(day, hour, start, end, reason))
        }
        val days = list.map { it.day }.distinct().sorted().takeLast(KEEP_DAYS).toSet()
        return format(list.filter { it.day in days }.sortedWith(compareBy({ it.day }, { it.hour })))
    }

    /** Count one trade in the hour that starts at [hourStart]. [balance] fills a new entry. */
    fun addTrade(text: String, hourStart: Long, zone: ZoneId, balance: Double): String {
        val (day, hour) = dayOf(hourStart, zone)
        val list = parse(text).toMutableList()
        val i = list.indexOfFirst { it.day == day && it.hour == hour }
        if (i >= 0) list[i] = list[i].copy(trades = list[i].trades + 1)
        else if (!balance.isNaN()) list.add(Entry(day, hour, balance, balance, "", 1))
        else return text
        return format(list.sortedWith(compareBy({ it.day }, { it.hour })))
    }

    /**
     * Repairs hours whose start was a misread (e.g. $0.06 instead of $173): a change over
     * [maxPct] percent is impossible in one hour. Start becomes the previous hour's end
     * (or its own end), and a lock that only came from the bad number is removed.
     */
    fun sanitize(text: String, tpPct: Double, slPct: Double, maxPct: Double = 300.0): String {
        val list = parse(text).sortedWith(compareBy({ it.day }, { it.hour })).toMutableList()
        var changed = false
        for (i in list.indices) {
            val e = list[i]
            if (e.start > 0 && kotlin.math.abs(e.pct) <= maxPct) continue
            val prev = list.getOrNull(i - 1)?.takeIf { it.day == e.day }
            val start = prev?.end ?: e.end
            var fixed = e.copy(start = start)
            if (fixed.reason == "tp" && fixed.pct < tpPct) fixed = fixed.copy(reason = "")
            if (fixed.reason == "sl" && fixed.pct > -slPct) fixed = fixed.copy(reason = "")
            list[i] = fixed
            changed = true
        }
        return if (changed) format(list) else text
    }

    fun days(text: String): List<Day> =
        parse(text).groupBy { it.day }.toSortedMap().map { (d, hs) -> Day(d, hs.sortedBy { it.hour }) }
}
