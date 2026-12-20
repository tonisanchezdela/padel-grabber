package com.padelgrabber.club

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.view.View
import android.widget.LinearLayout
import com.padelgrabber.util.Ui
import com.padelgrabber.util.button
import com.padelgrabber.util.label
import com.padelgrabber.util.page
import com.padelgrabber.util.title
import org.json.JSONObject
import java.time.LocalDate

/**
 * MULTIMEDIA y ENTRENAMIENTOS son módulos por suscripción mensual.
 * La última fecha conocida se guarda en el móvil, para poder grabar o entrenar sin conexión.
 */
object Suscripciones {

    const val MULTIMEDIA = "multimedia"
    const val ENTRENAMIENTOS = "entrenamientos"

    class Info(val hasta: String?, val precio: Double, val loggedIn: Boolean)

    fun nombre(m: String) = if (m == MULTIMEDIA) "Multimedia" else "Entrenamientos"

    fun incluye(m: String): List<String> = if (m == MULTIMEDIA) listOf(
        "Grabar tus partidos con marcador y cortinillas Padel Grabber",
        "Detección automática de puntos, saques y autopausa",
        "Videoarbitraje levantando el brazo 3 segundos",
        "Directo por el wifi del club y cámaras extra",
        "Repetición a cámara lenta cuando la bola se queda en la red, marcador por sets y resumen del partido",
        "Subir y descargar tus vídeos en la plataforma"
    ) else listOf(
        "Análisis de tus golpes en directo con la cámara",
        "Análisis de vídeos de la galería",
        "Nota y medidas de cada golpe: codo, hombro, rodillas, giro…",
        "Guía de biomecánica de cada golpe",
        "Tu progreso por golpe y por sesión"
    )

    private fun sp(ctx: Context) = ctx.getSharedPreferences("suscripciones", Context.MODE_PRIVATE)

    fun cached(ctx: Context, m: String): String? = sp(ctx).getString(m, null)

    fun active(ctx: Context, m: String): Boolean {
        val h = cached(ctx, m) ?: return false
        return try { !LocalDate.parse(h).isBefore(LocalDate.now()) } catch (_: Exception) { false }
    }

    fun save(ctx: Context, m: String, hasta: String?) {
        sp(ctx).edit().apply { if (hasta == null) remove(m) else putString(m, hasta) }.apply()
    }

    fun clear(ctx: Context) = sp(ctx).edit().clear().apply()

    /** Consulta el servidor (bloqueante). */
    fun refresh(ctx: Context, m: String): Info {
        ClubApi.init(ctx)
        if (!ClubApi.loggedIn) { save(ctx, m, null); return Info(null, 0.0, false) }
        val h = ClubApi.rpc("mi_suscripcion", JSONObject().put("p_modulo", m)).trim().trim('"').let { if (it.isBlank() || it == "null") null else it }
        save(ctx, m, h)
        val uid = ClubApi.userId ?: ""
        val clubId = ClubApi.first("profiles?select=club_id&id=eq.${ClubApi.q(uid)}")?.optString("club_id") ?: ""
        val c = ClubApi.first("clubs?select=precio_multimedia,precio_entrenamientos&id=eq.${ClubApi.q(clubId)}")
        val precio = c?.optDouble(if (m == MULTIMEDIA) "precio_multimedia" else "precio_entrenamientos", 4.99) ?: 4.99
        return Info(h, precio, true)
    }

    fun fecha(h: String?): String = try {
        val d = LocalDate.parse(h); String.format("%02d/%02d/%d", d.dayOfMonth, d.monthValue, d.year)
    } catch (_: Exception) { h ?: "" }

