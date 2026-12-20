package com.padelgrabber.club

import android.app.Activity
import android.widget.LinearLayout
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
        val unread: Int,
        val toConfirm: Int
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
                if (s.toConfirm > 0) {
                    head.row { chip("⚖ ${s.toConfirm} resultado${if (s.toConfirm > 1) "s" else ""} por confirmar", primary = true) { ClubActivity.open(act, ClubActivity.MIS_RESERVAS) } }
                }
                if (s.unread > 0) {
                    head.row { chip("✉ ${s.unread} mensaje${if (s.unread > 1) "s" else ""} sin leer", primary = true) { ClubActivity.open(act, ClubActivity.MENSAJES) } }
                }
            }
            fun go(s: String): () -> Unit = { ClubActivity.open(act, s) }
            tiles(listOf(
                Triple("Partidas abiertas", "Apúntate a una partida de tu nivel", go(ClubActivity.ABIERTAS)),
                Triple("Reservar pista", "Elige día, pista y hora", go(ClubActivity.RESERVAR)),
                Triple("Mis partidas", "Próximas (cambiar o borrar) y anteriores", go(ClubActivity.MIS_RESERVAS)),
                Triple("Mensajes", "Con el club y con otros jugadores", go(ClubActivity.MENSAJES)),
                Triple("Saldo y bonos", "Tu monedero, bonos y cuota", go(ClubActivity.MONEDERO)),
                Triple("Mi nivel", "Tu nivel y su historial", go(ClubActivity.NIVEL)),
                Triple("Clasificación", "La liga de tu nivel", go(ClubActivity.CLASIFICACION)),
                Triple("Torneos", "Inscripción, cruces y premios", go(ClubActivity.TORNEOS)),
                Triple("Noticias", "Novedades y promociones del club", go(ClubActivity.NOTICIAS))
            ))
        }
    }

    private fun objs(a: JSONArray): List<JSONObject> = (0 until a.length()).map { a.getJSONObject(it) }

    private fun load(): Summary {
        val uid = ClubApi.userId ?: throw ClubError("Tienes que iniciar sesión")
        val q = ClubApi.q(uid)
        val p = ClubApi.first("profiles?select=nombre,nivel,rol&id=eq.$q") ?: throw ClubError("No se encuentra tu perfil")
        ClubApi.saveRole(p.optString("rol"))
        val saldo = ClubApi.first("monederos?select=saldo&user_id=eq.$q")?.optDouble("saldo") ?: 0.0
        val now = ZonedDateTime.now(Fmt.zone)
        val next = objs(ClubApi.list("reserva_jugadores?select=reservas(inicio,estado,pistas(nombre))&user_id=eq.$q"))
            .mapNotNull { it.optJSONObject("reservas") }
            .filter { it.optString("estado") == "confirmada" && Fmt.parse(it.getString("inicio")).isAfter(now) }
            .minByOrNull { it.getString("inicio") }
        val msgs = objs(ClubApi.list("mensajes?select=id,de&order=creado.desc&limit=100"))
        val read = objs(ClubApi.list("mensajes_leidos?select=mensaje_id&user_id=eq.$q")).map { it.getString("mensaje_id") }.toSet()
        val unread = msgs.count { it.optString("de") != uid && it.getString("id") !in read }
        val pend = try {
            objs(ClubApi.list("resultados?select=pareja_a,pareja_b,registrado_por&estado=eq.pendiente")).count { x ->
                val a = x.optJSONArray("pareja_a"); val b = x.optJSONArray("pareja_b")
                fun has(arr: JSONArray?, v: String) = arr != null && (0 until arr.length()).any { arr.getString(it) == v }
                val rivals = if (has(a, x.optString("registrado_por"))) b else a
                has(rivals, uid)
            }
        } catch (_: Exception) { 0 }
        return Summary(p.optString("nombre"), p.optDouble("nivel", 2.5), p.optString("rol"), saldo, next, unread, pend)
    }

    @Suppress("unused")
    private fun LinearLayout.hint(s: String) = label(s, 13f, Ui.GREY)
}
