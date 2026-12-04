package com.padelgrabber.court

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PointF
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector

/**
 * Detecta a las personas de la imagen (MediaPipe, modelo EfficientDet) y devuelve
 * el punto de los pies de cada una (centro de la parte de abajo del recuadro), de 0 a 1.
 */
class PlayerDetector(ctx: Context) {

    private val detector: ObjectDetector? = create(ctx)

    val available: Boolean get() = detector != null

    private fun create(ctx: Context): ObjectDetector? {
        return try {
            val assets = ctx.assets.list("")?.toSet() ?: emptySet()
            val model = listOf("efficientdet_lite2.tflite", "efficientdet_lite0.tflite").firstOrNull { it in assets }
                ?: return null
            val options = ObjectDetector.ObjectDetectorOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath(model).build())
                .setRunningMode(RunningMode.IMAGE)
                .setMaxResults(10)
                .setScoreThreshold(0.3f)
                .setCategoryAllowlist(listOf("person"))
                .build()
            ObjectDetector.createFromOptions(ctx, options)
        } catch (e: Throwable) {
            Log.w("PG-Players", "No se pudo cargar el detector de personas", e)
            null
        }
    }

    /** Pies de cada persona detectada, en coordenadas de 0 a 1. */
    fun detect(bitmap: Bitmap): List<PointF> {
        val d = detector ?: return emptyList()
        return try {
            val result = d.detect(BitmapImageBuilder(bitmap).build())
            val w = bitmap.width.toFloat()
            val h = bitmap.height.toFloat()
            result.detections().map { det ->
                val box = det.boundingBox()
                PointF(box.centerX() / w, box.bottom / h)
            }
        } catch (e: Throwable) {
            Log.w("PG-Players", "detect", e)
            emptyList()
        }
    }

    fun close() {
        try { detector?.close() } catch (_: Throwable) {}
    }
}
