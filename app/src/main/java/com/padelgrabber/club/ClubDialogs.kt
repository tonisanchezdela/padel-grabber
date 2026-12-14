package com.padelgrabber.club

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import com.padelgrabber.util.Ui
import com.padelgrabber.util.dp
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Datos del club que usan varias pantallas. */
class ClubInfo(
    val id: String,
    val nombre: String,
    val abre: LocalTime,
    val cierra: LocalTime,
    val duracion: Int,
    val horasCancelacion: Int,
    val raw: JSONObject
)

object ClubData {

    fun objs(a: JSONArray): List<JSONObject> = (0 until a.length()).map { a.getJSONObject(it) }

    /** Club del usuario que ha entrado (bloqueante). */
    fun club(): ClubInfo {
        val uid = ClubApi.userId ?: throw ClubError("Tienes que iniciar sesión")
        val p = ClubApi.first("profiles?select=club_id&id=eq.${ClubApi.q(uid)}") ?: throw ClubError("No se encuentra tu perfil")
        val c = ClubApi.first("clubs?select=*&id=eq.${ClubApi.q(p.optString("club_id"))}") ?: throw ClubError("No se encuentra el club")
        try { Fmt.zone = ZoneId.of(c.optString("zona", "Europe/Madrid")) } catch (_: Exception) {}
        return ClubInfo(
            c.getString("id"), c.optString("nombre"),
            LocalTime.parse(c.optString("abre", "08:00:00")), LocalTime.parse(c.optString("cierra", "23:30:00")),
            c.optInt("duracion_min", 90), c.optInt("horas_cancelacion", 24), c
        )
    }

    fun pistas(clubId: String): List<JSONObject> =
        objs(ClubApi.list("pistas?select=id,nombre,tipo,cubierta,activa,orden&activa=eq.true&club_id=eq.$clubId&order=orden,nombre"))

    /** Horas de inicio de los turnos de un día. */
    fun slots(c: ClubInfo, day: LocalDate): List<ZonedDateTime> {
        val out = ArrayList<ZonedDateTime>()
        var t = day.atTime(c.abre).atZone(Fmt.zone)
        val close = day.atTime(c.cierra).atZone(Fmt.zone)
        while (!t.plusMinutes(c.duracion.toLong()).isAfter(close)) {
            out.add(t)
            t = t.plusMinutes(c.duracion.toLong())
        }
        return out
    }
}

object ClubDialogs {

    fun field(a: Activity, col: LinearLayout, hint: String, value: String = "", type: Int = InputType.TYPE_CLASS_TEXT): EditText {
        val e = EditText(a)
        e.hint = hint
        e.setText(value)
        e.inputType = type
        col.addView(e)
        return e
    }

    fun radios(a: Activity, col: LinearLayout, options: List<String>, selected: Int = 0, horizontal: Boolean = false): RadioGroup {
        val g = RadioGroup(a)
        if (horizontal) g.orientation = RadioGroup.HORIZONTAL
        options.forEachIndexed { i, t ->
            val r = RadioButton(a)
            r.text = t
            r.id = 500 + i
            r.textSize = 15f
            g.addView(r)
        }
        g.check(500 + selected)
        col.addView(g)
        return g
    }

    fun index(g: RadioGroup): Int = (g.checkedRadioButtonId - 500).coerceAtLeast(0)

    fun column(a: Activity): LinearLayout {
        val col = LinearLayout(a)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(a.dp(20), a.dp(8), a.dp(20), 0)
        return col
    }

    fun scroll(a: Activity, col: LinearLayout): ScrollView {
        val sv = ScrollView(a)
        sv.addView(col)
        return sv
    }

