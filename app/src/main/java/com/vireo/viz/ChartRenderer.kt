package com.vireo.viz

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Draws a [ChartSpec] to a Bitmap with android.graphics, so UI, PDF and DOCX all match. */
object ChartRenderer {

    private val PALETTE = intArrayOf(
        0xFF1F8A66.toInt(), 0xFF3D7FD9.toInt(), 0xFFE3A321.toInt(),
        0xFFD9546C.toInt(), 0xFF8A6BCB.toInt(), 0xFF27A6B8.toInt(),
        0xFFEF7D3C.toInt(), 0xFF6E8B3D.toInt(),
    )

    fun render(spec: ChartSpec, w: Int, h: Int, dark: Boolean, transparent: Boolean = false): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val bg = if (dark) 0xFF1E1F20.toInt() else Color.WHITE
        if (!transparent) c.drawColor(bg) else c.drawColor(Color.TRANSPARENT)
        val ink = if (dark) 0xFFE6E6E3.toInt() else 0xFF1B1C1A.toInt()
        val sub = if (dark) 0xFFA6AAA4.toInt() else 0xFF6A6E69.toInt()
        val grid = if (dark) 0xFF3A3C3B.toInt() else 0xFFE3E4DE.toInt()
        val s = w / 1000f

        val titlePaint = paint(ink, 34f * s, bold = true)
        c.drawText(ellipsize(spec.title, titlePaint, w - 80f * s), 40f * s, 60f * s, titlePaint)

        val multi = spec.series.size > 1 && spec.type != "pie"
        var top = 96f * s
        if (multi) { drawLegend(c, spec, 40f * s, top, s, ink); top += 38f * s }

