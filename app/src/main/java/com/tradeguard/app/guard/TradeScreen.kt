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