    /** Elegir un jugador de una lista, con buscador. */
    fun pickPlayer(a: Activity, title: String, players: List<JSONObject>, onPick: (JSONObject) -> Unit) {
        val col = column(a)
        val search = field(a, col, "Buscar por nombre")
        val list = LinearLayout(a)
        list.orientation = LinearLayout.VERTICAL
        col.addView(list)
        var dialog: AlertDialog? = null
        fun draw() {
            list.removeAllViews()
            val f = search.text.toString().trim().lowercase()
            players.filter { f.isEmpty() || it.optString("nombre").lowercase().contains(f) || it.optString("email").lowercase().contains(f) }
                .take(60)
                .forEach { p ->
                    val t = TextView(a)
                    t.text = p.optString("nombre") + "  ·  nivel " + p.optDouble("nivel", 0.0) +
                        (p.optString("email").let { if (it.isBlank() || it == "null") "" else "\n$it" })
                    t.textSize = 16f
                    t.setPadding(0, a.dp(10), 0, a.dp(10))
                    t.setOnClickListener { dialog?.dismiss(); onPick(p) }
                    list.addView(t)
                }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { draw() }
        })
        draw()
        dialog = AlertDialog.Builder(a).setTitle(title).setView(scroll(a, col)).setNegativeButton("Cancelar", null).show()
    }

    /** Cambiar una reserva de día, pista u hora. */
    fun moveBooking(a: Activity, reserva: JSONObject, onDone: () -> Unit) {
        a.bg({ val c = ClubData.club(); Pair(c, ClubData.pistas(c.id)) }) { (club, pistas) ->
            val col = column(a)
            val start = Fmt.parse(reserva.getString("inicio"))
            var day = start.toLocalDate()
            val dayBtn = Button(a)
            dayBtn.isAllCaps = false
            fun dayText() { dayBtn.text = "Día: " + Fmt.day(day.atStartOfDay(Fmt.zone)) }
            dayText()
            dayBtn.setOnClickListener {
                DatePickerDialog(a, { _, y, m, d -> day = LocalDate.of(y, m + 1, d); dayText() },
                    day.year, day.monthValue - 1, day.dayOfMonth).show()
            }
            col.addView(dayBtn)
            val label = TextView(a)
            label.text = "Pista"
            col.addView(label)
            val current = pistas.indexOfFirst { it.optString("id") == reserva.optString("pista_id") }.coerceAtLeast(0)
            val pg = radios(a, col, pistas.map { it.optString("nombre") }, current)
            val hl = TextView(a)
            hl.text = "Hora"
            col.addView(hl)
            val times = ClubData.slots(club, LocalDate.now()).map { Fmt.hour(it) }
            val np = NumberPicker(a)
            if (times.isNotEmpty()) {
                np.minValue = 0
                np.maxValue = times.size - 1
                np.displayedValues = times.toTypedArray()
                np.value = times.indexOf(Fmt.hour(start)).coerceAtLeast(0)
            }
            col.addView(np)
            AlertDialog.Builder(a).setTitle("Cambiar la reserva").setView(scroll(a, col))
                .setPositiveButton("Cambiar") { _, _ ->
                    if (times.isEmpty() || pistas.isEmpty()) return@setPositiveButton
                    val time = LocalTime.parse(times[np.value])
                    val newStart = day.atTime(time).atZone(Fmt.zone).toOffsetDateTime().toString()
                    val pista = pistas[index(pg)].getString("id")
                    a.bg({
                        ClubApi.rpc("mover_reserva", JSONObject().put("p_reserva", reserva.getString("id"))
                            .put("p_pista", pista).put("p_inicio", newStart))
                    }) {
                        Ui.toast(a, "Reserva cambiada")
                        onDone()
                    }
                }
                .setNegativeButton("Cancelar", null).show()
        }
    }

    /** Escribir un mensaje (al club, a un jugador o a todos). */
    fun compose(a: Activity, toId: String?, toName: String, everyone: Boolean, subject: String = "", onSent: () -> Unit) {
        val col = column(a)
        val who = TextView(a)
        who.text = "Para: $toName"
        who.textSize = 15f
        col.addView(who)
        val s = field(a, col, "Asunto", subject)
        val t = field(a, col, "Mensaje", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        t.minLines = 4
        AlertDialog.Builder(a).setTitle("Mensaje").setView(col)
            .setPositiveButton("Enviar") { _, _ ->
                val p = JSONObject().put("p_asunto", s.text.toString()).put("p_texto", t.text.toString())
                    .put("p_a_todos", everyone)
                if (toId != null) p.put("p_para", toId)
                a.bg({ ClubApi.rpc("enviar_mensaje", p) }) {
                    Ui.toast(a, "Mensaje enviado")
                    onSent()
                }
            }.setNegativeButton("Cancelar", null).show()
    }
}
