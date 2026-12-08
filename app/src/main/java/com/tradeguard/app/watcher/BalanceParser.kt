package com.tradeguard.app.watcher

/** Turns screen text into money values and picks the one that is the balance. Pure Kotlin, unit-tested. */
object BalanceParser {

    data class Candidate(val value: Double, val top: Int, val left: Int, val raw: String)

    private val currencyRegex = Regex("(?i)US\\$|USD|[\\$€£]")
    private val bodyRegex = Regex("^\\d{1,3}([,. ]\\d{3})*([.,]\\d{1,2})?$|^\\d+([.,]\\d{1,2})?$")

    /** "$10,000.00" -> 10000.0. Needs a currency sign. Signed values like "+$18" (payouts) are ignored. */
    fun parseMoney(text: CharSequence?): Double? {
        if (text == null) return null
        val t = text.toString().replace(' ', ' ').replace(' ', ' ').trim()
        if (t.isEmpty() || t.length > 24) return null
        if (!currencyRegex.containsMatchIn(t)) return null
        val body = t.replace(currencyRegex, "").trim()
        if (!bodyRegex.matches(body)) return null
        return normalize(body)
    }

    private fun normalize(body: String): Double? {
        val s = body.replace(" ", "")
        val lastSep = maxOf(s.lastIndexOf('.'), s.lastIndexOf(','))
        if (lastSep < 0) return s.toDoubleOrNull()
        val decimals = s.length - lastSep - 1
        return if (decimals in 1..2) {
            val intPart = s.substring(0, lastSep).replace(".", "").replace(",", "")
            "$intPart.${s.substring(lastSep + 1)}".toDoubleOrNull()
        } else {
            s.replace(".", "").replace(",", "").toDoubleOrNull()
        }
    }

    /** The balance is the money value highest on the screen, inside the top region. */
    fun pickBalance(candidates: List<Candidate>, screenHeight: Int, topRegionFraction: Double): Candidate? {
        val limit = (screenHeight * topRegionFraction).toInt()
        return candidates
            .filter { it.top in 0..limit }
            .sortedWith(compareBy<Candidate> { it.top }.thenByDescending { it.value })
            .firstOrNull()
    }
}
