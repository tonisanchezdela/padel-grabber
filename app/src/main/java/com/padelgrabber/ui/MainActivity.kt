package com.padelgrabber.ui

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.PorterDuff
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.content.FileProvider
import com.padelgrabber.R
import com.padelgrabber.camera.CameraModeActivity
import com.padelgrabber.club.ClubActivity
import com.padelgrabber.club.ClubApi
import com.padelgrabber.club.ClubSection
import com.padelgrabber.club.Suscripciones
import com.padelgrabber.club.bg
import com.padelgrabber.match.Match
import com.padelgrabber.match.MatchStore
import com.padelgrabber.overlay.OverlayRenderer
import com.padelgrabber.training.ResultCard
import com.padelgrabber.training.TrainingSection
import com.padelgrabber.training.TrainingStore
import com.padelgrabber.util.Prefs
import com.padelgrabber.util.Ui
import com.padelgrabber.util.button
import com.padelgrabber.util.choice
import com.padelgrabber.util.dp
import com.padelgrabber.util.input
import com.padelgrabber.util.label
import com.padelgrabber.util.lp
import com.padelgrabber.util.page
import com.padelgrabber.util.title
import com.padelgrabber.viewer.ViewerActivity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Dibuja el logo de la marca. */
class LogoView(ctx: Context) : View(ctx) {
    private val r = OverlayRenderer()
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = height * 0.62f
        r.drawLogo(canvas, width / 2f, height / 2f, size, onDark = true)
    }
}

/**
 * Menú principal con las cuatro secciones de la app:
 * PARTIDAS · ENTRENAMIENTOS · MULTIMEDIA · YO
 */
class MainActivity : ComponentActivity() {

    private class Tab(val title: String, val icon: Int, val desc: String)

    private val tabs = listOf(
        Tab("PARTIDAS", R.drawable.ic_tab_partidas, "Reservas, partidas abiertas, saldo, bonos, mensajes y tu nivel"),
        Tab("ENTRENAMIENTOS", R.drawable.ic_tab_entrenos, "Biomecánica de tus golpes y guía de técnica · con suscripción"),
        Tab("MULTIMEDIA", R.drawable.ic_tab_multimedia, "Grabar y emitir partidos, tus vídeos, resúmenes y repeticiones · con suscripción"),
        Tab("YO", R.drawable.ic_tab_yo, "Tu perfil, tu cuenta del club y la app")
    )

    companion object {
        /** -1 = menú general */
        private const val HOME = -1
    }

