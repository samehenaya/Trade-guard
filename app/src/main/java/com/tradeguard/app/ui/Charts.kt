package com.tradeguard.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * Performance chart for Home.
 *  - Line: running profit through the period, soft fill to zero, a dot per closed trade
 *    (green win / red loss), the latest value marked.
 *  - Bars: one bar per day (green up, red down) from a zero line.
 * Touch and drag across it to read any point; the value shows in a small box.
 * Always drawn left to right (time runs the same way in Arabic and English).
 */
class PerfChart(c: Context) : View(c) {

    class Point(val x: Long, val value: Double, val label: String, val win: Boolean? = null)

    private var pts: List<Point> = emptyList()
    private var bars = false
    private var fmt: (Double) -> String = { String.format(java.util.Locale.US, "%+.2f", it) }
    private var sel = -1

    private val d = resources.displayMetrics.density
    private fun px(dp: Int) = dp * d

    private val lineP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f * d; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    private val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val zeroP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * d; pathEffect = DashPathEffect(floatArrayOf(4f * d, 4f * d), 0f) }
    private val gridP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * d }
    private val dotP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textP = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = Tokens.TYPE_MICRO_SIZE * resources.displayMetrics.scaledDensity }
    private val tipP = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = Tokens.TYPE_CAPTION_SIZE * resources.displayMetrics.scaledDensity }
    private val boxP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    init {
        layoutDirection = LAYOUT_DIRECTION_LTR
        textP.typeface = Ui.face(c, 500)
        tipP.typeface = Ui.face(c, 600)
        contentDescription = L.t("شارت الأداء. المس واسحب لتشوف القيم.", "Performance chart. Touch and drag to read values.")
    }

    fun setData(points: List<Point>, asBars: Boolean, format: (Double) -> String) {
        pts = points; bars = asBars; fmt = format; sel = -1
        invalidate()
    }

    // Plot area (labels sit outside it at the bottom and on the end side).
    private val top get() = px(Tokens.SPACE_2)
    private val bottom get() = height - px(Tokens.SPACE_6)
    private val left get() = px(Tokens.SPACE_1)
    private var axisW = 0f
    private val right get() = width - axisW

    private fun range(): Pair<Double, Double> {
        var lo = minOf(0.0, pts.minOf { it.value }); var hi = maxOf(0.0, pts.maxOf { it.value })
        if (hi - lo < 0.01) { lo -= 1; hi += 1 }
        val m = (hi - lo) * 0.08
        return (lo - m) to (hi + m)
    }

    private fun xAt(i: Int): Float {
        if (bars) { val slot = (right - left) / pts.size; return left + slot * (i + 0.5f) }
        val t0 = pts.first().x; val t1 = maxOf(pts.last().x, t0 + 1)
        return left + (right - left) * (pts[i].x - t0) / (t1 - t0).toFloat()
    }

    override fun onDraw(canvas: Canvas) {
        if (pts.isEmpty()) return
        val (lo, hi) = range()
        axisW = maxOf(textP.measureText(fmt(hi)), textP.measureText(fmt(lo))) + px(Tokens.SPACE_3)
        fun y(v: Double) = top + (bottom - top) * (1f - ((v - lo) / (hi - lo)).toFloat())
        val up = Ui.GREEN; val down = Ui.RED
        textP.color = Ui.MUTED; gridP.color = Ui.STROKE; zeroP.color = Ui.STROKE_STRONG

        // Axis values on the end side: top, zero, bottom.
        val tx = right + px(Tokens.SPACE_2)
        fun axis(v: Double) { val yy = y(v); canvas.drawLine(left, yy, right, yy, gridP); canvas.drawText(fmt(v), tx, yy + textP.textSize / 3, textP) }
        axis(hi - (hi - lo) * 0.08); axis(lo + (hi - lo) * 0.08)
        val y0 = y(0.0)
        canvas.drawLine(left, y0, right, y0, zeroP)
        canvas.drawText("0", tx, y0 + textP.textSize / 3, textP)

        if (bars) {
            val slot = (right - left) / pts.size
            val bw = (slot * 0.62f).coerceAtMost(px(Tokens.SPACE_6))
            pts.forEachIndexed { i, p ->
                val cx = xAt(i)
                dotP.color = if (p.value >= 0) up else down
                if (sel >= 0 && sel != i) dotP.alpha = 90
                val yy = y(p.value)
                val r = RectF(cx - bw / 2, minOf(yy, y0), cx + bw / 2, maxOf(yy, y0).let { if (abs(it - minOf(yy, y0)) < d) it + d else it })
                canvas.drawRoundRect(r, px(Tokens.RADIUS_XS), px(Tokens.RADIUS_XS), dotP)
                dotP.alpha = 255
            }
        } else {
            val last = pts.last().value
            val col = if (last >= 0) up else down
            val path = Path()
            pts.forEachIndexed { i, p -> if (i == 0) path.moveTo(xAt(i), y(p.value)) else path.lineTo(xAt(i), y(p.value)) }
            val fill = Path(path).apply { lineTo(xAt(pts.size - 1), y0); lineTo(xAt(0), y0); close() }
            fillP.shader = LinearGradient(0f, top, 0f, bottom, (col and 0x00FFFFFF) or 0x40000000, col and 0x00FFFFFF, Shader.TileMode.CLAMP)
            canvas.drawPath(fill, fillP)
            lineP.color = col
            canvas.drawPath(path, lineP)
            // A dot per trade when there are not too many to read.
            if (pts.size <= 60) pts.forEachIndexed { i, p ->
                if (p.win == null) return@forEachIndexed
                dotP.color = if (p.win) up else down
                canvas.drawCircle(xAt(i), y(p.value), 2.5f * d, dotP)
            }
            dotP.color = col
            canvas.drawCircle(xAt(pts.size - 1), y(last), 4.5f * d, dotP)
            dotP.color = Ui.PANEL
            canvas.drawCircle(xAt(pts.size - 1), y(last), 2f * d, dotP)
        }

        // Time labels under the plot: first, middle and last.
        val by = height - px(Tokens.SPACE_1)
        val idx = if (pts.size >= 3) listOf(0, pts.size / 2, pts.size - 1) else pts.indices.toList()
        var lastEnd = -1f
        for (i in idx.distinct()) {
            val s = pts[i].label
            val w = textP.measureText(s)
            val x = (xAt(i) - w / 2).coerceIn(left, right - w)
            if (x > lastEnd + px(Tokens.SPACE_2)) { canvas.drawText(s, x, by, textP); lastEnd = x + w }
        }

        // Selected point: guide line and value box.
        if (sel in pts.indices) {
            val p = pts[sel]; val sx = xAt(sel); val sy = y(p.value)
            gridP.color = Ui.MUTED
            canvas.drawLine(sx, top, sx, bottom, gridP)
            dotP.color = if (p.value >= 0) up else down
            if (!bars) canvas.drawCircle(sx, sy, 4.5f * d, dotP)
            val t1 = fmt(p.value); val t2 = p.label
            tipP.color = dotP.color
            textP.color = Ui.MUTED
            val w = maxOf(tipP.measureText(t1), textP.measureText(t2)) + px(Tokens.SPACE_4)
            val h = tipP.textSize + textP.textSize + px(Tokens.SPACE_3)
            val bx = (sx - w / 2).coerceIn(0f, width - w)
            boxP.color = Ui.FIELD
            canvas.drawRoundRect(RectF(bx, top, bx + w, top + h), px(Tokens.RADIUS_SM), px(Tokens.RADIUS_SM), boxP)
            canvas.drawText(t1, bx + px(Tokens.SPACE_2), top + px(Tokens.SPACE_1) + tipP.textSize, tipP)
            canvas.drawText(t2, bx + px(Tokens.SPACE_2), top + px(Tokens.SPACE_2) + tipP.textSize + textP.textSize, textP)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (pts.isEmpty()) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                var best = 0; var bd = Float.MAX_VALUE
                for (i in pts.indices) { val dd = abs(xAt(i) - e.x); if (dd < bd) { bd = dd; best = i } }
                if (best != sel) { sel = best; performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); invalidate() }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                sel = -1; invalidate(); return true
            }
        }
        return super.onTouchEvent(e)
    }
}
