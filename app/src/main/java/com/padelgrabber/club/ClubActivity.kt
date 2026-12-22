package com.padelgrabber.club

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.padelgrabber.util.Ui
import com.padelgrabber.util.button
import com.padelgrabber.util.dp
import com.padelgrabber.util.input
import com.padelgrabber.util.label
import com.padelgrabber.util.lp
import com.padelgrabber.util.screen
import com.padelgrabber.util.title
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * Pantallas del club (sección PARTIDAS): entrar, reservar, partidas abiertas, mis reservas,
 * monedero, bonos y cuotas, calendario, mensajes, noticias, promociones y nivel.
 */
class ClubActivity : ComponentActivity() {

    companion object {
        const val EXTRA_SECTION = "section"
        const val LOGIN = "login"
        const val RESERVAR = "reservar"
        const val ABIERTAS = "abiertas"
        const val MIS_RESERVAS = "mis_reservas"
        const val MONEDERO = "monedero"
        const val BONOS = "bonos"
        const val CALENDARIO = "calendario"
        const val MENSAJES = "mensajes"
        const val NOTICIAS = "noticias"
        const val PROMOS = "promos"
        const val NIVEL = "nivel"
        const val CLASIFICACION = "clasificacion"
        const val CONTRATAR = "contratar"
        const val TORNEOS = "torneos"

        fun open(ctx: Context, section: String) {
            ctx.startActivity(Intent(ctx, ClubActivity::class.java).putExtra(EXTRA_SECTION, section))
        }
    }

