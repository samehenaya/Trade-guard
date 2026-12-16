package com.tradeguard.app.scan

/**
 * The indicators "Set burst indicators" puts on the Quotex chart, top to bottom. One per line:
 *   Bollinger Bands: Period=20, Deviation=2
 * Name = the text in Quotex's Indicators list; each setting = the label on its settings page.
 * Pure Kotlin, unit-tested.
 */
object IndicatorSpec {

    data class Indicator(val name: String, val params: List<Pair<String, Double>>)

    /** Reversal set Sameh approved (2026-12-16): Bollinger 20/2, Stochastic 5/3/3, RSI 7, top to bottom. */
    const val DEFAULT = "Bollinger Bands: Period=20, Deviation=2\nStochastic Oscillator: K period=5, D period=3, Slowing=3\nRSI: Period=7"

    /**
     * The settings label on screen that means [want]: same text first, else one containing the other
     * ("K period" / "%K Period"). Never a shorter generic word for a longer one on the same page.
     */
    fun labelMatches(screen: String, want: String): Int {
        val a = screen.lowercase().replace("%", "").replace(Regex("\\s+"), " ").trim()
        val b = want.lowercase().replace("%", "").replace(Regex("\\s+"), " ").trim()
        if (a.isEmpty() || a.length > 30) return 0
        if (a == b) return 3
        if (a.contains(b) || b.contains(a) && a.length >= 3) return 2
        val wa = a.split(' ').toSet(); val wb = b.split(' ').toSet()
        return if (wa == wb) 2 else 0
    }

    fun parse(text: String): List<Indicator> = text.lines().mapNotNull { line ->
        val l = line.trim()
        if (l.isEmpty() || l.startsWith("#")) return@mapNotNull null
        val name = l.substringBefore(':').trim()
        if (name.isEmpty()) return@mapNotNull null
        val params = if (':' in l) l.substringAfter(':').split(',').mapNotNull { p ->
            val k = p.substringBefore('=').trim()
            val v = p.substringAfter('=', "").trim().replace(',', '.').toDoubleOrNull()
            if (k.isEmpty() || v == null) null else k to v
        } else emptyList()
        Indicator(name, params)
    }

    /** "20", "2.0", "0,5" -> number; anything else null. */
    fun number(t: String): Double? = t.trim().replace(',', '.').toDoubleOrNull()

    /** How many taps on + (positive) or − (negative) from [now] to [target] with [step] per tap. */
    fun taps(now: Double, target: Double, step: Double): Int {
        if (step <= 0.0) return 0
        return Math.round((target - now) / step).toInt()
    }
}
