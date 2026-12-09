package com.tradeguard.app.guard

/**
 * Money that is in open trades. On Quotex the stake leaves the balance when the trade opens,
 * so a drop is NOT a loss yet. Each drop is kept here until the trade's time is over:
 *  - balance goes up (win or refund): the oldest open stake is closed,
 *  - time is over and nothing came back: the stake is really lost (it just leaves this list).
 * Decisions use balance + open stakes, so a loss counts only after the trade ends. Pure Kotlin.
 * Text: "amount:expiresAtMs;amount:expiresAtMs".
 */
data class OpenStakes(val items: List<Pair<Double, Long>> = emptyList()) {

    val total get() = items.sumOf { it.first }

    fun add(amount: Double, expiresAt: Long) = OpenStakes(items + (amount to expiresAt))

    fun expire(now: Long) = OpenStakes(items.filter { it.second > now })

    fun closeOldest() = OpenStakes(items.drop(1))

    fun format() = items.joinToString(";") { "${it.first}:${it.second}" }

    companion object {
        fun parse(text: String) = OpenStakes(text.split(';').mapNotNull { p ->
            val a = p.split(':')
            if (a.size != 2) null else a[0].toDoubleOrNull()?.let { v -> a[1].toLongOrNull()?.let { v to it } }
        })
    }
}
