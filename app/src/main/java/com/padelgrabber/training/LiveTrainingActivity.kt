package com.padelgrabber.training

import android.Manifest
import android.app.AlertDialog
import android.media.AudioManager
import android.media.ToneGenerator
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.pose.Pose
import com.padelgrabber.analysis.FrameAnalyzer
import com.padelgrabber.util.Ui
import com.padelgrabber.util.dp
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Análisis de golpes en directo: el móvil mira al jugador, dibuja su esqueleto
 * y puntúa cada golpe que detecta.
 */
class LiveTrainingActivity : ComponentActivity(), FrameAnalyzer.Listener {

    companion object {
        const val EXTRA_STROKE = "stroke"
    }

    private lateinit var preview: PreviewView
    private lateinit var skeleton: SkeletonView
    private lateinit var hint: TextView
    private lateinit var counter: TextView
    private lateinit var resultBox: FrameLayout
    private lateinit var chipsRow: LinearLayout
    private val analyzer = FrameAnalyzer(this)
    private val executor = Executors.newSingleThreadExecutor()
    private var provider: ProcessCameraProvider? = null
    private var front = false
    private val results = ArrayList<StrokeResult>()
    private var sessionStart = System.currentTimeMillis()

    // Fases: colocarse → brazos arriba 3 s → cuenta atrás de 5 s → sesión → brazos arriba 3 s → informe
    private enum class Phase { SETUP, READY, COUNTDOWN, ACTIVE, DONE }
    @Volatile private var phase = Phase.SETUP
    private var placedSince = 0L
    private var armsSince = 0L
    private var lastArmsSeen = 0L
    private var lastGuide = ""
    private var lastSpokenGuideAt = 0L
    private lateinit var big: TextView
    private lateinit var flash: View
    private lateinit var startBtn: Button
    private var tones: ToneGenerator? = null
    private var lastBodySeen = 0L
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var selected: Stroke? = null

