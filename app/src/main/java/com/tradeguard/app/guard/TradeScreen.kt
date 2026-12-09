package com.tradeguard.app.guard

import kotlin.math.abs

/** Finds the Buy/Sell buttons and the trade time (Timer field) in the screen text. Pure Kotlin, unit-tested. */
object TradeScreen {

    data class Item(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val cx get() = (left + right) / 2
        val cy get() = (top + bottom) / 2
    }

    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int)

    const val DEFAULT_BUTTON_WORDS = "up,down,buy,sell,call,put,higher,lower,أعلى,أدنى,شراء,بيع,صعود,هبوط"
    private val TIMER_LABELS = setOf("timer", "time", "duration", "expiration", "expiration time", "الوقت", "المؤقت", "المدة", "الزمن")

    private val hms = Regex("^(\\d{1,2}):(\\d{2}):(\\d{2})$")
    private val ms = Regex("^(\\d{1,2}):(\\d{2})$")
    private val unitAfter = Regex("(?i)^(\\d{1,3})\\s*(s|sec|secs|seconds|ث|ثانية|ثواني|m|min|mins|minutes|د|دقيقة|دقائق|h|hour|ساعة)$")
    private val unitBefore = Regex("(?i)^([smh])(\\d{1,3})$")

    /** "00:00:05" -> 5, "00:01:00" -> 60, "5s" -> 5, "M1" -> 60. "01:00" only when [allowTwoPart]. */
    fun parseDuration(raw: String, allowTwoPart: Boolean): Int? {
        val s = raw.trim()
        hms.matchEntire(s)?.let { m ->
            val (h, mi, se) = m.destructured
            return valid(h.toInt() * 3600 + mi.toInt() * 60 + se.toInt())
        }
        if (allowTwoPart) ms.matchEntire(s)?.let { m ->
            val (mi, se) = m.destructured
            if (se.toInt() < 60) return valid(mi.toInt() * 60 + se.toInt())
        }
        unitAfter.matchEntire(s)?.let { m -> return valid(m.groupValues[1].toInt() * unit(m.groupValues[2])) }
        unitBefore.matchEntire(s)?.let { m -> return valid(m.groupValues[2].toInt() * unit(m.groupValues[1])) }
        return null
    }

    private fun unit(u: String): Int = when (u.lowercase().firstOrNull()) {
        's', 'ث' -> 1
        'm', 'د' -> 60
        'h', 'س' -> 3600
        else -> 1
    }

    private fun valid(sec: Int) = if (sec in 1..4 * 3600) sec else null

    fun words(csv: String) = csv.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }

    fun isButtonText(text: String, words: List<String>): Boolean {
        val t = text.trim().lowercase()
        if (t.isEmpty() || t.length > 20) return false
        return words.any { t == it || t.startsWith("$it ") || t.endsWith(" $it") }
    }

    /** Box around all Buy/Sell buttons in the lower part of the screen, or null. */
    fun findButtons(items: List<Item>, screenHeight: Int, words: List<String>): Box? {
        val hits = items.filter { it.top >= screenHeight * 0.45 && isButtonText(it.text, words) }
        if (hits.isEmpty()) return null
        val b = Box(hits.minOf { it.left }, hits.minOf { it.top }, hits.maxOf { it.right }, hits.maxOf { it.bottom })
        if (b.bottom - b.top > screenHeight * 0.4) return null
        return b
    }

    private val pairRegex = Regex("^[A-Z]{3,5}/[A-Z]{3,5}( ?\\(OTC\\))?$")
    private val payoutRegex = Regex("^\\+?(\\d{1,3})\\s?%$")
    private val STAKE_LABELS = setOf("investment", "amount", "المبلغ", "الاستثمار", "مبلغ")

    /** Asset name like "EUR/USD" or "EUR/USD (OTC)": the top-most one on screen (the chart header). */
    fun findPair(items: List<Item>): Item? =
        items.filter { pairRegex.matches(it.text.trim().uppercase()) }.minByOrNull { it.top }

    /** Payout % of the pair: the "%" value closest to the pair name (e.g. "+85%" or "85%"). */
    fun findPayout(items: List<Item>, pair: Item?): Int? {
        val all = items.mapNotNull { v -> payoutRegex.matchEntire(v.text.trim())?.groupValues?.get(1)?.toIntOrNull()?.let { it to v } }
            .filter { it.first in 1..100 }
        if (all.isEmpty()) return null
        if (pair == null) return all.first().first
        return all.minByOrNull { abs(it.second.cy - pair.cy) + abs(it.second.cx - pair.cx) / 3 }!!.first
    }

    /** Stake from the Investment field: the money value closest below its label. */
    fun findStake(items: List<Item>, screenHeight: Int): Double? {
        val labels = items.filter { it.text.trim().lowercase() in STAKE_LABELS }
        for (label in labels) {
            val v = items.filter { it !== label && it.cy - label.cy in -screenHeight / 50..screenHeight / 8 }
                .mapNotNull { v -> parseStake(v.text)?.let { it to v } }
                .minByOrNull { abs(it.second.cy - label.cy) + abs(it.second.cx - label.cx) / 2 }
            if (v != null) return v.first
        }
        return null
    }

    /** The stake value item itself (to know where the stake field is). */
    fun findStakeItem(items: List<Item>, screenHeight: Int): Item? {
        val labels = items.filter { it.text.trim().lowercase() in STAKE_LABELS }
        for (label in labels) {
            val v = items.filter { it !== label && it.cy - label.cy in -screenHeight / 50..screenHeight / 8 }
                .filter { parseStake(it.text) != null }
                .minByOrNull { abs(it.cy - label.cy) + abs(it.cx - label.cx) / 2 }
            if (v != null) return v
        }
        return null
    }

    private val PLUS_WORDS = setOf("+", "plus", "increase", "add", "زيادة")

    /** The "+" button next to the stake value, or null. */
    fun findPlus(items: List<Item>, stake: Item): Item? {
        val h = maxOf(stake.bottom - stake.top, 20)
        return items.filter { it !== stake }
            .filter { t -> val x = t.text.trim().lowercase(); x in PLUS_WORDS || x.endsWith("plus") || x.contains("increase") }
            .filter { abs(it.cy - stake.cy) < h * 2 }
            .minByOrNull { abs(it.cx - stake.cx) + abs(it.cy - stake.cy) }
    }

    private val DEMO_RX = Regex("(?i)(^|[^a-z])demo([^a-z]|$)|تجريبي")
    private val LIVE_RX = Regex("(?i)(^|[^a-z])(live|real)([^a-z]|$)|حقيقي")

    /** "demo" / "live" for an account label ("Demo account", "LIVE", "Real account"), else null. Short texts only. */
    fun accountKind(text: String): String? {
        val t = text.trim()
        if (t.isEmpty() || t.length > 24) return null
        if (DEMO_RX.containsMatchIn(t)) return "demo"
        if (LIVE_RX.containsMatchIn(t) && !t.contains('|')) return "live"
        return null
    }

    /** The Quotex trade page = Buy/Sell buttons + a trade Timer on screen together. Never a keyword. */
    fun isTradePage(items: List<Item>, screenHeight: Int, words: List<String>): Boolean {
        val b = findButtons(items, screenHeight, words) ?: return false
        return findTimerSeconds(items, screenHeight, b) != null
    }

    fun isOtc(pair: String) = pair.uppercase().contains("OTC")

    fun parseStake(raw: String): Double? {
        val t = raw.trim().replace("$", "").replace("USD", "").replace(",", "").trim()
        if (t.isEmpty() || t.length > 10) return null
        return t.toDoubleOrNull()?.takeIf { it > 0 && it < 1_000_000 }
    }

    /** "BUY" for up/buy/call/higher words, "SELL" for down/sell/put/lower, else null. */
    fun direction(text: String): String? {
        val t = text.trim().lowercase()
        if (listOf("up", "buy", "call", "higher", "أعلى", "شراء", "صعود").any { t == it || t.startsWith("$it ") }) return "BUY"
        if (listOf("down", "sell", "put", "lower", "أدنى", "بيع", "هبوط").any { t == it || t.startsWith("$it ") }) return "SELL"
        return null
    }

    /** Trade time in seconds from the Timer field, or null if not seen. */
    fun findTimerSeconds(items: List<Item>, screenHeight: Int, buttons: Box?): Int? {
        val labels = items.filter { it.text.trim().lowercase() in TIMER_LABELS }
        val near = labels.flatMap { label ->
            items.mapNotNull { v ->
                if (v === label) return@mapNotNull null
                val sec = parseDuration(v.text, allowTwoPart = true) ?: return@mapNotNull null
                val dy = v.cy - label.cy
                if (dy < -screenHeight * 0.02 || dy > screenHeight * 0.12) return@mapNotNull null
                Triple(sec, abs(dy) + abs(v.cx - label.cx) / 2, v)
            }
        }
        near.minByOrNull { it.second }?.let { return it.first }
        // No label: a clear duration ("00:00:05", "5s") in the lower part, closest to the buttons.
        val loose = items.filter { it.top >= screenHeight * 0.4 }
            .mapNotNull { v -> parseDuration(v.text, allowTwoPart = false)?.let { it to v } }
        if (loose.isEmpty()) return null
        val anchor = buttons?.top ?: screenHeight
        return loose.minByOrNull { abs(anchor - it.second.cy) }!!.first
    }
}
