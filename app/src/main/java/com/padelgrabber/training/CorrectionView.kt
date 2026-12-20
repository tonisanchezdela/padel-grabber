package com.padelgrabber.training

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import com.padelgrabber.util.Ui
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sign
import kotlin.math.sin

/**
 * Foto del golpe con el esquema biomecánico encima:
 * tu cuerpo (blanco), lo que está mal (rojo) y cómo tendría que estar (verde lima), con los ángulos.
 */
class CorrectionView(ctx: Context, private val ex: JSONObject, private val metric: Metric, private val range: Range) : View(ctx) {

    private val dp = resources.displayMetrics.density
    private val aspect = ex.optDouble("aspect", 0.5625).toFloat().coerceIn(0.3f, 2.5f)
    private val photo: Bitmap? = ex.optString("img").takeIf { it.isNotBlank() && File(it).exists() }?.let {
        try {
            val o = BitmapFactory.Options().apply { inSampleSize = 1 }
            BitmapFactory.decodeFile(it, o)
        } catch (_: Exception) { null }
    }
    private val pts: Array<FloatArray?> = Array(J.COUNT) { i ->
        val a = ex.optJSONArray("pose")
        val p = a?.optJSONArray(i)
        if (p == null) null else floatArrayOf(p.optDouble(0).toFloat(), p.optDouble(1).toFloat())
    }
    private val fin: FloatArray? = ex.optJSONArray("fin")?.let { floatArrayOf(it.optDouble(0).toFloat(), it.optDouble(1).toFloat()) }
    private val rh = ex.optBoolean("rh", true)
    private val value = ex.optJSONObject("metrics")?.let { if (it.has(metric.name)) it.optDouble(metric.name).toFloat() else null }

