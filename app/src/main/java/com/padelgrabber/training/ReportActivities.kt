package com.padelgrabber.training

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import com.padelgrabber.util.Ui
import com.padelgrabber.util.button
import com.padelgrabber.util.dp
import com.padelgrabber.util.label
import com.padelgrabber.util.lp
import com.padelgrabber.util.screen
import com.padelgrabber.util.title
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun notaColor(n: Float) = ResultCard.scoreColor((n * 10).toInt())

/** Informe al final de cada sesión: nota de 0 a 10, nota por golpe y acciones a tomar. */
class SessionReportActivity : ComponentActivity() {

    companion object {
        const val EXTRA_START = "start"

        fun open(act: android.app.Activity, start: Long) {
            act.startActivity(Intent(act, SessionReportActivity::class.java).putExtra(EXTRA_START, start))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val start = intent.getLongExtra(EXTRA_START, 0)
        val all = TrainingStore.list(this)
        val ses = all.firstOrNull { it.start == start }
        if (ses == null) {
            Ui.toast(this, "No se encontró la sesión")
            finish()
            return
        }
        val prev = all.filter { it.studentId == ses.studentId && it.start < ses.start }.maxByOrNull { it.start }
        val r = SessionReport.build(ses, prev)
        val date = SimpleDateFormat("EEEE d MMM yyyy · HH:mm", Locale("es", "ES")).format(Date(ses.start))
        screen {
            title("Informe de la sesión")
            label("${ses.studentName} · $date · ${if (ses.source == "video") "vídeo" else "en directo"}", 15f, Ui.WHITE)

            val box = LinearLayout(context)
            box.orientation = LinearLayout.VERTICAL
            box.background = Ui.rounded(Ui.NAVY2, context.dp(16).toFloat())
            box.setPadding(context.dp(18), context.dp(8), context.dp(18), context.dp(16))
            box.title("${SessionReport.notaText(r.nota)} / 10", 46f, notaColor(r.nota))
            box.label("Nota de la sesión · ${r.strokes} golpes analizados", 14f, Ui.GREY)
            SessionReport.delta(r.nota, r.prevNota).takeIf { it.isNotEmpty() }?.let {
                box.label(it, 15f, if (it.startsWith("▲")) Ui.LIME else if (it.startsWith("▼")) 0xFFFF7A6B.toInt() else Ui.WHITE)
            }
            addView(box, lp(14))

            title("Por golpe", 20f)
            for (l in r.byStroke) {
                val before = r.prevByStroke[l.stroke]
                val d = if (before == null) "" else {
                    val x = l.nota - before
                    if (x >= 0.05f) "  ▲ +${SessionReport.notaText(x)}" else if (x <= -0.05f) "  ▼ −${SessionReport.notaText(-x)}" else "  ="
                }
                label("${l.stroke.title}: ${SessionReport.notaText(l.nota)} / 10 · ${l.count} golpes$d", 16f, notaColor(l.nota))
            }

            title("Acciones a tomar", 20f)
            if (r.items.isEmpty()) r.actions.forEachIndexed { i, a -> label("${i + 1}. $a", 15f, Ui.WHITE) }
            r.items.forEachIndexed { i, it ->
                label("${i + 1}. ${it.text}", 15f, Ui.WHITE)
                val ex = it.example
                if (ex != null && ex.has("pose")) {
                    addView(CorrectionView(context, ex, it.metric, it.range), lp(8))
                    label(if (ex.has("img")) "Tu golpe (${it.stroke.title.lowercase()}, ${ex.optInt("score")}/100): en rojo cómo lo haces, en verde cómo tendría que estar."
                        else "Tu postura en el golpe: en rojo cómo lo haces, en verde cómo tendría que estar.", 12f, Ui.GREY)
                }
            }

            if (r.strengths.isNotEmpty()) {
                title("Lo que sale bien", 20f)
                r.strengths.forEach { label("✓ $it", 15f, Ui.LIME) }
            }
            r.notes.forEach { label("ⓘ $it", 13f, Ui.GREY) }

            button("Ver progreso de ${ses.studentName}", primary = true) {
                ProgressActivity.open(this@SessionReportActivity, ses.studentId)
            }
            button("Compartir informe con fotos") { compartir(ses, r) }
            button("Cerrar") { finish() }
        }
    }
}

/**
 * Comparte el informe: el texto, las fotos de cada corrección con el esquema dibujado encima
 * y las fotos originales de esos golpes (por WhatsApp, correo, Drive…).
 */
private fun SessionReportActivity.compartir(ses: TrainingStore.Session, r: Report) {
    val dir = java.io.File(filesDir, "share").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
    val uris = ArrayList<android.net.Uri>()
    val auth = "$packageName.files"
    r.items.forEachIndexed { i, it ->
        val ex = it.example ?: return@forEachIndexed
        if (!ex.has("pose")) return@forEachIndexed
        try {
            val v = CorrectionView(this, ex, it.metric, it.range)
            val w = 1080
            v.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED))
            v.layout(0, 0, v.measuredWidth, v.measuredHeight)
            val bmp = android.graphics.Bitmap.createBitmap(v.measuredWidth, v.measuredHeight, android.graphics.Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(bmp))
            val f = java.io.File(dir, "correccion_${i + 1}.jpg")
            f.outputStream().use { o -> bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, o) }
            bmp.recycle()
            uris.add(androidx.core.content.FileProvider.getUriForFile(this, auth, f))
            ex.optString("img").takeIf { p -> p.isNotBlank() && java.io.File(p).exists() }?.let { p ->
                val g = java.io.File(dir, "foto_${i + 1}.jpg")
                java.io.File(p).copyTo(g, overwrite = true)
                uris.add(androidx.core.content.FileProvider.getUriForFile(this, auth, g))
            }
        } catch (_: Exception) {}
    }
    val text = SessionReport.text(ses, r)
    val send = if (uris.isEmpty()) Intent(Intent.ACTION_SEND).setType("text/plain")
    else Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/jpeg").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.putExtra(Intent.EXTRA_SUBJECT, "Informe de biomecánica · ${ses.studentName}").putExtra(Intent.EXTRA_TEXT, text)
    startActivity(Intent.createChooser(send, "Compartir informe"))
}

