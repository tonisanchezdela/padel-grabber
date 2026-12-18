package com.padelgrabber.training

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import com.padelgrabber.util.Ui
import java.util.Locale

/**
 * Curva de progreso sencilla: un valor por sesión, con la franja recomendada sombreada.
 */
class ChartView(ctx: Context) : View(ctx) {

    var labels: List<String> = emptyList()
    var values: List<Float> = emptyList()
    var yMin: Float? = null
    var yMax: Float? = null
    var bandMin: Float? = null
    var bandMax: Float? = null
    var unit: String = ""
    var decimals: Int = 1

    private val dp = resources.displayMetrics.density
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.NAVY2 }
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF; strokeWidth = 1f * dp }
    private val band = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33C6FF00 }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Ui.LIME; style = Paint.Style.STROKE; strokeWidth = 2.5f * dp; strokeJoin = Paint.Join.ROUND
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.LIME }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.GREY; textSize = 11f * dp }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.WHITE; textSize = 13f * dp; typeface = Ui.BOLD }

    private fun f(v: Float) = if (decimals == 0) "${v.toInt()}$unit" else String.format(Locale("es", "ES"), "%.${decimals}f", v) + unit

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val w = width.toFloat()
        val h = height.toFloat()
        c.drawRoundRect(RectF(0f, 0f, w, h), 12f * dp, 12f * dp, bg)
        if (values.isEmpty()) {
            c.drawText("Sin datos todavía", 12f * dp, h / 2, txt)
            return
        }
        var lo = yMin ?: minOf(values.minOrNull()!!, bandMin ?: Float.MAX_VALUE)
        var hi = yMax ?: maxOf(values.maxOrNull()!!, bandMax ?: -Float.MAX_VALUE)
        if (yMin == null || yMax == null) {
            val pad = maxOf((hi - lo) * 0.15f, 0.05f * maxOf(abs(hi), 1f))
            if (yMin == null) lo -= pad
            if (yMax == null) hi += pad
        }
        if (hi - lo < 1e-3f) { hi += 1f; lo -= 1f }
        val left = 40f * dp
        val right = w - 14f * dp
        val top = 14f * dp
        val bottom = h - 22f * dp
        fun y(v: Float) = bottom - (v - lo) / (hi - lo) * (bottom - top)
        fun x(i: Int) = if (values.size == 1) (left + right) / 2 else left + i * (right - left) / (values.size - 1)

        // Franja recomendada
        if (bandMin != null || bandMax != null) {
            val b1 = y((bandMax ?: hi).coerceIn(lo, hi))
            val b2 = y((bandMin ?: lo).coerceIn(lo, hi))
            c.drawRect(left, b1, right, b2, band)
        }
        // Rejilla con 3 valores
        for (k in 0..2) {
            val v = lo + (hi - lo) * k / 2f
            val yy = y(v)
            c.drawLine(left, yy, right, yy, grid)
            c.drawText(f(v), 4f * dp, yy + 4f * dp, txt)
        }
        // Curva
        val p = Path()
        values.forEachIndexed { i, v -> if (i == 0) p.moveTo(x(i), y(v)) else p.lineTo(x(i), y(v)) }
        if (values.size > 1) c.drawPath(p, line)
        values.forEachIndexed { i, v -> c.drawCircle(x(i), y(v), 3.5f * dp, dot) }
        // Último valor y fechas
        val last = values.last()
        val lt = f(last)
        c.drawText(lt, (x(values.size - 1) - big.measureText(lt) - 6f * dp).coerceAtLeast(left), (y(last) - 8f * dp).coerceAtLeast(top + 10f * dp), big)
        labels.firstOrNull()?.let { c.drawText(it, left, h - 6f * dp, txt) }
        if (labels.size > 1) labels.last().let { c.drawText(it, right - txt.measureText(it), h - 6f * dp, txt) }
    }

    private fun abs(v: Float) = kotlin.math.abs(v)
}
