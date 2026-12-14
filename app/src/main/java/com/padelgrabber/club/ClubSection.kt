package com.padelgrabber.club

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.widget.LinearLayout
import com.padelgrabber.util.Prefs
import com.padelgrabber.util.Ui
import com.padelgrabber.util.label
import com.padelgrabber.util.title
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZonedDateTime

/** Parte del club en la sección PARTIDAS del menú principal. */
object ClubSection {

    private class Summary(
        val nombre: String,
        val nivel: Double,
        val rol: String,
        val saldo: Double,
        val next: JSONObject?,
        val unread: Int
    )

    fun fill(act: Activity, col: LinearLayout) {
        ClubApi.init(act)
        with(col) {
            title("Partidas")
            if (!ClubApi.loggedIn) {
                card {
                    text("Entra en tu club", 19f, Ui.WHITE, bold = true)
                    text("Reserva pista, apúntate a partidas abiertas, usa tu monedero, bonos y cuotas, y recibe los mensajes y noticias del club.", 14f, Ui.GREY)
                    row { chip("Entrar o crear cuenta", primary = true) { ClubActivity.open(act, ClubActivity.LOGIN) } }
                }
                return
            }
            val head = card { text("Cargando tu club…", 15f, Ui.LIME) }
            act.bg({ load() }, { msg ->
                head.removeAllViews()
                head.text(msg, 14f, 0xFFFFB4A8.toInt())
                if (!ClubApi.loggedIn) head.row { chip("Entrar", primary = true) { ClubActivity.open(act, ClubActivity.LOGIN) } }
            }) { s ->
                head.removeAllViews()
                head.text("Hola, ${s.nombre.ifBlank { "jugador" }}", 20f, Ui.WHITE, bold = true)
                head.text("Nivel ${s.nivel} · Saldo ${Fmt.euros(s.saldo)}", 15f, if (s.saldo < 0) 0xFFFF7A6B.toInt() else Ui.LIME)
                val n = s.next
                if (n != null) {
                    val st = Fmt.parse(n.getString("inicio"))
                    head.text("Próxima: ${Fmt.day(st)} a las ${Fmt.hour(st)} · ${n.optJSONObject("pistas")?.optString("nombre") ?: ""}", 14f)
                }
                if (s.unread > 0) {
                    head.row { chip("✉ ${s.unread} mensaje${if (s.unread > 1) "s" else ""} sin leer", primary = true) { ClubActivity.open(act, ClubActivity.MENSAJES) } }
                }
                if (s.rol == "admin" || s.rol == "recepcion") {
                    head.row {
                        chip("Panel del club") {
                            val url = Prefs(act).webUrl.trimEnd('/') + "/admin/"
                            try { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) {}
                        }
                    }
                }
            }
            fun go(s: String): () -> Unit = { ClubActivity.open(act, s) }
            tiles(listOf(
                Triple("Reservar pista", "Elige día, pista y hora", go(ClubActivity.RESERVAR)),
                Triple("Partidas abiertas", "Apúntate o crea una", go(ClubActivity.ABIERTAS)),
                Triple("Mis reservas", "Próximas y anteriores", go(ClubActivity.MIS_RESERVAS)),
                Triple("Calendario", "Tus próximos 30 días", go(ClubActivity.CALENDARIO)),
                Triple("Monedero", "Saldo y movimientos", go(ClubActivity.MONEDERO)),
                Triple("Bonos y cuotas", "Bonos, socio y precios", go(ClubActivity.BONOS)),
                Triple("Mensajes", "Del club y para el club", go(ClubActivity.MENSAJES)),
                Triple("Noticias", "Lo último del club", go(ClubActivity.NOTICIAS)),
                Triple("Promociones", "Ofertas y códigos", go(ClubActivity.PROMOS)),
                Triple("Mi nivel", "Nivel y escala", go(ClubActivity.NIVEL))
            ))
        }
    }

    private fun objs(a: JSONArray): List<JSONObject> = (0 until a.length()).map { a.getJSONObject(it) }

    private fun load(): Summary {
        val uid = ClubApi.userId ?: throw ClubError("Tienes que iniciar sesión")
        val q = ClubApi.q(uid)
        val p = ClubApi.first("profiles?select=nombre,nivel,rol&id=eq.$q") ?: throw ClubError("No se encuentra tu perfil")
        val saldo = ClubApi.first("monederos?select=saldo&user_id=eq.$q")?.optDouble("saldo") ?: 0.0
        val now = ZonedDateTime.now(Fmt.zone)
        val next = objs(ClubApi.list("reserva_jugadores?select=reservas(inicio,estado,pistas(nombre))&user_id=eq.$q"))
            .mapNotNull { it.optJSONObject("reservas") }
            .filter { it.optString("estado") == "confirmada" && Fmt.parse(it.getString("inicio")).isAfter(now) }
            .minByOrNull { it.getString("inicio") }
        val msgs = objs(ClubApi.list("mensajes?select=id,de&order=creado.desc&limit=100"))
        val read = objs(ClubApi.list("mensajes_leidos?select=mensaje_id&user_id=eq.$q")).map { it.getString("mensaje_id") }.toSet()
        val unread = msgs.count { it.optString("de") != uid && it.getString("id") !in read }
        return Summary(p.optString("nombre"), p.optDouble("nivel", 2.5), p.optString("rol"), saldo, next, unread)
    }

    @Suppress("unused")
    private fun LinearLayout.hint(s: String) = label(s, 13f, Ui.GREY)
}