/** Seguimiento de un alumno: curvas de progreso de la nota y de cada medida de cada golpe. */
class ProgressActivity : ComponentActivity() {

    companion object {
        const val EXTRA_STUDENT = "student"

        fun open(act: android.app.Activity, studentId: String) {
            act.startActivity(Intent(act, ProgressActivity::class.java).putExtra(EXTRA_STUDENT, studentId))
        }
    }

    private var studentId = Students.ME

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        studentId = intent.getStringExtra(EXTRA_STUDENT) ?: Students.current(this).id
        render()
    }

    private fun chart(col: LinearLayout, labels: List<String>, values: List<Float>, setup: ChartView.() -> Unit) {
        val c = ChartView(this)
        c.labels = labels
        c.values = values
        c.setup()
        col.addView(c, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(170)).apply { topMargin = dp(8) })
    }

    private fun render() {
        val student = Students.byId(this, studentId) ?: Students.current(this)
        // Las 20 últimas sesiones del alumno, de la más antigua a la más reciente
        val sessions = TrainingStore.list(this).filter { it.studentId == student.id && it.strokes.isNotEmpty() }
            .sortedBy { it.start }.takeLast(20)
        val fmt = SimpleDateFormat("d MMM", Locale("es", "ES"))
        screen {
            title("Progreso")
            button("Alumno: ${student.name}  ▾") {
                Students.pick(this@ProgressActivity) { s -> studentId = s.id; render() }
            }
            if (sessions.isEmpty()) {
                label("${student.name} todavía no tiene sesiones analizadas.", 16f, Ui.WHITE)
                return@screen
            }
            val notas = sessions.map { SessionReport.nota(it.strokes) }
            val first = notas.first()
            val last = notas.last()
            label(
                "${sessions.size} sesiones · ${sessions.sumOf { it.strokes.size }} golpes · última nota ${SessionReport.notaText(last)}" +
                    if (sessions.size > 1) " · desde la primera ${if (last >= first) "+" else "−"}${SessionReport.notaText(kotlin.math.abs(last - first))}" else "",
                15f, Ui.WHITE
            )
            title("Nota de cada sesión", 20f)
            chart(this, sessions.map { fmt.format(Date(it.start)) }, notas) { yMin = 0f; yMax = 10f; decimals = 1 }

            // Un estudio por golpe: su nota y cada medida biomecánica, sesión a sesión
            for (stroke in Stroke.values()) {
                val withStroke = sessions.mapNotNull { s ->
                    val l = s.strokes.filter { it.optString("stroke") == stroke.name }
                    if (l.isEmpty()) null else s to l
                }
                if (withStroke.isEmpty()) continue
                val labels = withStroke.map { fmt.format(Date(it.first.start)) }
                title(stroke.title, 22f, Ui.LIME)
                label("Nota (0-10) · ${withStroke.sumOf { it.second.size }} golpes en ${withStroke.size} sesiones", 14f, Ui.GREY)
                chart(this, labels, withStroke.map { SessionReport.nota(it.second) }) { yMin = 0f; yMax = 10f }
                for ((metric, range) in stroke.ranges) {
                    val pts = withStroke.mapNotNull { (s, l) ->
                        val v = l.mapNotNull { SessionReport.metricOf(it, metric) }
                        if (v.isEmpty()) null else fmt.format(Date(s.start)) to v.average().toFloat()
                    }
                    if (pts.isEmpty()) continue
                    val lastV = pts.last().second
                    val ok = range.contains(lastV)
                    label(
                        "${metric.label}: ${SessionReport.fmt(lastV, metric)} ${if (ok) "✓" else "✗"} (recomendado ${range.text(metric.unit)})",
                        14f, if (ok) Ui.WHITE else 0xFFFFB4A8.toInt()
                    )
                    chart(this, pts.map { it.first }, pts.map { it.second }) {
                        bandMin = range.min; bandMax = range.max
                        if (metric.unit == "°") { unit = "°"; decimals = 0 } else decimals = 2
                    }
                }
            }
            label("La franja verde es el rango recomendado. Las medidas son en 2D con la cámara: úsalas como guía.", 12f, Ui.GREY)
            title("Sesiones", 20f)
            val all = TrainingStore.list(this@ProgressActivity).filter { it.studentId == student.id && it.strokes.isNotEmpty() }
            for (s in all.take(30)) {
                val t = label(
                    "${SimpleDateFormat("d MMM yyyy · HH:mm", Locale("es", "ES")).format(Date(s.start))} · nota " +
                        "${SessionReport.notaText(SessionReport.nota(s.strokes))} · ${s.strokes.size} golpes  ›", 15f, Ui.WHITE
                )
                t.setOnClickListener { SessionReportActivity.open(this@ProgressActivity, s.start) }
            }
        }
    }
}
