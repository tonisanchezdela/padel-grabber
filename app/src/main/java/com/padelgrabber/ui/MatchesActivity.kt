package com.padelgrabber.ui

import androidx.activity.ComponentActivity
import com.padelgrabber.match.MatchStore
import com.padelgrabber.util.label
import com.padelgrabber.util.lp
import com.padelgrabber.util.screen
import com.padelgrabber.util.title

/** Lista de partidos grabados en este móvil. */
class MatchesActivity : ComponentActivity() {

    override fun onResume() {
        super.onResume()
        val matches = MatchStore.list(this)
        screen {
            title("Mis partidos")
            if (matches.isEmpty()) label("Todavía no has grabado ningún partido.")
            for (m in matches) addView(MatchCard.view(this@MatchesActivity, m), lp(12))
        }
    }
}
