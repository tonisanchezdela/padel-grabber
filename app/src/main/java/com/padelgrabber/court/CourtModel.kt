package com.padelgrabber.court

import android.graphics.Matrix
import android.graphics.PointF

/**
 * La pista vista por la cámara. A partir de las 4 esquinas marcadas en la imagen
 * (coordenadas de 0 a 1) convierte cualquier punto de la imagen a metros sobre la pista.
 *
 * Pista de pádel: 10 m de ancho × 20 m de largo. y = 0 es el fondo lejano, y = 20 el cercano,
 * la red está en y = 10 y las líneas de saque a 6,95 m de la red (y = 3,05 e y = 16,95).
 */
class CourtModel(val corners: FloatArray) {

    companion object {
        const val WIDTH = 10f
        const val LENGTH = 20f
        const val NET = 10f
        const val SERVICE_FAR = 3.05f
        const val SERVICE_NEAR = 16.95f

        /** Orden de las esquinas: fondo izquierda, fondo derecha, cerca derecha, cerca izquierda. */
        private val COURT = floatArrayOf(0f, 0f, WIDTH, 0f, WIDTH, LENGTH, 0f, LENGTH)

        fun parse(s: String): CourtModel? {
            val v = s.split(",").mapNotNull { it.trim().toFloatOrNull() }
            if (v.size != 8) return null
            val m = CourtModel(v.toFloatArray())
            return if (m.valid) m else null
        }
    }

    private val toCourt = Matrix()
    private val toImage = Matrix()
    val valid: Boolean = toCourt.setPolyToPoly(corners, 0, COURT, 0, 4) && toCourt.invert(toImage)

    fun serialize(): String = corners.joinToString(",") { String.format(java.util.Locale.US, "%.5f", it) }

    /** Punto de la imagen (0..1) → metros sobre la pista. */
    fun toCourt(nx: Float, ny: Float): PointF {
        val p = floatArrayOf(nx, ny)
        toCourt.mapPoints(p)
        return PointF(p[0], p[1])
    }

    /** Metros sobre la pista → punto de la imagen (0..1). */
    fun toImage(cx: Float, cy: Float): PointF {
        val p = floatArrayOf(cx, cy)
        toImage.mapPoints(p)
        return PointF(p[0], p[1])
    }

    /** Cuadrado: 0 fondo-izq, 1 fondo-der, 2 cerca-izq, 3 cerca-der; -1 fuera de la pista. */
    fun quadrant(c: PointF): Int {
        if (c.x < -0.8f || c.x > WIDTH + 0.8f || c.y < -1.5f || c.y > LENGTH + 1.5f) return -1
        val side = if (c.y < NET) 0 else 2
        val half = if (c.x < WIDTH / 2f) 0 else 1
        return side + half
    }

    /** ¿Está detrás de la línea de saque (en la zona de fondo de su campo)? */
    fun behindServiceLine(c: PointF): Boolean = c.y < SERVICE_FAR + 0.8f || c.y > SERVICE_NEAR - 0.8f
}
