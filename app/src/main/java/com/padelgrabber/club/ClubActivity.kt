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

    private class Club(val id: String, val nombre: String, val abre: LocalTime, val cierra: LocalTime, val duracion: Int, val horasCancelacion: Int)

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
            c.optInt("duracion_min", 90), c.optInt("horas_cancelacion", 24)
        )
        return Me(p.optString("nombre"), p.optDouble("nivel", 2.5), p.optString("rol"), club)
    }

    private fun objs(a: JSONArray): List<JSONObject> = (0 until a.length()).map { a.getJSONObject(it) }

    // ================================================================== RESERVAR

    private var selectedDay: LocalDate = LocalDate.now()

    private class ReserveData(val me: Me, val pistas: List<JSONObject>, val reservas: List<JSONObject>)

    private fun reservar(day: LocalDate) {
        selectedDay = day
        loading("Reservar pista")
        bg({
            val me = loadMe()
            val pistas = objs(ClubApi.list("pistas?select=id,nombre,tipo,cubierta&activa=eq.true&club_id=eq.${me.club.id}&order=orden,nombre"))
            val from = day.atStartOfDay(Fmt.zone).toOffsetDateTime().toString()
            val to = day.plusDays(1).atStartOfDay(Fmt.zone).toOffsetDateTime().toString()
            val res = objs(ClubApi.list(
                "reservas?select=id,pista_id,inicio,fin,tipo&estado=eq.confirmada&club_id=eq.${me.club.id}" +
                    "&inicio=lt.${ClubApi.q(to)}&fin=gt.${ClubApi.q(from)}"
            ))
            ReserveData(me, pistas, res)
        }, failScreen("Reservar pista")) { d -> drawReservar(d) }
    }

    private fun drawReservar(d: ReserveData) {
        val now = ZonedDateTime.now(Fmt.zone)
        screen {
            title("Reservar pista")
            label("${d.me.club.nombre} · turnos de ${d.me.club.duracion} min")
            // Días
            val scroll = HorizontalScrollView(context)
            val days = LinearLayout(context)
            days.orientation = LinearLayout.HORIZONTAL
            scroll.addView(days)
            addView(scroll, lp(10))
            for (i in 0 until 14) {
                val dd = LocalDate.now(Fmt.zone).plusDays(i.toLong())
                val label = if (i == 0) "Hoy" else if (i == 1) "Mañana" else Fmt.dayShort(dd.atStartOfDay(Fmt.zone))
                days.chip(label, primary = dd == selectedDay) { reservar(dd) }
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
                    var any = false
                    while (!t.plusMinutes(d.me.club.duracion.toLong()).isAfter(close)) {
                        val start = t
                        val end = t.plusMinutes(d.me.club.duracion.toLong())
                        val busy = d.reservas.any {
                            it.optString("pista_id") == p.optString("id") &&
                                Fmt.parse(it.getString("inicio")).isBefore(end) && Fmt.parse(it.getString("fin")).isAfter(start)
                        }
                        val past = start.isBefore(now)
                        if (!busy && !past) {
                            any = true
                            slots.chip(Fmt.hour(start), primary = true) { askReserve(d.me, p, start) }
                        } else {
                            val c = slots.chip(Fmt.hour(start)) {}
                            c.alpha = 0.35f
                            c.paintFlags = c.paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
                        }
                        t = end
                    }
                    if (!any) text("Sin horas libres este día", 13f, Ui.GREY)
                }
            }
            label("En verde, las horas libres. Toca una para reservarla.", 13f, Ui.GREY)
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
                "Pista entera: ${Fmt.euros(total)}  ·  por jugador: ${Fmt.euros(each)}" +
                if (price.optBoolean("socio")) "\nPrecio de socio" else ""
            info.textSize = 15f
            col.addView(info)
            val tipo = RadioGroup(this)
            radio(tipo, "Reserva privada (pago la pista entera)", 1, true)
            radio(tipo, "Partida abierta (pago mi parte y otros se apuntan)", 2)
            col.addView(tipo)
            val nivelInfo = TextView(this)
            nivelInfo.text = "En partida abierta solo se podrán apuntar jugadores de tu nivel (${me.nivel} ± 0,5)."
            nivelInfo.textSize = 13f
            col.addView(nivelInfo)
            val pago = RadioGroup(this)
            radio(pago, "Pagar con mi monedero", 11, true)
            radio(pago, "Usar una sesión de mi bono", 12)
            radio(pago, "Pagar en recepción", 13)
            col.addView(pago)
            AlertDialog.Builder(this).setTitle("Reservar").setView(col)
                .setPositiveButton("Reservar") { _, _ ->
                    val abierta = tipo.checkedRadioButtonId == 2
                    val metodo = when (pago.checkedRadioButtonId) { 12 -> "bono"; 13 -> "recepcion"; else -> "monedero" }
                    val params = JSONObject()
                        .put("p_pista", pista.getString("id"))
                        .put("p_inicio", iso)
                        .put("p_tipo", if (abierta) "abierta" else "privada")
                        .put("p_pago", metodo)
                    if (abierta) {
                        params.put("p_nivel_min", (me.nivel - 0.5).coerceAtLeast(0.0))
                        params.put("p_nivel_max", (me.nivel + 0.5).coerceAtMost(7.0))
                    }
                    bg({ ClubApi.rpc("reservar", params) }) {
                        Ui.toast(this, if (abierta) "Partida creada. ¡A esperar a los demás!" else "¡Pista reservada!")
                        reservar(selectedDay)
                    }
                }
                .setNegativeButton("Cancelar", null)
                .show()
        }
    }

    // ================================================================== PARTIDAS ABIERTAS

    private class Open(val r: JSONObject, val players: List<JSONObject>)

    private fun abiertas() {
        loading("Partidas abiertas")
        bg({
            val me = loadMe()
            val nowIso = ZonedDateTime.now(Fmt.zone).toOffsetDateTime().toString()
            val list = objs(ClubApi.list(
                "reservas?select=id,inicio,fin,precio,plazas,nivel_min,nivel_max,creada_por,pistas(nombre),reserva_jugadores(user_id)" +
                    "&tipo=eq.abierta&estado=eq.confirmada&club_id=eq.${me.club.id}&inicio=gte.${ClubApi.q(nowIso)}&order=inicio&limit=60"
            ))
            val ids = list.flatMap { r -> objs(r.optJSONArray("reserva_jugadores") ?: JSONArray()).map { it.getString("user_id") } }.toSet()
            val players = if (ids.isEmpty()) emptyMap() else objs(ClubApi.list("jugadores?select=id,nombre,nivel&id=in.(${ids.joinToString(",")})"))
                .associateBy { it.getString("id") }
            Pair(me, list.map { r ->
                Open(r, objs(r.optJSONArray("reserva_jugadores") ?: JSONArray()).mapNotNull { players[it.getString("user_id")] })
            })
        }, failScreen("Partidas abiertas")) { (me, list) ->
            screen {
                title("Partidas abiertas")
                label("Apúntate a una partida de tu nivel. Tu nivel: ${me.nivel}")
                if (list.isEmpty()) label("Ahora mismo no hay partidas abiertas. Crea una desde «Reservar pista».", 15f, Ui.WHITE)
                for (o in list) openCard(this, me, o)
                button("Crear una partida", primary = true) { section = RESERVAR; show() }
            }
        }
    }

    private fun openCard(col: LinearLayout, me: Me, o: Open) {
        val r = o.r
        val start = Fmt.parse(r.getString("inicio"))
        val plazas = r.optInt("plazas", 4)
        val mine = o.players.any { it.getString("id") == uid }
        val creator = r.optString("creada_por") == uid
        val each = r.optDouble("precio") / plazas
        val nmin = if (r.isNull("nivel_min")) null else r.optDouble("nivel_min")
        val nmax = if (r.isNull("nivel_max")) null else r.optDouble("nivel_max")
        col.card {
            text("${Fmt.day(start)} · ${Fmt.hour(start)}", 17f, Ui.WHITE, bold = true)
            text("${r.optJSONObject("pistas")?.optString("nombre") ?: "Pista"} · ${Fmt.euros(each)} por jugador", 14f, Ui.GREY)
            if (nmin != null || nmax != null) text("Nivel ${nmin ?: 0.0} – ${nmax ?: 7.0}", 14f, Ui.GREY)
            text("Jugadores ${o.players.size}/$plazas", 15f, if (o.players.size >= plazas) Ui.GREY else Ui.LIME, bold = true)
            for (p in o.players) text("• ${p.optString("nombre")} (${p.optDouble("nivel")})", 14f)
            row {
                when {
                    creator -> chip("Cancelar partida") { cancel(r.getString("id")) }
                    mine -> chip("Salirme") { leave(r.getString("id")) }
                    o.players.size < plazas -> chip("Apuntarme", primary = true) { join(r.getString("id"), each) }
                    else -> text("Completa", 14f, Ui.GREY)
                }
            }
        }
    }

    private fun join(id: String, each: Double) {
        val pago = RadioGroup(this)
        pago.setPadding(dp(20), dp(8), dp(20), 0)
        radio(pago, "Pagar con mi monedero (${Fmt.euros(each)})", 11, true)
        radio(pago, "Usar una sesión de mi bono", 12)
        radio(pago, "Pagar en recepción", 13)
        AlertDialog.Builder(this).setTitle("Apuntarme").setView(pago)
            .setPositiveButton("Apuntarme") { _, _ ->
                val metodo = when (pago.checkedRadioButtonId) { 12 -> "bono"; 13 -> "recepcion"; else -> "monedero" }
                bg({ ClubApi.rpc("unirse_partida", JSONObject().put("p_reserva", id).put("p_pago", metodo)) }) {
                    Ui.toast(this, "¡Apuntado!")
                    show()
                }
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun leave(id: String) {
        AlertDialog.Builder(this).setTitle("¿Salirte de la partida?")
            .setMessage("Si falta poco para la partida puede que no se te devuelva el dinero.")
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
        loading("Mis reservas")
        bg({
            objs(ClubApi.list(
                "reserva_jugadores?select=importe,pagado_con,reservas(id,inicio,fin,tipo,estado,precio,creada_por,pistas(nombre))" +
                    "&user_id=eq.${ClubApi.q(uid)}"
            )).mapNotNull { j -> j.optJSONObject("reservas")?.let { Pair(j, it) } }
                .filter { it.second.optString("estado") == "confirmada" }
                .sortedBy { it.second.getString("inicio") }
        }, failScreen("Mis reservas")) { list ->
            val now = ZonedDateTime.now(Fmt.zone)
            val next = list.filter { Fmt.parse(it.second.getString("fin")).isAfter(now) }
            val past = list.filter { !Fmt.parse(it.second.getString("fin")).isAfter(now) }.reversed().take(20)
            screen {
                title("Mis reservas")
                if (next.isEmpty()) label("No tienes reservas próximas.", 15f, Ui.WHITE)
                for ((j, r) in next) bookingCard(this, j, r, upcoming = true)
                button("Reservar pista", primary = true) { section = RESERVAR; show() }
                if (past.isNotEmpty()) {
                    title("Anteriores", 18f)
                    for ((j, r) in past) bookingCard(this, j, r, upcoming = false)
                }
            }
        }
    }

    private fun bookingCard(col: LinearLayout, j: JSONObject, r: JSONObject, upcoming: Boolean) {
        val start = Fmt.parse(r.getString("inicio"))
        val creator = r.optString("creada_por") == uid
        val abierta = r.optString("tipo") == "abierta"
        col.card {
            text("${Fmt.day(start)} · ${Fmt.hour(start)}", 16f, if (upcoming) Ui.WHITE else Ui.GREY, bold = true)
            val pago = when (j.optString("pagado_con")) { "bono" -> "con bono"; "recepcion" -> "en recepción"; else -> Fmt.euros(j.optDouble("importe")) }
            text("${r.optJSONObject("pistas")?.optString("nombre") ?: "Pista"} · ${if (abierta) "partida abierta" else "reserva privada"} · $pago", 14f, Ui.GREY)
            if (upcoming) {
                row {
                    if (creator) chip("Cancelar") { cancel(r.getString("id")) }
                    else if (abierta) chip("Salirme") { leave(r.getString("id")) }
                    if (abierta) chip("Ver partida") { section = ABIERTAS; show() }
                }
            }
        }
    }

    // ================================================================== MONEDERO

    private fun monedero() {
        loading("Monedero")
        bg({
            val m = ClubApi.first("monederos?select=saldo&user_id=eq.${ClubApi.q(uid)}")
            val movs = objs(ClubApi.list("movimientos?select=importe,saldo_despues,tipo,concepto,creado&user_id=eq.${ClubApi.q(uid)}&order=creado.desc&limit=60"))
            Pair(m?.optDouble("saldo") ?: 0.0, movs)
        }, failScreen("Monedero")) { (saldo, movs) ->
            screen {
                title("Monedero")
                card {
                    text("Tu saldo", 14f, Ui.GREY)
                    text(Fmt.euros(saldo), 34f, if (saldo < 0) 0xFFFF7A6B.toInt() else Ui.LIME, bold = true)
                    text("Para recargar, paga en recepción y te lo cargan al momento.", 13f, Ui.GREY)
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
                    row { chip("Comprar con mi saldo", primary = true) { buy("comprar_bono", "p_bono", b.getString("id"), b.optString("nombre")) } }
                }
                if (catC.isNotEmpty()) title("Hacerte socio", 18f)
                for (c in catC) card {
                    text("${c.optString("nombre")} · ${Fmt.euros(c.optDouble("importe"))}", 16f, Ui.WHITE, bold = true)
                    text("${c.optInt("meses")} ${if (c.optInt("meses") == 1) "mes" else "meses"}", 14f, Ui.GREY)
                    row { chip("Pagar con mi saldo", primary = true) { buy("pagar_cuota", "p_cuota", c.getString("id"), c.optString("nombre")) } }
                }
                label("También puedes pagarlos en recepción.", 13f, Ui.GREY)
            }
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
            Pair(msgs, read)
        }, failScreen("Mensajes")) { (msgs, read) ->
            screen {
                title("Mensajes")
                button("Escribir al club", primary = true) { compose() }
                if (msgs.isEmpty()) label("No tienes mensajes.")
                for (m in msgs) {
                    val mineOut = m.optString("de") == uid
                    val unread = !mineOut && m.getString("id") !in read
                    val cardView = card {
                        val who = when {
                            mineOut -> "Tú → club"
                            m.optBoolean("a_todos") -> "Club · a todos"
                            else -> m.optString("de_nombre").ifBlank { "Club" }
                        }
                        text((if (unread) "● " else "") + m.optString("asunto").ifBlank { "(sin asunto)" }, 16f,
                            if (unread) Ui.LIME else Ui.WHITE, bold = true)
                        text("$who · ${Fmt.full(Fmt.parse(m.getString("creado")))}", 12f, Ui.GREY)
                        text(m.optString("texto").let { if (it.length > 120) it.take(120) + "…" else it }, 14f)
                    }
                    cardView.setOnClickListener { openMessage(m, unread) }
                }
            }
        }
    }

    private fun openMessage(m: JSONObject, unread: Boolean) {
        AlertDialog.Builder(this)
            .setTitle(m.optString("asunto").ifBlank { "Mensaje" })
            .setMessage(m.optString("texto"))
            .setPositiveButton("Cerrar", null)
            .setNeutralButton("Responder") { _, _ -> compose("Re: " + m.optString("asunto")) }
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

    // ================================================================== NOTICIAS

    private fun noticias() {
        loading("Noticias")
        bg({ objs(ClubApi.list("noticias?select=titulo,texto,imagen_url,creado&publicada=eq.true&order=creado.desc&limit=50")) },
            failScreen("Noticias")) { list ->
            screen {
                title("Noticias del club")
                if (list.isEmpty()) label("No hay noticias.")
                for (n in list) card {
                    text(n.optString("titulo"), 17f, Ui.WHITE, bold = true)
                    text(Fmt.full(Fmt.parse(n.getString("creado"))), 12f, Ui.GREY)
                    text(n.optString("texto"), 15f)
                }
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
                label("El club revisa tu nivel según tus partidos. Las partidas abiertas se ajustan a tu nivel (± 0,5).")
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
