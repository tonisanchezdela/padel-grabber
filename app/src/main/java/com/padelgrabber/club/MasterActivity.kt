package com.padelgrabber.club

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import com.padelgrabber.util.Prefs
import com.padelgrabber.util.Ui
import com.padelgrabber.util.button
import com.padelgrabber.util.dp
import com.padelgrabber.util.input
import com.padelgrabber.util.label
import com.padelgrabber.util.lp
import com.padelgrabber.util.screen
import com.padelgrabber.util.title
import com.padelgrabber.util.toggle
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * MASTER: gestión completa del club, solo para cuentas de gestor (admin o recepción).
 * Clientes, planificación de partidas, economía, mensajería, multimedia y club.
 */
class MasterActivity : ComponentActivity() {

    companion object {
        const val EXTRA_SECTION = "section"
        const val EXTRA_ID = "id"
        const val EXTRA_DAY = "day"

        const val HOME = "home"
        const val CLIENTES = "clientes"
        const val CLIENTE = "cliente"
        const val AGENDA = "agenda"
        const val RESERVA = "reserva"
        const val ECONOMIA = "economia"
        const val MENSAJES = "mensajes"
        const val MULTIMEDIA = "multimedia"
        const val CLUB = "club"
        const val CATALOGO = "catalogo"
        const val NOTICIAS = "noticias"
        const val PAGOS = "pagos"

        fun open(ctx: Context, section: String = HOME, id: String? = null) {
            val i = Intent(ctx, MasterActivity::class.java).putExtra(EXTRA_SECTION, section)
            if (id != null) i.putExtra(EXTRA_ID, id)
            ctx.startActivity(i)
        }
    }