    private lateinit var prefs: Prefs
    private lateinit var content: FrameLayout
    private lateinit var topBar: LinearLayout
    private lateinit var topTitle: TextView
    private var current = HOME
    private var mediaFilter = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        current = savedInstanceState?.getInt("section", HOME) ?: HOME
        buildShell()
        com.padelgrabber.util.Updater.check(this, silent = true)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (current != HOME) showTab(HOME) else finish()
            }
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("section", current)
    }

    override fun onResume() {
        super.onResume()
        showTab(current)
    }

    // ------------------------------------------------------------------ Estructura

    private fun buildShell() {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Ui.NAVY)
        root.fitsSystemWindows = true

        val logo = LogoView(this)
        logo.setOnClickListener { showTab(HOME) }
        logo.setOnLongClickListener { com.padelgrabber.util.Autoria.mostrar(this); true }
        root.addView(logo, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))

        // Barra para volver al menú general
        topBar = LinearLayout(this)
        topBar.orientation = LinearLayout.HORIZONTAL
        topBar.gravity = Gravity.CENTER_VERTICAL
        topBar.setBackgroundColor(Ui.NAVY2)
        topBar.setPadding(dp(10), dp(6), dp(16), dp(6))
        val back = TextView(this)
        back.text = "←  Menú"
        back.typeface = Ui.BOLD
        back.textSize = 16f
        back.setTextColor(Ui.NAVY)
        back.background = Ui.rounded(Ui.LIME, dp(10).toFloat())
        back.setPadding(dp(14), dp(8), dp(14), dp(8))
        back.setOnClickListener { showTab(HOME) }
        topBar.addView(back)
        topTitle = TextView(this)
        topTitle.typeface = Ui.BOLD
        topTitle.textSize = 16f
        topTitle.setTextColor(Ui.GREY)
        topTitle.setPadding(dp(14), 0, 0, 0)
        topBar.addView(topTitle)
        root.addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun showTab(i: Int) {
        current = i
        topBar.visibility = if (i == HOME) View.GONE else View.VISIBLE
        if (i != HOME) topTitle.text = tabs[i].title
        content.removeAllViews()
        val v = when (i) {
            HOME -> home()
            0 -> partidas()
            1 -> gated(1, Suscripciones.ENTRENAMIENTOS) { entrenamientos() }
            2 -> gated(2, Suscripciones.MULTIMEDIA) { multimedia() }
            else -> yo()
        }
        content.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // ------------------------------------------------------------------ SUSCRIPCIONES

    /** ENTRENAMIENTOS y MULTIMEDIA solo se abren con suscripción activa (la última fecha conocida vale sin conexión). */
    private fun gated(tab: Int, modulo: String, build: () -> View): View {
        if (Suscripciones.active(this, modulo)) {
            // comprobar en segundo plano por si la han cancelado o renovado
            bg({ Suscripciones.refresh(this, modulo) }, {}) { info ->
                if (current == tab && info.loggedIn && !Suscripciones.active(this, modulo)) showTab(tab)
            }
            return build()
        }
        val wait = page { title(Suscripciones.nombre(modulo)); label("Comprobando tu suscripción…", 15f, Ui.LIME) }
        fun put(v: View) {
            if (current != tab) return
            content.removeAllViews()
            content.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        bg({ Suscripciones.refresh(this, modulo) }, { err ->
            put(Suscripciones.paywall(this, modulo, null, err, { showTab(tab) }, { showTab(tab) }))
        }) { info ->
            if (Suscripciones.active(this, modulo)) showTab(tab)
            else put(Suscripciones.paywall(this, modulo, info, null, { showTab(tab) }, { showTab(tab) }))
        }
        return wait
    }

    // ------------------------------------------------------------------ MENÚ GENERAL

    private fun home(): View = page {
        val name = prefs.playerName.ifBlank { "" }
        title(if (name.isBlank()) "Menú principal" else "Hola, $name")
        label("¿Qué quieres hacer?")
        tabs.forEachIndexed { i, t -> addView(menuCard(t, false) { showTab(i) }, lp(14)) }
    }

    private fun menuCard(t: Tab, master: Boolean, onClick: () -> Unit): View {
            val context = this
            val card = LinearLayout(context)
            card.orientation = LinearLayout.HORIZONTAL
            card.gravity = Gravity.CENTER_VERTICAL
            card.background = if (master) Ui.rounded(0xFF2A1F00.toInt(), dp(18).toFloat(), Ui.LIME, dp(2))
                else Ui.rounded(Ui.NAVY2, dp(18).toFloat(), Ui.NAVY3, dp(1))
            card.setPadding(dp(18), dp(20), dp(18), dp(20))
            val iconBox = FrameLayout(context)
            iconBox.background = Ui.rounded(0x22C6FF00, dp(16).toFloat())
            val icon = ImageView(context)
            icon.setImageResource(t.icon)
            icon.setColorFilter(Ui.LIME, PorterDuff.Mode.SRC_IN)
            iconBox.addView(icon, FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER))
            card.addView(iconBox, LinearLayout.LayoutParams(dp(60), dp(60)))
            val texts = LinearLayout(context)
            texts.orientation = LinearLayout.VERTICAL
            texts.setPadding(dp(16), 0, 0, 0)
            val tt = TextView(context)
            tt.text = t.title
            tt.typeface = Ui.BOLD
            tt.textSize = 21f
            tt.setTextColor(Ui.WHITE)
            texts.addView(tt)
            val dd = TextView(context)
            dd.text = t.desc
            dd.textSize = 13.5f
            dd.setTextColor(Ui.GREY)
            texts.addView(dd)
            card.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val arrow = TextView(context)
            arrow.text = "›"
            arrow.textSize = 30f
            arrow.setTextColor(Ui.LIME)
            card.addView(arrow)
            card.setOnClickListener { onClick() }
            return card
    }

    private fun go(cls: Class<*>) = startActivity(Intent(this, cls))

    private fun openWeb() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(prefs.webUrl)))
        } catch (e: Exception) {
            Ui.toast(this, "No se pudo abrir la plataforma")
        }
    }

    // ------------------------------------------------------------------ PARTIDAS

    private fun partidas(): View = page {
        ClubSection.fill(this@MainActivity, this)
    }

    // ------------------------------------------------------------------ ENTRENAMIENTOS

    private fun entrenamientos(): View = page {
        title("Entrenamientos")
        Suscripciones.contratarCard(this@MainActivity, this)
        TrainingSection.fill(this@MainActivity, this, showTitle = false)
    }

    // ------------------------------------------------------------------ MULTIMEDIA

    private class MediaItem(val match: Match, val type: String, val file: File)

    private fun typeOf(type: String): Int = when (type) {
        Match.OUT_SUMMARY -> 1
        Match.OUT_REPLAYS -> 2
        Match.OUT_FULL -> 3
        else -> 4
    }

    private fun multimedia(): View = page {
        title("Multimedia")
        label("Graba, emite en directo y guarda tus partidos.")
        button("Grabar un partido", primary = true) { go(SetupActivity::class.java) }
        button("Cámara extra (otro ángulo)") { go(CameraModeActivity::class.java) }
        button("Ver un directo del club") { go(ViewerActivity::class.java) }

        val matches = MatchStore.list(this@MainActivity)
        val mains = matches.filter { it.role == Match.ROLE_MAIN }
        if (mains.isNotEmpty()) {
            val minutes = mains.sumOf { it.durationMs } / 60000
            val points = mains.sumOf { it.points.size }
            val reviews = mains.sumOf { m -> m.markers.count { it.type == "review" } }
            title("Mis números", 20f)
            label("${mains.size} partidos grabados · $minutes min de vídeo", 16f, Ui.WHITE)
            label("$points puntos apuntados · $reviews videoarbitrajes", 16f, Ui.WHITE)
        }
        title("Partidos grabados", 20f)
        if (matches.isEmpty()) label("Todavía no has grabado ningún partido.")
        for (m in matches.take(5)) addView(MatchCard.view(this@MainActivity, m), lp(12))
        if (matches.size > 5) button("Ver todos los partidos (${matches.size})") { go(MatchesActivity::class.java) }

        title("Vídeos", 20f)
        label("Todos los vídeos guardados en este móvil.")
        choice(listOf("Todos", "Resúmenes", "Repet.", "Completos", "Ángulos"), mediaFilter) {
            mediaFilter = it
            showTab(2)
        }
        val items = ArrayList<MediaItem>()
        for (m in MatchStore.list(this@MainActivity)) {
            for ((type, name) in m.outputs) {
                val f = MatchStore.file(this@MainActivity, m, name)
                if (f.exists() && (mediaFilter == 0 || typeOf(type) == mediaFilter)) items.add(MediaItem(m, type, f))
            }
        }
        if (items.isEmpty()) {
            label(if (mediaFilter == 0) "Aún no hay vídeos. Graba un partido para empezar." else "No hay vídeos de este tipo.")
        }
        val fmt = SimpleDateFormat("d MMM yyyy", Locale("es", "ES"))
        for (item in items) addView(mediaRow(item, fmt), lp(10))

        title("Plataforma", 20f)
        label("Los vídeos subidos se pueden ver y descargar desde cualquier sitio.")
        button("Abrir la plataforma de vídeos") { openWeb() }

        title("Ajustes", 20f)
        label("Calidad, autopausa, cortinillas, videoarbitraje, directo por wifi y subida de vídeos.")
        button("Ajustes de grabación y directo") { go(SettingsActivity::class.java) }
    }

    private fun mediaRow(item: MediaItem, fmt: SimpleDateFormat): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.background = Ui.rounded(Ui.NAVY2, dp(14).toFloat())
        row.setPadding(dp(14), dp(10), dp(10), dp(10))

        val texts = LinearLayout(this)
        texts.orientation = LinearLayout.VERTICAL
        val t = TextView(this)
        val extra = if (item.type.startsWith("angulo")) " · ${item.match.cameraName}" else ""
        t.text = MatchDetailActivity.typeLabel(item.type) + extra
        t.setTextColor(if (item.type == Match.OUT_SUMMARY) Ui.LIME else Ui.WHITE)
        t.typeface = Ui.BOLD
        t.textSize = 16f
        texts.addView(t)
        val sub = TextView(this)
        val mb = item.file.length() / (1024 * 1024)
        val online = if (item.match.uploaded.containsKey(item.type)) " · en la plataforma" else ""
        sub.text = "${item.match.title}\n${fmt.format(Date(item.match.createdAt))} · $mb MB$online"
        sub.setTextColor(Ui.GREY)
        sub.textSize = 13f
        texts.addView(sub)
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        fun small(text: String, primary: Boolean, onClick: () -> Unit) {
            val b = TextView(this)
            b.text = text
            b.typeface = Ui.BOLD
            b.textSize = 14f
            b.gravity = Gravity.CENTER
            b.setTextColor(if (primary) Ui.NAVY else Ui.WHITE)
            b.background = Ui.rounded(if (primary) Ui.LIME else Ui.NAVY3, dp(10).toFloat())
            b.setPadding(dp(12), dp(10), dp(12), dp(10))
            b.setOnClickListener { onClick() }
            row.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(6) })
        }
        small("▶ Ver", true) { play(item.file) }
        small("Compartir", false) { share(item) }
        row.setOnClickListener {
            val i = Intent(this, MatchDetailActivity::class.java)
            i.putExtra(MatchDetailActivity.EXTRA_ID, item.match.id)
            startActivity(i)
        }
        return row
    }

    private fun uriFor(f: File): Uri = FileProvider.getUriForFile(this, "$packageName.files", f)

    private fun play(f: File) {
        val i = Intent(Intent.ACTION_VIEW)
        i.setDataAndType(uriFor(f), "video/mp4")
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { startActivity(i) } catch (e: Exception) { Ui.toast(this, "No hay reproductor de vídeo") }
    }

    private fun share(item: MediaItem) {
        val i = Intent(Intent.ACTION_SEND)
        i.type = "video/mp4"
        i.putExtra(Intent.EXTRA_STREAM, uriFor(item.file))
        val link = item.match.uploaded[item.type]
        i.putExtra(Intent.EXTRA_TEXT, item.match.title + (link?.let { "\n$it" } ?: ""))
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(i, "Compartir vídeo"))
    }

    // ------------------------------------------------------------------ YO

    private fun yo(): View = page {
        val ctx = this@MainActivity
        title(prefs.playerName.ifBlank { "Yo" })
        label("Tu nombre")
        val name = input("Nombre", prefs.playerName)
        label("Juegas en el lado de…")
        var side = prefs.playerSide
        choice(listOf("Drive", "Revés", "Los dos"), side) { side = it }
        label("Nivel")
        var level = prefs.playerLevel
        choice(listOf("Iniciación", "Intermedio", "Avanzado", "Competición"), level) { level = it }
        label("Mano con la que juegas")
        choice(listOf("Derecha", "Izquierda"), if (TrainingStore.rightHanded(ctx)) 0 else 1) {
            TrainingStore.setRightHanded(ctx, it == 0)
        }
        label("Tu club")
        val club = input("Club", prefs.club)
        button("Guardar mi perfil", primary = true) {
            prefs.playerName = name.text.toString()
            prefs.playerSide = side
            prefs.playerLevel = level
            prefs.club = club.text.toString().trim()
            Ui.toast(ctx, "Perfil guardado")
            showTab(3)
        }

        // Números de entrenamiento (los de grabación están en MULTIMEDIA)
        val strokes = TrainingStore.list(ctx).flatMap { it.strokes }
        title("Mis números", 20f)
        if (strokes.isEmpty()) {
            label("Aún no has analizado golpes en Entrenamientos", 16f, Ui.GREY)
        } else {
            val avg = strokes.map { it.optInt("score") }.average().toInt()
            label("${strokes.size} golpes analizados · nota media $avg/100", 16f, ResultCard.scoreColor(avg))
        }

        title("Cuenta del club", 20f)
        ClubApi.init(ctx)
        if (ClubApi.loggedIn) {
            label("Has entrado como ${ClubApi.email ?: ""}", 15f, Ui.WHITE)
            button("Mi nivel en el club") { ClubActivity.open(ctx, ClubActivity.NIVEL) }
            title("Mis suscripciones", 18f)
            Suscripciones.estado(this@MainActivity, this, Suscripciones.MULTIMEDIA) { showTab(3) }
            Suscripciones.estado(this@MainActivity, this, Suscripciones.ENTRENAMIENTOS) { showTab(3) }
            button("Cerrar sesión") {
                ClubApi.signOut()
                Suscripciones.clear(ctx)
                Ui.toast(ctx, "Sesión cerrada")
                showTab(3)
            }
        } else {
            label("Entra para reservar, apuntarte a partidas y usar tu monedero.")
            button("Entrar o crear cuenta", primary = true) { ClubActivity.open(ctx, ClubActivity.LOGIN) }
        }

        title("Más", 20f)
        button("Buscar actualización de la app") { com.padelgrabber.util.Updater.check(this@MainActivity, silent = false) }
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (e: Exception) { "" }
        label("Padel Grabber $version", 12f, Ui.GREY)
    }
}
