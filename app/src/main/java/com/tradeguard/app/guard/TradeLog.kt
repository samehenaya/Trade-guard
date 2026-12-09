package com.tradeguard.app.guard

/**
 * Every trade: when, pair, payout %, duration, direction, stake, result. Pure Kotlin.
 * Line: "openMs|pair|payout|sec|dir|stake|before|profit|status", newest last, last [KEEP] trades.
 * status: open, win, loss, even, unknown (another trade overlapped, result can't be split).
 * Result = balance after close - balance before the press (Quotex takes the stake at open
 * and pays stake + profit at close).
 */
object TradeLog {
    const val KEEP = 3000

    data class Trade(
        val openMs: Long, val pair: String, val payout: Int, val sec: Int, val dir: String,
        val stake: Double, val before: Double, val profit: Double, val status: String,
    ) {
        fun line() = listOf(openMs, pair.replace('|', ' '), payout, sec, dir, stake, before, profit, status).joinToString("|")
    }

    fun parse(text: String): List<Trade> = text.lines().mapNotNull { l ->
        val p = l.split('|')
        if (p.size < 9) return@mapNotNull null
        try {
            Trade(p[0].toLong(), p[1], p[2].toInt(), p[3].toInt(), p[4], p[5].toDouble(), p[6].toDouble(), p[7].toDouble(), p[8])
        } catch (e: Exception) { null }
    }

    fun format(list: List<Trade>) = list.takeLast(KEEP).joinToString("\n") { it.line() }

    /** New trade. Several can be open at once: each one is closed by its own stake (see [settleOldest]). */
    fun open(text: String, t: Trade): String = format(parse(text) + t)

    /** The oldest open trade got its result (from its stake: paid back = win/even, time over = loss). */
    fun settleOldest(text: String, status: String, profit: Double): String {
        val list = parse(text)
        val i = list.indexOfFirst { it.status == "open" }
        if (i < 0) return text
        val p = Math.round(profit * 100) / 100.0
        return format(list.toMutableList().also { it[i] = it[i].copy(profit = p, status = status) })
    }

    /**
     * An open trade whose time is (nearly) over, still waiting for a result. Used when the balance
     * rises but no stake drop was seen (a short trade opened and paid between two readings): that rise
     * is the trade's win, so it is not left "unknown".
     */
    fun hasOpenDue(text: String, now: Long): Boolean =
        parse(text).any { it.status == "open" && now >= it.openMs + it.sec * 1000L - 1500L && now <= it.openMs + it.sec * 1000L + 60_000L }

    /** Open trades with no result long after their time: "unknown" (the stake was never seen). */
    fun expireOld(text: String, now: Long): String {
        val list = parse(text)
        if (list.none { it.status == "open" && now > it.openMs + it.sec * 1000L + 60_000L }) return text
        return format(list.map { if (it.status == "open" && now > it.openMs + it.sec * 1000L + 60_000L) it.copy(status = "unknown") else it })
    }

    /** Settle the open trade with the balance read after it closed. */
    fun settle(text: String, balance: Double): String {
        val list = parse(text)
        val i = list.indexOfLast { it.status == "open" }
        if (i < 0 || balance.isNaN() || list[i].before.isNaN()) return text
        val t = list[i]
        val profit = Math.round((balance - t.before) * 100) / 100.0
        val status = when {
            profit > 0.004 -> "win"
            profit < -0.004 -> "loss"
            else -> "even"
        }
        return format(list.toMutableList().also { it[i] = t.copy(profit = profit, status = status) })
    }

    fun hasOpen(text: String) = parse(text).any { it.status == "open" }
}
