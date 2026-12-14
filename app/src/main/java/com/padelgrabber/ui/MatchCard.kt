package com.padelgrabber.ui

import android.app.Activity
import android.content.Intent
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.padelgrabber.match.Match
import com.padelgrabber.util.Ui
import com.padelgrabber.util.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Tarjeta de un partido; al tocarla abre su ficha. */
object MatchCard {

    private val fmt = SimpleDateFormat("EEE d MMM yyyy · HH:mm", Locale("es", "ES"))

    fun view(act: Activity, m: Match): View {
        val card = LinearLayout(act)
        card.orientation = LinearLayout.VERTICAL
        card.background = Ui.rounded(Ui.NAVY2, act.dp(14).toFloat())
        card.setPadding(act.dp(16), act.dp(14), act.dp(16), act.dp(14))

        val t = TextView(act)
        t.text = if (m.role == Match.ROLE_CAMERA) "${m.title} · ${m.cameraName}" else m.title
        t.setTextColor(Ui.WHITE)
        t.typeface = Ui.BOLD
        t.textSize = 18f
        card.addView(t)

        val sub = TextView(act)
        val res = m.resultText.ifBlank { "sin resultado" }
        val state = when (m.status) {
            Match.STATUS_UPLOADED -> "subido"
            Match.STATUS_PROCESSED -> "vídeos listos"
            Match.STATUS_RECORDED -> "grabado"
            Match.STATUS_RECORDING -> "grabación incompleta"
            else -> "sin grabar"
        }
        sub.text = "${fmt.format(Date(m.createdAt))}\n$res · $state"
        sub.setTextColor(Ui.GREY)
        sub.textSize = 14f
        card.addView(sub)

        val badge = TextView(act)
        badge.text = when {
            m.outputs.containsKey(Match.OUT_SUMMARY) -> "RESUMEN"
            m.role == Match.ROLE_CAMERA -> "ÁNGULO"
            else -> ""
        }
        badge.setTextColor(Ui.LIME)
        badge.typeface = Ui.BOLD
        badge.gravity = Gravity.END
        card.addView(badge)

        card.setOnClickListener {
            val i = Intent(act, MatchDetailActivity::class.java)
            i.putExtra(MatchDetailActivity.EXTRA_ID, m.id)
            act.startActivity(i)
        }
        return card
    }
}