    private val swing by lazy {
        SwingAnalyzer(TrainingStore.rightHanded(this), selected) { r -> runOnUiThread { onStroke(r) } }
    }

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) bind() else { Ui.toast(this, "Hace falta la cámara"); finish() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selected = Stroke.byName(intent.getStringExtra(EXTRA_STROKE))
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        analyzer.jpegEnabled = false
        analyzer.poseEnabled = true
        analyzer.poseEvery = 1
        analyzer.minIntervalMs = 33
        buildUi()
        tts = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) tts?.setLanguage(Locale("es", "ES"))
        }
        tones = try { ToneGenerator(AudioManager.STREAM_MUSIC, 100) } catch (_: Exception) { null }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) bind()
        else permission.launch(Manifest.permission.CAMERA)
        showInstructions()
    }

    // ------------------------------------------------------------------ Instrucciones iniciales

    private fun overhead(s: Stroke?) = s == Stroke.BANDEJA || s == Stroke.VIBORA || s == Stroke.REMATE

    private fun showInstructions() {
        val orient = selected?.let { "${it.title}: ${it.camera}" }
            ?: "Ponte de lado respecto al móvil (de perfil), con el brazo que golpea a la vista. Para globos, bandeja, víbora y remate, algo más lejos."
        val msg = "1. Móvil en VERTICAL, quieto (trípode o apoyado) y a la altura de la cintura, más o menos a 1 m del suelo.\n\n" +
            "2. Distancia: unos 3 m (entre 2,5 y 4 m). Se te tiene que ver de cuerpo entero, de la cabeza a los pies, con algo de margen" +
            (if (overhead(selected)) " y sitio por encima para la pala." else ".") + "\n\n" +
            "3. Orientación: $orient\n\n" +
            "4. Buena luz y sin contraluz (que el sol o los focos no den de frente al móvil).\n\n" +
            "5. Cuando estés bien colocado te lo diré. Entonces, de frente al móvil, LEVANTA LOS DOS BRAZOS 3 SEGUNDOS: habrá una cuenta atrás de 5 s y empieza la sesión.\n\n" +
            "6. En cada golpe: pantallazo VERDE = bien, AMARILLO = regular, ROJO = mal, cada uno con su sonido.\n\n" +
            "7. Para terminar, vuelve a levantar los dos brazos 3 segundos y verás el informe."
        AlertDialog.Builder(this)
            .setTitle("Cómo colocarte")
            .setMessage(msg)
            .setPositiveButton("Entendido", null)
            .show()
        say("Colócate a unos tres metros del móvil, de cuerpo entero.")
    }

    private fun say(text: String, flush: Boolean = true) {
        if (ttsReady) tts?.speak(text, if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "pg")
    }

    private fun tone(type: Int, ms: Int) {
        try { tones?.startTone(type, ms) } catch (_: Exception) {}
    }

    private var saved = false

    /** Terminar: se guarda la sesión y se abre el informe (nota de 0 a 10 y acciones a tomar). */
    private fun endSession() {
        if (!saved) {
            saved = true
            if (TrainingStore.save(this, sessionStart, "directo", results)) SessionReportActivity.open(this, sessionStart)
        }
        finish()
    }

    override fun onDestroy() {
        if (!saved) { saved = true; TrainingStore.save(this, sessionStart, "directo", results) }
        provider?.unbindAll()
        analyzer.close()
        executor.shutdown()
        tts?.shutdown()
        tones?.release()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun buildUi() {
        val root = FrameLayout(this)
        root.setBackgroundColor(0xFF000000.toInt())
        preview = PreviewView(this)
        preview.scaleType = PreviewView.ScaleType.FIT_CENTER
        root.addView(preview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        skeleton = SkeletonView(this)
        skeleton.rightHanded = TrainingStore.rightHanded(this)
        root.addView(skeleton, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val top = LinearLayout(this)
        top.orientation = LinearLayout.VERTICAL
        top.setPadding(dp(10), dp(28), dp(10), dp(6))
        top.setBackgroundColor(0x990B1D33.toInt())
        val scroll = HorizontalScrollView(this)
        chipsRow = LinearLayout(this)
        chipsRow.orientation = LinearLayout.HORIZONTAL
        scroll.addView(chipsRow)
        top.addView(scroll)
        counter = TextView(this)
        counter.setTextColor(Ui.WHITE)
        counter.typeface = Ui.BOLD
        counter.textSize = 15f
        counter.setPadding(0, dp(6), 0, 0)
        top.addView(counter)
        root.addView(top, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        buildChips()

        hint = TextView(this)
        hint.setTextColor(Ui.NAVY)
        hint.typeface = Ui.BOLD
        hint.textSize = 16f
        hint.gravity = Gravity.CENTER
        hint.background = Ui.rounded(Ui.LIME, dp(12).toFloat())
        hint.setPadding(dp(14), dp(10), dp(14), dp(10))
        hint.text = "Colócate a unos 3 m, de cuerpo entero"
        root.addView(hint, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        big = TextView(this)
        big.setTextColor(Ui.WHITE)
        big.typeface = Ui.BOLD
        big.textSize = 96f
        big.gravity = Gravity.CENTER
        big.setShadowLayer(12f, 0f, 0f, 0xFF000000.toInt())
        root.addView(big, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
            topMargin = dp(90)
        })

        resultBox = FrameLayout(this)
        root.addView(resultBox, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            leftMargin = dp(10); rightMargin = dp(10); bottomMargin = dp(80)
        })

        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER
        fun b(text: String, primary: Boolean, onClick: () -> Unit): Button {
            val btn = Button(this)
            btn.text = text
            btn.isAllCaps = false
            btn.typeface = Ui.BOLD
            btn.setTextColor(if (primary) Ui.NAVY else Ui.WHITE)
            btn.background = Ui.rounded(if (primary) Ui.LIME else 0xCC132B4A.toInt(), dp(12).toFloat())
            btn.setPadding(dp(16), 0, dp(16), 0)
            btn.setOnClickListener { onClick() }
            bar.addView(btn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(52)).apply { leftMargin = dp(6); rightMargin = dp(6) })
            return btn
        }
        b("Girar cámara", false) { front = !front; bind() }
        startBtn = b("Empezar ya", false) { if (phase == Phase.SETUP || phase == Phase.READY) startCountdown() }
        b("Terminar e informe", true) { endSession() }
        root.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            bottomMargin = dp(16)
        })
        // Pantallazo de color en cada golpe (encima de todo, sin tocar los toques)
        flash = View(this)
        flash.alpha = 0f
        flash.isClickable = false
        root.addView(flash, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        updateCounter()
    }

    private fun buildChips() {
        chipsRow.removeAllViews()
        val options = listOf<Stroke?>(null) + Stroke.values().toList()
        for (s in options) {
            val t = TextView(this)
            t.text = s?.title ?: "Automático"
            t.typeface = Ui.BOLD
            t.textSize = 14f
            val sel = s == selected
            t.setTextColor(if (sel) Ui.NAVY else Ui.WHITE)
            t.background = Ui.rounded(if (sel) Ui.LIME else Ui.NAVY3, dp(16).toFloat())
            t.setPadding(dp(12), dp(6), dp(12), dp(6))
            t.setOnClickListener {
                selected = s
                swing.fixedStroke = s
                buildChips()
            }
            chipsRow.addView(t, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
        }
    }

    private fun bind() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val p = future.get()
                provider = p
                val rot = preview.display?.rotation ?: 0
                val selector = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                    .build()
                val pv = Preview.Builder().setResolutionSelector(selector).setTargetRotation(rot).build()
                pv.setSurfaceProvider(preview.surfaceProvider)
                val an = ImageAnalysis.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                            .setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                            .build()
                    )
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setTargetRotation(rot)
                    .build()
                an.setAnalyzer(executor, analyzer)
                p.unbindAll()
                p.bindToLifecycle(
                    this,
                    if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA,
                    pv, an
                )
                skeleton.mirror = front
                swing.reset()
            } catch (e: Exception) {
                Ui.toast(this, "No se pudo abrir la cámara: ${e.message}")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onPose(pose: Pose, width: Int, height: Int, wallMs: Long) {
        val f = PoseFrame.from(pose, wallMs, width, height)
        skeleton.frame = f
        if (f.hasBody) lastBodySeen = SystemClock.uptimeMillis()
        val ph = phase
        if (ph == Phase.ACTIVE) swing.add(f)
        val guide = if (ph == Phase.SETUP || ph == Phase.READY) placement(f) else null
        val arms = bothArmsUp(f)
        runOnUiThread { onFrameUi(guide, arms, wallMs) }
    }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    /** ¿Está bien colocado? null = sí; si no, qué tiene que corregir. */
    private fun placement(f: PoseFrame): String? {
        val nose = f[J.NOSE]
        if (!f.hasBody || nose == null) return "Ponte delante del móvil, a unos 3 m, de cuerpo entero"
        val ls = f[J.L_SH]!!
        val rs = f[J.R_SH]!!
        val shY = (ls.y + rs.y) / 2f
        val ankles = listOfNotNull(f[J.L_AN], f[J.R_AN])
        if (ankles.isEmpty()) return "Aléjate un poco: se tienen que ver los pies"
        val h = f.height.toFloat()
        val w = f.width.toFloat()
        val top = nose.y - (shY - nose.y) * 0.9f
        val bottom = ankles.maxOf { it.y }
        val frac = (bottom - top) / h
        val maxFrac = if (overhead(selected)) 0.72f else 0.85f
        if (top < h * 0.02f) return "Aléjate un poco o baja el móvil: se corta la cabeza"
        if (bottom > h * 0.985f) return "Aléjate un poco o sube el móvil: se cortan los pies"
        if (frac < 0.38f) return "Acércate: estás demasiado lejos (más de 4 m)"
        if (frac > maxFrac) return if (overhead(selected)) "Aléjate un poco: deja sitio por encima para la pala" else "Aléjate un poco: estás demasiado cerca"
        val cx = (ls.x + rs.x) / 2f / w
        if (cx < 0.25f || cx > 0.75f) return "Ponte en el centro de la imagen"
        return null
    }

    /** Los dos brazos por encima de la cabeza (muñecas sobre la nariz y codos sobre los hombros). */
    private fun bothArmsUp(f: PoseFrame): Boolean {
        val nose = f[J.NOSE] ?: return false
        val ls = f[J.L_SH] ?: return false
        val rs = f[J.R_SH] ?: return false
        val lw = f[J.L_WR] ?: return false
        val rw = f[J.R_WR] ?: return false
        val head = ((ls.y + rs.y) / 2f - nose.y).coerceAtLeast(1f)
        if (lw.y > nose.y - head * 0.3f || rw.y > nose.y - head * 0.3f) return false
        val le = f[J.L_EL]
        val re = f[J.R_EL]
        if (le != null && le.y > ls.y) return false
        if (re != null && re.y > rs.y) return false
        return true
    }

    private fun onFrameUi(guide: String?, arms: Boolean, t: Long) {
        val now = SystemClock.uptimeMillis()
        when (phase) {
            Phase.SETUP, Phase.READY -> {
                if (guide != null) {
                    placedSince = 0
                    if (phase == Phase.READY && now - lastArmsSeen > 1500) phase = Phase.SETUP
                    showHint(guide)
                    // Lo dice en voz alta si cambia o cada 6 s
                    if (guide != lastGuide || now - lastSpokenGuideAt > 6000) {
                        lastGuide = guide; lastSpokenGuideAt = now; say(guide)
                    }
                } else {
                    if (placedSince == 0L) placedSince = now
                    if (phase == Phase.SETUP && now - placedSince > 1200) {
                        phase = Phase.READY
                        lastGuide = ""
                        tone(ToneGenerator.TONE_PROP_ACK, 200)
                        say("Bien colocado. De frente al móvil, levanta los dos brazos durante tres segundos para empezar.")
                    }
                    if (phase == Phase.READY) showHint("✓ Bien colocado · levanta los DOS BRAZOS 3 s para empezar")
                    else showHint("Quieto un momento…")
                }
                if (phase == Phase.READY) holdArms(arms, now) { startCountdown() }
            }
            Phase.ACTIVE -> {
                hint.visibility = if (now - lastBodySeen > 1500) View.VISIBLE else View.GONE
                if (hint.visibility == View.VISIBLE) hint.text = "No te veo: vuelve a ponerte de cuerpo entero"
                holdArms(arms, now) { finishByGesture() }
            }
            else -> {}
        }
    }

    private fun showHint(text: String) {
        hint.text = text
        hint.visibility = View.VISIBLE
    }

    /** Brazos arriba 3 s seguidos (se perdona 0,6 s sin verlos). Muestra los segundos que faltan. */
    private fun holdArms(arms: Boolean, now: Long, done: () -> Unit) {
        if (arms) {
            if (armsSince == 0L) armsSince = now
            lastArmsSeen = now
            val left = 3 - ((now - armsSince) / 1000).toInt()
            big.text = if (left > 0) "🙌 $left" else ""
            if (now - armsSince >= 3000) {
                armsSince = 0
                big.text = ""
                done()
            }
        } else if (armsSince != 0L && now - lastArmsSeen > 600) {
            armsSince = 0
            big.text = ""
        }
    }

    private fun startCountdown() {
        if (phase == Phase.COUNTDOWN || phase == Phase.ACTIVE) return
        phase = Phase.COUNTDOWN
        hint.visibility = View.GONE
        startBtn.visibility = View.GONE
        armsSince = 0
        for (k in 0..5) {
            handler.postDelayed({
                if (phase != Phase.COUNTDOWN) return@postDelayed
                val n = 5 - k
                if (n > 0) {
                    big.text = n.toString()
                    tone(ToneGenerator.TONE_PROP_BEEP, 150)
                    say(n.toString())
                } else {
                    big.text = "¡YA!"
                    tone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 400)
                    say("¡Ya!")
                    startActive()
                    handler.postDelayed({ if (big.text == "¡YA!") big.text = "" }, 1200)
                }
            }, k * 1000L)
        }
    }

    /** Fotos de los golpes para el informe. */
    @Volatile private var photos: StrokePhotos? = null

    override fun onFrame(nv21: ByteArray, width: Int, height: Int, rotation: Int, wallMs: Long) {
        if (phase == Phase.ACTIVE) photos?.add(nv21, width, height, rotation, wallMs)
    }

    private fun startActive() {
        sessionStart = System.currentTimeMillis()
        photos = StrokePhotos(this, sessionStart.toString())
        results.clear()
        swing.reset()
        phase = Phase.ACTIVE
        armsSince = 0
        updateCounter()
    }

    /** Fin por el gesto: se quitan los "golpes" que haya podido contar al levantar los brazos. */
    private fun finishByGesture() {
        val cut = SystemClock.uptimeMillis() - 4500
        results.removeAll { it.t >= cut }
        phase = Phase.DONE
        tone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 600)
        say("Sesión terminada")
        big.text = "FIN"
        handler.postDelayed({ endSession() }, 1200)
    }

    /** Pantallazo fuerte del color del golpe que se va apagando. */
    private fun flashColor(color: Int) {
        flash.animate().cancel()
        flash.setBackgroundColor(color)
        flash.alpha = 0.85f
        flash.animate().alpha(0f).setStartDelay(350).setDuration(650).start()
    }

    private fun onStroke(r: StrokeResult) {
        if (phase != Phase.ACTIVE) return
        results.add(r)
        photos?.let { ph -> Thread { r.image = ph.save(r.t) }.start() }
        resultBox.removeAllViews()
        resultBox.addView(ResultCard.view(this, r, compact = true))
        updateCounter()
        // Verde = bien (≥ 80), amarillo = regular (60-79), rojo = mal (< 60); cada uno con su sonido
        when {
            r.score >= 80 -> { flashColor(0xFF22C55E.toInt()); tone(ToneGenerator.TONE_PROP_ACK, 300) }
            r.score >= 60 -> { flashColor(0xFFFFD60A.toInt()); tone(ToneGenerator.TONE_PROP_BEEP2, 300) }
            else -> { flashColor(0xFFFF3B30.toInt()); tone(ToneGenerator.TONE_SUP_ERROR, 450) }
        }
        // El consejo se dice después del sonido, solo si no ha sido un buen golpe
        val tip = r.tips.firstOrNull()
        if (r.score < 80 && tip != null) handler.postDelayed({ say(tip) }, 700)
    }

    private fun updateCounter() {
        val who = Students.current(this).name
        if (results.isEmpty()) {
            counter.text = "$who · golpea normal: la app detecta cada golpe sola."
            return
        }
        val avg = results.map { it.score }.average().toInt()
        counter.text = "$who · golpes: ${results.size} · media $avg/100 · mejor ${results.maxOf { it.score }}/100"
    }
}