    private var section = HOME
    private var itemId: String? = null
    private val objs = ClubData::objs
    private fun q(s: String) = ClubApi.q(s)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ClubApi.init(this)
        section = intent.getStringExtra(EXTRA_SECTION) ?: HOME
        itemId = intent.getStringExtra(EXTRA_ID)
        intent.getStringExtra(EXTRA_DAY)?.let { agendaDay = LocalDate.parse(it) }
    }

    override fun onResume() {
        super.onResume()
        if (!ClubApi.isStaff) {
            screen {
                title("MASTER")
                label("Esta parte es solo para la gestión del club. Entra con tu cuenta de gestor.", 16f, Ui.WHITE)
                button("Entrar", primary = true) { ClubActivity.open(this@MasterActivity, ClubActivity.LOGIN) }
            }
            return
        }
        show()
    }

    private fun show() {
        when (section) {
            CLIENTES -> clientes()
            CLIENTE -> cliente(itemId ?: return finish())
            AGENDA -> agenda()
            RESERVA -> reserva(itemId ?: return finish())
            ECONOMIA -> economia()
            MENSAJES -> mensajes()
            MULTIMEDIA -> multimedia()
            CLUB -> clubDatos()
            CATALOGO -> catalogo()
            NOTICIAS -> noticias()
            PAGOS -> pagos()
            else -> home()
        }
    }

    private fun loading(t: String) = screen { title(t); label("Cargando…", 15f, Ui.LIME) }

    private fun failScreen(t: String): (String) -> Unit = { msg ->
        screen {
            title(t)
            label(msg, 16f, 0xFFFFB4A8.toInt())
            button("Reintentar", primary = true) { show() }
        }
    }

    private fun go(s: String, id: String? = null) = open(this, s, id)

    // ================================================================== INICIO MASTER

    private fun home() {
        screen {
            title("MASTER")
            label("Gestión del club · ${if (ClubApi.role == "admin") "administración" else "recepción"}")
            val head = card { text("Cargando el día…", 15f, Ui.LIME) }
            bg({
                val today = LocalDate.now(Fmt.zone).toString()
                JSONObject(ClubApi.rpc("resumen_economico", JSONObject().put("p_desde", today).put("p_hasta", today)))
            }, { m -> head.removeAllViews(); head.text(m, 14f, 0xFFFFB4A8.toInt()) }) { r ->
                head.removeAllViews()
                head.text("Hoy", 14f, Ui.GREY)
                head.text("${r.optInt("reservas")} reservas · ${r.optInt("plazas")} jugadores", 18f, Ui.WHITE, bold = true)
                head.text("Cobrado en recepción: ${Fmt.euros(r.optDouble("cobrado_recepcion"))}", 15f, Ui.LIME)
                if (r.optInt("en_negativo") > 0) {
                    head.text("${r.optInt("en_negativo")} clientes en negativo (${Fmt.euros(r.optDouble("deuda"))})", 14f, 0xFFFF7A6B.toInt())
                }
            }
            tiles(listOf(
                Triple("Planificación", "Pistas y partidas del día: crear, mover, editar", { go(AGENDA) }),
                Triple("Clientes", "Base de datos, fichas, saldos, niveles e histórico", { go(CLIENTES) }),
                Triple("Economía", "Caja, resumen del mes y deudas", { go(ECONOMIA) }),
                Triple("Pagos", "Cobros con tarjeta (de ejemplo, aún sin pasarela)", { go(PAGOS) }),
                Triple("Mensajería", "Mensajes a uno o a todos", { go(MENSAJES) }),
                Triple("Multimedia", "Vídeos de los partidos del club", { go(MULTIMEDIA) }),
                Triple("Noticias y promociones", "Lo que ven los jugadores", { go(NOTICIAS) }),
                Triple("Pistas y precios", "Pistas, tarifas, bonos y cuotas", { go(CATALOGO) }),
                Triple("Datos del club", "Horario, turnos y normas", { go(CLUB) })
            ))
            button("Abrir también el panel web (ordenador)") {
                val url = Prefs(this@MasterActivity).webUrl.trimEnd('/') + "/admin/"
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) {}
            }
        }
    }

    // ================================================================== CLIENTES

    private class Client(val p: JSONObject, val saldo: Double, val socioHasta: String?)

    private fun loadClients(clubId: String): List<Client> {
        val profiles = objs(ClubApi.list("profiles?select=*&club_id=eq.$clubId&order=nombre"))
        val wallets = objs(ClubApi.list("monederos?select=user_id,saldo&club_id=eq.$clubId")).associate { it.getString("user_id") to it.optDouble("saldo") }
        val today = LocalDate.now(Fmt.zone).toString()
        val socios = objs(ClubApi.list("cuotas_usuario?select=user_id,hasta&club_id=eq.$clubId&hasta=gte.$today"))
            .groupBy { it.getString("user_id") }.mapValues { e -> e.value.maxOf { it.getString("hasta") } }
        return profiles.map { Client(it, wallets[it.getString("id")] ?: 0.0, socios[it.getString("id")]) }
    }

    private fun clientes() {
        loading("Clientes")
        bg({ loadClients(ClubData.club().id) }, failScreen("Clientes")) { list ->
            screen {
                title("Clientes")
                label("${list.size} clientes · ${list.count { it.socioHasta != null }} socios · saldo total ${Fmt.euros(list.sumOf { it.saldo })}")
                val search = input("Buscar por nombre, correo, teléfono o DNI")
                val box = LinearLayout(context)
                box.orientation = LinearLayout.VERTICAL
                addView(box)
                fun draw() {
                    box.removeAllViews()
                    val f = search.text.toString().trim().lowercase()
                    list.filter { c ->
                        f.isEmpty() || listOf("nombre", "email", "telefono", "dni").any { c.p.optString(it).lowercase().contains(f) }
                    }.take(200).forEach { c ->
                        val v = box.card {
                            row {
                                text(c.p.optString("nombre"), 16f, Ui.WHITE, bold = true)
                                if (c.p.optString("rol") != "jugador") text("  ${c.p.optString("rol").uppercase()}", 12f, Ui.LIME, bold = true)
                            }
                            val contact = listOf(c.p.optString("email"), c.p.optString("telefono")).filter { it.isNotBlank() && it != "null" }.joinToString(" · ")
                            if (contact.isNotBlank()) text(contact, 13f, Ui.GREY)
                            text("Nivel ${c.p.optDouble("nivel")} · saldo ${Fmt.euros(c.saldo)}" + (c.socioHasta?.let { " · socio hasta $it" } ?: ""),
                                14f, if (c.saldo < 0) 0xFFFF7A6B.toInt() else Ui.LIME)
                        }
                        v.setOnClickListener { go(CLIENTE, c.p.getString("id")) }
                    }
                }
                search.addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun afterTextChanged(s: Editable?) { draw() }
                })
                draw()
            }
        }
    }

    private class ClientFile(
        val p: JSONObject, val saldo: Double, val movs: List<JSONObject>, val bonos: List<JSONObject>,
        val cuotas: List<JSONObject>, val niveles: List<JSONObject>, val notas: String,
        val partidas: List<JSONObject>, val catBonos: List<JSONObject>, val catCuotas: List<JSONObject>
    )

    private fun cliente(id: String) {
        loading("Cliente")
        bg({
            val u = q(id)
            val p = ClubApi.first("profiles?select=*&id=eq.$u") ?: throw ClubError("Cliente no encontrado")
            val saldo = ClubApi.first("monederos?select=saldo&user_id=eq.$u")?.optDouble("saldo") ?: 0.0
            val ids = objs(ClubApi.list("reserva_jugadores?select=reserva_id&user_id=eq.$u")).map { it.getString("reserva_id") }.toSet()
            val partidas = if (ids.isEmpty()) emptyList() else objs(ClubApi.list(
                "reservas?select=id,inicio,tipo,estado,precio,pistas(nombre)&id=in.(${ids.joinToString(",")})&order=inicio.desc&limit=60"))
            ClientFile(
                p, saldo,
                objs(ClubApi.list("movimientos?select=*&user_id=eq.$u&order=creado.desc&limit=40")),
                objs(ClubApi.list("bonos_usuario?select=*&user_id=eq.$u&order=caduca.desc")),
                objs(ClubApi.list("cuotas_usuario?select=*&user_id=eq.$u&order=hasta.desc&limit=12")),
                objs(ClubApi.list("niveles_historial?select=*&user_id=eq.$u&order=creado.desc&limit=20")),
                ClubApi.first("notas_clientes?select=notas&user_id=eq.$u")?.optString("notas") ?: "",
                partidas,
                objs(ClubApi.list("bonos?select=*&activo=eq.true&club_id=eq.${p.optString("club_id")}&order=precio")),
                objs(ClubApi.list("cuotas?select=*&activo=eq.true&club_id=eq.${p.optString("club_id")}&order=meses"))
            )
        }, failScreen("Cliente")) { f -> drawClient(id, f) }
    }

    private fun drawClient(id: String, f: ClientFile) {
        val p = f.p
        screen {
            title(p.optString("nombre"))
            text("${p.optString("email")} · ${p.optString("rol")}", 14f, Ui.GREY)

            // ---- Datos personales
            title("Datos personales", 18f)
            fun v(k: String) = p.optString(k).let { if (it == "null") "" else it }
            val nombre = input("Nombre y apellidos", v("nombre"))
            val tel = input("Teléfono", v("telefono"), numeric = true)
            val dni = input("DNI / NIE", v("dni"))
            val dir = input("Dirección", v("direccion"))
            val nac = input("Fecha de nacimiento (AAAA-MM-DD)", v("fecha_nacimiento"))
            label("Notas internas del club (el cliente no las ve)")
            val notas = input("Notas", f.notas)
            notas.setSingleLine(false)
            notas.minLines = 2
            button("Guardar datos", primary = true) {
                val d = JSONObject().put("nombre", nombre.text.toString()).put("telefono", tel.text.toString())
                    .put("dni", dni.text.toString()).put("direccion", dir.text.toString())
                    .put("fecha_nacimiento", nac.text.toString()).put("notas", notas.text.toString())
                bg({ ClubApi.rpc("editar_cliente", JSONObject().put("p_user", id).put("p_datos", d)) }) {
                    Ui.toast(this@MasterActivity, "Datos guardados")
                }
            }

            // ---- Economía
            title("Economía", 18f)
            card {
                text("Saldo", 13f, Ui.GREY)
                text(Fmt.euros(f.saldo), 30f, if (f.saldo < 0) 0xFFFF7A6B.toInt() else Ui.LIME, bold = true)
                val active = f.bonos.filter { it.optInt("restantes") > 0 }
                if (active.isNotEmpty()) text("Bonos: " + active.joinToString(" · ") { "${it.optString("nombre")} (${it.optInt("restantes")}/${it.optInt("sesiones")})" }, 14f)
                val cuota = f.cuotas.firstOrNull()
                text(if (cuota != null) "Cuota ${cuota.optString("nombre")} hasta ${cuota.optString("hasta")}" else "Sin cuota de socio", 14f, Ui.GREY)
                row {
                    chip("Recargar / ajustar", primary = true) { recharge(id) }
                    chip("Vender bono") { sell(id, f.catBonos, "comprar_bono", "p_bono", "precio") }
                    chip("Cobrar cuota") { sell(id, f.catCuotas, "pagar_cuota", "p_cuota", "importe") }
                }
            }
            if (f.movs.isNotEmpty()) {
                label("Movimientos")
                for (m in f.movs) {
                    val imp = m.optDouble("importe")
                    text("${Fmt.full(Fmt.parse(m.getString("creado")))} · ${m.optString("concepto")} · ${(if (imp > 0) "+" else "") + Fmt.euros(imp)}",
                        13f, if (imp >= 0) Ui.LIME else Ui.WHITE)
                }
            }

            // ---- Nivel
            title("Nivel", 18f)
            card {
                text(String.format(Fmt.ES, "%.2f", p.optDouble("nivel")), 28f, Ui.LIME, bold = true)
                row { chip("Cambiar nivel", primary = true) { changeLevel(id, p.optDouble("nivel")) } }
                for (h in f.niveles) text("${Fmt.full(Fmt.parse(h.getString("creado")))} · ${h.optDouble("nivel")} · ${h.optString("motivo")}", 13f, Ui.GREY)
            }

            // ---- Partidas
            title("Histórico de partidas", 18f)
            if (f.partidas.isEmpty()) label("Todavía no ha jugado.")
            for (r in f.partidas) {
                val st = Fmt.parse(r.getString("inicio"))
                val c = text("${Fmt.full(st)} · ${r.optJSONObject("pistas")?.optString("nombre") ?: ""} · ${r.optString("tipo")}" +
                    if (r.optString("estado") == "cancelada") " · cancelada" else "", 14f,
                    if (st.isAfter(ZonedDateTime.now(Fmt.zone))) Ui.WHITE else Ui.GREY)
                c.setOnClickListener { go(RESERVA, r.getString("id")) }
            }

            // ---- Otros
            title("Más", 18f)
            button("Enviarle un mensaje") { ClubDialogs.compose(this@MasterActivity, id, p.optString("nombre"), false) {} }
            if (ClubApi.role == "admin") button("Cambiar su rol (ahora: ${p.optString("rol")})") { changeRole(id, p.optString("rol")) }
        }
    }

    private fun recharge(id: String) {
        val col = ClubDialogs.column(this)
        val imp = ClubDialogs.field(this, col, "Importe (negativo para descontar)", "",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED)
        val con = ClubDialogs.field(this, col, "Concepto (opcional)")
        AlertDialog.Builder(this).setTitle("Saldo").setView(col)
            .setPositiveButton("Aplicar") { _, _ ->
                val v = imp.text.toString().replace(',', '.').toDoubleOrNull() ?: return@setPositiveButton
                bg({ ClubApi.rpc("recargar", JSONObject().put("p_user", id).put("p_importe", v).put("p_concepto", con.text.toString())) }) {
                    Ui.toast(this, "Saldo actualizado")
                    show()
                }
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun sell(id: String, catalog: List<JSONObject>, fn: String, param: String, priceKey: String) {
        if (catalog.isEmpty()) { Ui.toast(this, "No hay nada a la venta. Añádelo en Pistas y precios."); return }
        val col = ClubDialogs.column(this)
        val g = ClubDialogs.radios(this, col, catalog.map { "${it.optString("nombre")} · ${Fmt.euros(it.optDouble(priceKey))}" })
        val pago = ClubDialogs.radios(this, col, listOf("Pagado en recepción", "Descontar de su monedero"))
        AlertDialog.Builder(this).setTitle("Cobrar").setView(ClubDialogs.scroll(this, col))
            .setPositiveButton("Cobrar") { _, _ ->
                val item = catalog[ClubDialogs.index(g)]
                val metodo = if (ClubDialogs.index(pago) == 0) "recepcion" else "monedero"
                bg({ ClubApi.rpc(fn, JSONObject().put(param, item.getString("id")).put("p_user", id).put("p_pago", metodo)) }) {
                    Ui.toast(this, "Hecho")
                    show()
                }
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun changeLevel(id: String, current: Double) {
        val col = ClubDialogs.column(this)
        val n = ClubDialogs.field(this, col, "Nivel (0 a 7)", current.toString(), InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val m = ClubDialogs.field(this, col, "Motivo (opcional)")
        AlertDialog.Builder(this).setTitle("Nivel").setView(col)
            .setPositiveButton("Guardar") { _, _ ->
                val v = n.text.toString().replace(',', '.').toDoubleOrNull()?.coerceIn(0.0, 7.0) ?: return@setPositiveButton
                bg({ ClubApi.rpc("cambiar_nivel", JSONObject().put("p_user", id).put("p_nivel", v).put("p_motivo", m.text.toString())) }) {
                    Ui.toast(this, "Nivel guardado")
                    show()
                }
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun changeRole(id: String, current: String) {
        val roles = listOf("jugador", "recepcion", "admin")
        val col = ClubDialogs.column(this)
        val g = ClubDialogs.radios(this, col, listOf("Jugador", "Recepción (gestión sin ajustes del club)", "Administración (todo)"), roles.indexOf(current).coerceAtLeast(0))
        AlertDialog.Builder(this).setTitle("Rol").setView(col)
            .setPositiveButton("Guardar") { _, _ ->
                bg({ ClubApi.rpc("cambiar_rol", JSONObject().put("p_user", id).put("p_rol", roles[ClubDialogs.index(g)])) }) {
                    Ui.toast(this, "Rol cambiado")
                    show()
                }
            }.setNegativeButton("Cancelar", null).show()
    }

    // ================================================================== PLANIFICACIÓN

    private var agendaDay: LocalDate = LocalDate.now()

    private class Agenda(val club: ClubInfo, val pistas: List<JSONObject>, val res: List<JSONObject>, val names: Map<String, String>)

    private fun agenda() {
        loading("Planificación")
        val day = agendaDay
        bg({
            val c = ClubData.club()
            val from = day.atStartOfDay(Fmt.zone).toOffsetDateTime().toString()
            val to = day.plusDays(1).atStartOfDay(Fmt.zone).toOffsetDateTime().toString()
            val res = objs(ClubApi.list("reservas?select=id,pista_id,inicio,fin,tipo,plazas,creada_por,notas,reserva_jugadores(id)" +
                "&estado=eq.confirmada&club_id=eq.${c.id}&inicio=lt.${q(to)}&fin=gt.${q(from)}"))
            val ids = res.mapNotNull { it.optString("creada_por").takeIf { s -> s.isNotBlank() && s != "null" } }.toSet()
            val names = if (ids.isEmpty()) emptyMap() else objs(ClubApi.list("jugadores?select=id,nombre&id=in.(${ids.joinToString(",")})"))
                .associate { it.getString("id") to it.optString("nombre") }
            Agenda(c, ClubData.pistas(c.id), res, names)
        }, failScreen("Planificación")) { a ->
            screen {
                title("Planificación")
                val sc = HorizontalScrollView(context)
                val days = LinearLayout(context)
                days.orientation = LinearLayout.HORIZONTAL
                sc.addView(days)
                addView(sc, lp(6))
                for (i in -3..13) {
                    val d = LocalDate.now(Fmt.zone).plusDays(i.toLong())
                    val name = when (i) { 0 -> "Hoy"; 1 -> "Mañana"; -1 -> "Ayer"; else -> Fmt.dayShort(d.atStartOfDay(Fmt.zone)) }
                    days.chip(name, primary = d == agendaDay) { agendaDay = d; agenda() }
                }
                title(Fmt.day(agendaDay.atStartOfDay(Fmt.zone)), 18f)
                label("${a.res.count { it.optString("tipo") != "bloqueo" }} reservas · ${a.res.sumOf { it.optJSONArray("reserva_jugadores")?.length() ?: 0 }} jugadores")
                val slots = ClubData.slots(a.club, agendaDay)
                for (p in a.pistas) card {
                    text(p.optString("nombre"), 17f, Ui.WHITE, bold = true)
                    for (s in slots) {
                        val e = s.plusMinutes(a.club.duracion.toLong())
                        val b = a.res.firstOrNull {
                            it.optString("pista_id") == p.optString("id") &&
                                Fmt.parse(it.getString("inicio")).isBefore(e) && Fmt.parse(it.getString("fin")).isAfter(s)
                        }
                        row {
                            text(Fmt.hour(s), 15f, Ui.GREY, bold = true)
                            if (b == null) {
                                chip("Libre · crear", primary = true) { newBooking(p, s) }
                            } else {
                                val n = b.optJSONArray("reserva_jugadores")?.length() ?: 0
                                val who = if (b.optString("tipo") == "bloqueo") (b.optString("notas").takeIf { it.isNotBlank() && it != "null" } ?: "Bloqueo")
                                else a.names[b.optString("creada_por")] ?: "Reserva"
                                val tipo = when (b.optString("tipo")) { "abierta" -> "abierta"; "bloqueo" -> "club"; else -> "privada" }
                                val c = chip("$who · $tipo" + if (b.optString("tipo") != "bloqueo") " · $n/${b.optInt("plazas", 4)}" else "") { go(RESERVA, b.getString("id")) }
                                c.background = Ui.rounded(when (b.optString("tipo")) { "abierta" -> 0xFF8957E5.toInt(); "bloqueo" -> 0xFF6E7681.toInt(); else -> 0xFF1F6FEB.toInt() }, dp(10).toFloat())
                            }
                        }
                    }
                }
            }
        }
    }

    private fun newBooking(pista: JSONObject, start: ZonedDateTime) {
        bg({ loadClients(ClubData.club().id).map { it.p } }) { players ->
            val col = ClubDialogs.column(this)
            val info = android.widget.TextView(this)
            info.text = "${pista.optString("nombre")} · ${Fmt.day(start)} ${Fmt.hour(start)}"
            col.addView(info)
            val tipo = ClubDialogs.radios(this, col, listOf("Reserva privada", "Partida abierta", "Bloqueo del club (clases, torneo…)"))
            var chosen: JSONObject? = null
            val who = android.widget.Button(this)
            who.isAllCaps = false
            who.text = "Elegir cliente…"
            who.setOnClickListener {
                ClubDialogs.pickPlayer(this, "Cliente", players) { p -> chosen = p; who.text = "Cliente: ${p.optString("nombre")}" }
            }
            col.addView(who)
            val pago = ClubDialogs.radios(this, col, listOf("Paga en recepción", "Con su monedero", "Con su bono (partida abierta)"))
            val plazas = ClubDialogs.radios(this, col, listOf("1 plaza", "2", "3", "4"), 0, horizontal = true)
            val inv = ClubDialogs.field(this, col, "Acompañantes (nombres separados por comas)")
            val notas = ClubDialogs.field(this, col, "Notas")
            AlertDialog.Builder(this).setTitle("Nueva reserva").setView(ClubDialogs.scroll(this, col))
                .setPositiveButton("Crear") { _, _ ->
                    val t = listOf("privada", "abierta", "bloqueo")[ClubDialogs.index(tipo)]
                    val params = JSONObject().put("p_pista", pista.getString("id"))
                        .put("p_inicio", start.toOffsetDateTime().toString()).put("p_tipo", t)
                        .put("p_notas", notas.text.toString())
                    if (t != "bloqueo") {
                        val c = chosen ?: run { Ui.toast(this, "Elige un cliente"); return@setPositiveButton }
                        params.put("p_para", c.getString("id"))
                            .put("p_pago", listOf("recepcion", "monedero", "bono")[ClubDialogs.index(pago)])
                            .put("p_plazas", ClubDialogs.index(plazas) + 1)
                        val names = org.json.JSONArray()
                        inv.text.toString().split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { names.put(it) }
                        params.put("p_invitados", names)
                    }
                    bg({ ClubApi.rpc("reservar", params) }) {
                        Ui.toast(this, "Reserva creada")
                        agenda()
                    }
                }.setNegativeButton("Cancelar", null).show()
        }
    }

    // ================================================================== RESERVA (edición)

    private fun reserva(id: String) {
        loading("Reserva")
        bg({
            val r = ClubApi.first("reservas?select=*,pistas(nombre),reserva_jugadores(id,user_id,invitado,importe,pagado_con)&id=eq.${q(id)}")
                ?: throw ClubError("Reserva no encontrada")
            val clients = loadClients(r.optString("club_id")).map { it.p }
            Pair(r, clients)
        }, failScreen("Reserva")) { (r, clients) ->
            val names = clients.associate { it.getString("id") to it.optString("nombre") }
            val st = Fmt.parse(r.getString("inicio"))
            val seats = ClubData.objs(r.optJSONArray("reserva_jugadores") ?: org.json.JSONArray())
            val plazas = r.optInt("plazas", 4)
            val activa = r.optString("estado") == "confirmada"
            screen {
                title("Reserva")
                card {
                    text("${Fmt.day(st)} · ${Fmt.hour(st)}", 18f, Ui.WHITE, bold = true)
                    text("${r.optJSONObject("pistas")?.optString("nombre") ?: ""} · ${r.optString("tipo")} · pista ${Fmt.euros(r.optDouble("precio"))}" +
                        if (!activa) " · CANCELADA" else "", 14f, Ui.GREY)
                    val creator = names[r.optString("creada_por")]
                    if (creator != null) text("Abre: $creator" + (if (!r.isNull("nivel_creador")) " · nivel ${r.optDouble("nivel_creador")}" else ""), 15f)
                    if (!r.isNull("nivel_min")) text("Niveles ${r.optDouble("nivel_min")} – ${r.optDouble("nivel_max")}", 14f, Ui.LIME)
                    if (!r.isNull("notas") && r.optString("notas").isNotBlank()) text("Notas: ${r.optString("notas")}", 14f, Ui.GREY)
                }
                if (r.optString("tipo") != "bloqueo") {
                    title("Plazas ${seats.size}/$plazas", 18f)
                    for ((i, s) in seats.withIndex()) {
                        val owner = names[s.optString("user_id")] ?: "Jugador"
                        val inv = if (s.isNull("invitado")) null else s.optString("invitado")
                        val pay = when (s.optString("pagado_con")) { "monedero" -> Fmt.euros(s.optDouble("importe")); "incluido" -> "incluido"; else -> s.optString("pagado_con") }
                        row {
                            text("${i + 1}. " + (inv?.let { "$it (de $owner)" } ?: owner) + " · $pay", 15f)
                            if (activa) chip("Quitar") {
                                bg({ ClubApi.rpc("quitar_plaza", JSONObject().put("p_plaza", s.optLong("id"))) }) { Ui.toast(this@MasterActivity, "Plaza quitada"); show() }
                            }
                        }
                    }
                    for (i in seats.size until plazas) text("${i + 1}. ○ Libre", 15f, Ui.GREY)
                    if (activa && seats.size < plazas) row {
                        chip("Apuntar cliente", primary = true) {
                            ClubDialogs.pickPlayer(this@MasterActivity, "Apuntar", clients) { p -> addSeat(id, p.getString("id"), null) }
                        }
                        chip("Añadir acompañante") {
                            ClubDialogs.pickPlayer(this@MasterActivity, "¿De quién es el acompañante?", clients) { p ->
                                val col = ClubDialogs.column(this@MasterActivity)
                                val n = ClubDialogs.field(this@MasterActivity, col, "Nombre del acompañante")
                                AlertDialog.Builder(this@MasterActivity).setTitle("Acompañante").setView(col)
                                    .setPositiveButton("Añadir") { _, _ -> addSeat(id, p.getString("id"), n.text.toString().ifBlank { "Acompañante" }) }
                                    .setNegativeButton("Cancelar", null).show()
                            }
                        }
                    }
                }
                if (activa) {
                    title("Cambios", 18f)
                    button("Mover a otro día, pista u hora") { ClubDialogs.moveBooking(this@MasterActivity, r) { show() } }
                    button("Editar tipo, niveles o notas") { editBooking(r) }
                    button("Cancelar la reserva (devuelve el dinero)") {
                        AlertDialog.Builder(this@MasterActivity).setTitle("¿Cancelar la reserva?")
                            .setPositiveButton("Cancelar reserva") { _, _ ->
                                bg({ ClubApi.rpc("cancelar_reserva", JSONObject().put("p_reserva", id)).trim('"') }) { m -> Ui.toast(this@MasterActivity, m); show() }
                            }.setNegativeButton("No", null).show()
                    }
                }
            }
        }
    }

    private fun addSeat(reserva: String, user: String, invitado: String?) {
        val col = ClubDialogs.column(this)
        val pago = ClubDialogs.radios(this, col, listOf("Paga en recepción", "Con su monedero", "Con su bono"))
        AlertDialog.Builder(this).setTitle("Pago de la plaza").setView(col)
            .setPositiveButton("Apuntar") { _, _ ->
                val p = JSONObject().put("p_reserva", reserva).put("p_user", user)
                    .put("p_pago", listOf("recepcion", "monedero", "bono")[ClubDialogs.index(pago)])
                if (invitado != null) p.put("p_invitado", invitado)
                bg({ ClubApi.rpc("apuntar_jugador", p) }) { Ui.toast(this, "Apuntado"); show() }
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun editBooking(r: JSONObject) {
        val col = ClubDialogs.column(this)
        val tipos = listOf("privada", "abierta", "bloqueo")
        val tipo = ClubDialogs.radios(this, col, listOf("Privada", "Partida abierta", "Bloqueo del club"), tipos.indexOf(r.optString("tipo")).coerceAtLeast(0))
        val nmin = ClubDialogs.field(this, col, "Nivel mínimo (partida abierta)", if (r.isNull("nivel_min")) "" else r.optDouble("nivel_min").toString(),
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val nmax = ClubDialogs.field(this, col, "Nivel máximo (partida abierta)", if (r.isNull("nivel_max")) "" else r.optDouble("nivel_max").toString(),
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val notas = ClubDialogs.field(this, col, "Notas", if (r.isNull("notas")) "" else r.optString("notas"))
        AlertDialog.Builder(this).setTitle("Editar reserva").setView(ClubDialogs.scroll(this, col))
            .setPositiveButton("Guardar") { _, _ ->
                val p = JSONObject().put("p_reserva", r.getString("id")).put("p_tipo", tipos[ClubDialogs.index(tipo)])
                    .put("p_notas", notas.text.toString())
                nmin.text.toString().replace(',', '.').toDoubleOrNull()?.let { p.put("p_nivel_min", it) }
                nmax.text.toString().replace(',', '.').toDoubleOrNull()?.let { p.put("p_nivel_max", it) }
                bg({ ClubApi.rpc("editar_reserva", p) }) { Ui.toast(this, "Reserva actualizada"); show() }
            }.setNegativeButton("Cancelar", null).show()
    }

    // ================================================================== ECONOMÍA

    private var ecoPeriod = 0

    private fun economia() {
        loading("Economía")
        val today = LocalDate.now(Fmt.zone)
        val (from, to) = when (ecoPeriod) {
            1 -> today.minusDays(6) to today
            2 -> today.withDayOfMonth(1) to today
            3 -> today.minusMonths(1).withDayOfMonth(1) to today.withDayOfMonth(1).minusDays(1)
            else -> today to today
        }
        bg({
            val c = ClubData.club()
            val r = JSONObject(ClubApi.rpc("resumen_economico", JSONObject().put("p_desde", from.toString()).put("p_hasta", to.toString())))
            val fromIso = from.atStartOfDay(Fmt.zone).toOffsetDateTime().toString()
            val toIso = to.plusDays(1).atStartOfDay(Fmt.zone).toOffsetDateTime().toString()
            val movs = objs(ClubApi.list("movimientos?select=*&club_id=eq.${c.id}&creado=gte.${q(fromIso)}&creado=lt.${q(toIso)}&order=creado.desc&limit=150"))
            val debts = objs(ClubApi.list("monederos?select=user_id,saldo&club_id=eq.${c.id}&saldo=lt.0&order=saldo"))
            val ids = (movs.map { it.getString("user_id") } + debts.map { it.getString("user_id") }).toSet()
            val names = if (ids.isEmpty()) emptyMap() else objs(ClubApi.list("jugadores?select=id,nombre&id=in.(${ids.joinToString(",")})"))
                .associate { it.getString("id") to it.optString("nombre") }
            listOf(r, movs, debts, names)
        }, failScreen("Economía")) { data ->
            val r = data[0] as JSONObject
            @Suppress("UNCHECKED_CAST") val movs = data[1] as List<JSONObject>
            @Suppress("UNCHECKED_CAST") val debts = data[2] as List<JSONObject>
            @Suppress("UNCHECKED_CAST") val names = data[3] as Map<String, String>
            screen {
                title("Economía")
                val row = LinearLayout(context)
                row.orientation = LinearLayout.HORIZONTAL
                val sc = HorizontalScrollView(context)
                sc.addView(row)
                addView(sc, lp(6))
                listOf("Hoy", "7 días", "Este mes", "Mes anterior").forEachIndexed { i, t ->
                    row.chip(t, primary = i == ecoPeriod) { ecoPeriod = i; economia() }
                }
                label("Del $from al $to")
                card {
                    text("Cobrado en recepción (recargas)", 13f, Ui.GREY)
                    text(Fmt.euros(r.optDouble("cobrado_recepcion")), 30f, Ui.LIME, bold = true)
                    text("${r.optInt("reservas")} reservas · ${r.optInt("plazas")} plazas ocupadas", 15f)
                }
                val porTipo = r.optJSONObject("por_tipo")
                if (porTipo != null && porTipo.length() > 0) card {
                    text("Movimientos de los monederos", 13f, Ui.GREY)
                    porTipo.keys().forEach { k ->
                        val v = porTipo.optDouble(k)
                        text("$k: ${Fmt.euros(v)}", 15f, if (v >= 0) Ui.LIME else Ui.WHITE)
                    }
                }
                card {
                    text("Ahora mismo", 13f, Ui.GREY)
                    text("${r.optInt("clientes")} clientes · saldo total ${Fmt.euros(r.optDouble("saldo_total"))}", 15f)
                    text("${r.optInt("en_negativo")} en negativo · deben ${Fmt.euros(r.optDouble("deuda"))}", 15f,
                        if (r.optInt("en_negativo") > 0) 0xFFFF7A6B.toInt() else Ui.GREY)
                }
                if (debts.isNotEmpty()) {
                    title("Clientes con saldo negativo", 18f)
                    for (d in debts) {
                        val t = text("${names[d.getString("user_id")] ?: "Cliente"} · ${Fmt.euros(d.optDouble("saldo"))}", 15f, 0xFFFF7A6B.toInt())
                        t.setOnClickListener { go(CLIENTE, d.getString("user_id")) }
                    }
                }
                title("Movimientos", 18f)
                if (movs.isEmpty()) label("No hay movimientos en este periodo.")
                for (m in movs) {
                    val imp = m.optDouble("importe")
                    val t = text("${Fmt.full(Fmt.parse(m.getString("creado")))} · ${names[m.getString("user_id")] ?: ""} · ${m.optString("concepto")} · " +
                        (if (imp > 0) "+" else "") + Fmt.euros(imp), 13f, if (imp >= 0) Ui.LIME else Ui.WHITE)
                    t.setOnClickListener { go(CLIENTE, m.getString("user_id")) }
                }
            }
        }
    }

    // ================================================================== PAGOS (EJEMPLO)

    private fun pagos() {
        val list = PagosDemo.ejemplos()
        screen {
            title("Pagos")
            card {
                text(PagosDemo.AVISO, 14f, 0xFFFFD60A.toInt(), bold = true)
                text("Así se verán los cobros cuando el club conecte una pasarela (tarjeta, Bizum, Google Pay). Los datos de abajo son inventados.", 13f, Ui.GREY)
            }
            val ok = list.filter { it.estado == "Aprobado" }
            card {
                text("Cobrado con tarjeta (ejemplo)", 13f, Ui.GREY)
                text(Fmt.euros(ok.sumOf { it.importe }), 30f, Ui.LIME, bold = true)
                text("${ok.size} aprobados · ${list.count { it.estado == "Pendiente" }} pendientes · " +
                    "${list.count { it.estado == "Rechazado" }} rechazados · ${list.count { it.estado == "Devuelto" }} devueltos", 14f)
            }
            button("Simular un cobro", primary = true) { PagosDemo.pagar(this@MasterActivity, "Cobro de prueba", null) }
            title("Últimos pagos (ejemplo)", 18f)
            for (p in list) card {
                row {
                    text(p.concepto, 15f, Ui.WHITE, bold = true)
                    text("  ${Fmt.euros(p.importe)}", 15f, Ui.LIME, bold = true)
                }
                text("${p.fecha} · ${p.cliente} · ${p.metodo}", 13f, Ui.GREY)
                row {
                    text(p.estado, 13f, PagosDemo.colorEstado(p.estado), bold = true)
                    if (p.estado == "Aprobado") chip("Devolver") {
                        Ui.toast(this@MasterActivity, "Ejemplo: aquí se devolverá el pago cuando haya pasarela")
                    }
                }
            }
            title("Pasarela", 18f)
            card {
                text("Sin conectar", 16f, 0xFFFF7A6B.toInt(), bold = true)
                text("Pendiente de elegir proveedor (Stripe, Redsys…). Cuando esté, los jugadores podrán recargar el monedero y pagar bonos, cuotas y pistas con tarjeta desde la app.", 13f, Ui.GREY)
            }
        }
    }

    // ================================================================== MENSAJERÍA

    private fun mensajes() {
        loading("Mensajería")
        bg({
            val c = ClubData.club()
            val msgs = objs(ClubApi.list("mensajes?select=*&club_id=eq.${c.id}&order=creado.desc&limit=150"))
            Pair(msgs, loadClients(c.id).map { it.p })
        }, failScreen("Mensajería")) { (msgs, clients) ->
            val names = clients.associate { it.getString("id") to it.optString("nombre") }
            screen {
                title("Mensajería")
                button("Mensaje a todos los clientes", primary = true) {
                    ClubDialogs.compose(this@MasterActivity, null, "todos los clientes", true) { mensajes() }
                }
                button("Mensaje a un cliente") {
                    ClubDialogs.pickPlayer(this@MasterActivity, "¿A quién?", clients) { p ->
                        ClubDialogs.compose(this@MasterActivity, p.getString("id"), p.optString("nombre"), false) { mensajes() }
                    }
                }
                title("Recibidos y enviados", 18f)
                for (m in msgs) {
                    val to = when {
                        m.optBoolean("a_todos") -> "a todos"
                        !m.isNull("para") -> "a ${names[m.optString("para")] ?: "cliente"}"
                        else -> "al club"
                    }
                    val toClub = !m.optBoolean("a_todos") && m.isNull("para")
                    val v = card {
                        text(m.optString("asunto").ifBlank { "(sin asunto)" }, 16f, if (toClub) Ui.LIME else Ui.WHITE, bold = true)
                        text("De ${m.optString("de_nombre")} $to · ${Fmt.full(Fmt.parse(m.getString("creado")))}", 12f, Ui.GREY)
                        text(m.optString("texto"), 14f)
                    }
                    v.setOnClickListener {
                        val from = m.optString("de")
                        AlertDialog.Builder(this@MasterActivity).setTitle(m.optString("asunto").ifBlank { "Mensaje" })
                            .setMessage(m.optString("texto"))
                            .setPositiveButton("Cerrar", null)
                            .setNeutralButton("Responder") { _, _ ->
                                ClubDialogs.compose(this@MasterActivity, from, m.optString("de_nombre"), false, "Re: " + m.optString("asunto")) { mensajes() }
                            }
                            .setNegativeButton("Borrar") { _, _ ->
                                bg({ ClubApi.delete("mensajes?id=eq.${m.getString("id")}") }) { mensajes() }
                            }.show()
                    }
                }
            }
        }
    }

    // ================================================================== MULTIMEDIA

    private fun multimedia() {
        loading("Multimedia")
        bg({
            Pair(objs(ClubApi.list("partidos?select=*&order=fecha.desc&limit=100")),
                objs(ClubApi.list("videos?select=*&order=creado.desc&limit=400")))
        }, failScreen("Multimedia")) { (partidos, videos) ->
            val byMatch = videos.groupBy { it.optString("partido_id") }
            screen {
                title("Multimedia")
                label("Vídeos subidos a la plataforma por la app.")
                button("Abrir la plataforma web") {
                    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Prefs(this@MasterActivity).webUrl))) } catch (_: Exception) {}
                }
                if (videos.isEmpty()) label("Todavía no hay vídeos subidos.")
                val ids = (partidos.map { it.optString("id") } + byMatch.keys).distinct()
                for (pid in ids) {
                    val p = partidos.firstOrNull { it.optString("id") == pid }
                    val vs = byMatch[pid] ?: emptyList()
                    if (vs.isEmpty()) continue
                    card {
                        text(if (p != null) "${p.optString("equipo_a")} vs ${p.optString("equipo_b")}" else "Partido $pid", 16f, Ui.WHITE, bold = true)
                        if (p != null) text(listOf(p.optString("resultado"), p.optString("club"), p.optString("pista")).filter { it.isNotBlank() && it != "null" }.joinToString(" · "), 13f, Ui.GREY)
                        for (v in vs) row {
                            text(v.optString("tipo"), 14f)
                            chip("Ver") { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(v.optString("url")))) } catch (_: Exception) {} }
                            chip("Quitar") {
                                AlertDialog.Builder(this@MasterActivity).setTitle("¿Quitar este vídeo de la plataforma?")
                                    .setPositiveButton("Quitar") { _, _ -> bg({ ClubApi.delete("videos?id=eq.${v.optString("id")}") }) { multimedia() } }
                                    .setNegativeButton("No", null).show()
                            }
                        }
                    }
                }
            }
        }
    }

    // ================================================================== NOTICIAS Y PROMOCIONES

    private fun noticias() {
        loading("Noticias y promociones")
        bg({
            val c = ClubData.club()
            Triple(c, objs(ClubApi.list("noticias?select=*&club_id=eq.${c.id}&order=creado.desc")),
                objs(ClubApi.list("promociones?select=*&club_id=eq.${c.id}&order=creado.desc")))
        }, failScreen("Noticias y promociones")) { (c, news, promos) ->
            screen {
                title("Noticias")
                button("Publicar una noticia", primary = true) {
                    val col = ClubDialogs.column(this@MasterActivity)
                    val t = ClubDialogs.field(this@MasterActivity, col, "Título")
                    val x = ClubDialogs.field(this@MasterActivity, col, "Texto", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE)
                    x.minLines = 4
                    AlertDialog.Builder(this@MasterActivity).setTitle("Noticia").setView(col)
                        .setPositiveButton("Publicar") { _, _ ->
                            bg({ ClubApi.insert("noticias", JSONObject().put("club_id", c.id).put("titulo", t.text.toString()).put("texto", x.text.toString())) }) { noticias() }
                        }.setNegativeButton("Cancelar", null).show()
                }
                for (n in news) card {
                    text(n.optString("titulo"), 16f, Ui.WHITE, bold = true)
                    text(n.optString("texto"), 14f)
                    row {
                        chip(if (n.optBoolean("publicada")) "Ocultar" else "Publicar") {
                            bg({ ClubApi.update("noticias?id=eq.${n.getString("id")}", JSONObject().put("publicada", !n.optBoolean("publicada"))) }) { noticias() }
                        }
                        chip("Borrar") { bg({ ClubApi.delete("noticias?id=eq.${n.getString("id")}") }) { noticias() } }
                    }
                }
                title("Promociones", 22f)
                button("Crear una promoción", primary = true) {
                    val col = ClubDialogs.column(this@MasterActivity)
                    val t = ClubDialogs.field(this@MasterActivity, col, "Título")
                    val x = ClubDialogs.field(this@MasterActivity, col, "Texto")
                    val code = ClubDialogs.field(this@MasterActivity, col, "Código (opcional)")
                    val until = ClubDialogs.field(this@MasterActivity, col, "Válida hasta (AAAA-MM-DD, opcional)")
                    AlertDialog.Builder(this@MasterActivity).setTitle("Promoción").setView(col)
                        .setPositiveButton("Crear") { _, _ ->
                            val o = JSONObject().put("club_id", c.id).put("titulo", t.text.toString()).put("texto", x.text.toString())
                            code.text.toString().takeIf { it.isNotBlank() }?.let { o.put("codigo", it) }
                            until.text.toString().takeIf { it.isNotBlank() }?.let { o.put("hasta", it) }
                            bg({ ClubApi.insert("promociones", o) }) { noticias() }
                        }.setNegativeButton("Cancelar", null).show()
                }
                for (p in promos) card {
                    text(p.optString("titulo") + if (p.optBoolean("activa")) "" else " (parada)", 16f, if (p.optBoolean("activa")) Ui.LIME else Ui.GREY, bold = true)
                    text(p.optString("texto"), 14f)
                    row {
                        chip(if (p.optBoolean("activa")) "Parar" else "Activar") {
                            bg({ ClubApi.update("promociones?id=eq.${p.getString("id")}", JSONObject().put("activa", !p.optBoolean("activa"))) }) { noticias() }
                        }
                        chip("Borrar") { bg({ ClubApi.delete("promociones?id=eq.${p.getString("id")}") }) { noticias() } }
                    }
                }
            }
        }
    }

    // ================================================================== PISTAS Y PRECIOS

    private fun catalogo() {
        loading("Pistas y precios")
        bg({
            val c = ClubData.club()
            listOf(
                objs(ClubApi.list("pistas?select=*&club_id=eq.${c.id}&order=orden")),
                objs(ClubApi.list("tarifas?select=*&club_id=eq.${c.id}&order=desde")),
                objs(ClubApi.list("bonos?select=*&club_id=eq.${c.id}&order=precio")),
                objs(ClubApi.list("cuotas?select=*&club_id=eq.${c.id}&order=meses")),
                listOf(c.raw)
            )
        }, failScreen("Pistas y precios")) { (pistas, tarifas, bonos, cuotas, cl) ->
            val clubId = cl.first().getString("id")
            val admin = ClubApi.role == "admin"
            screen {
                title("Pistas y precios")
                if (!admin) label("Solo la administración puede cambiar esto.", 14f, Ui.GREY)
                title("Pistas", 18f)
                for (p in pistas) row {
                    text(p.optString("nombre") + if (p.optBoolean("cubierta")) " · cubierta" else "", 15f, if (p.optBoolean("activa")) Ui.WHITE else Ui.GREY)
                    if (admin) chip(if (p.optBoolean("activa")) "Desactivar" else "Activar") {
                        bg({ ClubApi.update("pistas?id=eq.${p.getString("id")}", JSONObject().put("activa", !p.optBoolean("activa"))) }) { catalogo() }
                    }
                }
                if (admin) button("Añadir pista") {
                    val col = ClubDialogs.column(this@MasterActivity)
                    val n = ClubDialogs.field(this@MasterActivity, col, "Nombre")
                    val cub = ClubDialogs.radios(this@MasterActivity, col, listOf("Descubierta", "Cubierta"))
                    AlertDialog.Builder(this@MasterActivity).setTitle("Pista").setView(col).setPositiveButton("Añadir") { _, _ ->
                        bg({ ClubApi.insert("pistas", JSONObject().put("club_id", clubId).put("nombre", n.text.toString()).put("cubierta", ClubDialogs.index(cub) == 1).put("orden", pistas.size + 1)) }) { catalogo() }
                    }.setNegativeButton("Cancelar", null).show()
                }

                title("Tarifas (pista entera por turno)", 18f)
                val dias = listOf("", "L", "M", "X", "J", "V", "S", "D")
                for (t in tarifas) row {
                    val ds = t.optJSONArray("dias")
                    val dtext = if (ds == null) "" else (0 until ds.length()).joinToString("") { dias.getOrElse(ds.getInt(it)) { "" } }
                    text("${t.optString("nombre")} · $dtext · ${t.optString("desde").take(5)}–${t.optString("hasta").take(5)} · ${Fmt.euros(t.optDouble("precio"))}" +
                        (if (!t.isNull("precio_socio")) " (socio ${Fmt.euros(t.optDouble("precio_socio"))})" else ""), 14f)
                    if (admin) chip("✕") { bg({ ClubApi.delete("tarifas?id=eq.${t.getString("id")}") }) { catalogo() } }
                }
                if (admin) button("Añadir tarifa") {
                    val col = ClubDialogs.column(this@MasterActivity)
                    val n = ClubDialogs.field(this@MasterActivity, col, "Nombre (p. ej. Tardes)")
                    val d = ClubDialogs.field(this@MasterActivity, col, "Días: 1 lunes … 7 domingo (p. ej. 1,2,3,4,5)", "1,2,3,4,5")
                    val a1 = ClubDialogs.field(this@MasterActivity, col, "Desde (HH:MM)", "17:00")
                    val a2 = ClubDialogs.field(this@MasterActivity, col, "Hasta (HH:MM)", "23:59")
                    val pr = ClubDialogs.field(this@MasterActivity, col, "Precio", "", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
                    val ps = ClubDialogs.field(this@MasterActivity, col, "Precio socio (opcional)", "", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
                    AlertDialog.Builder(this@MasterActivity).setTitle("Tarifa").setView(ClubDialogs.scroll(this@MasterActivity, col)).setPositiveButton("Añadir") { _, _ ->
                        val arr = org.json.JSONArray()
                        d.text.toString().split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..7 }.forEach { arr.put(it) }
                        val o = JSONObject().put("club_id", clubId).put("nombre", n.text.toString().ifBlank { "Tarifa" }).put("dias", arr)
                            .put("desde", a1.text.toString()).put("hasta", a2.text.toString().let { if (it == "00:00" || it == "24:00") "23:59:59" else it })
                            .put("precio", pr.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0)
                        ps.text.toString().replace(',', '.').toDoubleOrNull()?.let { o.put("precio_socio", it) }
                        bg({ ClubApi.insert("tarifas", o) }) { catalogo() }
                    }.setNegativeButton("Cancelar", null).show()
                }

                title("Bonos", 18f)
                for (b in bonos) row {
                    text("${b.optString("nombre")} · ${b.optInt("sesiones")} sesiones · ${Fmt.euros(b.optDouble("precio"))} · ${b.optInt("validez_dias")} días",
                        14f, if (b.optBoolean("activo")) Ui.WHITE else Ui.GREY)
                    if (admin) chip(if (b.optBoolean("activo")) "Retirar" else "Poner a la venta") {
                        bg({ ClubApi.update("bonos?id=eq.${b.getString("id")}", JSONObject().put("activo", !b.optBoolean("activo"))) }) { catalogo() }
                    }
                }
                if (admin) button("Añadir bono") {
                    val col = ClubDialogs.column(this@MasterActivity)
                    val n = ClubDialogs.field(this@MasterActivity, col, "Nombre")
                    val s = ClubDialogs.field(this@MasterActivity, col, "Sesiones", "10", InputType.TYPE_CLASS_NUMBER)
                    val pr = ClubDialogs.field(this@MasterActivity, col, "Precio", "", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
                    val v = ClubDialogs.field(this@MasterActivity, col, "Días de validez", "90", InputType.TYPE_CLASS_NUMBER)
                    AlertDialog.Builder(this@MasterActivity).setTitle("Bono").setView(col).setPositiveButton("Añadir") { _, _ ->
                        bg({ ClubApi.insert("bonos", JSONObject().put("club_id", clubId).put("nombre", n.text.toString().ifBlank { "Bono" })
                            .put("sesiones", s.text.toString().toIntOrNull() ?: 10).put("precio", pr.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0)
                            .put("validez_dias", v.text.toString().toIntOrNull() ?: 90)) }) { catalogo() }
                    }.setNegativeButton("Cancelar", null).show()
                }

                title("Cuotas de socio", 18f)
                for (q2 in cuotas) row {
                    text("${q2.optString("nombre")} · ${q2.optInt("meses")} meses · ${Fmt.euros(q2.optDouble("importe"))}", 14f, if (q2.optBoolean("activo")) Ui.WHITE else Ui.GREY)
                    if (admin) chip(if (q2.optBoolean("activo")) "Retirar" else "Activar") {
                        bg({ ClubApi.update("cuotas?id=eq.${q2.getString("id")}", JSONObject().put("activo", !q2.optBoolean("activo"))) }) { catalogo() }
                    }
                }
                if (admin) button("Añadir cuota") {
                    val col = ClubDialogs.column(this@MasterActivity)
                    val n = ClubDialogs.field(this@MasterActivity, col, "Nombre")
                    val m = ClubDialogs.field(this@MasterActivity, col, "Meses", "1", InputType.TYPE_CLASS_NUMBER)
                    val i = ClubDialogs.field(this@MasterActivity, col, "Importe", "", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
                    AlertDialog.Builder(this@MasterActivity).setTitle("Cuota").setView(col).setPositiveButton("Añadir") { _, _ ->
                        bg({ ClubApi.insert("cuotas", JSONObject().put("club_id", clubId).put("nombre", n.text.toString().ifBlank { "Cuota" })
                            .put("meses", m.text.toString().toIntOrNull() ?: 1).put("importe", i.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0)) }) { catalogo() }
                    }.setNegativeButton("Cancelar", null).show()
                }
            }
        }
    }

    // ================================================================== DATOS DEL CLUB

    private fun clubDatos() {
        loading("Datos del club")
        bg({ ClubData.club() }, failScreen("Datos del club")) { c ->
            val r = c.raw
            fun v(k: String) = r.optString(k).let { if (it == "null") "" else it }
            screen {
                title("Datos del club")
                if (ClubApi.role != "admin") label("Solo la administración puede cambiar estos datos.", 14f, Ui.GREY)
                label("Nombre")
                val n = input("Nombre", v("nombre"))
                label("Dirección")
                val d = input("Dirección", v("direccion"))
                label("Teléfono")
                val t = input("Teléfono", v("telefono"), numeric = true)
                label("Correo")
                val e = input("Correo", v("email"))
                label("Abre (HH:MM)")
                val a = input("08:00", v("abre").take(5))
                label("Cierra (HH:MM)")
                val ci = input("23:30", v("cierra").take(5))
                label("Duración de cada turno (minutos)")
                val du = input("90", v("duracion_min"), numeric = true)
                label("Horas antes para cancelar con devolución")
                val h = input("24", v("horas_cancelacion"), numeric = true)
                var negative = r.optBoolean("permitir_saldo_negativo")
                toggle("Permitir reservar sin saldo (saldo negativo)", negative) { negative = it }
                button("Guardar", primary = true) {
                    val o = JSONObject().put("nombre", n.text.toString()).put("direccion", d.text.toString())
                        .put("telefono", t.text.toString()).put("email", e.text.toString())
                        .put("abre", a.text.toString()).put("cierra", ci.text.toString())
                        .put("duracion_min", du.text.toString().toIntOrNull() ?: 90)
                        .put("horas_cancelacion", h.text.toString().toIntOrNull() ?: 24)
                        .put("permitir_saldo_negativo", negative)
                    bg({ ClubApi.update("clubs?id=eq.${c.id}", o) }) { Ui.toast(this@MasterActivity, "Guardado") }
                }
            }
        }
    }
}