    private val bone = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xD9FFFFFF.toInt(); strokeWidth = 3f * dp; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val joint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val bad = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF3B30.toInt(); strokeWidth = 6f * dp; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val good = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Ui.LIME; strokeWidth = 6f * dp; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
        pathEffect = DashPathEffect(floatArrayOf(14f * dp, 8f * dp), 0f)
    }
    private val goodFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55C6FF00 }
    private val arcBad = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF3B30.toInt(); strokeWidth = 3f * dp; style = Paint.Style.STROKE }
    private val arcGood = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.LIME; strokeWidth = 3f * dp; style = Paint.Style.STROKE }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 14f * dp; typeface = Ui.BOLD }
    private val box = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dim = Paint().apply { color = 0x55000000 }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = (w / aspect).toInt().coerceAtMost((520 * dp).toInt()).coerceAtLeast((200 * dp).toInt())
        setMeasuredDimension(w, h)
    }

    // Zona de la imagen dentro de la vista (se ajusta manteniendo la proporción)
    private var ox = 0f; private var oy = 0f; private var iw = 1f; private var ih = 1f
    private fun P(i: Int): FloatArray? = pts.getOrNull(i)?.let { floatArrayOf(ox + it[0] * iw, oy + it[1] * ih) }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val vw = width.toFloat(); val vh = height.toFloat()
        val r = RectF(0f, 0f, vw, vh)
        c.save()
        val clip = Path().apply { addRoundRect(r, 16f * dp, 16f * dp, Path.Direction.CW) }
        c.clipPath(clip)
        c.drawColor(Ui.NAVY2)
        // Imagen centrada manteniendo la proporción
        if (vw / vh > aspect) { ih = vh; iw = vh * aspect } else { iw = vw; ih = vw / aspect }
        ox = (vw - iw) / 2f; oy = (vh - ih) / 2f
        photo?.let { c.drawBitmap(it, null, RectF(ox, oy, ox + iw, oy + ih), Paint(Paint.FILTER_BITMAP_FLAG)) }
        c.drawRect(r, dim)
        // Tu cuerpo
        for (b in J.BONES) {
            val a = P(b[0]) ?: continue; val d = P(b[1]) ?: continue
            c.drawLine(a[0], a[1], d[0], d[1], bone)
        }
        for (i in 1 until J.COUNT) P(i)?.let { c.drawCircle(it[0], it[1], 4f * dp, joint) }
        P(J.NOSE)?.let { n -> P(J.L_SH)?.let { s -> c.drawCircle(n[0], n[1], hypot(n[0] - s[0], n[1] - s[1]) * 0.35f, bone) } }
        try { drawCorrection(c) } catch (_: Exception) {}
        c.restore()
    }

    private fun target(): Float? {
        val v = value ?: return null
        val lo = range.min; val hi = range.max
        return when {
            lo != null && v < lo -> if (hi != null) lo + (hi - lo) * 0.3f else lo + metric.tolerance * 0.4f
            hi != null && v > hi -> if (lo != null) hi - (hi - lo) * 0.3f else hi - metric.tolerance * 0.4f
            else -> v
        }
    }

    private fun rot(vx: Float, vy: Float, deg: Float): FloatArray {
        val a = Math.toRadians(deg.toDouble())
        return floatArrayOf((vx * cos(a) - vy * sin(a)).toFloat(), (vx * sin(a) + vy * cos(a)).toFloat())
    }

    private fun angleAt(a: FloatArray, b: FloatArray, c: FloatArray): Float {
        val ux = a[0] - b[0]; val uy = a[1] - b[1]; val vx = c[0] - b[0]; val vy = c[1] - b[1]
        val n = hypot(ux, uy) * hypot(vx, vy)
        if (n < 1e-3f) return 0f
        return Math.toDegrees(kotlin.math.acos(((ux * vx + uy * vy) / n).coerceIn(-1f, 1f).toDouble())).toFloat()
    }

    private fun label(c: Canvas, s: String, x: Float, y: Float, color: Int, textColor: Int) {
        txt.color = textColor
        val w = txt.measureText(s) + 16f * dp
        val h = 24f * dp
        val lx = x.coerceIn(4f * dp, width - w - 4f * dp)
        val ly = y.coerceIn(4f * dp, height - h - 4f * dp)
        box.color = color
        c.drawRoundRect(RectF(lx, ly, lx + w, ly + h), 8f * dp, 8f * dp, box)
        c.drawText(s, lx + 8f * dp, ly + h - 7f * dp, txt)
    }

    private fun arc(c: Canvas, at: FloatArray, from: FloatArray, to: FloatArray, radius: Float, p: Paint) {
        val a1 = Math.toDegrees(atan2((from[1] - at[1]).toDouble(), (from[0] - at[0]).toDouble())).toFloat()
        val a2 = Math.toDegrees(atan2((to[1] - at[1]).toDouble(), (to[0] - at[0]).toDouble())).toFloat()
        var sweep = a2 - a1
        while (sweep > 180f) sweep -= 360f
        while (sweep < -180f) sweep += 360f
        c.drawArc(RectF(at[0] - radius, at[1] - radius, at[0] + radius, at[1] + radius), a1, sweep, false, p)
    }

    /** Ángulo a-b-c: dibuja el segmento b→c como está (rojo) y como debería estar (verde), girando c alrededor de b. */
    private fun jointFix(c: Canvas, ia: Int, ib: Int, ic: Int, extra: Int = -1, name: String) {
        val a = P(ia) ?: return; val b = P(ib) ?: return; val cc = P(ic) ?: return
        val v = value ?: angleAt(a, b, cc)
        val t = target() ?: return
        val ux = a[0] - b[0]; val uy = a[1] - b[1]; val vx = cc[0] - b[0]; val vy = cc[1] - b[1]
        val s = sign(ux * vy - uy * vx).let { if (it == 0f) 1f else it }
        val nv = rot(vx, vy, s * (t - v))
        val tc = floatArrayOf(b[0] + nv[0], b[1] + nv[1])
        c.drawLine(a[0], a[1], b[0], b[1], bad)
        c.drawLine(b[0], b[1], cc[0], cc[1], bad)
        if (extra >= 0) P(extra)?.let { e ->
            val ev = rot(e[0] - b[0], e[1] - b[1], s * (t - v))
            c.drawLine(cc[0], cc[1], e[0], e[1], bad)
            c.drawLine(tc[0], tc[1], b[0] + ev[0], b[1] + ev[1], good)
            c.drawCircle(b[0] + ev[0], b[1] + ev[1], 6f * dp, goodFill)
        }
        c.drawLine(b[0], b[1], tc[0], tc[1], good)
        c.drawCircle(tc[0], tc[1], 7f * dp, goodFill)
        val rad = hypot(vx, vy) * 0.35f
        arc(c, b, a, cc, rad, arcBad)
        arc(c, b, a, tc, rad * 1.35f, arcGood)
        label(c, "Tu $name: ${v.toInt()}°", cc[0] + 10f * dp, cc[1] + 6f * dp, 0xEEFF3B30.toInt(), Color.WHITE)
        label(c, "Ideal: ${range.text("°")}", tc[0] + 10f * dp, tc[1] - 30f * dp, 0xEEC6FF00.toInt(), Ui.NAVY)
    }

    /**
     * Extremidad entera corregida: [ifx] no se mueve (hombro o tobillo), [ij] es la articulación y [ie] el extremo
     * (muñeca o cadera). Se dibuja cómo quedaría con el ángulo ideal manteniendo la dirección hacia el extremo:
     * el brazo más estirado hacia la bola o la pierna más flexionada.
     */
    private fun limbFix(c: Canvas, ifx: Int, ij: Int, ie: Int, name: String) {
        val a = P(ifx) ?: return; val b = P(ij) ?: return; val e = P(ie) ?: return
        val v = value ?: angleAt(a, b, e)
        val t = target() ?: return
        val la = hypot(b[0] - a[0], b[1] - a[1]); val lb = hypot(e[0] - b[0], e[1] - b[1])
        var dx = e[0] - a[0]; var dy = e[1] - a[1]
        val dl = hypot(dx, dy).coerceAtLeast(1f); dx /= dl; dy /= dl
        val tr = Math.toRadians(t.toDouble())
        val d2 = kotlin.math.sqrt((la * la + lb * lb - 2 * la * lb * cos(tr)).coerceAtLeast(1.0).toDouble()).toFloat()
        val phi = Math.toDegrees(kotlin.math.asin((lb * sin(tr) / d2).coerceIn(-1.0, 1.0))).toFloat()
        val cr = dx * (b[1] - a[1]) - dy * (b[0] - a[0])
        fun place(sg: Float): FloatArray { val u = rot(dx, dy, sg * phi); return floatArrayOf(a[0] + u[0] * la, a[1] + u[1] * la) }
        var sg = if (cr >= 0) 1f else -1f
        if (abs(cr) < 0.08f * la) {
            // Casi recta: hacia fuera del cuerpo
            val mid = listOfNotNull(P(J.L_HIP)?.get(0), P(J.R_HIP)?.get(0)).average().toFloat()
            val p1 = place(1f); val p2 = place(-1f)
            sg = if (abs(p1[0] - mid) > abs(p2[0] - mid)) 1f else -1f
        }
        val tb = place(sg)
        val tc = floatArrayOf(a[0] + dx * d2, a[1] + dy * d2)
        c.drawLine(a[0], a[1], b[0], b[1], bad)
        c.drawLine(b[0], b[1], e[0], e[1], bad)
        c.drawLine(a[0], a[1], tb[0], tb[1], good)
        c.drawLine(tb[0], tb[1], tc[0], tc[1], good)
        c.drawCircle(tb[0], tb[1], 8f * dp, goodFill)
        c.drawCircle(tc[0], tc[1], 8f * dp, goodFill)
        arc(c, b, a, e, lb * 0.32f, arcBad)
        arc(c, tb, a, tc, lb * 0.38f, arcGood)
        label(c, "Tu $name: ${v.toInt()}°", b[0] + 12f * dp, b[1] + 6f * dp, 0xEEFF3B30.toInt(), Color.WHITE)
        label(c, "Ideal: ${range.text("°")}", tb[0] + 12f * dp, tb[1] - 32f * dp, 0xEEC6FF00.toInt(), Ui.NAVY)
    }

    private fun drawCorrection(c: Canvas) {
        val sh = if (rh) J.R_SH else J.L_SH
        val el = if (rh) J.R_EL else J.L_EL
        val wr = if (rh) J.R_WR else J.L_WR
        val hip = if (rh) J.R_HIP else J.L_HIP
        when (metric) {
            Metric.ELBOW -> limbFix(c, sh, el, wr, "codo")
            Metric.SHOULDER -> jointFix(c, hip, sh, el, extra = wr, name = "brazo")
            Metric.KNEE -> {
                // La pierna más flexionada
                val l = listOf(J.L_HIP, J.L_KN, J.L_AN).mapNotNull { P(it) }
                val rr = listOf(J.R_HIP, J.R_KN, J.R_AN).mapNotNull { P(it) }
                val useLeft = when {
                    l.size == 3 && rr.size == 3 -> angleAt(l[0], l[1], l[2]) < angleAt(rr[0], rr[1], rr[2])
                    else -> l.size == 3
                }
                if (useLeft) limbFix(c, J.L_AN, J.L_KN, J.L_HIP, "rodilla") else limbFix(c, J.R_AN, J.R_KN, J.R_HIP, "rodilla")
            }
            Metric.ROTATION -> {
                val ls = P(J.L_SH) ?: return; val rs = P(J.R_SH) ?: return
                val mx = (ls[0] + rs[0]) / 2f; val my = (ls[1] + rs[1]) / 2f
                c.drawLine(ls[0], ls[1], rs[0], rs[1], bad)
                val v = value ?: return; val t = target() ?: return
                // Hombros de perfil: la línea se ve más corta cuanto más giras
                val k = (cos(Math.toRadians(t.toDouble())) / cos(Math.toRadians(v.toDouble())).coerceAtLeast(0.2)).toFloat().coerceIn(0.2f, 2.5f)
                val hx = (rs[0] - ls[0]) / 2f * k; val hy = (rs[1] - ls[1]) / 2f * k
                val y2 = my - 18f * dp
                c.drawLine(mx - hx, y2 - hy, mx + hx, y2 + hy, good)
                val half = abs(rs[0] - ls[0]) / 2f + 18f * dp
                val ov = RectF(mx - half, my - half * 0.35f, mx + half, my + half * 0.35f)
                c.drawArc(ov, 200f, 140f, false, arcGood)
                label(c, "Tu giro: ${v.toInt()}°", mx - half, my + half * 0.4f, 0xEEFF3B30.toInt(), Color.WHITE)
                label(c, (if (t > v) "Gira más los hombros · " else "Gira menos · ") + "ideal ${range.text("°")}", mx - half, my - half * 0.35f - 34f * dp, 0xEEC6FF00.toInt(), Ui.NAVY)
            }
            Metric.HEIGHT -> {
                val ls = P(J.L_SH) ?: return; val rs = P(J.R_SH) ?: return; val w = P(wr) ?: return
                val lh = P(J.L_HIP); val rhp = P(J.R_HIP)
                val shy = (ls[1] + rs[1]) / 2f
                val hipY = listOfNotNull(lh?.get(1), rhp?.get(1)).average().toFloat().takeIf { !it.isNaN() } ?: return
                val torso = abs(hipY - shy).coerceAtLeast(10f)
                val top = shy - (range.max ?: 2f) * torso
                val bot = shy - (range.min ?: -2f) * torso
                val cx = (ls[0] + rs[0]) / 2f
                val band = RectF(cx - torso * 1.6f, top, cx + torso * 1.6f, bot)
                c.drawRect(band, goodFill)
                c.drawRect(band, arcGood)
                c.drawCircle(w[0], w[1], 9f * dp, bad)
                val ty = w[1].coerceIn(top, bot)
                if (abs(ty - w[1]) > 2f) {
                    c.drawLine(w[0], w[1], w[0], ty, good)
                }
                label(c, "Tu impacto", w[0] + 12f * dp, w[1] - 12f * dp, 0xEEFF3B30.toInt(), Color.WHITE)
                label(c, "Zona ideal de impacto", band.left + 6f * dp, band.top + 6f * dp, 0xEEC6FF00.toInt(), Ui.NAVY)
            }
            Metric.FOLLOW -> {
                val w = P(wr) ?: return
                val torso = run {
                    val s = P(J.L_SH) ?: return; val h = P(J.L_HIP) ?: P(J.R_HIP) ?: return
                    hypot(s[0] - h[0], s[1] - h[1]).coerceAtLeast(10f)
                }
                val f = fin?.let { floatArrayOf(ox + it[0] * iw, oy + it[1] * ih) }
                var dx = (f?.get(0) ?: w[0]) - w[0]; var dy = (f?.get(1) ?: w[1]) - w[1]
                val len = hypot(dx, dy)
                if (len < 4f) { dx = if (rh) -1f else 1f; dy = -0.4f } else { dx /= len; dy /= len }
                if (f != null) c.drawLine(w[0], w[1], f[0], f[1], bad)
                val t = target() ?: return
                val tx = w[0] + dx * t * torso; val ty = w[1] + dy * t * torso
                c.drawLine(w[0], w[1], tx, ty, good)
                c.drawCircle(tx, ty, 8f * dp, goodFill)
                label(c, "Tu terminación", (f?.get(0) ?: w[0]) + 10f * dp, (f?.get(1) ?: w[1]) + 8f * dp, 0xEEFF3B30.toInt(), Color.WHITE)
                label(c, if (t > (value ?: 0f)) "Acompaña hasta aquí" else "Termina antes", tx + 10f * dp, ty - 30f * dp, 0xEEC6FF00.toInt(), Ui.NAVY)
            }
            Metric.SPEED -> {}
        }
    }
}
