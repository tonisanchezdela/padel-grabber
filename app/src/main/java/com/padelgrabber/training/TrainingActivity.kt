package com.padelgrabber.training

import android.app.Activity
import android.content.Intent
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import com.padelgrabber.util.Ui
import com.padelgrabber.util.button
import com.padelgrabber.util.choice
import com.padelgrabber.util.label
import com.padelgrabber.util.screen
import com.padelgrabber.util.title
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Contenido de la sección ENTRENAMIENTOS (lo usan el menú principal y esta pantalla). */
object TrainingSection {

    fun fill(act: Activity, col: LinearLayout, showTitle: Boolean = true) {
        BiomechSync.syncLater(act)   // sube al club las sesiones que aún no estén
        // Caja propia para poder repintarla al cambiar de alumno sin tocar lo que haya encima
        val box = LinearLayout(act)
        box.orientation = LinearLayout.VERTICAL
        col.addView(box, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        paint(act, box, showTitle)
    }

    private fun paint(act: Activity, box: LinearLayout, showTitle: Boolean) {
        box.removeAllViews()
        val student = Students.current(act)
        val sessions = TrainingStore.list(act).filter { it.studentId == student.id && it.strokes.isNotEmpty() }
        val fmt = SimpleDateFormat("d MMM · HH:mm", Locale("es", "ES"))
        with(box) {
            if (showTitle) title("Entrenamientos")
            label("Analiza la biomecánica de los golpes con la cámara del móvil. Al terminar cada sesión tienes una nota de 0 a 10 y las acciones a tomar.")
            button("Alumno: ${student.name}  ▾") {
                Students.pick(act) { paint(act, box, showTitle) }
            }
            label("${student.name} juega con la mano…")
            choice(listOf("Derecha (diestro)", "Izquierda (zurdo)"), if (student.rightHanded) 0 else 1) {
                TrainingStore.setRightHanded(act, it == 0)
            }
            button("Analizar golpes en directo", primary = true) {
                act.startActivity(Intent(act, LiveTrainingActivity::class.java))
            }
            button("Analizar un vídeo de la galería") {
                act.startActivity(Intent(act, VideoAnalysisActivity::class.java))
            }
            button("Guía de biomecánica del pádel") {
                act.startActivity(Intent(act, GuideActivity::class.java))
            }

            title("Progreso de ${student.name}", 20f)
            if (sessions.isEmpty()) {
                label("Aquí verás la nota de cada sesión y las curvas de progreso cuando analices algún golpe.")
            } else {
                val notas = sessions.sortedBy { it.start }.map { SessionReport.nota(it.strokes) }
                label(
                    "Última sesión: ${SessionReport.notaText(notas.last())}/10 · ${sessions.size} sesiones" +
                        if (notas.size > 1) " · primera: ${SessionReport.notaText(notas.first())}/10" else "",
                    16f, ResultCard.scoreColor((notas.last() * 10).toInt())
                )
                button("Ver curvas de progreso", primary = true) { ProgressActivity.open(act, student.id) }
                title("Sesiones", 18f)
                for (ses in sessions.take(12)) {
                    val t = label(
                        "${fmt.format(Date(ses.start))} · ${if (ses.source == "video") "vídeo" else "directo"} · " +
                            "${ses.strokes.size} golpes · nota ${SessionReport.notaText(SessionReport.nota(ses.strokes))}/10  › informe",
                        14f, Ui.WHITE
                    )
                    t.setOnClickListener { SessionReportActivity.open(act, ses.start) }
                }
            }
            label(
                "Las medidas se toman en 2D con la cámara y los rangos son orientativos para jugadores aficionados. " +
                    "Úsalos como guía junto al entrenador.", 12f, Ui.GREY
            )
        }
    }
}

class TrainingActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        screen { TrainingSection.fill(this@TrainingActivity, this) }
    }
}
