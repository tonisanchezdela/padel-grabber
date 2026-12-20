package com.padelgrabber.court

import android.graphics.PointF
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Sigue la bola (amarillo verdoso) en los fotogramas de la cámara y avisa cuando se para
 * dentro de la pista después de un punto jugado (la bola ha cruzado la red): ese es el final del punto.
 *
 * Trabaja sobre la imagen de color a media resolución (NV21), solo dentro de la pista marcada.
 * Descarta lo amarillo que lleva mucho rato quieto (carteles, bolas de repuesto en la valla).
 */
class BallTracker {

    /** Una posición de la bola: tiempo del vídeo, punto de la imagen (0..1) y metros de pista. */
    class Obs(val video: Long, val nx: Float, val ny: Float, val cx: Float, val cy: Float, val moving: Boolean)

    /**
     * Se llama (en el hilo de análisis) cuando la bola se para: inicio y fin del punto en ms del vídeo
     * y si se ha quedado en la red (parada junto a la red o colgada en ella).
     */
    @Volatile var onStop: ((startVideo: Long, endVideo: Long, atNet: Boolean) -> Unit)? = null

    @Volatile var court: CourtModel? = null
        set(v) { synchronized(this) { field = v; mask = null; obs.clear(); track = null } }

    /** Última posición vista (0..1) y cuándo (ms de reloj), para dibujarla. */
    @Volatile var lastSeen: PointF? = null
        private set
    @Volatile var lastSeenAt = 0L
        private set

    private val obs = ArrayDeque<Obs>()
    private var mask: ByteArray? = null
    private var maskKey = ""
    private var persist: ByteArray? = null
    private var prevY: ByteArray? = null
    private var label: IntArray? = null
    private var stack: IntArray? = null
    private var cand: ByteArray? = null
    private var track: PointF? = null      // en píxeles de la imagen de color
    private var trackVideo = 0L
    private var havePrev = false

    // Estado del punto en juego
    private var rallyFrom = -1L        // primer movimiento de la bola
    private var lastMoving = -1L
    private var sawFar = false         // la bola ha estado en el campo del fondo…
    private var sawNear = false        // …y en el cercano: ha cruzado la red
    private var restSince = -1L
    private var restAt: PointF? = null
    private var cooldownUntil = -1L

    private class Blob(val x: Float, val y: Float, val area: Int, val moving: Boolean)

    @Synchronized
    fun reset() {
        obs.clear(); track = null; lastSeen = null; endRally()
    }

    private fun endRally() {
        rallyFrom = -1; lastMoving = -1; sawFar = false; sawNear = false; restSince = -1; restAt = null
    }

    /**
     * @param nv21 fotograma en NV21 (w × h), @param rotation giro de la imagen (0/90/180/270)
     * @param video tiempo del vídeo en ms, @param wall reloj (uptime) en ms
     */
    @Synchronized
    fun process(nv21: ByteArray, w: Int, h: Int, rotation: Int, video: Long, wall: Long) {
        val c = court ?: return
        val cw = w / 2
        val ch = h / 2
        val n = cw * ch
        if (n <= 0 || nv21.size < w * h + n * 2) return
        val key = "$cw×$ch×$rotation"
        if (mask == null || maskKey != key) buildMask(c, cw, ch, rotation, key)
        val m = mask!!
        val per = persist!!
        val prev = prevY!!
        val cnd = cand!!
        val first = !havePrev
        havePrev = true
        val uvBase = w * h

        // 1) Píxeles del color de la bola
        for (y in 0 until ch) {
            val yRow = (y * 2) * w
            val cRow = uvBase + y * w
            val row = y * cw
            for (x in 0 until cw) {
                val i = row + x
                val luma = nv21[yRow + x * 2].toInt() and 0xFF
                val p = prev[i].toInt() and 0xFF
                prev[i] = luma.toByte()
                cnd[i] = 0
                if (m[i].toInt() == 0) continue
                val v = nv21[cRow + x * 2].toInt() and 0xFF
                val u = nv21[cRow + x * 2 + 1].toInt() and 0xFF
                val ball = luma >= 90 && u <= 100 && v in 95..165
                val pc = per[i].toInt() and 0xFF
                if (ball) {
                    if (pc < 255) per[i] = (pc + 1).toByte()
                    if (pc < 250) cnd[i] = if (!first && abs(luma - p) > 25) 2 else 1
                } else if (pc > 0) {
                    per[i] = maxOf(0, pc - 8).toByte()
                }
            }
        }

        // 2) Manchas pequeñas (la bola ocupa de 1 a ~150 píxeles a esta resolución)
        val blobs = findBlobs(cnd, cw, ch)

        // 3) Elegimos la mancha que sigue la trayectoria
        val t = track
        val dt = (video - trackVideo).coerceAtLeast(1)
        var best: Blob? = null
        if (t != null && dt <= 700) {
            val gate = cw * 0.25f * (dt / 100f).coerceIn(0.8f, 4f)
            best = blobs.filter { it.moving }.minByOrNull { hypot(it.x - t.x, it.y - t.y) }
                ?.takeIf { hypot(it.x - t.x, it.y - t.y) <= gate }
            if (best == null) {
                // Se ha quedado quieta: la seguimos en el mismo sitio
                best = blobs.minByOrNull { hypot(it.x - t.x, it.y - t.y) }
                    ?.takeIf { hypot(it.x - t.x, it.y - t.y) <= maxOf(6f, cw * 0.012f) }
            }
        }
        if (best == null) {
            val moving = blobs.filter { it.moving }
            // Sin pista previa: la mancha en movimiento más "de bola" (pequeña), si no hay demasiadas
            if (moving.size in 1..6) best = moving.minByOrNull { it.area }
        }
        if (best == null) {
            if (t != null && video - trackVideo > 1500) track = null
            // Si deja de verse la bola mucho rato, el punto se da por perdido (lo cubre el detector de movimiento)
            if (rallyFrom >= 0 && video - maxOf(lastMoving, trackVideo) > 6000) endRally()
            trim(video)
            return
        }
        track = PointF(best.x, best.y)
        trackVideo = video
        val raw = PointF((best.x + 0.5f) / cw, (best.y + 0.5f) / ch)
        val up = upright(raw.x, raw.y, rotation)
        val cp = c.toCourt(up.x, up.y)
        obs.addLast(Obs(video, up.x, up.y, cp.x, cp.y, best.moving))
        lastSeen = up
        lastSeenAt = wall
        trim(video)
        checkStop(video, cp, best.moving)
    }

