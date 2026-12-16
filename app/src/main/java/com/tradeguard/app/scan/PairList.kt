package com.tradeguard.app.scan

import kotlin.math.abs

/** Reads the Quotex pair list (name + payout %) from screen text and picks the next pair. Pure Kotlin, unit-tested. */
object PairList {

    const val ALL = "all"
    const val OTC = "otc"
    const val REAL = "real"

    data class Item(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val cx get() = (left + right) / 2
        val cy get() = (top + bottom) / 2
    }

    data class Row(val name: String, val payout: Int, val item: Item)

    private val pairRx = Regex("^([A-Z]{3,5})/([A-Z]{3,5})(\\s*\\(?OTC\\)?)?$")
    private val pctRx = Regex("^\\+?(\\d{1,3})\\s?%$")

    fun isPairName(t: String) = pairRx.matches(t.trim().uppercase())

    fun isOtc(name: String) = name.uppercase().contains("OTC")

    /** Pair rows on screen, top to bottom: each pair name with the % on the same line (to its right). */
    fun rows(items: List<Item>): List<Row> {
        val pcts = items.mapNotNull { v -> pctRx.matchEntire(v.text.trim())?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..100 }?.let { it to v } }
        val out = ArrayList<Row>()
        for (p in items.filter { isPairName(it.text) }) {
            val h = maxOf(p.bottom - p.top, 20)
            val pct = pcts.filter { abs(it.second.cy - p.cy) <= h && it.second.cx > p.left }
                .minByOrNull { abs(it.second.cy - p.cy) * 4 + abs(it.second.cx - p.cx) / 4 } ?: continue
            val name = p.text.trim().replace(Regex("\\s+"), " ")
            if (out.any { it.name == name && abs(it.item.cy - p.cy) < h }) continue
            out.add(Row(name, pct.first, p))
        }
        return out.sortedBy { it.item.top }
    }

    /** First row (top to bottom) with payout >= [minPayout], allowed by [filter], not yet visited and not the current pair. */
    fun next(rows: List<Row>, minPayout: Int, visited: Set<String>, filter: String, current: String): Row? =
        rows.firstOrNull { r ->
            r.payout >= minPayout && key(r.name) !in visited && key(r.name) != key(current) &&
                when (filter) { OTC -> isOtc(r.name); REAL -> !isOtc(r.name); else -> true }
        }

    /** Same pair, however it is written ("EUR/USD (OTC)" / "EUR/USD OTC"). */
    fun key(name: String) = name.uppercase().replace(Regex("[^A-Z/]"), "")
}
