package com.padelgrabber.club

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.padelgrabber.util.Ui
import com.padelgrabber.util.dp
import com.padelgrabber.util.lp
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors

private val pool = Executors.newCachedThreadPool()

/** Ejecuta work() en segundo plano y luego done() en pantalla (o fail() con el mensaje de error). */
fun <T> Activity.bg(work: () -> T, fail: ((String) -> Unit)? = null, done: (T) -> Unit) {
    pool.execute {
        try {
            val r = work()
            runOnUiThread { if (!isFinishing && !isDestroyed) done(r) }
        } catch (e: Exception) {
            val m = e.message ?: "Error"
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    if (fail != null) fail(m) else Ui.toast(this, m)
                }
            }
        }
    }
}

object Fmt {
    val ES: Locale = Locale("es", "ES")
    private val day = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", ES)
    private val dayShort = DateTimeFormatter.ofPattern("EEE d MMM", ES)
    private val hour = DateTimeFormatter.ofPattern("HH:mm", ES)
    private val full = DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm", ES)

    var zone: ZoneId = ZoneId.of("Europe/Madrid")

    fun parse(iso: String): ZonedDateTime = OffsetDateTime.parse(iso).atZoneSameInstant(zone)
    fun day(z: ZonedDateTime): String = day.format(z).replaceFirstChar { it.uppercase() }
    fun dayShort(z: ZonedDateTime): String = dayShort.format(z)
    fun hour(z: ZonedDateTime): String = hour.format(z)
    fun full(z: ZonedDateTime): String = full.format(z)
    fun euros(v: Double): String = String.format(ES, "%.2f €", v)
}

/** Tarjeta redondeada dentro de una columna. */
fun LinearLayout.card(build: LinearLayout.() -> Unit): LinearLayout {
    val c = LinearLayout(context)
    c.orientation = LinearLayout.VERTICAL
    c.background = Ui.rounded(Ui.NAVY2, context.dp(14).toFloat())
    c.setPadding(context.dp(16), context.dp(12), context.dp(16), context.dp(14))
    c.build()
    addView(c, lp(12))
    return c
}

fun LinearLayout.text(s: String, sizeSp: Float = 15f, color: Int = Ui.WHITE, bold: Boolean = false): TextView {
    val t = TextView(context)
    t.text = s
    t.textSize = sizeSp
    t.setTextColor(color)
    if (bold) t.typeface = Ui.BOLD
    t.setPadding(0, context.dp(2), 0, context.dp(2))
    addView(t)
    return t
}

/** Botón pequeño en línea. */
fun LinearLayout.chip(s: String, primary: Boolean = false, onClick: () -> Unit): TextView {
    val b = TextView(context)
    b.text = s
    b.typeface = Ui.BOLD
    b.textSize = 14f
    b.gravity = Gravity.CENTER
    b.setTextColor(if (primary) Ui.NAVY else Ui.WHITE)
    b.background = Ui.rounded(if (primary) Ui.LIME else Ui.NAVY3, context.dp(10).toFloat())
    b.setPadding(context.dp(14), context.dp(9), context.dp(14), context.dp(9))
    b.setOnClickListener { onClick() }
    val p = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    p.rightMargin = context.dp(8)
    p.topMargin = context.dp(6)
    addView(b, p)
    return b
}

fun LinearLayout.row(build: LinearLayout.() -> Unit): LinearLayout {
    val r = LinearLayout(context)
    r.orientation = LinearLayout.HORIZONTAL
    r.gravity = Gravity.CENTER_VERTICAL
    r.build()
    addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    return r
}

/** Cuadrícula de accesos (2 por fila). */
fun LinearLayout.tiles(items: List<Triple<String, String, () -> Unit>>) {
    var rowView: LinearLayout? = null
    items.forEachIndexed { i, (title, sub, onClick) ->
        if (i % 2 == 0) {
            val r = LinearLayout(context)
            r.orientation = LinearLayout.HORIZONTAL
            addView(r, lp(10))
            rowView = r
        }
        val tile = LinearLayout(context)
        tile.orientation = LinearLayout.VERTICAL
        tile.background = Ui.rounded(Ui.NAVY2, context.dp(14).toFloat(), Ui.NAVY3, context.dp(1))
        tile.setPadding(context.dp(14), context.dp(14), context.dp(14), context.dp(14))
        tile.minimumHeight = context.dp(84)
        val t = TextView(context)
        t.text = title
        t.setTextColor(Ui.WHITE)
        t.typeface = Ui.BOLD
        t.textSize = 16f
        tile.addView(t)
        val s = TextView(context)
        s.text = sub
        s.setTextColor(Ui.GREY)
        s.textSize = 12.5f
        tile.addView(s)
        tile.setOnClickListener { onClick() }
        val p = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        if (i % 2 == 1) p.leftMargin = context.dp(10)
        rowView?.addView(tile, p)
    }
    if (items.size % 2 == 1) rowView?.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { leftMargin = context.dp(10) })
}
