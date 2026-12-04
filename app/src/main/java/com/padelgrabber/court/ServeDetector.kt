package com.padelgrabber.court

import android.graphics.PointF
import kotlin.math.hypot

/**
 * Confirma el saque de un punto nuevo: los cuatro jugadores, cada uno en su cuadrado,
 * quietos, y el que saca y el que resta (en diagonal) detrás de la línea de saque.
 * Solo vale si antes ha habido juego (está "armado"), para no contar dos veces el mismo saque.
 */
class ServeDetector(private val court: CourtModel) {

    /** Jugadores de la última detección, en metros de pista (para dibujarlos). */
    @Volatile var lastCourtPoints: List<PointF> = emptyList()
        private set
    @Volatile var formationNow = false
        private set

    /** true cuando ha habido juego desde el último saque confirmado. */
    var armed = true

    private var formationSince = -1L
    private var previous: Array<PointF?> = arrayOfNulls(4)

    fun arm() { armed = true }

    /**
     * @param imagePoints pies de las personas (0..1)
     * @param quiet la pista está tranquila (no se está jugando)
     * @return true si se acaba de confirmar un saque
     */
    fun onDetections(now: Long, imagePoints: List<PointF>, quiet: Boolean): Boolean {
        val pts = imagePoints.map { court.toCourt(it.x, it.y) }
        lastCourtPoints = pts
        val slots = arrayOfNulls<PointF>(4)
        var ok = true
        for (p in pts) {
            val q = court.quadrant(p)
            if (q < 0) continue
            if (slots[q] != null) { ok = false; break }   // dos en el mismo cuadrado
            slots[q] = p
        }
        if (ok) ok = slots.all { it != null }
        if (ok) {
            // Saca uno y resta el de la diagonal: los dos detrás de su línea de saque
            val diag1 = court.behindServiceLine(slots[0]!!) && court.behindServiceLine(slots[3]!!)
            val diag2 = court.behindServiceLine(slots[1]!!) && court.behindServiceLine(slots[2]!!)
            ok = diag1 || diag2
        }
        if (ok) {
            // Quietos: casi no se han movido desde la detección anterior
            for (i in 0..3) {
                val a = previous[i]
                val b = slots[i]!!
                if (a != null && hypot(a.x - b.x, a.y - b.y) > 0.7f) ok = false
            }
        }
        previous = slots
        ok = ok && quiet
        formationNow = ok
        if (!ok) {
            formationSince = -1
            return false
        }
        if (formationSince < 0) formationSince = now
        if (now - formationSince >= 1000 && armed) {
            armed = false
            formationSince = -1
            return true
        }
        return false
    }
}
