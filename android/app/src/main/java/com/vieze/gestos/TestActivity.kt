package com.vieze.gestos

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.camera.view.PreviewView
import com.vieze.gestos.Ui.addSpaced

/**
 * "Probar detección": muestra la cámara y, en vivo, lo que la app está leyendo
 * y qué gesto detecta. No ejecuta acciones.
 */
class TestActivity : ComponentActivity() {

    private var tracker: Tracker? = null
    private lateinit var readout: TextView
    private lateinit var lastView: TextView
    private val hands = GestureDetector()
    private val pinch = PinchTracker()
    private val face = FaceGestureDetector()
    private var restartService = false
    private var names: Map<String, String> = emptyMap()
    private var history = ArrayDeque<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BG
        val prefs = Prefs.get(this)
        val mode = Prefs.mode(prefs)
        hands.sensitivity = Prefs.sensitivity(prefs)
        face.sensitivity = Prefs.sensitivity(prefs)
        val poses = GestureConfig.poses(prefs)
        hands.customPoses = poses.map { it.fingers }.toSet()
        names = GestureConfig.MOVEMENTS.toMap() + GestureConfig.FACE.toMap() + poses.associate { "pose:${it.fingers}" to it.name }

        val root = Ui.column(this)
        root.addSpaced(Ui.text(this, "Probar detección · " + if (mode == Mode.CARA) "🙂 Cara" else "✋ Manos", 22f, bold = true))
        root.addSpaced(Ui.text(this, "Aquí no se hace ninguna acción: solo ves lo que la app detecta.", 14f, Ui.MUTED))

        val preview = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        val frame = FrameLayout(this).apply { addView(preview, FrameLayout.LayoutParams(-1, -1)) }
        root.addView(frame, LinearLayout.LayoutParams(-1, Ui.dp(this, 260)).apply { bottomMargin = Ui.dp(this@TestActivity, 12) })

        lastView = Ui.text(this, "Último gesto: —", 18f, Ui.OK, bold = true)
        readout = Ui.text(this, "Iniciando cámara…", 15f).apply { typeface = Typeface.MONOSPACE }
        root.addSpaced(lastView)
        root.addSpaced(Ui.card(this, readout))
        root.addSpaced(Ui.button(this, "Cerrar") { finish() })
        setContentView(ScrollView(this).apply { setBackgroundColor(Ui.BG); addView(root) })

        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Primero da permiso de cámara", Toast.LENGTH_LONG).show()
            finish(); return
        }
        if (GestureService.running) { restartService = true; GestureService.stop(this) }
        tracker = Tracker(
            this, this, mode, preview,
            onError = { msg -> runOnUiThread { readout.text = "⚠️ $msg" } },
            onHand = { h, t -> val txt = handText(h, t); runOnUiThread { readout.text = txt } },
            onFace = { f, t -> val txt = faceText(f, t); runOnUiThread { readout.text = txt } },
        )
        window.decorView.postDelayed({ tracker?.start() }, if (restartService) 600 else 0)
    }

    private fun fired(id: String) = runOnUiThread {
        history.addFirst(names[id] ?: id)
        while (history.size > 4) history.removeLast()
        lastView.text = "Último gesto: " + history.first() +
            if (history.size > 1) "\n" + history.drop(1).joinToString("\n") { "  antes: $it" } else ""
    }

    private fun bar(v: Float, th: Float? = null): String {
        val n = (v.coerceIn(0f, 1f) * 12).toInt()
        val b = "█".repeat(n) + "·".repeat(12 - n)
        return "$b %.2f".format(v) + (th?.let { if (v > it) " ✅" else "" } ?: "")
    }

    private fun handText(h: List<P>?, t: Long): String {
        if (h == null) { hands.lost(); pinch.reset(); return "No veo tu mano ✋\nAcércala y que haya buena luz." }
        val f = Hand.fingers(h)
        val ev = pinch.update(h)
        if (ev is PinchTracker.Event.Start) fired("🤏 Pellizco")
        if (!pinch.pinching) hands.update(h, t)?.let { fired(it) }
        val fingers = Hand.FINGER_NAMES.indices.joinToString("  ") { i ->
            Hand.FINGER_NAMES[i].take(3) + when (f[i]) { '1' -> "↑"; '0' -> "↓"; else -> "?" }
        }
        return "Mano detectada ✅\n" +
            "Dedos: $fingers\n" +
            "Pellizco: " + bar((1f - pinch.ratio(h)).coerceIn(0f, 1f), 1f - PinchTracker.CLOSE) +
            "\nTamaño mano: %.2f (más grande = más cerca)".format((Hand.d(h[0], h[9]) + Hand.d(h[5], h[17])) / 2f) +
            "\nGiro muñeca: %.0f°".format(hands.handAngle(h))
    }

    private fun faceText(fd: FaceData?, t: Long): String {
        if (fd == null) { face.lost(); return "No veo tu cara 🙂\nMira al celular con buena luz." }
        face.update(fd, t)?.let { fired(it) }
        val r = FaceGestureDetector.read(fd)
        val s = face.sensitivity
        fun th(b: Float) = (b / s).coerceIn(0.12f, 0.95f)
        return "Cara detectada ✅\n" +
            "Boca     " + bar(r.boca, th(0.45f)) + "\n" +
            "Cejas    " + bar(r.cejas, th(0.55f)) + "\n" +
            "Sonrisa  " + bar(r.sonrisa, th(0.6f)) + "\n" +
            "Ojo izq  " + bar(r.ojoIzq * 3f) + "\n" +
            "Ojo der  " + bar(r.ojoDer * 3f) + "\n" +
            "Giro     " + when {
                r.giro < -th(0.45f) -> "⬅️ izquierda ✅"
                r.giro > th(0.45f) -> "➡️ derecha ✅"
                else -> "de frente"
            } + " (%.2f)".format(r.giro)
    }

    override fun onDestroy() {
        tracker?.stop(); tracker = null
        if (restartService && isFinishing) GestureService.start(applicationContext)
        super.onDestroy()
    }
}
