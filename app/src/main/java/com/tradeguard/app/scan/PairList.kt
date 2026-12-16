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
    /** An integer % not part of a change like "+0.28%" or "-0.5%" or "+0%". */
    private val payoutRx = Regex("(?<![\\d.+\\-])(\\d{1,3})\\s?%")

    /** Web text often has no-break spaces ("USD/ARS\u00a0(OTC)"): plain spaces before any matching. */
    fun norm(t: String) = t.replace('\u2215', '/').replace('\u2044', '/').replace('\uff0f', '/').replace('\u00a0', ' ').replace('\u202f', ' ').replace('\u2009', ' ').replace(Regex("\\s+"), " ").trim()

    fun isPairName(t: String) = pairRx.matches(norm(t).uppercase())

    private val pairStartRx = Regex("^([A-Z]{3,5})/([A-Z]{3,5})(\\s*\\(?OTC\\)?)?(?![A-Z])")

    /** Pair name at the start of a longer text ("NZD/USD (OTC) Profit 1+ min 93% ..."), else null. */
    fun pairPrefix(t: String): String? = pairStartRx.find(norm(t).uppercase())?.value?.trim()

    fun isOtc(name: String) = name.uppercase().contains("OTC")

    /** Payout values in one text, left to right ("Profit 1+ min 92%  5+ min 94%" -> [92, 94]). */
    fun payouts(text: String): List<Int> =
        payoutRx.findAll(norm(text)).mapNotNull { it.groupValues[1].toIntOrNull()?.takeIf { v -> v in 1..100 } }.toList()

    /**
     * Pair rows on screen, top to bottom. Quotex list row: name on the first line ("USD/BRL (OTC)",
     * change "+0.28%" on the right, ignored), payouts on the line below ("Profit 1+ min 92%  5+ min 94%").
     * The payout is the first (left-most) one: 1+ min. The trade panel has it on the same line ("93%").
     */
    fun rows(items: List<Item>): List<Row> {
        val pcts = items.mapNotNull { v -> payouts(v.text).firstOrNull()?.let { it to v } } +
            // "95" and "%" as two texts: a bare number counts too (only below a pair name, see the filter).
            items.mapNotNull { v -> Regex("^(\\d{2,3})$").matchEntire(norm(v.text))?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 50..100 }?.let { it to v } }
        val out = ArrayList<Row>()
        val names = items.filter { pairPrefix(it.text) != null }.sortedBy { it.top }
        for (p in names) {
            val h = maxOf(p.bottom - p.top, 20)
            if (!isPairName(p.text)) {
                // Whole row in one text (name + payouts): read both from it.
                val own = payouts(p.text.substringAfter("/")).firstOrNull()
                if (own != null) {
                    val nm = pairPrefix(p.text)!!
                    if (out.none { it.name == nm && abs(it.item.cy - p.cy) < h }) out.add(Row(nm, own, p))
                    continue
                }
            }
            val nextTop = names.firstOrNull { it.top > p.top + h / 2 }?.top ?: Int.MAX_VALUE
            val pct = pcts.filter { (_, v) -> v.cy >= p.top && v.cy <= p.bottom + h * 2 && v.top < nextTop && v.right > p.left - h * 4 && v !== p }
                .minWithOrNull(compareBy({ maxOf(0, it.second.cy - p.cy) / h }, { it.second.left })) ?: continue
            val name = pairPrefix(p.text) ?: norm(p.text)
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