    /**
     * Punto en juego = la bola se mueve y pasa por los dos campos.
     * Fin del punto = la bola queda quieta (menos de 0,5 m) dentro de la pista durante 1 s.
     */
    private fun checkStop(video: Long, cp: PointF, moving: Boolean) {
        if (video < cooldownUntil) return
        val inside = cp.x in -0.3f..CourtModel.WIDTH + 0.3f && cp.y in -0.3f..CourtModel.LENGTH + 0.3f
        if (moving) {
            if (rallyFrom < 0 || video - lastMoving > 6000) { endRally(); rallyFrom = video }
            lastMoving = video
            if (inside) {
                if (cp.y < CourtModel.NET - 0.5f) sawFar = true
                if (cp.y > CourtModel.NET + 0.5f) sawNear = true
            }
            restSince = -1
            return
        }
        if (rallyFrom < 0 || !inside) { restSince = -1; return }
        val r = restAt
        if (restSince < 0 || r == null || hypot(r.x - cp.x, r.y - cp.y) > 0.5f) {
            restSince = video
            restAt = cp
            return
        }
        if (video - restSince >= 1000) {
            val crossed = sawFar && sawNear
            val start = rallyFrom
            val end = restSince
            val net = atNet(r)
            endRally()
            cooldownUntil = video + 3000
            if ((crossed || net) && end - start >= 3000) onStop?.invoke(start, end, net)
        }
    }

    /**
     * ¿Bola en la red? Parada al pie de la red o colgada en ella. Colgada, la bola está a cierta altura y,
     * proyectada sobre el suelo, cae un poco más allá de la red vista desde la cámara: de ahí el margen asimétrico.
     */
    private fun atNet(p: PointF): Boolean =
        p.x in -0.3f..CourtModel.WIDTH + 0.3f && p.y in CourtModel.NET - 1.6f..CourtModel.NET + 0.8f

    private fun trim(video: Long) {
        while (obs.isNotEmpty() && video - obs.peekFirst()!!.video > 30_000) obs.removeFirst()
    }

    // ---------------------------------------------------------------- utilidades

    private fun buildMask(c: CourtModel, cw: Int, ch: Int, rotation: Int, key: String) {
        val n = cw * ch
        val m = ByteArray(n)
        for (y in 0 until ch) for (x in 0 until cw) {
            val up = upright((x + 0.5f) / cw, (y + 0.5f) / ch, rotation)
            val p = c.toCourt(up.x, up.y)
            if (p.x in -0.6f..CourtModel.WIDTH + 0.6f && p.y in -0.6f..CourtModel.LENGTH + 0.6f) m[y * cw + x] = 1
        }
        mask = m
        maskKey = key
        persist = ByteArray(n)
        prevY = ByteArray(n)
        havePrev = false
        label = IntArray(n)
        stack = IntArray(n)
        cand = ByteArray(n)
        track = null
    }

    /** Coordenadas del sensor (0..1) → imagen derecha, como la ve el usuario y como se marcó la pista. */
    private fun upright(nx: Float, ny: Float, rotation: Int): PointF = when ((rotation % 360 + 360) % 360) {
        90 -> PointF(1f - ny, nx)
        180 -> PointF(1f - nx, 1f - ny)
        270 -> PointF(ny, 1f - nx)
        else -> PointF(nx, ny)
    }

    private fun findBlobs(cnd: ByteArray, cw: Int, ch: Int): List<Blob> {
        val lab = label!!
        val st = stack!!
        java.util.Arrays.fill(lab, 0)
        val out = ArrayList<Blob>()
        var next = 0
        val n = cw * ch
        for (s in 0 until n) {
            if (cnd[s].toInt() == 0 || lab[s] != 0) continue
            next++
            var sp = 0
            st[sp++] = s
            lab[s] = next
            var area = 0
            var sx = 0L
            var sy = 0L
            var mov = 0
            while (sp > 0) {
                val i = st[--sp]
                area++
                val x = i % cw
                val y = i / cw
                sx += x; sy += y
                if (cnd[i].toInt() == 2) mov++
                if (x > 0) push(i - 1, cnd, lab, st, next, sp).also { sp = it }
                if (x < cw - 1) push(i + 1, cnd, lab, st, next, sp).also { sp = it }
                if (y > 0) push(i - cw, cnd, lab, st, next, sp).also { sp = it }
                if (y < ch - 1) push(i + cw, cnd, lab, st, next, sp).also { sp = it }
            }
            if (area in 1..150) out.add(Blob(sx.toFloat() / area, sy.toFloat() / area, area, mov * 3 >= area))
            if (out.size > 60) break
        }
        return out
    }

    private fun push(j: Int, cnd: ByteArray, lab: IntArray, st: IntArray, id: Int, sp: Int): Int {
        if (cnd[j].toInt() == 0 || lab[j] != 0) return sp
        lab[j] = id
        st[sp] = j
        return sp + 1
    }
}
