package com.padelgrabber.court

import android.graphics.PointF
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Sigue la bola (amarillo verdoso) en los fotogramas de la cámara y, cuando acaba un punto,
 * dice en qué campo se ha parado. Regla: si la bola se para en tu campo, el punto es del otro equipo.
 *
 * Trabaja sobre la imagen de color a media resolución (NV21), solo dentro de la pista marcada.
 * Descarta lo amarillo que lleva mucho rato quieto (carteles, bolas de repuesto en la valla).
 */
class BallTracker {

    /** Una posición de la bola: tiempo del vídeo, punto de la imagen (0..1) y metros de pista. */
    class Obs(val video: Long, val nx: Float, val ny: Float, val cx: Float, val cy: Float, val moving: Boolean)

    /**
     * Resultado al final de un punto.
     * @param half 0 = la bola se paró en el campo del fondo, 1 = en el campo cercano, -1 = no se sabe
     * @param confidence 0..1
     */
    class Verdict(val half: Int, val confidence: Float, val reason: String)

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

    private class Blob(val x: Float, val y: Float, val area: Int, val moving: Boolean)

    @Synchronized
    fun reset() {
        obs.clear(); track = null; lastSeen = null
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
    }

    private fun trim(video: Long) {
        while (obs.isNotEmpty() && video - obs.peekFirst()!!.video > 30_000) obs.removeFirst()
    }

    /**
     * ¿Dónde se paró la bola en el punto que va de [startVideo] a [endVideo] (fin = la pista se calma)?
     */
    @Synchronized
    fun verdict(startVideo: Long, endVideo: Long): Verdict {
        val from = maxOf(startVideo, endVideo - 4000)
        val to = endVideo + 1500
        val win = obs.filter { it.video in from..to }
        if (win.size < 3) return Verdict(-1, 0f, "no se ha visto la bola")
        val inside = win.filter { it.cx in -0.3f..10.3f && it.cy in -0.3f..20.3f }
        if (inside.isEmpty()) return Verdict(-1, 0f, "la bola acabó fuera de la pista")
        val f = inside.last()
        if (abs(f.cy - CourtModel.NET) < 0.5f) return Verdict(-1, 0.2f, "la bola acabó junto a la red")
        val half = if (f.cy < CourtModel.NET) 0 else 1
        // Apoyos: posiciones cercanas en los 2 s anteriores (la bola rodando o parada en ese sitio)
        val support = inside.count { f.video - it.video in 0..2000 && hypot(it.cx - f.cx, it.cy - f.cy) < 1.2f }
        val lastFew = inside.takeLast(6)
        val same = lastFew.count { (it.cy < CourtModel.NET) == (half == 0) }
        var conf = (support / 5f).coerceAtMost(1f)
        if (same < lastFew.size * 0.67f) conf *= 0.5f
        return Verdict(half, conf, if (half == 0) "bola parada en el campo del fondo" else "bola parada en el campo cercano")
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
