package com.padelgrabber.training

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** Informe de una sesión: nota de 0 a 10, nota por golpe, acciones a tomar y lo que sale bien. */
class Report(
    val nota: Float,
    val strokes: Int,
    val byStroke: List<StrokeLine>,
    val actions: List<String>,
    val strengths: List<String>,
    val notes: List<String>,
    val prevNota: Float?,
    val prevByStroke: Map<Stroke, Float>,
    /** Cada acción con el golpe que mejor lo enseña (foto + postura) para dibujar la corrección. */
    val items: List<ActionItem> = emptyList()
)

class ActionItem(val text: String, val stroke: Stroke, val metric: Metric, val range: Range, val example: JSONObject?)

class StrokeLine(val stroke: Stroke, val count: Int, val nota: Float)

object SessionReport {

    /** Nota de 0 a 10 (media de los golpes, con un decimal). */
    fun nota(strokes: List<JSONObject>): Float {
        if (strokes.isEmpty()) return 0f
        val avg = strokes.map { it.optInt("score") }.average().toFloat()
        return Math.round(avg / 10f * 10f) / 10f
    }

    fun metricOf(o: JSONObject, m: Metric): Float? {
        val mm = o.optJSONObject("metrics") ?: return null
        return if (mm.has(m.name)) mm.optDouble(m.name).toFloat() else null
    }

    fun byStroke(strokes: List<JSONObject>): Map<Stroke, List<JSONObject>> =
        strokes.groupBy { Stroke.byName(it.optString("stroke")) }
            .filterKeys { it != null }.mapKeys { it.key!! }

    fun build(ses: TrainingStore.Session, previous: TrainingStore.Session?): Report {
        val groups = byStroke(ses.strokes)
        val lines = Stroke.values().mapNotNull { s ->
            val l = groups[s] ?: return@mapNotNull null
            StrokeLine(s, l.size, nota(l))
        }

        class Issue(val ratio: Float, val n: Int, val text: String, val item: ActionItem? = null)
        val issues = ArrayList<Issue>()
        val good = ArrayList<Issue>()
        val notes = ArrayList<String>()
        for ((stroke, list) in groups) {
            if (list.size < 3) notes.add("${stroke.title}: solo ${list.size} golpe${if (list.size == 1) "" else "s"}, pocos para sacar conclusiones.")
            for ((metric, range) in stroke.ranges) {
                val vals = list.mapNotNull { metricOf(it, metric) }
                if (vals.isEmpty()) continue
                val out = vals.count { !range.contains(it) }
                val avg = vals.average().toFloat()
                val ratio = out.toFloat() / vals.size
                if (out > 0 && ratio >= 0.3f) {
                    val tip = SwingAnalyzer.evaluate(stroke, mapOf(metric to avg)).second
                        .firstOrNull { !it.startsWith("¡Buen") }
                        ?: SwingAnalyzer.evaluate(stroke, mapOf(metric to vals.first { !range.contains(it) })).second
                            .firstOrNull { !it.startsWith("¡Buen") }
                    val txt = "${stroke.title} · ${metric.label.lowercase()}: fuera de lo recomendado en $out de ${vals.size} golpes " +
                        "(media ${fmt(avg, metric)}, recomendado ${range.text(metric.unit)})." +
                        (if (tip != null) "\n→ $tip" else "")
                    // El golpe que más se aleja de lo recomendado (con foto si la hay) para dibujar la corrección
                    val ex = list.filter { o -> metricOf(o, metric)?.let { !range.contains(it) } == true && o.has("pose") }
                        .sortedWith(compareByDescending<JSONObject> { it.has("img") }.thenByDescending { range.distance(metricOf(it, metric) ?: 0f) })
                        .firstOrNull()
                    issues.add(Issue(ratio, vals.size, txt, ActionItem(txt, stroke, metric, range, ex)))
                } else if (vals.size >= 3 && ratio <= 0.2f) {
                    good.add(Issue(1f - ratio, vals.size, "${stroke.title}: ${metric.label.lowercase()} bien en ${vals.size - out} de ${vals.size} golpes."))
                }
            }
        }
        val top = issues.sortedWith(compareByDescending<Issue> { it.ratio }.thenByDescending { it.n }).take(5)
        val actions = top.map { it.text }
            .ifEmpty { if (ses.strokes.isEmpty()) emptyList() else listOf("Todo dentro de lo recomendado: sube la intensidad o trabaja otro golpe.") }
        val strengths = good.sortedWith(compareByDescending<Issue> { it.ratio }.thenByDescending { it.n }).take(3).map { it.text }

        val prevGroups = previous?.let { byStroke(it.strokes) } ?: emptyMap()
        return Report(
            nota = nota(ses.strokes),
            strokes = ses.strokes.size,
            byStroke = lines,
            actions = actions,
            strengths = strengths,
            notes = notes,
            prevNota = previous?.let { nota(it.strokes) },
            prevByStroke = prevGroups.mapValues { nota(it.value) },
            items = top.mapNotNull { it.item }
        )
    }

    fun fmt(v: Float, m: Metric): String = if (m.unit == "°") "${v.toInt()}°" else String.format(Locale("es", "ES"), "%.2f", v)

    fun notaText(n: Float): String = String.format(Locale("es", "ES"), "%.1f", n)

    fun delta(now: Float, before: Float?): String {
        if (before == null) return ""
        val d = now - before
        return when {
            abs(d) < 0.05f -> "= igual que la sesión anterior"
            d > 0 -> "▲ +${notaText(d)} respecto a la sesión anterior (${notaText(before)})"
            else -> "▼ −${notaText(-d)} respecto a la sesión anterior (${notaText(before)})"
        }
    }

    /** Texto para compartir por WhatsApp, correo… */
    fun text(ses: TrainingStore.Session, r: Report): String {
        val date = SimpleDateFormat("d MMM yyyy · HH:mm", Locale("es", "ES")).format(Date(ses.start))
        val sb = StringBuilder()
        sb.append("Padel Grabber · Informe de biomecánica\n")
        sb.append("${ses.studentName} · $date\n\n")
        sb.append("NOTA DE LA SESIÓN: ${notaText(r.nota)} / 10 (${r.strokes} golpes)\n")
        delta(r.nota, r.prevNota).takeIf { it.isNotEmpty() }?.let { sb.append("$it\n") }
        sb.append("\nPor golpe:\n")
        r.byStroke.forEach { sb.append("• ${it.stroke.title}: ${notaText(it.nota)} (${it.count} golpes)\n") }
        sb.append("\nAcciones a tomar:\n")
        r.actions.forEachIndexed { i, a -> sb.append("${i + 1}. $a\n") }
        if (r.strengths.isNotEmpty()) {
            sb.append("\nLo que sale bien:\n")
            r.strengths.forEach { sb.append("• $it\n") }
        }
        return sb.toString()
    }
}