        when (spec.type) {
            "pie" -> drawPie(c, spec, RectF(30f * s, top, w - 30f * s, h - 24f * s), s, ink, sub, bg)
            "hbar" -> drawHBar(c, spec, RectF(40f * s, top, w - 50f * s, h - 24f * s), s, ink, sub, grid)
            "line" -> drawLine(c, spec, RectF(40f * s, top, w - 50f * s, h - 20f * s), s, ink, sub, grid, bg)
            else -> drawBar(c, spec, RectF(40f * s, top, w - 50f * s, h - 20f * s), s, ink, sub, grid)
        }
        return bmp
    }

    private fun paint(color: Int, size: Float, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; textSize = size; textAlign = align
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }

    private fun ellipsize(t: String, p: Paint, maxW: Float): String {
        if (p.measureText(t) <= maxW) return t
        var n = t.length
        while (n > 1 && p.measureText(t.substring(0, n) + "…") > maxW) n--
        return t.substring(0, n) + "…"
    }

    private fun fmt(v: Double): String {
        val a = abs(v)
        return when {
            a >= 1e9 -> trim(v / 1e9) + "B"
            a >= 1e6 -> trim(v / 1e6) + "M"
            a >= 1e4 -> trim(v / 1e3) + "k"
            v == floor(v) -> v.toLong().toString()
            else -> "%.1f".format(v)
        }
    }

    private fun trim(v: Double): String = if (v == floor(v)) v.toLong().toString() else "%.1f".format(v)

    private fun niceStep(x: Double): Double {
        if (x <= 0) return 1.0
        val e = floor(log10(x)); val f = x / 10.0.pow(e)
        val nf = when { f < 1.5 -> 1.0; f < 3 -> 2.0; f < 7 -> 5.0; else -> 10.0 }
        return nf * 10.0.pow(e)
    }

    private class Axis(val min: Double, val max: Double, val step: Double)

    private fun axisFor(values: List<Double>): Axis {
        val lo = min(0.0, values.minOrNull() ?: 0.0)
        val hi = max(0.0, values.maxOrNull() ?: 1.0).let { if (it == lo) it + 1 else it }
        val step = niceStep((hi - lo) / 4.0)
        return Axis(floor(lo / step) * step, ceil(hi / step) * step, step)
    }

    private fun colorOf(i: Int) = PALETTE[i % PALETTE.size]

    private fun drawLegend(c: Canvas, spec: ChartSpec, x0: Float, y: Float, s: Float, ink: Int) {
        var x = x0
        val p = paint(ink, 22f * s)
        spec.series.forEachIndexed { i, ser ->
            val name = ser.name.ifBlank { "Series ${i + 1}" }
            c.drawRoundRect(RectF(x, y - 16f * s, x + 18f * s, y + 2f * s), 4f * s, 4f * s,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colorOf(i) })
            c.drawText(name, x + 26f * s, y, p)
            x += 26f * s + p.measureText(name) + 28f * s
        }
    }

    private fun drawBar(c: Canvas, spec: ChartSpec, r: RectF, s: Float, ink: Int, sub: Int, grid: Int) {
        val all = spec.series.flatMap { it.values }
        val ax = axisFor(all)
        val labelP = paint(sub, 21f * s, align = Paint.Align.CENTER)
        val yP = paint(sub, 20f * s, align = Paint.Align.RIGHT)
        val yLabelW = (ax.min..ax.max step ax.step).maxOfOrNull { yP.measureText(fmt(it)) } ?: 40f
        val plot = RectF(r.left + yLabelW + 14f * s, r.top + 10f * s, r.right, r.bottom - 40f * s)
        drawGrid(c, plot, ax, yP, grid)

        val n = spec.labels.size
        val groupW = plot.width() / n
        val k = spec.series.size
        val barW = min(groupW * 0.7f / k, 90f * s)
        val showVals = n * k <= 14
        val vP = paint(ink, 19f * s, align = Paint.Align.CENTER)
        val zeroY = yFor(0.0, ax, plot)
        spec.labels.forEachIndexed { i, lab ->
            val gx = plot.left + groupW * i + groupW / 2
            val startX = gx - barW * k / 2
            spec.series.forEachIndexed { j, ser ->
                val v = ser.values.getOrNull(i) ?: return@forEachIndexed
                val x = startX + barW * j
                val y = yFor(v, ax, plot)
                val rect = RectF(x + 2f * s, min(y, zeroY), x + barW - 2f * s, max(y, zeroY))
                c.drawRoundRect(rect, 6f * s, 6f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colorOf(if (k == 1) 0 else j) })
                if (showVals) c.drawText(fmt(v), rect.centerX(), (if (v >= 0) rect.top - 8f * s else rect.bottom + 22f * s), vP)
            }
            val maxChars = max(4, (groupW / (11f * s)).toInt())
            val txt = if (lab.length > maxChars) lab.take(maxChars - 1) + "…" else lab
            if (n <= 9 || i % 2 == 0) c.drawText(txt, gx, plot.bottom + 30f * s, labelP)
        }
    }

    private fun drawGrid(c: Canvas, plot: RectF, ax: Axis, yP: Paint, grid: Int) {
        val gp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = grid; strokeWidth = 1.5f }
        var v = ax.min
        while (v <= ax.max + ax.step / 100) {
            val y = yFor(v, ax, plot)
            c.drawLine(plot.left, y, plot.right, y, gp)
            c.drawText(fmt(v), plot.left - 10f, y + yP.textSize / 3, yP)
            v += ax.step
        }
    }

    private fun yFor(v: Double, ax: Axis, plot: RectF): Float =
        (plot.bottom - ((v - ax.min) / (ax.max - ax.min)).toFloat() * plot.height())

    private fun drawLine(c: Canvas, spec: ChartSpec, r: RectF, s: Float, ink: Int, sub: Int, grid: Int, bg: Int) {
        val ax = axisFor(spec.series.flatMap { it.values })
        val labelP = paint(sub, 21f * s, align = Paint.Align.CENTER)
        val yP = paint(sub, 20f * s, align = Paint.Align.RIGHT)
        val yLabelW = (ax.min..ax.max step ax.step).maxOfOrNull { yP.measureText(fmt(it)) } ?: 40f
        val plot = RectF(r.left + yLabelW + 14f * s, r.top + 14f * s, r.right - 14f * s, r.bottom - 40f * s)
        drawGrid(c, plot, ax, yP, grid)
        val n = spec.labels.size
        fun xAt(i: Int) = if (n == 1) plot.centerX() else plot.left + plot.width() * i / (n - 1)
        spec.series.forEachIndexed { j, ser ->
            val col = colorOf(j)
            val path = Path()
            ser.values.forEachIndexed { i, v ->
                val x = xAt(i); val y = yFor(v, ax, plot)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = col; style = Paint.Style.STROKE; strokeWidth = 5f * s
                strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
            })
            ser.values.forEachIndexed { i, v ->
                val x = xAt(i); val y = yFor(v, ax, plot)
                c.drawCircle(x, y, 8f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg })
                c.drawCircle(x, y, 6f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col })
                if (n <= 10 && spec.series.size == 1) {
                    c.drawText(fmt(v), x, y - 16f * s, paint(ink, 19f * s, align = Paint.Align.CENTER))
                }
            }
        }
        val maxChars = max(4, (plot.width() / n / (11f * s)).toInt())
        spec.labels.forEachIndexed { i, lab ->
            val txt = if (lab.length > maxChars) lab.take(maxChars - 1) + "…" else lab
            if (n <= 9 || i % 2 == 0) c.drawText(txt, xAt(i), plot.bottom + 30f * s, labelP)
        }
    }

    private fun drawHBar(c: Canvas, spec: ChartSpec, r: RectF, s: Float, ink: Int, sub: Int, grid: Int) {
        val vals = spec.series.first().values
        val ax = axisFor(vals)
        val labP = paint(sub, 21f * s, align = Paint.Align.RIGHT)
        val labW = min(spec.labels.maxOf { labP.measureText(it) }, 200f * s)
        val plot = RectF(r.left + labW + 16f * s, r.top, r.right - 50f * s, r.bottom - 34f * s)
        val gp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = grid; strokeWidth = 1.5f }
        val axP = paint(sub, 19f * s, align = Paint.Align.CENTER)
        var v = ax.min
        while (v <= ax.max + ax.step / 100) {
            val x = plot.left + ((v - ax.min) / (ax.max - ax.min)).toFloat() * plot.width()
            c.drawLine(x, plot.top, x, plot.bottom, gp)
            c.drawText(fmt(v), x, plot.bottom + 26f * s, axP)
            v += ax.step
        }
        val n = spec.labels.size
        val rowH = plot.height() / n
        val barH = min(rowH * 0.66f, 60f * s)
        val vP = paint(ink, 19f * s)
        spec.labels.forEachIndexed { i, lab ->
            val cy = plot.top + rowH * i + rowH / 2
            val value = vals.getOrNull(i) ?: return@forEachIndexed
            val x1 = plot.left + ((value - ax.min) / (ax.max - ax.min)).toFloat() * plot.width()
            val x0 = plot.left + ((0 - ax.min) / (ax.max - ax.min)).toFloat() * plot.width()
            c.drawRoundRect(RectF(min(x0, x1), cy - barH / 2, max(x0, x1), cy + barH / 2), 6f * s, 6f * s,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colorOf(0) })
            c.drawText(ellipsize(lab, labP, labW), plot.left - 10f * s, cy + 7f * s, labP)
            c.drawText(fmt(value), max(x0, x1) + 8f * s, cy + 7f * s, vP)
        }
    }

    private fun drawPie(c: Canvas, spec: ChartSpec, r: RectF, s: Float, ink: Int, sub: Int, bg: Int) {
        val vals = spec.series.first().values.map { max(0.0, it) }
        val total = vals.sum().takeIf { it > 0 } ?: 1.0
        val size = min(r.height(), r.width() * 0.55f)
        val circle = RectF(r.left + 20f * s, r.centerY() - size / 2, r.left + 20f * s + size, r.centerY() + size / 2)
        var start = -90f
        vals.forEachIndexed { i, v ->
            val sweep = (v / total * 360).toFloat()
            c.drawArc(circle, start, sweep, true, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colorOf(i) })
            if (sweep > 20) {
                val mid = Math.toRadians((start + sweep / 2).toDouble())
                val rad = size * 0.32f
                c.drawText("${(v / total * 100).toInt()}%", circle.centerX() + (rad * cos(mid)).toFloat(),
                    circle.centerY() + (rad * sin(mid)).toFloat() + 8f * s,
                    paint(Color.WHITE, 22f * s, bold = true, align = Paint.Align.CENTER))
            }
            start += sweep
        }
        c.drawCircle(circle.centerX(), circle.centerY(), size * 0.18f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg })
        val lx = circle.right + 40f * s
        val lp = paint(ink, 23f * s)
        val vp = paint(sub, 21f * s, align = Paint.Align.RIGHT)
        val rowH = min(44f * s, (r.height() - 10f) / spec.labels.size)
        val y0 = r.centerY() - rowH * spec.labels.size / 2 + rowH * 0.7f
        spec.labels.forEachIndexed { i, lab ->
            val y = y0 + rowH * i
            c.drawRoundRect(RectF(lx, y - 17f * s, lx + 18f * s, y + 1f * s), 4f * s, 4f * s,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colorOf(i) })
            c.drawText(ellipsize(lab, lp, r.right - lx - 120f * s), lx + 28f * s, y, lp)
            c.drawText(fmt(vals.getOrElse(i) { 0.0 }), r.right - 10f * s, y, vp)
        }
    }

    private infix fun ClosedFloatingPointRange<Double>.step(step: Double): Sequence<Double> = sequence {
        var v = start
        while (v <= endInclusive + step / 100) { yield(v); v += step }
    }
}