    private var section = LOGIN
    private val uid: String get() = ClubApi.userId ?: ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ClubApi.init(this)
        section = intent.getStringExtra(EXTRA_SECTION) ?: LOGIN
        if (!ClubApi.loggedIn) section = LOGIN
    }

    override fun onResume() {
        super.onResume()
        show()
    }

    private fun show() {
        when (section) {
            LOGIN -> login()
            RESERVAR -> reservar(selectedDay)
            ABIERTAS -> abiertas()
            MIS_RESERVAS -> misReservas()
            MONEDERO -> monedero()
            BONOS -> bonos()
            CALENDARIO -> calendario()
            MENSAJES -> mensajes()
            NOTICIAS -> noticias()
            PROMOS -> promos()
            NIVEL -> nivel()
            CLASIFICACION -> clasificacion()
            CONTRATAR -> contratar()
            TORNEOS -> torneos()
            else -> finish()
        }
    }

    private fun loading(titleText: String) = screen {
        title(titleText)
        label("Cargando…", 15f, Ui.LIME)
    }

    private fun failScreen(titleText: String): (String) -> Unit = { msg ->
        screen {
            title(titleText)
            label(msg, 16f, 0xFFFFB4A8.toInt())
            button("Reintentar", primary = true) { show() }
            if (!ClubApi.loggedIn) button("Entrar") { section = LOGIN; show() }
        }
    }

    // ================================================================== ENTRAR

    private var creating = false

    private fun login() {
        screen {
            title(if (creating) "Crear cuenta" else "Entra en tu club")
            label("Con tu cuenta del club puedes reservar pistas, apuntarte a partidas y usar tu monedero.")
            val name = if (creating) input("Tu nombre y apellido", "") else null
            val email = input("Correo electrónico", ClubApi.email ?: "")
            email.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            val pass = input("Contraseña", "", password = true)
            pass.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            val msg = label("", 15f, Ui.LIME)
            button(if (creating) "Crear mi cuenta" else "Entrar", primary = true) {
                val e = email.text.toString().trim()
                val p = pass.text.toString()
                if (!e.contains('@') || p.length < 6) {
                    msg.text = "Escribe tu correo y una contraseña de al menos 6 caracteres"
                    return@button
                }
                msg.text = "Un momento…"
                if (creating) {
                    val n = name?.text?.toString()?.trim().orEmpty()
                    if (n.isBlank()) { msg.text = "Escribe tu nombre"; return@button }
                    bg({ ClubApi.signUp(e, p, n) }, { msg.text = it }) { entered ->
                        if (entered) afterLogin()
                        else {
                            creating = false
                            show()
                            Ui.toast(this@ClubActivity, "Te hemos enviado un correo. Confírmalo y después entra.")
                        }
                    }
                } else {
                    bg({ ClubApi.signIn(e, p) }, { msg.text = it }) { afterLogin() }
                }
            }
            button(if (creating) "Ya tengo cuenta: entrar" else "No tengo cuenta: crearla") {
                creating = !creating
                show()
            }
            if (!creating) {
                button("He olvidado la contraseña") {
                    val e = email.text.toString().trim()
                    if (!e.contains('@')) { msg.text = "Escribe tu correo arriba"; return@button }
                    bg({ ClubApi.resetPassword(e) }, { msg.text = it }) {
                        msg.text = "Te hemos enviado un correo para cambiar la contraseña"
                    }
                }
            }
        }
    }

    private fun afterLogin() {
        Ui.toast(this, "¡Dentro!")
        val wanted = intent.getStringExtra(EXTRA_SECTION)
        if (wanted == null || wanted == LOGIN) finish() else { section = wanted; show() }
    }

    // ================================================================== Datos comunes

    private class Club(val id: String, val nombre: String, val abre: LocalTime, val cierra: LocalTime, val duracion: Int, val horasCancelacion: Int, val puertaAntes: Int = 10)

    private class Me(val nombre: String, val nivel: Double, val rol: String, val club: Club)

    private fun loadMe(): Me {
        val p = ClubApi.first("profiles?select=nombre,nivel,rol,club_id&id=eq.${ClubApi.q(uid)}")
            ?: throw ClubError("No se encuentra tu perfil en el club")
        val cid = p.optString("club_id")
        val c = ClubApi.first("clubs?select=*&id=eq.${ClubApi.q(cid)}") ?: throw ClubError("No se encuentra el club")
        try { Fmt.zone = java.time.ZoneId.of(c.optString("zona", "Europe/Madrid")) } catch (_: Exception) {}
        val club = Club(
            c.getString("id"), c.optString("nombre"),
            LocalTime.parse(c.optString("abre", "08:00:00")), LocalTime.parse(c.optString("cierra", "23:30:00")),
            c.optInt("duracion_min", 90), c.optInt("horas_cancelacion", 24), c.optInt("puerta_antes_min", 10)
        )
        return Me(p.optString("nombre"), p.optDouble("nivel", 2.5), p.optString("rol"), club)
    }

    private fun objs(a: JSONArray): List<JSONObject> = (0 until a.length()).map { a.getJSONObject(it) }

    // ================================================================== RESERVAR

    private var selectedDay: LocalDate = LocalDate.now()

    private class ReserveData(val me: Me, val pistas: List<JSONObject>, val reservas: List<JSONObject>)

    /** Campos de una reserva con sus plazas. */
    private val RES_FIELDS = "id,pista_id,inicio,fin,tipo,precio,plazas,nivel_min,nivel_max,nivel_creador,creada_por,notas," +
        "pistas(nombre),monitores(nombre),maquinas(nombre),con_analisis,reserva_jugadores(id,user_id,invitado)"

    private fun reservar(day: LocalDate) {
        selectedDay = day
        loading("Reservar pista")
        bg({
            val me = loadMe()
            val pistas = objs(ClubApi.list("pistas?select=id,nombre,tipo,cubierta&activa=eq.true&club_id=eq.${me.club.id}&order=orden,nombre"))
            val from = day.atStartOfDay(Fmt.zone).toOffsetDateTime().toString()
            val to = day.plusDays(1).atStartOfDay(Fmt.zone).toOffsetDateTime().toString()
            val res = objs(ClubApi.list(
                "reservas?select=$RES_FIELDS&estado=eq.confirmada&club_id=eq.${me.club.id}" +
                    "&inicio=lt.${ClubApi.q(to)}&fin=gt.${ClubApi.q(from)}"
            ))
            ReserveData(me, pistas, res)
        }, failScreen("Reservar pista")) { d -> drawReservar(d) }
    }

    private fun seatsOf(r: JSONObject): List<JSONObject> = objs(r.optJSONArray("reserva_jugadores") ?: JSONArray())

    private fun drawReservar(d: ReserveData) {
        val now = ZonedDateTime.now(Fmt.zone)
        screen {
            title("Reservar pista")
            label("${d.me.club.nombre} · turnos de ${d.me.club.duracion} min · tu nivel ${d.me.nivel}")
            // Días
            val scroll = HorizontalScrollView(context)
            val days = LinearLayout(context)
            days.orientation = LinearLayout.HORIZONTAL
            scroll.addView(days)
            addView(scroll, lp(10))
            for (i in 0 until 14) {
                val dd = LocalDate.now(Fmt.zone).plusDays(i.toLong())
                val dayName = if (i == 0) "Hoy" else if (i == 1) "Mañana" else Fmt.dayShort(dd.atStartOfDay(Fmt.zone))
                days.chip(dayName, primary = dd == selectedDay) { reservar(dd) }
            }
            title(Fmt.day(selectedDay.atStartOfDay(Fmt.zone)), 18f)
            if (d.pistas.isEmpty()) label("El club todavía no tiene pistas dadas de alta.")
            for (p in d.pistas) {
                card {
                    text(p.optString("nombre") + if (p.optBoolean("cubierta")) " · cubierta" else "", 17f, Ui.WHITE, bold = true)
                    val slotsScroll = HorizontalScrollView(context)
                    val slots = LinearLayout(context)
                    slots.orientation = LinearLayout.HORIZONTAL
                    slotsScroll.addView(slots)
                    addView(slotsScroll)
                    var t = selectedDay.atTime(d.me.club.abre).atZone(Fmt.zone)
                    val close = selectedDay.atTime(d.me.club.cierra).atZone(Fmt.zone)
                    while (!t.plusMinutes(d.me.club.duracion.toLong()).isAfter(close)) {
                        val start = t
                        val end = t.plusMinutes(d.me.club.duracion.toLong())
                        val booking = d.reservas.firstOrNull {
                            it.optString("pista_id") == p.optString("id") &&
                                Fmt.parse(it.getString("inicio")).isBefore(end) && Fmt.parse(it.getString("fin")).isAfter(start)
                        }
                        val past = start.isBefore(now)
                        when {
                            past -> {
                                val c = slots.chip(Fmt.hour(start)) {}
                                c.alpha = 0.3f
                            }
                            booking == null -> slots.chip(Fmt.hour(start), primary = true) { askReserve(d.me, p, start) }
                            else -> {
                                val seats = seatsOf(booking)
                                val free = booking.optInt("plazas", 4) - seats.size
                                val open = booking.optString("tipo") == "abierta"
                                val mineIn = seats.any { it.optString("user_id") == uid }
                                val label = when {
                                    booking.optString("tipo") == "bloqueo" -> "${Fmt.hour(start)} · club"
                                    booking.optString("tipo") == "entrenamiento" -> "${Fmt.hour(start)} · entreno"
                                    free > 0 -> "${Fmt.hour(start)} · $free libre${if (free > 1) "s" else ""}"
                                    else -> "${Fmt.hour(start)} · completa"
                                }
                                val c = slots.chip(label) {
                                    if (booking.optString("tipo") != "bloqueo" && (booking.optString("tipo") != "entrenamiento" || mineIn)) showBooking(booking)
                                }
                                when {
                                    mineIn -> { c.setTextColor(Ui.NAVY); c.background = Ui.rounded(0xFFFFD60A.toInt(), dp(10).toFloat()) }
                                    open && free > 0 -> c.background = Ui.rounded(0xFF8957E5.toInt(), dp(10).toFloat())
                                    else -> c.alpha = 0.45f
                                }
                            }
                        }
                        t = end
                    }
                }
            }
            label("Verde: libre · Morado: partida abierta con huecos · Amarillo: estás apuntado. Toca para ver o apuntarte.", 13f, Ui.GREY)
        }
    }

    private fun radio(group: RadioGroup, text: String, id: Int, checked: Boolean = false) {
        val r = RadioButton(this)
        r.text = text
        r.id = id
        r.textSize = 16f
        group.addView(r)
        if (checked) group.check(id)
    }

    /** Selector de cuántas plazas ocupas (1..max) y nombres de acompañantes. */
    private class SeatPicker(val group: RadioGroup, val names: EditText) {
        val count: Int get() = (group.checkedRadioButtonId - 100).coerceAtLeast(1)
        fun invitados(): JSONArray {
            val a = JSONArray()
            names.text.toString().split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { a.put(it) }
            return a
        }
    }

    private fun seatPicker(col: LinearLayout, max: Int, includesMe: Boolean): SeatPicker {
        val t = TextView(this)
        t.text = "¿Cuántas plazas ocupas?"
        t.textSize = 15f
        t.setPadding(0, dp(10), 0, 0)
        col.addView(t)
        val g = RadioGroup(this)
        g.orientation = RadioGroup.HORIZONTAL
        for (i in 1..max) radio(g, if (i == 1 && includesMe) "Solo yo" else "$i", 100 + i, i == 1)
        col.addView(g)
        val names = EditText(this)
        names.hint = "Nombres de tus acompañantes (separados por comas)"
        names.textSize = 15f
        names.visibility = if (includesMe) View.GONE else View.VISIBLE
        g.setOnCheckedChangeListener { _, id -> names.visibility = if (id - 100 > 1 || !includesMe) View.VISIBLE else View.GONE }
        col.addView(names)
        return SeatPicker(g, names)
    }

    private fun askReserve(me: Me, pista: JSONObject, start: ZonedDateTime) {
        val iso = start.toOffsetDateTime().toString()
        bg({
            JSONObject(ClubApi.rpc("precio_para", JSONObject().put("p_pista", pista.getString("id")).put("p_inicio", iso)))
        }) { price ->
            val total = price.optDouble("pista")
            val each = price.optDouble("por_jugador")
            val col = LinearLayout(this)
            col.orientation = LinearLayout.VERTICAL
            col.setPadding(dp(20), dp(8), dp(20), 0)
            val info = TextView(this)
            info.text = "${pista.optString("nombre")} · ${Fmt.day(start)} a las ${Fmt.hour(start)}\n" +
                "Pista entera: ${Fmt.euros(total)}  ·  por plaza: ${Fmt.euros(each)}" +
                if (price.optBoolean("socio")) "\nPrecio de socio" else ""
            info.textSize = 15f
            col.addView(info)
            val tipo = RadioGroup(this)
            radio(tipo, "Partida abierta: pago mis plazas y el resto se apunta", 2, true)
            radio(tipo, "Reserva privada: pago la pista entera", 1)
            col.addView(tipo)
            val nivelInfo = TextView(this)
            nivelInfo.text = String.format(Fmt.ES, "Partida abierta: se podrán apuntar jugadores de nivel %.2f a %.2f (el tuyo ± 0,25).",
                (me.nivel - 0.25).coerceAtLeast(0.0), (me.nivel + 0.25).coerceAtMost(7.0))
            nivelInfo.textSize = 13f
            col.addView(nivelInfo)
            val seats = seatPicker(col, 4, includesMe = true)
            val pago = RadioGroup(this)
            radio(pago, "Pagar con mi monedero", 11, true)
            radio(pago, "Usar sesiones de mi bono (solo partida abierta)", 12)
            radio(pago, "Pagar en recepción", 13)
            col.addView(pago)
            val sv = android.widget.ScrollView(this)
            sv.addView(col)
            AlertDialog.Builder(this).setTitle("Reservar").setView(sv)
                .setPositiveButton("Reservar") { _, _ ->
                    val abierta = tipo.checkedRadioButtonId == 2
                    val metodo = when (pago.checkedRadioButtonId) { 12 -> "bono"; 13 -> "recepcion"; else -> "monedero" }
                    val params = JSONObject()
                        .put("p_pista", pista.getString("id"))
                        .put("p_inicio", iso)
                        .put("p_tipo", if (abierta) "abierta" else "privada")
                        .put("p_pago", metodo)
                        .put("p_plazas", seats.count)
                        .put("p_invitados", seats.invitados())
                    bg({ ClubApi.rpc("reservar", params) }) {
                        val free = 4 - seats.count
                        Ui.toast(this, if (free > 0) "¡Reservado! Quedan $free plazas libres." else "¡Reservado con las 4 plazas!")
                        reservar(selectedDay)
                    }
                }
                .setNegativeButton("Cancelar", null)
                .show()
        }
    }

    // ================================================================== PARTIDAS ABIERTAS Y PLAZAS

    /** Nombres y niveles de los jugadores de una lista de reservas. */
    private fun playersFor(list: List<JSONObject>): Map<String, JSONObject> {
        val ids = list.flatMap { r -> seatsOf(r).map { it.getString("user_id") } + listOf(r.optString("creada_por")) }
            .filter { it.isNotBlank() && it != "null" }.toSet()
        if (ids.isEmpty()) return emptyMap()
        return objs(ClubApi.list("jugadores?select=id,nombre,nivel&id=in.(${ids.joinToString(",")})")).associateBy { it.getString("id") }
    }

    private fun abiertas() {
        loading("Partidas abiertas")
        bg({
            val me = loadMe()
            val nowIso = ZonedDateTime.now(Fmt.zone).toOffsetDateTime().toString()
            val list = objs(ClubApi.list(
                "reservas?select=$RES_FIELDS&tipo=eq.abierta&estado=eq.confirmada&club_id=eq.${me.club.id}" +
                    "&inicio=gte.${ClubApi.q(nowIso)}&order=inicio&limit=60"
            ))
            Triple(me, list, playersFor(list))
        }, failScreen("Partidas abiertas")) { (me, list, players) ->
            screen {
                title("Partidas abiertas")
                label("Tu nivel: ${me.nivel}. Puedes apuntarte a partidas abiertas por jugadores de nivel ±0,25 respecto al tuyo.")
                if (list.isEmpty()) label("Ahora mismo no hay partidas abiertas. Crea una desde «Reservar pista».", 15f, Ui.WHITE)
                for (r in list) bookingCard(this, me, r, players, upcoming = true)
                button("Crear una partida", primary = true) { section = RESERVAR; show() }
            }
        }
    }

    /** Ficha de una reserva con sus 4 plazas (ocupadas y libres). */
    private fun showBooking(r: JSONObject) {
        loading("Reserva")
        bg({ Triple(loadMe(), r, playersFor(listOf(r))) }, failScreen("Reserva")) { (me, rr, players) ->
            screen {
                title("Reserva")
                bookingCard(this, me, rr, players, upcoming = true)
                button("Volver") { show() }
            }
        }
    }

    private fun bookingCard(col: LinearLayout, me: Me, r: JSONObject, players: Map<String, JSONObject>, upcoming: Boolean,
                            results: Map<String, JSONObject>? = null) {
        val start = Fmt.parse(r.getString("inicio"))
        val plazas = r.optInt("plazas", 4)
        val seats = seatsOf(r)
        val free = plazas - seats.size
        val abierta = r.optString("tipo") == "abierta"
        val creatorId = r.optString("creada_por")
        val creator = creatorId == uid
        val mineIn = seats.any { it.optString("user_id") == uid }
        val each = r.optDouble("precio") / plazas
        val opener = players[creatorId]
        val nivelCreador = if (r.isNull("nivel_creador")) opener?.optDouble("nivel") else r.optDouble("nivel_creador")
        col.card {
            text("${Fmt.day(start)} · ${Fmt.hour(start)}", 17f, if (upcoming) Ui.WHITE else Ui.GREY, bold = true)
            text("${r.optJSONObject("pistas")?.optString("nombre") ?: "Pista"} · " +
                (if (abierta) "partida abierta · ${Fmt.euros(each)} por plaza"
                 else if (r.optString("tipo") == "entrenamiento") "entrenamiento" else "reserva privada"), 14f, Ui.GREY)
            if (r.optString("tipo") == "entrenamiento") {
                text("Entrenamiento con ${r.optJSONObject("maquinas")?.optString("nombre") ?: r.optJSONObject("monitores")?.optString("nombre") ?: "tu monitor"}" +
                    (if (r.optBoolean("con_analisis")) " · con análisis biomecánico" else ""), 15f, Ui.LIME, bold = true)
            } else if (opener != null) {
                text("Abre: ${opener.optString("nombre")}" + (nivelCreador?.let { String.format(Fmt.ES, " · nivel %.2f", it) } ?: ""), 15f, Ui.WHITE, bold = true)
            }
            if (abierta && !r.isNull("nivel_min")) {
                text(String.format(Fmt.ES, "Pueden apuntarse niveles %.2f – %.2f", r.optDouble("nivel_min"), r.optDouble("nivel_max")), 14f, Ui.LIME)
            }
            text("Plazas ${seats.size}/$plazas", 15f, if (free > 0) Ui.LIME else Ui.GREY, bold = true)
            for ((i, s) in seats.withIndex()) {
                val owner = players[s.optString("user_id")]
                val inv = if (s.isNull("invitado")) null else s.optString("invitado")
                val who = if (inv == null) "${owner?.optString("nombre") ?: "Jugador"}" + (owner?.let { String.format(Fmt.ES, " (%.2f)", it.optDouble("nivel")) } ?: "")
                else "$inv · acompañante de ${owner?.optString("nombre") ?: "jugador"}"
                row {
                    text("${i + 1}. $who", 14f)
                    if (upcoming && s.optString("user_id") == uid && (inv != null)) {
                        chip("Quitar") { removeSeat(s.optLong("id")) }
                    }
                }
            }
            for (i in seats.size until plazas) text("${i + 1}. ○ Libre", 14f, Ui.GREY)
            if (!upcoming && results != null) resultView(this, r, players, results[r.getString("id")], mineIn)
            val code = codes0[r.getString("id")]
            if (upcoming && mineIn && !code.isNullOrBlank() && section == MIS_RESERVAS) {
                text("🔑 Código de la puerta: $code", 18f, Ui.LIME, bold = true)
                text("Funciona desde ${me.club.puertaAntes} min antes de empezar hasta el final.", 13f, Ui.GREY)
            }
            if (upcoming) row {
                when {
                    creator -> {
                        if (free > 0) chip("Añadir acompañante", primary = true) { join(r, free, each, alreadyIn = true, privada = !abierta) }
                        chip("Cambiar") { ClubDialogs.moveBooking(this@ClubActivity, r) { show() } }
                        chip("Borrar") { cancel(r.getString("id")) }
                    }
                    mineIn -> {
                        if (free > 0 && abierta) chip("Apuntar a otro", primary = true) { join(r, free, each, alreadyIn = true, privada = false) }
                        chip("Salirme") { leave(r.getString("id")) }
                    }
                    abierta && free > 0 -> chip("Apuntarme", primary = true) { join(r, free, each, alreadyIn = false, privada = false) }
                    free == 0 -> text("Completa", 14f, Ui.GREY)
                }
            }
        }
    }

    private fun join(r: JSONObject, free: Int, each: Double, alreadyIn: Boolean, privada: Boolean) {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(20), dp(8), dp(20), 0)
        val seats = seatPicker(col, free, includesMe = !alreadyIn)
        val pago = RadioGroup(this)
        if (!privada) {
            val t = TextView(this)
            t.text = "Cada plaza cuesta ${Fmt.euros(each)}"
            t.textSize = 14f
            col.addView(t)
            radio(pago, "Pagar con mi monedero", 11, true)
            radio(pago, "Usar sesiones de mi bono", 12)
            radio(pago, "Pagar en recepción", 13)
            col.addView(pago)
        }
        AlertDialog.Builder(this).setTitle(if (alreadyIn) "Añadir plazas" else "Apuntarme").setView(col)
            .setPositiveButton("Confirmar") { _, _ ->
                val metodo = when (pago.checkedRadioButtonId) { 12 -> "bono"; 13 -> "recepcion"; else -> "monedero" }
                val params = JSONObject().put("p_reserva", r.getString("id")).put("p_pago", metodo)
                    .put("p_plazas", seats.count).put("p_invitados", seats.invitados())
                bg({ ClubApi.rpc("unirse_partida", params) }) {
                    Ui.toast(this, "¡Apuntado!")
                    show()
                }
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun removeSeat(id: Long) {
        AlertDialog.Builder(this).setTitle("¿Quitar este acompañante?")
            .setPositiveButton("Quitar") { _, _ ->
                bg({ ClubApi.rpc("quitar_plaza", JSONObject().put("p_plaza", id)) }) {
                    Ui.toast(this, "Plaza liberada")
                    show()
                }
            }.setNegativeButton("No", null).show()
    }

    private fun leave(id: String) {
        AlertDialog.Builder(this).setTitle("¿Salirte de la partida?")
            .setMessage("Se quitan tu plaza y las de tus acompañantes. Si falta poco para la partida puede que no se devuelva el dinero.")
            .setPositiveButton("Salirme") { _, _ ->
                bg({ ClubApi.rpc("salir_partida", JSONObject().put("p_reserva", id)) }) {
                    Ui.toast(this, "Te has salido de la partida")
                    show()
                }
            }.setNegativeButton("No", null).show()
    }

    private fun cancel(id: String) {
        AlertDialog.Builder(this).setTitle("¿Cancelar la reserva?")
            .setMessage("Si cancelas con tiempo, se devuelve el dinero a todos los jugadores.")
            .setPositiveButton("Cancelar reserva") { _, _ ->
                bg({ ClubApi.rpc("cancelar_reserva", JSONObject().put("p_reserva", id)).trim('"') }) { msg ->
                    Ui.toast(this, msg)
                    show()
                }
            }.setNegativeButton("No", null).show()
    }

    // ================================================================== MIS RESERVAS

    private fun misReservas() {
        loading("Mis partidas")
        bg({
            val me = loadMe()
            val mine = objs(ClubApi.list("reserva_jugadores?select=reserva_id&user_id=eq.${ClubApi.q(uid)}"))
                .map { it.getString("reserva_id") }.toSet()
            val list = if (mine.isEmpty()) emptyList() else objs(ClubApi.list(
                "reservas?select=$RES_FIELDS&estado=eq.confirmada&id=in.(${mine.joinToString(",")})&order=inicio"
            ))
            val ids = list.map { it.getString("id") }
            val results = if (ids.isEmpty()) emptyMap() else objs(ClubApi.list(
                "resultados?select=reserva_id,pareja_a,pareja_b,ganador,sets,estado,registrado_por,creado&reserva_id=in.(${ids.joinToString(",")})"
            )).associateBy { it.getString("reserva_id") }
            results0 = results
            codes0 = try {
                if (ids.isEmpty()) emptyMap() else objs(ClubApi.list("reserva_codigos?select=reserva_id,codigo&reserva_id=in.(${ids.joinToString(",")})"))
                    .associate { it.getString("reserva_id") to it.optString("codigo") }
            } catch (_: Exception) { emptyMap() }
            Triple(me, list, playersFor(list))
        }, failScreen("Mis partidas")) { (me, list, players) ->
            val results = results0
            val now = ZonedDateTime.now(Fmt.zone)
            val next = list.filter { Fmt.parse(it.getString("fin")).isAfter(now) }
            val past = list.filter { !Fmt.parse(it.getString("fin")).isAfter(now) }.reversed().take(40)
            screen {
                title("Mis partidas")
                title("Próximas", 18f)
                if (next.isEmpty()) label("No tienes partidas próximas.", 15f, Ui.WHITE)
                for (r in next) bookingCard(this, me, r, players, upcoming = true)
                row {
                    chip("Reservar pista", primary = true) { section = RESERVAR; show() }
                    chip("Partidas abiertas") { section = ABIERTAS; show() }
                }
                title("Partidos anteriores", 18f)
                if (past.isEmpty()) label("Todavía no has jugado ninguna.")
                if (past.isNotEmpty()) {
                    for (r in past) bookingCard(this, me, r, players, upcoming = false, results = results)
                }
            }
        }
    }

    // ================================================================== RESULTADOS

    @Volatile private var results0: Map<String, JSONObject> = emptyMap()
    @Volatile private var codes0: Map<String, String> = emptyMap()

    private fun idList(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).map { a.getString(it) }

    private fun resultView(col: LinearLayout, r: JSONObject, players: Map<String, JSONObject>, res: JSONObject?, mineIn: Boolean) {
        fun names(l: List<String>) = l.joinToString(" y ") { players[it]?.optString("nombre") ?: "jugador" }
        with(col) {
            if (res == null) {
                if (mineIn && r.optString("tipo") != "bloqueo" && Fmt.parse(r.getString("inicio")).isBefore(ZonedDateTime.now(Fmt.zone))) {
                    row { chip("Poner resultado", primary = true) { askResult(r, players) } }
                }
                return
            }
            val a = idList(res.optJSONArray("pareja_a"))
            val b = idList(res.optJSONArray("pareja_b"))
            val win = if (res.optString("ganador") == "A") a else b
            val lose = if (res.optString("ganador") == "A") b else a
            val sets = res.optString("sets").let { if (it.isBlank() || it == "null") "" else " · $it" }
            val txt = "Ganaron ${names(win)} a ${names(lose)}$sets"
            if (res.optString("estado") == "pendiente") {
                val reg = res.optString("registrado_por")
                val rivals = if (reg in a) b else a
                val left = try {
                    val ms = Fmt.parse(res.getString("creado")).plusHours(24).toInstant().toEpochMilli() - System.currentTimeMillis()
                    (ms / 3_600_000L + 1).coerceAtLeast(1)
                } catch (_: Exception) { 24L }
                if (uid in rivals) {
                    text("Confirma el resultado", 16f, Ui.LIME, bold = true)
                    text(txt, 14f)
                    text("Lo puso ${players[reg]?.optString("nombre") ?: "un jugador"}. Si no respondes, se confirma solo en $left h.", 13f, Ui.GREY)
                    row {
                        chip("✓ Es correcto", primary = true) {
                            bg({ ClubApi.rpc("confirmar_resultado", JSONObject().put("p_reserva", r.getString("id"))) }) {
                                Ui.toast(this@ClubActivity, "Resultado confirmado"); show()
                            }
                        }
                        chip("No es correcto") { rejectResult(r.getString("id")) }
                    }
                } else {
                    text(txt, 14f)
                    text("⏳ Esperando a que la otra pareja lo confirme (se confirma solo en $left h).", 13f, Ui.GREY)
                }
            } else {
                val prefix = when (uid) { in win -> "✓ Ganaste · "; in lose -> "Perdiste · "; else -> "" }
                text(prefix + txt, 14f, if (uid in win) Ui.LIME else Ui.WHITE, bold = uid in win || uid in lose)
            }
        }
    }

    private fun askResult(r: JSONObject, players: Map<String, JSONObject>) {
        val tit = seatsOf(r).filter { it.isNull("invitado") }.map { it.getString("user_id") }.distinct()
        val others = tit.filter { it != uid }
        if (others.isEmpty()) { Ui.toast(this, "Para puntuar hace falta al menos un rival con cuenta en el club"); return }
        val col = ClubDialogs.column(this)
        val info = TextView(this)
        info.text = "¿Con quién jugaste?"
        info.textSize = 15f
        col.addView(info)
        val partner = ClubDialogs.radios(this, col, others.map { players[it]?.optString("nombre") ?: "jugador" } + "Con un acompañante sin cuenta")
        val info2 = TextView(this)
        info2.text = "¿Quién ganó? (partido a 3 sets)"
        info2.textSize = 15f
        col.addView(info2)
        val won = ClubDialogs.radios(this, col, listOf("Ganamos", "Perdimos"))
        val sets = ClubDialogs.field(this, col, "Marcador (opcional), p. ej. 6-4 3-6 7-5")
        val note = TextView(this)
        note.text = "Lo recibirá la otra pareja para que cualquiera de los dos lo confirme. Si nadie responde en 24 horas, se confirma solo."
        note.textSize = 13f
        col.addView(note)
        AlertDialog.Builder(this).setTitle("Resultado").setView(ClubDialogs.scroll(this, col))
            .setPositiveButton("Enviar") { _, _ ->
                val pi = ClubDialogs.index(partner)
                val mine = listOf(uid) + (if (pi < others.size) listOf(others[pi]) else emptyList())
                val rivals = tit.filter { it !in mine }
                if (rivals.isEmpty()) { Ui.toast(this, "Tiene que haber al menos un rival con cuenta"); return@setPositiveButton }
                if (rivals.size > 2) { Ui.toast(this, "Hay más de 4 jugadores con cuenta: elige bien a tu pareja"); return@setPositiveButton }
                val pa = JSONArray(); mine.forEach { pa.put(it) }
                val pb = JSONArray(); rivals.forEach { pb.put(it) }
                val params = JSONObject().put("p_reserva", r.getString("id")).put("p_pareja_a", pa).put("p_pareja_b", pb)
                    .put("p_ganador", if (ClubDialogs.index(won) == 0) "A" else "B").put("p_sets", sets.text.toString())
                bg({ ClubApi.rpc("registrar_resultado", params) }) {
                    Ui.toast(this, "Resultado enviado. Falta que lo confirme la otra pareja")
                    show()
                }
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun rejectResult(id: String) {
        val col = ClubDialogs.column(this)
        val m = ClubDialogs.field(this, col, "¿Qué pasó? (opcional)")
        AlertDialog.Builder(this).setTitle("No es correcto")
            .setMessage("Se borrará y avisaremos a quien lo puso para que lo ponga bien.").setView(col)
            .setPositiveButton("Enviar") { _, _ ->
                bg({ ClubApi.rpc("rechazar_resultado", JSONObject().put("p_reserva", id).put("p_motivo", m.text.toString())) }) {
                    Ui.toast(this, "Avisado. El resultado se ha quitado"); show()
                }
            }.setNegativeButton("Cancelar", null).show()
    }

    // ================================================================== CLASIFICACIÓN

    private fun clasificacion() {
        loading("Clasificación")
        bg({
            val me = loadMe()
            val ligas = objs(ClubApi.list("ligas?select=*&activa=eq.true&club_id=eq.${me.club.id}&order=orden"))
            val mia = ligas.firstOrNull { me.nivel >= it.optDouble("nivel_min") && (it.isNull("nivel_max") || me.nivel < it.optDouble("nivel_max")) }
            val rows = if (mia == null) emptyList() else objs(JSONArray(ClubApi.rpc("clasificacion", JSONObject().put("p_liga", mia.getString("id")))))
            val reglas = objs(ClubApi.list("clubs?select=ranking_modo,elo_meses,elo_tope_semana,elo_dias_activo&id=eq.${me.club.id}")).firstOrNull() ?: JSONObject()
            val mis = objs(ClubApi.list("puntos?select=puntos,motivo,detalle,delta_nivel,tipo,creado&user_id=eq.${ClubApi.q(uid)}&order=creado.desc&limit=10"))
            listOf(me, mia, rows, reglas, mis)
        }, failScreen("Clasificación")) { r ->
            val me = r[0] as Me
            val mia = r[1] as JSONObject?
            @Suppress("UNCHECKED_CAST") val rows = r[2] as List<JSONObject>
            val reglas = r[3] as JSONObject
            @Suppress("UNCHECKED_CAST") val mis = r[4] as List<JSONObject>
            val elo = reglas.optString("ranking_modo", "elo") != "fijo"
            screen {
                title("Clasificación")
                if (mia == null) { label("Tu nivel (${String.format(Fmt.ES, "%.2f", me.nivel)}) todavía no tiene liga en el club.", 15f, Ui.WHITE); return@screen }
                title("Liga ${mia.optString("nombre")}", 19f)
                label("La liga de tu nivel (${String.format(Fmt.ES, "%.2f", me.nivel)}). Si cambias de nivel, pasas a otra liga. " +
                    if (elo) "Los puntos dependen del rival: ganar a una pareja mejor suma mucho y a una peor poco; perder con una peor resta más. " +
                        "Si tu compañero tiene más nivel, ganas algo más y pierdes algo menos. A tres sets cuenta un poco menos y los partidos oficiales valen más. " +
                        "Cuentan los últimos ${reglas.optInt("elo_meses", 6)} meses (cada mes pesa un 15 % menos), como mucho ${reglas.optInt("elo_tope_semana", 4)} partidos por semana, " +
                        "y para estar activo hay que jugar al menos cada ${reglas.optInt("elo_dias_activo", 20)} días."
                    else "Ganar suma puntos; perder no puntúa.")
                val yo = rows.firstOrNull { it.optString("user_id") == uid }
                if (yo != null) card {
                    text("Tu puesto: ${yo.optInt("posicion")}º · ${yo.optInt("puntos")} puntos", 18f, Ui.LIME, bold = true)
                    text("${yo.optInt("jugados")} jugados · ${yo.optInt("ganados")} ganados · ${yo.optInt("perdidos")} perdidos", 14f, Ui.GREY)
                    if (elo && !yo.optBoolean("activo", true)) text("Inactivo: juega para volver a subir", 14f, 0xFFFF6B6B.toInt(), bold = true)
                }
                if (rows.isEmpty()) label("Todavía no hay partidos puntuados en tu liga.")
                else card {
                    text("#   Jugador · Pts · PJ · PG · PP", 13f, Ui.GREY, bold = true)
                    for (x in rows) {
                        val mine = x.optString("user_id") == uid
                        val inactivo = elo && !x.optBoolean("activo", true)
                        text("${x.optInt("posicion")}.  ${x.optString("nombre")} (${String.format(Fmt.ES, "%.2f", x.optDouble("nivel"))}) · " +
                            "${x.optInt("puntos")} pts · ${x.optInt("jugados")} · ${x.optInt("ganados")} · ${x.optInt("perdidos")}" + if (inactivo) " · inactivo" else "",
                            15f, if (mine) Ui.LIME else if (inactivo) Ui.GREY else Ui.WHITE, bold = mine)
                    }
                }
                if (mis.isNotEmpty()) {
                    title("Tus últimos puntos", 17f)
                    for (x in mis) card {
                        val p = x.optInt("puntos")
                        val motivo = x.optString("motivo").ifBlank { if (x.optString("tipo") == "ajuste") "Ajuste del club" else "Partido" }
                        text("$motivo · ${if (p > 0) "+" else ""}$p", 16f, if (p >= 0) Ui.LIME else 0xFFFF6B6B.toInt(), bold = true)
                        val det = if (x.isNull("detalle")) "" else x.optString("detalle")
                        if (det.isNotBlank()) text(det, 13f, Ui.GREY)
                        val dn = x.optDouble("delta_nivel", 0.0)
                        if (dn != 0.0) text("Nivel ${if (dn > 0) "+" else ""}${String.format(Fmt.ES, "%.2f", dn)}", 13f, Ui.GREY)
                    }
                }
                label("Pon el resultado de tus partidos en «Mis partidas» › Partidos anteriores.", 13f, Ui.GREY)
            }
        }
    }

    // ================================================================== CONTRATAR ENTRENAMIENTO

    private var ctMaquina = false
    private var ctId: String? = null
    private var ctDay: LocalDate = LocalDate.now()

    private class CtData(val me: Me, val list: List<JSONObject>, val pistas: List<JSONObject>, val res: List<JSONObject>, val precioAnalisis: Double)

    private fun contratar() {
        loading("Contratar un entrenamiento")
        val day = ctDay
        bg({
            val me = loadMe()
            val list = if (ctMaquina) objs(ClubApi.list("maquinas?select=id,nombre,precio&activa=eq.true&club_id=eq.${me.club.id}&order=nombre"))
                       else objs(ClubApi.list("monitores?select=id,nombre,precio&activo=eq.true&club_id=eq.${me.club.id}&order=nombre"))
            val pistas = objs(ClubApi.list("pistas?select=id,nombre,cubierta&activa=eq.true&club_id=eq.${me.club.id}&order=orden,nombre"))
            val from = day.atStartOfDay(Fmt.zone).toOffsetDateTime().toString()
            val to = day.plusDays(1).atStartOfDay(Fmt.zone).toOffsetDateTime().toString()
            val res = objs(ClubApi.list("reservas?select=pista_id,inicio,fin,monitor_id,maquina_id&estado=eq.confirmada&club_id=eq.${me.club.id}" +
                "&inicio=lt.${ClubApi.q(to)}&fin=gt.${ClubApi.q(from)}"))
            val pa = ClubApi.first("clubs?select=precio_analisis&id=eq.${me.club.id}")?.optDouble("precio_analisis", 5.0) ?: 5.0
            CtData(me, list, pistas, res, pa)
        }, failScreen("Contratar un entrenamiento")) { d -> drawContratar(d) }
    }

    private fun drawContratar(d: CtData) {
        if (d.list.none { it.optString("id") == ctId }) ctId = d.list.firstOrNull()?.optString("id")
        val sel = d.list.firstOrNull { it.optString("id") == ctId }
        val now = ZonedDateTime.now(Fmt.zone)
        screen {
            title("Contratar un entrenamiento")
            label("Con un entrenador del club o con la máquina lanzabolas, con o sin análisis biomecánico.")
            row {
                chip("🧑‍🏫 Con entrenador", primary = !ctMaquina) { ctMaquina = false; ctId = null; contratar() }
                chip("🎾 Con máquina", primary = ctMaquina) { ctMaquina = true; ctId = null; contratar() }
            }
            if (sel == null) {
                label(if (ctMaquina) "El club todavía no tiene máquinas disponibles." else "El club todavía no tiene entrenadores disponibles.", 15f, Ui.WHITE)
                return@screen
            }
            title(if (ctMaquina) "Elige máquina" else "Elige entrenador", 18f)
            for (x in d.list) {
                val v = card {
                    text((if (x.optString("id") == ctId) "✓ " else "") + x.optString("nombre"), 16f, if (x.optString("id") == ctId) Ui.LIME else Ui.WHITE, bold = true)
                    text("${Fmt.euros(x.optDouble("precio"))} + la pista", 13f, Ui.GREY)
                }
                v.setOnClickListener { ctId = x.optString("id"); contratar() }
            }
            title("Día", 18f)
            val sc = HorizontalScrollView(context)
            val days = LinearLayout(context)
            days.orientation = LinearLayout.HORIZONTAL
            sc.addView(days)
            addView(sc, lp(8))
            for (i in 0 until 14) {
                val dd = LocalDate.now(Fmt.zone).plusDays(i.toLong())
                days.chip(if (i == 0) "Hoy" else if (i == 1) "Mañana" else Fmt.dayShort(dd.atStartOfDay(Fmt.zone)), primary = dd == ctDay) { ctDay = dd; contratar() }
            }
            title(Fmt.day(ctDay.atStartOfDay(Fmt.zone)), 18f)
            label("Horas en las que la pista y ${sel.optString("nombre")} están libres.")
            var any = false
            for (p in d.pistas) {
                val free = ArrayList<ZonedDateTime>()
                var t = ctDay.atTime(d.me.club.abre).atZone(Fmt.zone)
                val close = ctDay.atTime(d.me.club.cierra).atZone(Fmt.zone)
                while (!t.plusMinutes(d.me.club.duracion.toLong()).isAfter(close)) {
                    val st = t
                    val en = t.plusMinutes(d.me.club.duracion.toLong())
                    val busy = d.res.any {
                        Fmt.parse(it.getString("inicio")).isBefore(en) && Fmt.parse(it.getString("fin")).isAfter(st) &&
                            (it.optString("pista_id") == p.optString("id") ||
                                (if (ctMaquina) it.optString("maquina_id") else it.optString("monitor_id")) == ctId)
                    }
                    if (!busy && !st.isBefore(now)) free.add(st)
                    t = en
                }
                if (free.isEmpty()) continue
                any = true
                card {
                    text(p.optString("nombre") + if (p.optBoolean("cubierta")) " · cubierta" else "", 16f, Ui.WHITE, bold = true)
                    val hs = HorizontalScrollView(context)
                    val hrow = LinearLayout(context)
                    hrow.orientation = LinearLayout.HORIZONTAL
                    hs.addView(hrow)
                    addView(hs)
                    for (st in free) hrow.chip(Fmt.hour(st), primary = true) { askContratar(d, p, st, sel) }
                }
            }
            if (!any) label("No quedan huecos este día. Prueba otro.", 15f, Ui.WHITE)
            label("Tus entrenamientos contratados aparecen en Mis partidas, con el código de la puerta.", 13f, Ui.GREY)
        }
    }

    private fun askContratar(d: CtData, pista: JSONObject, start: ZonedDateTime, sel: JSONObject) {
        val iso = start.toOffsetDateTime().toString()
        bg({ JSONObject(ClubApi.rpc("precio_para", JSONObject().put("p_pista", pista.getString("id")).put("p_inicio", iso))) }) { pr ->
            val pPista = pr.optDouble("pista", 0.0)
            val pRec = sel.optDouble("precio", 0.0)
            val col = ClubDialogs.column(this)
            val info = TextView(this)
            info.text = "${sel.optString("nombre")}\n${pista.optString("nombre")} · ${Fmt.day(start)} a las ${Fmt.hour(start)}"
            info.textSize = 16f
            col.addView(info)
            val an = CheckBox(this)
            an.text = "Con análisis biomecánico (+${Fmt.euros(d.precioAnalisis)})"
            an.textSize = 16f
            col.addView(an)
            val seats = seatPicker(col, 4, includesMe = true)
            val pago = RadioGroup(this)
            radio(pago, "Pagar con mi monedero", 41, checked = true)
            radio(pago, "Pagar en recepción", 42)
            col.addView(pago)
            val total = TextView(this)
            total.textSize = 17f
            fun upd() { total.text = "Pista ${Fmt.euros(pPista)} + ${Fmt.euros(pRec)}" + (if (an.isChecked) " + análisis ${Fmt.euros(d.precioAnalisis)}" else "") +
                "\nTotal ${Fmt.euros(pPista + pRec + if (an.isChecked) d.precioAnalisis else 0.0)}" }
            upd()
            an.setOnCheckedChangeListener { _, _ -> upd() }
            col.addView(total)
            AlertDialog.Builder(this).setTitle("Contratar entrenamiento").setView(ClubDialogs.scroll(this, col))
                .setPositiveButton("Contratar") { _, _ ->
                    val p = JSONObject().put("p_pista", pista.getString("id")).put("p_inicio", iso)
                        .put("p_monitor", if (ctMaquina) JSONObject.NULL else sel.getString("id"))
                        .put("p_maquina", if (ctMaquina) sel.getString("id") else JSONObject.NULL)
                        .put("p_plazas", seats.count).put("p_invitados", seats.invitados())
                        .put("p_pago", if (pago.checkedRadioButtonId == 42) "recepcion" else "monedero")
                        .put("p_analisis", an.isChecked)
                    bg({ ClubApi.rpc("contratar_entrenamiento", p) }) {
                        Ui.toast(this, "¡Entrenamiento contratado! Lo tienes en Mis partidas")
                        contratar()
                    }
                }.setNegativeButton("Cancelar", null).show()
        }
    }

    // ================================================================== MONEDERO

    private fun monedero() {
        loading("Saldo y bonos")
        bg({
            val m = ClubApi.first("monederos?select=saldo&user_id=eq.${ClubApi.q(uid)}")
            val movs = objs(ClubApi.list("movimientos?select=importe,saldo_despues,tipo,concepto,creado&user_id=eq.${ClubApi.q(uid)}&order=creado.desc&limit=60"))
            val pend = try {
                objs(ClubApi.list("recargas_app?select=importe,metodo,creado&user_id=eq.${ClubApi.q(uid)}&estado=eq.pendiente&order=creado.desc"))
            } catch (_: Exception) { emptyList() }
            Triple(m?.optDouble("saldo") ?: 0.0, movs, pend)
        }, failScreen("Saldo y bonos")) { (saldo, movs, pend) ->
            screen {
                title("Saldo y bonos")
                card {
                    text("Tu saldo", 14f, Ui.GREY)
                    text(Fmt.euros(saldo), 34f, if (saldo < 0) 0xFFFF7A6B.toInt() else Ui.LIME, bold = true)
                    row {
                        chip("Recargar saldo", primary = true) { recargar() }
                        chip("Mis bonos y cuota") { section = BONOS; show() }
                    }
                    text("Aún no hay pasarela de pago: el pago es de prueba y el club confirma la recarga.", 12f, 0xFFFFD60A.toInt())
                }
                if (pend.isNotEmpty()) {
                    title("Recargas pendientes", 18f)
                    for (r in pend) {
                        label("⏳ ${Fmt.euros(r.optDouble("importe"))} · ${metodoTxt(r.optString("metodo"))} · ${Fmt.full(Fmt.parse(r.getString("creado")))} · esperando al club", 14f, 0xFFFFD60A.toInt())
                    }
                }
                title("Movimientos", 18f)
                if (movs.isEmpty()) label("Todavía no hay movimientos.")
                for (m in movs) {
                    val imp = m.optDouble("importe")
                    row {
                        val left = LinearLayout(context)
                        left.orientation = LinearLayout.VERTICAL
                        left.text(m.optString("concepto").ifBlank { m.optString("tipo") }, 15f)
                        left.text(Fmt.full(Fmt.parse(m.getString("creado"))), 12f, Ui.GREY)
                        addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        text((if (imp > 0) "+" else "") + Fmt.euros(imp), 16f, if (imp >= 0) Ui.LIME else Ui.WHITE, bold = true)
                    }
                }
            }
        }
    }

    // ================================================================== BONOS Y CUOTAS

    private fun bonos() {
        loading("Bonos y cuotas")
        bg({
            val q = ClubApi.q(uid)
            val mineB = objs(ClubApi.list("bonos_usuario?select=nombre,sesiones,restantes,caduca&user_id=eq.$q&order=caduca.desc"))
            val mineC = objs(ClubApi.list("cuotas_usuario?select=nombre,desde,hasta,importe&user_id=eq.$q&order=hasta.desc&limit=12"))
            val catB = objs(ClubApi.list("bonos?select=id,nombre,sesiones,precio,validez_dias&activo=eq.true&order=precio"))
            val catC = objs(ClubApi.list("cuotas?select=id,nombre,importe,meses&activo=eq.true&order=meses"))
            listOf(mineB, mineC, catB, catC)
        }, failScreen("Bonos y cuotas")) { (mineB, mineC, catB, catC) ->
            val today = LocalDate.now(Fmt.zone)
            screen {
                title("Bonos y cuotas")
                title("Mis bonos", 18f)
                val active = mineB.filter { it.optInt("restantes") > 0 && !LocalDate.parse(it.getString("caduca")).isBefore(today) }
                if (active.isEmpty()) label("No tienes bonos activos.")
                for (b in active) card {
                    text(b.optString("nombre"), 16f, Ui.WHITE, bold = true)
                    text("Te quedan ${b.optInt("restantes")} de ${b.optInt("sesiones")} · caduca el ${b.getString("caduca")}", 14f, Ui.LIME)
                }
                title("Mi cuota de socio", 18f)
                val current = mineC.firstOrNull { !LocalDate.parse(it.getString("hasta")).isBefore(today) }
                if (current == null) label("No eres socio ahora mismo. Los socios pagan menos por pista.")
                else card {
                    text("Socio · ${current.optString("nombre")}", 16f, Ui.LIME, bold = true)
                    text("Pagada hasta el ${current.getString("hasta")}", 14f)
                }
                if (catB.isNotEmpty()) title("Comprar un bono", 18f)
                for (b in catB) card {
                    text("${b.optString("nombre")} · ${Fmt.euros(b.optDouble("precio"))}", 16f, Ui.WHITE, bold = true)
                    text("${b.optInt("sesiones")} sesiones · válido ${b.optInt("validez_dias")} días", 14f, Ui.GREY)
                    row {
                        chip("Comprar con mi saldo", primary = true) { buy("comprar_bono", "p_bono", b.getString("id"), b.optString("nombre")) }
                        chip("Con tarjeta") { PagosDemo.pagar(this@ClubActivity, b.optString("nombre"), b.optDouble("precio"), onPaid = { met -> buyCard("comprar_bono", "p_bono", b.getString("id"), met) }) }
                    }
                }
                if (catC.isNotEmpty()) title("Hacerte socio", 18f)
                for (c in catC) card {
                    text("${c.optString("nombre")} · ${Fmt.euros(c.optDouble("importe"))}", 16f, Ui.WHITE, bold = true)
                    text("${c.optInt("meses")} ${if (c.optInt("meses") == 1) "mes" else "meses"}", 14f, Ui.GREY)
                    row {
                        chip("Pagar con mi saldo", primary = true) { buy("pagar_cuota", "p_cuota", c.getString("id"), c.optString("nombre")) }
                        chip("Con tarjeta") { PagosDemo.pagar(this@ClubActivity, c.optString("nombre"), c.optDouble("importe"), onPaid = { met -> buyCard("pagar_cuota", "p_cuota", c.getString("id"), met) }) }
                    }
                }
                label("También puedes pagarlos en recepción. Aún no hay pasarela: el pago con tarjeta es de prueba y no se cobra nada.", 13f, Ui.GREY)
            }
        }
    }

    private fun metodoTxt(m: String) = when (m) {
        "bizum" -> "Bizum"; "google_pay" -> "Google Pay"; "recepcion" -> "en recepción"; else -> "tarjeta"
    }

    /** Recargar el monedero desde la app: importe y forma de pago. El club la confirma (o se carga al momento en modo pruebas). */
    private fun recargar() {
        val col = ClubDialogs.column(this)
        val warn = TextView(this)
        warn.text = "Aún no hay pasarela de pago: no se cobra nada de verdad. Según cómo lo tenga el club, la recarga se carga al momento o queda pendiente hasta que el club la confirme."
        warn.setTextColor(0xFFFFD60A.toInt())
        warn.textSize = 13f
        col.addView(warn)
        val amounts = listOf(10.0, 20.0, 50.0, 100.0)
        val imp = ClubDialogs.radios(this, col, amounts.map { Fmt.euros(it) } + "Otro", selected = 1, horizontal = true)
        val other = ClubDialogs.field(this, col, "Otro importe (5 € a 500 €)", "", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val metodos = listOf("tarjeta", "bizum", "google_pay", "recepcion")
        val met = ClubDialogs.radios(this, col, listOf("Tarjeta", "Bizum", "Google Pay", "Pagaré en recepción"))
        AlertDialog.Builder(this).setTitle("Recargar saldo").setView(ClubDialogs.scroll(this, col))
            .setPositiveButton("Recargar") { _, _ ->
                val i = ClubDialogs.index(imp)
                val v = if (i < amounts.size) amounts[i] else other.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0
                if (v < 5 || v > 500) { Ui.toast(this, "La recarga tiene que ser de 5 € a 500 €"); return@setPositiveButton }
                val m = metodos[ClubDialogs.index(met)]
                bg({ JSONObject(ClubApi.rpc("solicitar_recarga", JSONObject().put("p_importe", v).put("p_metodo", m))) }) { r ->
                    val ok = r.optString("estado") == "aprobada"
                    AlertDialog.Builder(this)
                        .setTitle(if (ok) "✓ Saldo recargado" else "Recarga pedida")
                        .setMessage(
                            if (ok) "Se han cargado ${Fmt.euros(v)}. Tu saldo ahora es ${Fmt.euros(r.optDouble("saldo"))}.\n\n(Pago de prueba: no se ha cobrado nada.)"
                            else "Has pedido recargar ${Fmt.euros(v)} (${metodoTxt(m)}). El club la confirmará y te llegará un mensaje cuando esté cargada." +
                                if (m == "recepcion") "\n\nPágala en recepción." else ""
                        )
                        .setPositiveButton("Vale") { _, _ -> show() }.show()
                }
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun buyCard(fn: String, param: String, id: String, metodo: String) {
        bg({ ClubApi.rpc(fn, JSONObject().put(param, id).put("p_pago", metodo)) }) {
            Ui.toast(this, "¡Pagado! (pago de prueba)")
            show()
        }
    }

    private fun buy(fn: String, param: String, id: String, name: String) {
        AlertDialog.Builder(this).setTitle(name).setMessage("Se cobrará de tu monedero.")
            .setPositiveButton("Pagar") { _, _ ->
                bg({ ClubApi.rpc(fn, JSONObject().put(param, id)) }) {
                    Ui.toast(this, "¡Hecho!")
                    show()
                }
            }.setNegativeButton("Cancelar", null).show()
    }

    // ================================================================== CALENDARIO

    private fun calendario() {
        loading("Calendario")
        bg({
            val me = loadMe()
            val now = ZonedDateTime.now(Fmt.zone)
            val nowIso = now.toOffsetDateTime().toString()
            val toIso = now.plusDays(30).toOffsetDateTime().toString()
            val mine = objs(ClubApi.list(
                "reserva_jugadores?select=reservas(id,inicio,tipo,estado,pistas(nombre))&user_id=eq.${ClubApi.q(uid)}"
            )).mapNotNull { it.optJSONObject("reservas") }
                .filter { it.optString("estado") == "confirmada" && Fmt.parse(it.getString("inicio")).isAfter(now) }
                .distinctBy { it.optString("id") }
            val open = objs(ClubApi.list(
                "reservas?select=id,inicio,plazas,reserva_jugadores(user_id)&tipo=eq.abierta&estado=eq.confirmada" +
                    "&club_id=eq.${me.club.id}&inicio=gte.${ClubApi.q(nowIso)}&inicio=lt.${ClubApi.q(toIso)}"
            ))
            Pair(mine, open)
        }, failScreen("Calendario")) { (mine, open) ->
            screen {
                title("Calendario")
                label("Tus próximos 30 días.")
                val today = LocalDate.now(Fmt.zone)
                var anything = false
                for (i in 0 until 30) {
                    val day = today.plusDays(i.toLong())
                    val myDay = mine.filter { Fmt.parse(it.getString("inicio")).toLocalDate() == day }.sortedBy { it.getString("inicio") }
                    val openDay = open.filter {
                        Fmt.parse(it.getString("inicio")).toLocalDate() == day &&
                            (it.optJSONArray("reserva_jugadores")?.length() ?: 0) < it.optInt("plazas", 4)
                    }
                    if (myDay.isEmpty() && openDay.isEmpty()) continue
                    anything = true
                    card {
                        text(Fmt.day(day.atStartOfDay(Fmt.zone)), 16f, Ui.WHITE, bold = true)
                        for (r in myDay) {
                            val st = Fmt.parse(r.getString("inicio"))
                            text("● ${Fmt.hour(st)} · ${r.optJSONObject("pistas")?.optString("nombre") ?: "Pista"}" +
                                if (r.optString("tipo") == "abierta") " · partida" else "", 15f, Ui.LIME)
                        }
                        if (openDay.isNotEmpty()) {
                            row { chip("${openDay.size} partida${if (openDay.size > 1) "s" else ""} abierta${if (openDay.size > 1) "s" else ""} con sitio") { section = ABIERTAS; show() } }
                        }
                    }
                }
                if (!anything) label("No tienes nada en el calendario. ¡Reserva una pista!", 15f, Ui.WHITE)
                button("Reservar pista", primary = true) { section = RESERVAR; show() }
            }
        }
    }

    // ================================================================== MENSAJES

    private fun mensajes() {
        loading("Mensajes")
        bg({
            val msgs = objs(ClubApi.list("mensajes?select=id,de,de_nombre,para,a_todos,asunto,texto,creado&order=creado.desc&limit=100"))
            val read = objs(ClubApi.list("mensajes_leidos?select=mensaje_id&user_id=eq.${ClubApi.q(uid)}")).map { it.getString("mensaje_id") }.toSet()
            val club = ClubData.club()
            val players = objs(ClubApi.list("jugadores?select=id,nombre,nivel&club_id=eq.${club.id}&order=nombre")).filter { it.optString("id") != uid }
            Triple(msgs, read, players)
        }, failScreen("Mensajes")) { (msgs, read, players) ->
            val names = players.associate { it.getString("id") to it.optString("nombre") }
            screen {
                title("Mensajes")
                row {
                    chip("Escribir al club", primary = true) { compose() }
                    chip("Escribir a un jugador") {
                        ClubDialogs.pickPlayer(this@ClubActivity, "¿A quién?", players) { p ->
                            ClubDialogs.compose(this@ClubActivity, p.getString("id"), p.optString("nombre"), false) { mensajes() }
                        }
                    }
                }
                if (msgs.isEmpty()) label("No tienes mensajes.")
                for (m in msgs) {
                    val mineOut = m.optString("de") == uid
                    val unread = !mineOut && m.getString("id") !in read
                    val cardView = card {
                        val who = when {
                            mineOut && !m.isNull("para") -> "Tú → ${names[m.optString("para")] ?: "jugador"}"
                            mineOut -> "Tú → club"
                            m.optBoolean("a_todos") -> "Club · a todos"
                            else -> m.optString("de_nombre").ifBlank { "Club" }
                        }
                        text((if (unread) "● " else "") + m.optString("asunto").ifBlank { "(sin asunto)" }, 16f,
                            if (unread) Ui.LIME else Ui.WHITE, bold = true)
                        text("$who · ${Fmt.full(Fmt.parse(m.getString("creado")))}", 12f, Ui.GREY)
                        text(m.optString("texto").let { if (it.length > 120) it.take(120) + "…" else it }, 14f)
                    }
                    cardView.setOnClickListener { openMessage(m, unread, names) }
                }
            }
        }
    }

    private fun openMessage(m: JSONObject, unread: Boolean, names: Map<String, String> = emptyMap()) {
        val from = m.optString("de")
        val fromPlayer = from in names
        AlertDialog.Builder(this)
            .setTitle(m.optString("asunto").ifBlank { "Mensaje" })
            .setMessage(m.optString("texto"))
            .setPositiveButton("Cerrar", null)
            .setNeutralButton("Responder") { _, _ ->
                if (fromPlayer) ClubDialogs.compose(this, from, names[from] ?: "jugador", false, "Re: " + m.optString("asunto")) { mensajes() }
                else compose("Re: " + m.optString("asunto"))
            }
            .show()
        if (unread) {
            bg({ ClubApi.insert("mensajes_leidos", JSONObject().put("mensaje_id", m.getString("id")).put("user_id", uid)) }, {}) { mensajes() }
        }
    }

    private fun compose(subject: String = "") {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(20), dp(8), dp(20), 0)
        val a = EditText(this)
        a.hint = "Asunto"
        a.setText(subject)
        col.addView(a)
        val t = EditText(this)
        t.hint = "Escribe tu mensaje"
        t.minLines = 4
        t.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        col.addView(t)
        AlertDialog.Builder(this).setTitle("Mensaje al club").setView(col)
            .setPositiveButton("Enviar") { _, _ ->
                bg({ ClubApi.rpc("enviar_mensaje", JSONObject().put("p_asunto", a.text.toString()).put("p_texto", t.text.toString())) }) {
                    Ui.toast(this, "Mensaje enviado")
                    if (section == MENSAJES) mensajes()
                }
            }.setNegativeButton("Cancelar", null).show()
    }

    // ================================================================== TORNEOS

    private fun fechaCorta(ymd: String): String = try {
        val d = LocalDate.parse(ymd); "${d.dayOfMonth} de ${d.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale("es", "ES"))}"
    } catch (_: Exception) { ymd }

    private fun rondaNombre(r: Int, total: Int): String =
        listOf("Final", "Semifinales", "Cuartos de final", "Octavos de final", "Dieciseisavos").getOrNull(total - r) ?: "Ronda $r"

    /** Torneos del club: cartel, inscripción con tu pareja y cuadro de cruces. */
    private fun torneos() {
        loading("Torneos")
        bg({
            listOf(
                objs(ClubApi.list("torneos?select=*&estado=neq.borrador&order=fecha_inicio.desc")),
                objs(ClubApi.list("torneo_categorias?select=*&order=orden")),
                objs(ClubApi.list("torneo_parejas?select=*")),
                objs(ClubApi.list("torneo_partidos?select=*&order=ronda,orden"))
            )
        }, failScreen("Torneos")) { (ts, cats, prs, parts) ->
            val uid = ClubApi.userId ?: ""
            val estados = mapOf("inscripcion" to "Inscripción abierta", "en_juego" to "En juego", "terminado" to "Terminado")
            screen {
                title("Torneos")
                if (ts.isEmpty()) label("Ahora mismo no hay torneos. Cuando el club anuncie uno, lo verás aquí y en Noticias.")
                for (t in ts) {
                    val tid = t.getString("id")
                    val cs = cats.filter { it.optString("torneo_id") == tid }
                    val mine = prs.firstOrNull { it.optString("torneo_id") == tid && (it.optString("jugador1") == uid || it.optString("jugador2") == uid) }
                    card {
                        text("🏆  " + t.optString("nombre").uppercase(), 22f, Ui.LIME, bold = true)
                        val fi = t.optString("fecha_inicio"); val ff = t.optString("fecha_fin")
                        text("📅 " + if (fi == ff) fechaCorta(fi) else "Del ${fechaCorta(fi)} al ${fechaCorta(ff)}", 16f, Ui.WHITE, bold = true)
                        if (t.optString("descripcion").isNotBlank()) text(t.optString("descripcion"), 14f, Ui.GREY)
                        text("Categorías: " + cs.joinToString(" · ") { it.optString("nombre") }, 14f)
                        val precio = t.optDouble("precio_pareja", 0.0)
                        text("Inscripción: " + (if (precio > 0) "${Fmt.euros(precio)} por pareja" else "gratis") +
                            (if (t.isNull("inscripcion_hasta")) "" else " · hasta el ${fechaCorta(t.getString("inscripcion_hasta"))}"), 14f)
                        val premios = t.optString("premios").lines().filter { it.isNotBlank() }
                        if (premios.isNotEmpty()) { text("Premios", 14f, Ui.LIME, bold = true); premios.forEach { text(it, 14f) } }
                        text(estados[t.optString("estado")] ?: t.optString("estado"), 13f, Ui.GREY)
                        if (mine != null) {
                            val mc = cs.firstOrNull { it.getString("id") == mine.optString("categoria_id") }
                            text("✅ Estás inscrito: ${mine.optString("nombre")} · ${mc?.optString("nombre") ?: ""} · " +
                                if (mine.optBoolean("pagado")) "pagado" else "pago pendiente", 15f, Ui.LIME, bold = true)
                            if (t.optString("estado") == "inscripcion" && parts.none { it.optString("categoria_id") == mine.optString("categoria_id") }) row {
                                chip("Borrarme") {
                                    AlertDialog.Builder(this@ClubActivity).setTitle("¿Borrarte del torneo?")
                                        .setMessage("Si lo pagaste con tu saldo, se te devuelve.")
                                        .setPositiveButton("Borrarme") { _, _ ->
                                            bg({ ClubApi.rpc("borrar_inscripcion", JSONObject().put("p_pareja", mine.getString("id"))) }) { Ui.toast(this@ClubActivity, "Te has borrado"); show() }
                                        }.setNegativeButton("Cancelar", null).show()
                                }
                            }
                        } else if (t.optString("estado") == "inscripcion") row {
                            chip("Inscribirme con mi pareja", primary = true) { inscribirTorneo(t, cs) }
                        }
                    }
                    for (c in cs) {
                        val ms = parts.filter { it.optString("categoria_id") == c.getString("id") }
                        val cp = prs.filter { it.optString("categoria_id") == c.getString("id") }.associateBy { it.getString("id") }
                        if (ms.isEmpty()) {
                            if (cp.isNotEmpty()) label("${c.optString("nombre")} · ${cp.size} parejas: " + cp.values.joinToString(" · ") { it.optString("nombre") }, 13f, Ui.GREY)
                            continue
                        }
                        title("Cuadro · ${c.optString("nombre")}", 18f)
                        val total = ms.maxOf { it.optInt("ronda") }
                        for (r in 1..total) {
                            label(rondaNombre(r, total).uppercase(), 13f, Ui.GREY)
                            for (m in ms.filter { it.optInt("ronda") == r }) {
                                fun n(k: String) = if (m.isNull(k)) "por decidir" else cp[m.getString(k)]?.optString("nombre") ?: "?"
                                val g = if (m.isNull("ganador")) null else m.getString("ganador")
                                val a = n("pareja_a") + if (g != null && g == m.optString("pareja_a")) " ✓" else ""
                                val b = n("pareja_b") + if (g != null && g == m.optString("pareja_b")) " ✓" else ""
                                val res = if (m.isNull("resultado")) "" else "  ·  " + m.getString("resultado")
                                label("$a  vs  $b$res", 14f, if (g != null) Ui.WHITE else Ui.GREY)
                            }
                        }
                        val fin = ms.firstOrNull { it.optInt("ronda") == total && !it.isNull("ganador") }
                        if (fin != null) label("🏆 Campeones: " + (cp[fin.getString("ganador")]?.optString("nombre") ?: ""), 17f, Ui.LIME)
                    }
                }
            }
        }
    }

    private fun inscribirTorneo(t: JSONObject, cs: List<JSONObject>) {
        bg({
            val uid = ClubApi.userId ?: ""
            val clubId = ClubApi.first("profiles?select=club_id&id=eq.${ClubApi.q(uid)}")?.optString("club_id") ?: ""
            val js = objs(ClubApi.list("jugadores?select=id,nombre,nivel&club_id=eq.${ClubApi.q(clubId)}&order=nombre")).filter { it.optString("id") != uid }
            val saldo = ClubApi.first("monederos?select=saldo&user_id=eq.${ClubApi.q(uid)}")?.optDouble("saldo") ?: 0.0
            Pair(js, saldo)
        }) { (js, saldo) ->
            val col = ClubDialogs.column(this)
            val cl = TextView(this); cl.text = "Categoría (media de nivel de la pareja)"; cl.textSize = 14f; col.addView(cl)
            val cat = ClubDialogs.radios(this, col, cs.map { "${it.optString("nombre")}  (${it.optDouble("nivel_min")} a ${it.optDouble("nivel_max")})" })
            var comp: JSONObject? = null
            val who = TextView(this); who.text = "Tu pareja: (elige uno del club o escribe un invitado)"; who.textSize = 15f
            who.setPadding(0, dp(12), 0, dp(4)); col.addView(who)
            val pick = TextView(this); pick.text = "Elegir compañero del club ›"; pick.setTextColor(Ui.LIME); pick.textSize = 16f
            pick.setPadding(0, dp(6), 0, dp(6)); col.addView(pick)
            pick.setOnClickListener {
                ClubDialogs.pickPlayer(this, "Tu pareja", js) { p -> comp = p; who.text = "Tu pareja: ${p.optString("nombre")} (${p.optDouble("nivel")})" }
            }
            val inv = ClubDialogs.field(this, col, "O nombre del invitado")
            val precio = t.optDouble("precio_pareja", 0.0)
            val pl = TextView(this); pl.text = "Pago: ${Fmt.euros(precio)} por pareja"; pl.textSize = 14f; pl.setPadding(0, dp(10), 0, 0); col.addView(pl)
            val pagos = listOf("monedero", "tarjeta", "recepcion")
            val pago = ClubDialogs.radios(this, col, listOf("Con mi saldo (${Fmt.euros(saldo)})", "Con tarjeta (pago de prueba)", "En recepción"), if (saldo >= precio) 0 else 2)
            AlertDialog.Builder(this).setTitle("Inscribirme · ${t.optString("nombre")}").setView(ClubDialogs.scroll(this, col))
                .setPositiveButton("Inscribirme") { _, _ ->
                    val c = comp
                    if (c == null && inv.text.toString().isBlank()) { Ui.toast(this, "Elige a tu pareja o escribe el invitado"); return@setPositiveButton }
                    val p = JSONObject().put("p_categoria", cs[ClubDialogs.index(cat)].getString("id"))
                        .put("p_companero", c?.getString("id") ?: JSONObject.NULL)
                        .put("p_invitado", if (c == null) inv.text.toString().trim() else JSONObject.NULL)
                        .put("p_pago", pagos[ClubDialogs.index(pago)])
                    bg({ ClubApi.rpc("inscribir_torneo", p) }) { Ui.toast(this, "¡Inscritos! Suerte en el torneo"); show() }
                }
                .setNegativeButton("Cancelar", null).show()
        }
    }

    // ================================================================== NOTICIAS

    private fun noticias() {
        loading("Noticias")
        bg({ objs(ClubApi.list("noticias?select=*&publicada=eq.true&order=creado.desc&limit=50")).sortedByDescending { it.optBoolean("destacada") } },
            failScreen("Noticias")) { list ->
            screen {
                title("Noticias del club")
                if (list.isEmpty()) label("No hay noticias.")
                for (n in list) card {
                    if (n.optBoolean("destacada")) text("⭐ DESTACADA", 12f, Ui.LIME, bold = true)
                    text(n.optString("titulo"), if (n.optBoolean("destacada")) 21f else 17f, if (n.optBoolean("destacada")) Ui.LIME else Ui.WHITE, bold = true)
                    text(Fmt.full(Fmt.parse(n.getString("creado"))), 12f, Ui.GREY)
                    text(n.optString("texto"), 15f)
                    if (!n.isNull("torneo_id")) row { chip("Ver el torneo e inscribirme", primary = true) { section = TORNEOS; show() } }
                }
                button("Ver promociones del club", primary = true) { section = PROMOS; show() }
            }
        }
    }

    // ================================================================== PROMOCIONES

    private fun promos() {
        loading("Promociones")
        bg({ objs(ClubApi.list("promociones?select=titulo,texto,codigo,desde,hasta&activa=eq.true&order=creado.desc")) },
            failScreen("Promociones")) { list ->
            val today = LocalDate.now(Fmt.zone)
            val valid = list.filter { p ->
                (p.isNull("desde") || !LocalDate.parse(p.getString("desde")).isAfter(today)) &&
                    (p.isNull("hasta") || !LocalDate.parse(p.getString("hasta")).isBefore(today))
            }
            screen {
                title("Promociones")
                if (valid.isEmpty()) label("Ahora mismo no hay promociones.")
                for (p in valid) card {
                    text(p.optString("titulo"), 17f, Ui.LIME, bold = true)
                    text(p.optString("texto"), 15f)
                    if (!p.isNull("hasta")) text("Hasta el ${p.getString("hasta")}", 12f, Ui.GREY)
                    val code = if (p.isNull("codigo")) "" else p.optString("codigo")
                    if (code.isNotBlank()) row {
                        chip("Código: $code (copiar)", primary = true) {
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Código", code))
                            Ui.toast(this@ClubActivity, "Código copiado")
                        }
                    }
                }
            }
        }
    }

    // ================================================================== NIVEL

    private fun nivel() {
        loading("Mi nivel")
        bg({
            val me = loadMe()
            val hist = objs(ClubApi.list("niveles_historial?select=nivel,motivo,creado&user_id=eq.${ClubApi.q(uid)}&order=creado.desc&limit=30"))
            Pair(me, hist)
        }, failScreen("Mi nivel")) { (me, hist) ->
            screen {
                title("Mi nivel")
                card {
                    text("Nivel actual", 14f, Ui.GREY)
                    text(String.format(Fmt.ES, "%.2f", me.nivel), 40f, Ui.LIME, bold = true)
                    text(levelName(me.nivel), 15f)
                }
                label("El club revisa tu nivel según tus partidos. Las partidas abiertas se ajustan a tu nivel (± 0,25 del nivel de quien la abre).")
                title("Escala", 18f)
                for ((n, t) in listOf(1.0 to "Iniciación", 2.0 to "Iniciación avanzada", 3.0 to "Intermedio",
                    4.0 to "Intermedio alto", 5.0 to "Avanzado", 6.0 to "Competición", 7.0 to "Profesional")) {
                    text("${n.toInt()} · $t", 14f, if (me.nivel >= n && me.nivel < n + 1) Ui.LIME else Ui.GREY)
                }
                if (hist.isNotEmpty()) {
                    title("Cambios", 18f)
                    for (h in hist) text("${Fmt.full(Fmt.parse(h.getString("creado")))} · ${h.optDouble("nivel")} · ${h.optString("motivo")}", 14f)
                }
            }
        }
    }

    private fun levelName(n: Double): String = when {
        n < 2 -> "Iniciación"
        n < 3 -> "Iniciación avanzada"
        n < 4 -> "Intermedio"
        n < 5 -> "Intermedio alto"
        n < 6 -> "Avanzado"
        n < 7 -> "Competición"
        else -> "Profesional"
    }

    @Suppress("unused")
    private fun spacer(col: LinearLayout) = col.addView(View(this), LinearLayout.LayoutParams(1, dp(12)))
}
