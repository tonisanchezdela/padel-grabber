package com.padelgrabber.training

import android.content.Context
import android.util.Log
import com.padelgrabber.club.ClubApi
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * Sube al club las sesiones de biomecánica guardadas en el móvil (con las fotos de cada golpe),
 * para que las vea todo el MASTER. Solo si hay sesión iniciada en el club; lo que falle se reintenta la próxima vez.
 */
object BiomechSync {

    private const val TAG = "BiomechSync"
    private val exec = Executors.newSingleThreadExecutor()

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("bio_sync", Context.MODE_PRIVATE)

    /** Lanza la subida en segundo plano (no bloquea la pantalla). */
    fun syncLater(ctx: Context) {
        val app = ctx.applicationContext
        exec.execute {
            try { syncAll(app) } catch (e: Exception) { Log.w(TAG, "No se ha podido subir: ${e.message}") }
        }
    }

    private fun syncAll(ctx: Context) {
        ClubApi.init(ctx)
        if (!ClubApi.loggedIn) return
        val uid = ClubApi.userId ?: return
        val clubId = ClubApi.first("profiles?select=club_id&id=eq.${ClubApi.q(uid)}")?.optString("club_id")
            ?.takeIf { it.isNotBlank() && it != "null" } ?: return
        val sp = prefs(ctx)
        val done = sp.getStringSet("done_$uid", emptySet())!!.toMutableSet()
        val all = TrainingStore.list(ctx).filter { it.strokes.isNotEmpty() }
        for (ses in all.sortedBy { it.start }) {
            if (done.contains(ses.start.toString())) continue
            val prev = all.filter { it.studentId == ses.studentId && it.start < ses.start }.maxByOrNull { it.start }
            upload(uid, clubId, ses, prev)
            done.add(ses.start.toString())
            sp.edit().putStringSet("done_$uid", HashSet(done)).apply()
        }
    }

    private fun upload(uid: String, clubId: String, ses: TrainingStore.Session, prev: TrainingStore.Session?) {
        // Fotos: biomecanica/<usuario>/<sesión>/<n>.jpg
        val datos = JSONArray()
        ses.strokes.forEachIndexed { i, o ->
            val c = JSONObject(o.toString())
            val img = c.optString("img")
            c.remove("img")
            if (img.isNotBlank()) {
                val f = File(img)
                if (f.exists()) {
                    val path = "$uid/${ses.start}/$i.jpg"
                    ClubApi.uploadFile("biomecanica", path, f.readBytes(), "image/jpeg")
                    c.put("foto", path)
                }
            }
            datos.put(c)
        }
        val r = SessionReport.build(ses, prev)
        val informe = JSONObject()
            .put("porGolpe", JSONArray().apply {
                r.byStroke.forEach { put(JSONObject().put("golpe", it.stroke.title).put("golpes", it.count).put("nota", it.nota.toDouble())) }
            })
            .put("acciones", JSONArray(r.actions))
            .put("bien", JSONArray(r.strengths))
            .put("notas", JSONArray(r.notes))
            .put("anterior", r.prevNota?.toDouble() ?: JSONObject.NULL)
        val row = JSONObject()
            .put("club_id", clubId)
            .put("user_id", uid)
            .put("local_id", ses.start)
            .put("alumno", ses.studentName)
            .put("alumno_id", ses.studentId)
            .put("fecha", java.time.Instant.ofEpochMilli(ses.start).toString())
            .put("origen", ses.source)
            .put("nota", r.nota.toDouble())
            .put("golpes", r.strokes)
            .put("informe", informe)
            .put("datos", datos)
        ClubApi.upsert("biomecanica", "user_id,local_id", row)
    }
}