    /** Pantalla para suscribirse cuando el módulo no está activo. */
    fun paywall(a: Activity, m: String, info: Info?, error: String?, onActive: () -> Unit, onRetry: () -> Unit): View = a.page {
        title(nombre(m))
        if (m == ENTRENAMIENTOS) contratarCard(a, this)
        label("Módulo por suscripción", 15f, Ui.LIME)
        label("Con la suscripción tienes:", 15f, Ui.WHITE)
        for (x in incluye(m)) label("•  $x", 15f, Ui.WHITE)
        when {
            error != null -> {
                label("No se ha podido comprobar tu suscripción: $error", 14f, 0xFFFFB4A8.toInt())
                button("Reintentar", primary = true) { onRetry() }
            }
            info == null || !info.loggedIn -> {
                label("Entra con tu cuenta del club para suscribirte.", 15f, Ui.WHITE)
                button("Entrar o crear cuenta", primary = true) { ClubActivity.open(a, ClubActivity.LOGIN) }
            }
            else -> {
                label("${Fmt.euros(info.precio)} al mes. Se renueva cuando tú quieras; no hay cargos automáticos.", 15f, Ui.WHITE)
                button("Suscribirme 1 mes con mi saldo (${Fmt.euros(info.precio)})", primary = true) {
                    AlertDialog.Builder(a).setTitle("Suscripción a ${nombre(m)}")
                        .setMessage("Se cobrarán ${Fmt.euros(info.precio)} de tu monedero y tendrás el módulo un mes.")
                        .setPositiveButton("Suscribirme") { _, _ ->
                            a.bg({ ClubApi.rpc("suscribirse", JSONObject().put("p_modulo", m).put("p_pago", "monedero")).trim().trim('"') }) { h ->
                                save(a, m, h)
                                Ui.toast(a, "¡Listo! ${nombre(m)} activo hasta el ${fecha(h)}")
                                onActive()
                            }
                        }.setNegativeButton("Cancelar", null).show()
                }
                button("Pagar con tarjeta, Bizum o Google Pay") { pagarTarjeta(a, m, info.precio, onActive) }
                label("Aún no hay pasarela de pago: el pago con tarjeta es de prueba y no se cobra nada.", 13f, Ui.GREY)
            }
        }
    }

    /** Suscribirse pagando con tarjeta (modo pruebas): activa el módulo un mes. */
    fun pagarTarjeta(a: Activity, m: String, precio: Double, done: () -> Unit) {
        PagosDemo.pagar(a, "Suscripción ${nombre(m)} · 1 mes", precio, onPaid = { met ->
            a.bg({ ClubApi.rpc("suscribirse", JSONObject().put("p_modulo", m).put("p_pago", met)).trim().trim('"') }) { h ->
                save(a, m, h)
                Ui.toast(a, "¡Listo! ${nombre(m)} activo hasta el ${fecha(h)}")
                done()
            }
        })
    }

    /** Acceso a contratar entrenamiento con entrenador o máquina (no necesita suscripción). */
    fun contratarCard(a: Activity, col: LinearLayout) {
        col.label("🎾 Contratar un entrenamiento", 18f, Ui.LIME)
        col.label("Con un entrenador del club o con la máquina lanzabolas, con o sin análisis biomecánico. No necesitas suscripción.", 14f, Ui.WHITE)
        col.button("Contratar un entrenamiento", primary = true) {
            ClubApi.init(a)
            ClubActivity.open(a, if (ClubApi.loggedIn) ClubActivity.CONTRATAR else ClubActivity.LOGIN)
        }
    }

    /** Línea de estado para YO, con renovar. */
    fun estado(a: Activity, col: LinearLayout, m: String, onChange: () -> Unit) {
        val h = cached(a, m)
        col.label(if (active(a, m)) "${nombre(m)}: activa hasta el ${fecha(h)}" else "${nombre(m)}: sin suscripción", 15f, if (active(a, m)) Ui.LIME else Ui.WHITE)
        col.button(if (active(a, m)) "Renovar ${nombre(m)} un mes" else "Suscribirme a ${nombre(m)}") {
            a.bg({ refresh(a, m) }) { info ->
                if (!info.loggedIn) { ClubActivity.open(a, ClubActivity.LOGIN); return@bg }
                AlertDialog.Builder(a).setTitle(nombre(m))
                    .setMessage("Un mes más por ${Fmt.euros(info.precio)}, con tu saldo." + (info.hasta?.let { " Ahora la tienes hasta el ${fecha(it)}." } ?: ""))
                    .setPositiveButton("Pagar con mi saldo") { _, _ ->
                        a.bg({ ClubApi.rpc("suscribirse", JSONObject().put("p_modulo", m).put("p_pago", "monedero")).trim().trim('"') }) { nh ->
                            save(a, m, nh); Ui.toast(a, "${nombre(m)} activa hasta el ${fecha(nh)}"); onChange()
                        }
                    }
                    .setNeutralButton("Con tarjeta") { _, _ -> pagarTarjeta(a, m, info.precio, onChange) }
                    .setNegativeButton("Cancelar", null).show()
            }
        }
    }
}
