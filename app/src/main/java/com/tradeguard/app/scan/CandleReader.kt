package com.tradeguard.app.scan

/**
 * Reads candles from a screenshot of the Quotex chart. Pure Kotlin (pixels in, candles out), unit-tested.
 *
 * Bodies = solid green/red blocks at least [minBodyWidth] px wide. Thin things (wicks, indicator
 * lines) are removed first, so Bollinger / Supertrend / MA lines in the same colours do not count.
 * Wicks are then measured as the thin same-colour line above and below the body's centre.
 */
object CandleReader {

    const val NONE = 0
    const val GREEN = 1
    const val RED = 2

    /** One candle. y grows downwards (screen pixels). [body] = 0 for a candle too small to see (doji). */
    data class Candle(
        val left: Int, val right: Int, val color: Int,
        val bodyTop: Int, val bodyBottom: Int,
        val upperWick: Int, val lowerWick: Int,
    ) {
        val cx get() = (left + right) / 2
        val body get() = if (color == NONE) 0 else bodyBottom - bodyTop + 1
        val wicks get() = upperWick + lowerWick
        val up get() = color == GREEN
    }

    data class Region(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val height get() = bottom - top
    }

    /** Quotex candle colours: green ~ (15,190,95), red ~ (230,75,60). Dark fills and greys never match. */
    fun classify(argb: Int): Int {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        if (g >= 110 && g - r >= 50 && g - b >= 25) return GREEN
        if (r >= 150 && r - g >= 55 && r - b >= 45) return RED
        return NONE
    }

    /**
     * Candles in [region], left to right. [pixels] is the whole screenshot (ARGB, row by row, [width] wide).
     * Gaps wider than one candle step are filled with tiny "NONE" candles, so a doji is never skipped.
     */
    fun read(pixels: IntArray, width: Int, region: Region, minBodyWidth: Int = maxOf(5, width / 200)): List<Candle> {
        val l = region.left.coerceIn(0, width - 1)
        val r = region.right.coerceIn(l + 1, width)
        val rows = pixels.size / width
        val t = region.top.coerceIn(0, rows - 1)
        val btm = region.bottom.coerceIn(t + 1, rows)
        val w = r - l
        val h = btm - t
        val mask = ByteArray(w * h)
        for (y in 0 until h) {
            val row = (t + y) * width + l
            for (x in 0 until w) mask[y * w + x] = classify(pixels[row + x]).toByte()
        }
        // Solid = the same colour for minBodyWidth pixels in a row (removes wicks and slanted lines).
        val solid = ByteArray(w * h)
        val k = minBodyWidth
        for (y in 0 until h) {
            var runColor = 0; var runStart = 0
            for (x in 0..w) {
                val c = if (x < w) mask[y * w + x].toInt() else -1
                if (c != runColor) {
                    if (runColor != 0 && x - runStart >= k) for (i in runStart until x) solid[y * w + i] = runColor.toByte()
                    runColor = c; runStart = x
                }
            }
        }
        // Per column: the longest vertical run of solid pixels (colour, top, bottom).
        val minH = maxOf(4, h / 150)
        val colColor = IntArray(w); val colTop = IntArray(w); val colBot = IntArray(w)
        for (x in 0 until w) {
            var best = 0; var bestC = 0; var bestTop = 0
            var c0 = 0; var start = 0
            for (y in 0..h) {
                val c = if (y < h) solid[y * w + x].toInt() else -1
                if (c != c0) {
                    if (c0 > 0 && y - start > best) { best = y - start; bestC = c0; bestTop = start }
                    c0 = c; start = y
                }
            }
            if (best >= minH) { colColor[x] = bestC; colTop[x] = bestTop; colBot[x] = bestTop + best - 1 }
        }
        // Neighbouring columns of the same colour that overlap vertically = one body.
        val raw = ArrayList<Candle>()
        var x = 0
        val maxW = maxOf(k * 8, w / 12)
        while (x < w) {
            val c = colColor[x]
            if (c == 0) { x++; continue }
            var x2 = x; var top = colTop[x]; var bot = colBot[x]
            while (x2 + 1 < w && colColor[x2 + 1] == c && colTop[x2 + 1] <= bot && colBot[x2 + 1] >= top) {
                x2++; top = minOf(top, colTop[x2]); bot = maxOf(bot, colBot[x2])
            }
            val cw = x2 - x + 1
            if (cw >= k && cw <= maxW) {
                val cx = (x + x2) / 2
                val up = wick(mask, w, h, cx, top - 1, -1, c)
                val down = wick(mask, w, h, cx, bot + 1, 1, c)
                raw.add(Candle(l + x, l + x2, c, t + top, t + bot, up, down))
            }
            x = x2 + 1
        }
        return fillGaps(raw)
    }

    /** Length of the thin same-colour line from [y0] going [dir] (1 px gaps allowed). */
    private fun wick(mask: ByteArray, w: Int, h: Int, cx: Int, y0: Int, dir: Int, c: Int): Int {
        var y = y0; var len = 0; var gap = 0
        while (y in 0 until h) {
            var hit = false
            for (dx in -1..1) { val xx = cx + dx; if (xx in 0 until w && mask[y * w + xx].toInt() == c) { hit = true; break } }
            if (hit) { len += 1 + gap; gap = 0 } else { gap++; if (gap > 1) break }
            y += dir
        }
        return len
    }

    /** Typical distance between neighbouring candles. */
    fun step(candles: List<Candle>): Int {
        if (candles.size < 3) return 0
        val d = candles.zipWithNext { a, b -> b.cx - a.cx }.sorted()
        return d[d.size / 3]   // lower third: neighbours, not gaps
    }

    private fun fillGaps(c: List<Candle>): List<Candle> {
        val s = step(c)
        if (s <= 0) return c
        val out = ArrayList<Candle>()
        for (i in c.indices) {
            if (i > 0) {
                val gap = c[i].cx - c[i - 1].cx
                val missing = Math.round(gap.toDouble() / s).toInt() - 1
                if (missing in 1..3) for (m in 1..missing) {
                    val mx = c[i - 1].cx + s * m
                    val y = (c[i - 1].bodyTop + c[i].bodyTop) / 2
                    out.add(Candle(mx - 1, mx + 1, NONE, y, y, 0, 0))
                }
            }
            out.add(c[i])
        }
        return out
    }
}
