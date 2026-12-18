package com.padelgrabber.court

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.padelgrabber.util.Ui

/**
 * Capa transparente encima de la cámara (no se graba):
 * - para marcar las 4 esquinas de la pista
 * - para ver las líneas de la pista y dónde detecta a los jugadores.
 * La imagen de la cámara se ve en 16:9 "encajada" en la vista.
 */
class CourtOverlayView(ctx: Context) : View(ctx) {

    var court: CourtModel? = null
        set(v) { field = v; invalidate() }
    /** Pies detectados (0..1). */
    var players: List<PointF> = emptyList()
        set(v) { field = v; invalidate() }
    /** Bola vista ahora (0..1) o null. */
    var ball: PointF? = null
        set(v) { field = v; invalidate() }
    var formation = false
        set(v) { field = v; invalidate() }
    var showLines = true
        set(v) { field = v; invalidate() }

    private var calibrating = false
    private val taps = ArrayList<PointF>()
    private var onDone: ((CourtModel?) -> Unit)? = null

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Ui.LIME }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.BOLD; color = Ui.NAVY }

    val isCalibrating: Boolean get() = calibrating

    fun startCalibration(done: (CourtModel?) -> Unit) {
        calibrating = true
        taps.clear()
        onDone = done
        isClickable = true
        invalidate()
    }

    fun cancelCalibration() {
        if (!calibrating) return
        calibrating = false
        isClickable = false
        taps.clear()
        onDone?.invoke(null)
        onDone = null
        invalidate()
    }

    /** Rectángulo de la vista donde se ve la imagen 16:9. */
    private fun content(): RectF {
        val vw = width.toFloat()
        val vh = height.toFloat()
        val aspect = 16f / 9f
        return if (vw / vh > aspect) {
            val w = vh * aspect
            RectF((vw - w) / 2f, 0f, (vw + w) / 2f, vh)
        } else {
            val h = vw / aspect
            RectF(0f, (vh - h) / 2f, vw, (vh + h) / 2f)
        }
    }

    private fun toView(nx: Float, ny: Float): PointF {
        val r = content()
        return PointF(r.left + nx * r.width(), r.top + ny * r.height())
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!calibrating) return false
        if (event.action == MotionEvent.ACTION_UP) {
            val r = content()
            val nx = ((event.x - r.left) / r.width()).coerceIn(0f, 1f)
            val ny = ((event.y - r.top) / r.height()).coerceIn(0f, 1f)
            taps.add(PointF(nx, ny))
            if (taps.size == 4) {
                val arr = FloatArray(8)
                for (i in 0..3) { arr[i * 2] = taps[i].x; arr[i * 2 + 1] = taps[i].y }
                val m = CourtModel(arr)
                calibrating = false
                isClickable = false
                val cb = onDone
                onDone = null
                if (m.valid) court = m
                cb?.invoke(if (m.valid) m else null)
            }
            invalidate()
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val dp = resources.displayMetrics.density
        line.strokeWidth = 2.5f * dp

        if (calibrating) {
            fill.color = Ui.LIME
            text.textSize = 15f * dp
            for ((i, t) in taps.withIndex()) {
                val p = toView(t.x, t.y)
                canvas.drawCircle(p.x, p.y, 14f * dp, fill)
                canvas.drawText("${i + 1}", p.x - 4f * dp, p.y + 5f * dp, text)
                if (i > 0) {
                    val q = toView(taps[i - 1].x, taps[i - 1].y)
                    canvas.drawLine(q.x, q.y, p.x, p.y, line)
                }
            }
            return
        }

        val c = court ?: return
        if (showLines) {
            line.color = if (formation) Color.WHITE else Ui.LIME
            line.alpha = 170
            fun seg(x1: Float, y1: Float, x2: Float, y2: Float) {
                val a = c.toImage(x1, y1)
                val b = c.toImage(x2, y2)
                val pa = toView(a.x, a.y)
                val pb = toView(b.x, b.y)
                canvas.drawLine(pa.x, pa.y, pb.x, pb.y, line)
            }
            val w = CourtModel.WIDTH
            val l = CourtModel.LENGTH
            seg(0f, 0f, w, 0f); seg(w, 0f, w, l); seg(w, l, 0f, l); seg(0f, l, 0f, 0f)
            seg(0f, CourtModel.NET, w, CourtModel.NET)
            seg(0f, CourtModel.SERVICE_FAR, w, CourtModel.SERVICE_FAR)
            seg(0f, CourtModel.SERVICE_NEAR, w, CourtModel.SERVICE_NEAR)
            seg(w / 2f, CourtModel.SERVICE_FAR, w / 2f, CourtModel.SERVICE_NEAR)
            line.alpha = 255
        }
        for (p in players) {
            val v = toView(p.x, p.y)
            val q = c.quadrant(c.toCourt(p.x, p.y))
            fill.color = if (q < 0) 0x88FFFFFF.toInt() else if (formation) Color.WHITE else Ui.LIME
            canvas.drawCircle(v.x, v.y, 7f * dp, fill)
        }
        ball?.let { b ->
            val v = toView(b.x, b.y)
            line.alpha = 255
            val old = line.color
            line.color = Color.YELLOW
            canvas.drawCircle(v.x, v.y, 9f * dp, line)
            line.color = old
        }
    }
}
