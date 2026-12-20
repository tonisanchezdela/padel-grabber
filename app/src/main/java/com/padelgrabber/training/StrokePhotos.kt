package com.padelgrabber.training

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs

/**
 * Fotos de cada golpe para el informe: guarda los últimos fotogramas de la cámara a media resolución
 * y, cuando se detecta un golpe, saca la foto del momento del impacto.
 */
class StrokePhotos(ctx: Context, key: String) {

    val dir: File = File(ctx.filesDir, "training_img/$key").apply { mkdirs() }

    private class Fr(val t: Long, val data: ByteArray, val w: Int, val h: Int, val rot: Int)

    private val ring = ArrayDeque<Fr>()
    private val pool = ArrayDeque<ByteArray>()
    @Volatile private var saved = 0

    /** Fotograma NV21 de la cámara (se copia a media resolución). */
    @Synchronized
    fun add(nv21: ByteArray, w: Int, h: Int, rot: Int, t: Long) {
        val hw = (w / 2) and -2
        val hh = (h / 2) and -2
        if (hw <= 0 || hh <= 0 || nv21.size < w * h * 3 / 2) return
        val size = hw * hh * 3 / 2
        var buf = pool.removeFirstOrNull()
        if (buf == null || buf.size != size) buf = ByteArray(size)
        for (y in 0 until hh) {
            val src = 2 * y * w
            val dst = y * hw
            for (x in 0 until hw) buf[dst + x] = nv21[src + 2 * x]
        }
        val so = w * h
        val dO = hw * hh
        for (y in 0 until hh / 2) {
            val src = so + 2 * y * w
            val dst = dO + y * hw
            for (x in 0 until hw / 2) {
                buf[dst + 2 * x] = nv21[src + 4 * x]
                buf[dst + 2 * x + 1] = nv21[src + 4 * x + 1]
            }
        }
        ring.addLast(Fr(t, buf, hw, hh, rot))
        while (ring.size > 30 || (ring.size > 1 && t - ring.first().t > 1800)) pool.addLast(ring.removeFirst().data)
    }

    /** Guarda la foto más cercana al instante [t] (ms). Devuelve la ruta, o null. Llamar fuera del hilo principal. */
    fun save(t: Long): String? {
        if (saved >= 150) return null
        val fr: Fr
        val copy: ByteArray
        synchronized(this) {
            fr = ring.minByOrNull { abs(it.t - t) } ?: return null
            if (abs(fr.t - t) > 400) return null
            copy = fr.data.copyOf()
        }
        return try {
            val out = ByteArrayOutputStream()
            YuvImage(copy, ImageFormat.NV21, fr.w, fr.h, null).compressToJpeg(Rect(0, 0, fr.w, fr.h), 90, out)
            var bmp = BitmapFactory.decodeByteArray(out.toByteArray(), 0, out.size()) ?: return null
            if (fr.rot % 360 != 0) {
                val m = Matrix().apply { postRotate(fr.rot.toFloat()) }
                val r = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                if (r !== bmp) bmp.recycle()
                bmp = r
            }
            val f = File(dir, "$t.jpg")
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            bmp.recycle()
            saved++
            f.absolutePath
        } catch (_: Exception) { null }
    }

    /** Guarda una foto que ya está en JPEG (análisis de vídeo). */
    fun saveJpeg(t: Long, jpeg: ByteArray): String? {
        if (saved >= 150) return null
        return try {
            val f = File(dir, "$t.jpg")
            f.writeBytes(jpeg)
            saved++
            f.absolutePath
        } catch (_: Exception) { null }
    }
}
