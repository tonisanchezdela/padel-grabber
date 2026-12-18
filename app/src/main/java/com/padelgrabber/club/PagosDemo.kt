package com.padelgrabber.club

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.widget.TextView
import com.padelgrabber.util.Ui
import java.time.LocalDate

/**
 * Pagos con tarjeta: SOLO EJEMPLO. Todavía no hay pasarela de cobro.
 * Nada de lo que se hace aquí cobra dinero ni cambia saldos.
 */
object PagosDemo {

    const val AVISO = "MODO PRUEBAS · aún no hay pasarela de pago: no se cobra nada de verdad"

    class Pago(val fecha: LocalDate, val cliente: String, val concepto: String, val importe: Double, val metodo: String, val estado: String)

    /** Pagos inventados para enseñar cómo se verá la sección. */
    fun ejemplos(): List<Pago> {
        val d = LocalDate.now()
        return listOf(
            Pago(d, "Cliente de ejemplo 1", "Recarga de monedero", 50.0, "Tarjeta ···· 4242", "Aprobado"),
            Pago(d, "Cliente de ejemplo 2", "Bono 10 partidas", 80.0, "Bizum", "Aprobado"),
            Pago(d.minusDays(1), "Cliente de ejemplo 3", "Pista 1 · 19:00", 32.0, "Tarjeta ···· 1881", "Aprobado"),
            Pago(d.minusDays(1), "Cliente de ejemplo 4", "Cuota mensual socio", 25.0, "Tarjeta ···· 0005", "Pendiente"),
            Pago(d.minusDays(2), "Cliente de ejemplo 5", "Recarga de monedero", 20.0, "Tarjeta ···· 3220", "Rechazado"),
            Pago(d.minusDays(3), "Cliente de ejemplo 2", "Partida abierta · plaza", 8.0, "Apple Pay", "Devuelto"),
            Pago(d.minusDays(4), "Cliente de ejemplo 6", "Recarga de monedero", 100.0, "Tarjeta ···· 9424", "Aprobado")
        )
    }

    fun colorEstado(e: String): Int = when (e) {
        "Aprobado" -> Ui.LIME
        "Pendiente" -> 0xFFFFD60A.toInt()
        "Devuelto" -> 0xFF8AB4FF.toInt()
        else -> 0xFFFF7A6B.toInt()
    }

    /**
     * Formulario de pago con tarjeta, Bizum o Google Pay en modo pruebas: no cobra nada.
     * Si se pasa [onPaid], al aprobarse se hace la operación de verdad (suscripción, bono, cuota…)
     * con el método elegido ("tarjeta", "bizum", "google_pay"); el club decide en el MASTER si lo permite.
     */
    fun pagar(a: Activity, concepto: String, importe: Double?, onDone: () -> Unit = {}, onPaid: ((String) -> Unit)? = null) {
        val col = ClubDialogs.column(a)
        val warn = TextView(a)
        warn.text = AVISO
        warn.setTextColor(0xFFFFD60A.toInt())
        warn.textSize = 13f
        col.addView(warn)
        val c = TextView(a)
        c.text = concepto + (importe?.let { " · ${Fmt.euros(it)}" } ?: "")
        c.textSize = 16f
        col.addView(c)
        val amount = if (importe == null)
            ClubDialogs.field(a, col, "Importe", "20", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL) else null
        val metodo = ClubDialogs.radios(a, col, listOf("Tarjeta", "Bizum", "Google Pay"))
        ClubDialogs.field(a, col, "Número de tarjeta (ejemplo)", "4242 4242 4242 4242", InputType.TYPE_CLASS_NUMBER)
        ClubDialogs.field(a, col, "Caducidad", "12/29")
        ClubDialogs.field(a, col, "CVC", "123", InputType.TYPE_CLASS_NUMBER)
        AlertDialog.Builder(a).setTitle("Pagar").setView(ClubDialogs.scroll(a, col))
            .setPositiveButton("Pagar") { _, _ ->
                val v = importe ?: amount?.text?.toString()?.replace(',', '.')?.toDoubleOrNull() ?: 0.0
                val m = listOf("tarjeta", "Bizum", "Google Pay")[ClubDialogs.index(metodo)]
                val code = listOf("tarjeta", "bizum", "google_pay")[ClubDialogs.index(metodo)]
                val wait = AlertDialog.Builder(a).setTitle("Procesando…").setMessage("Conectando con la pasarela de pruebas").setCancelable(false).show()
                Handler(Looper.getMainLooper()).postDelayed({
                    wait.dismiss()
                    if (onPaid != null) { onPaid(code); return@postDelayed }
                    AlertDialog.Builder(a).setTitle("✓ Pago de ejemplo aprobado")
                        .setMessage("${Fmt.euros(v)} con $m.\n\nEs solo una demostración: no se ha cobrado nada ni ha cambiado tu saldo. Cuando el club active la pasarela, aquí se pagará de verdad.")
                        .setPositiveButton("Vale") { _, _ -> onDone() }.show()
                }, 1500)
            }
            .setNegativeButton("Cancelar", null).show()
    }
}
