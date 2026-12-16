package com.vieze.gestos

import android.Manifest
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.camera.view.PreviewView
import com.vieze.gestos.Ui.addSpaced

/**
 * Graba una pose nueva: muestra la cámara, lee qué dedos tienes estirados y,
 * cuando mantienes la misma pose 1,5 s, la guarda.
 */
class RecordPoseActivity : ComponentActivity() {

    private var tracker: Tracker? = null
    private lateinit var status: TextView
    private lateinit var detail: TextView
    private var candidate: String? = null
    private var since = 0L
    private var done = false
    private var restartService = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BG

        val root = Ui.column(this)
        root.addSpaced(Ui.text(this, "Grabar pose", 24f, bold = true))
        root.addSpaced(Ui.text(this, "Pon la mano frente a la cámara frontal con la pose que quieras (✌️, 👍, ☝️…) y mantenla quieta.", 15f, Ui.MUTED))

        val preview = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        val frame = FrameLayout(this).apply { addView(preview, FrameLayout.LayoutParams(-1, -1)) }
        root.addView(frame, LinearLayout.LayoutParams(-1, Ui.dp(this, 320)).apply { bottomMargin = Ui.dp(this@RecordPoseActivity, 14) })

        status = Ui.text(this, "Buscando tu mano…", 20f, bold = true).apply { gravity = Gravity.CENTER }
        detail = Ui.text(this, "", 15f, Ui.MUTED).apply { gravity = Gravity.CENTER }
        root.addSpaced(status)
        root.addSpaced(detail)
        root.addSpaced(Ui.button(this, "Cancelar") { finish() })
        setContentView(root)

        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Primero da permiso de cámara en la pantalla principal", Toast.LENGTH_LONG).show()
            finish(); return
        }
        // La cámara solo la puede usar uno a la vez: pausamos el servicio mientras grabas.
        if (GestureService.running) { restartService = true; GestureService.stop(this) }

        previewView = preview
        tracker = newTracker()
        // Pequeña espera para que el servicio suelte la cámara.
        window.decorView.postDelayed({ tracker?.start() }, if (restartService) 600 else 0)
    }

    private fun onHand(hand: List<P>?, t: Long) {
        if (done) return
        if (hand == null) {
            candidate = null
            status.text = "Buscando tu mano…"; detail.text = ""
            return
        }
        val f = Hand.fingers(hand)
        when {
            Hand.UNKNOWN in f -> {
                candidate = null
                status.text = "Casi… estira o dobla bien los dedos"
                detail.text = "Gira la palma hacia la cámara"
            }
            !Hand.isRecordable(f) -> {
                candidate = null
                status.text = if (Hand.isFist(f)) "✊ El puño ya es un gesto" else "🖐 La mano abierta se usa para los movimientos"
                detail.text = "Prueba otra pose"
            }
            else -> {
                if (f != candidate) { candidate = f; since = t }
                val held = t - since
                val left = ((HOLD_MS - held).coerceAtLeast(0) / 100) / 10f
                status.text = "${Hand.emojiFor(f)}  Mantén la pose… $left s"
                detail.text = Hand.describe(f)
                if (held >= HOLD_MS) { done = true; save(f) }
            }
        }
    }

    private fun save(f: String) {
        tracker?.stop(); tracker = null
        val existing = GestureConfig.poses(Prefs.get(this)).firstOrNull { it.fingers == f }
        val input = EditText(this).apply {
            setText(existing?.name ?: "${Hand.emojiFor(f)} Mi pose")
            inputType = InputType.TYPE_CLASS_TEXT
            setSelectAllOnFocus(true)
        }
        val all = Action.entries
        var chosen = Action.NONE
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Ui.dp(context, 20)
            setPadding(pad, pad / 2, pad, 0)
            addView(TextView(context).apply { text = Hand.describe(f) + if (existing != null) "\n(Ya tenías esta pose: se reemplaza)" else "" })
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("Pose grabada ${Hand.emojiFor(f)}")
            .setView(box)
            .setPositiveButton("Elegir acción") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("¿Qué hace esta pose?")
                    .setSingleChoiceItems(all.map { it.label }.toTypedArray(), -1) { d, which ->
                        chosen = all[which]
                        val name = input.text.toString().trim().ifEmpty { "${Hand.emojiFor(f)} Mi pose" }
                        GestureConfig.addPose(this, CustomPose(f, name), chosen)
                        Toast.makeText(this, "Guardada: $name → ${chosen.label}", Toast.LENGTH_LONG).show()
                        d.dismiss()
                        finish()
                    }
                    .setOnCancelListener { finish() }
                    .show()
            }
            .setNegativeButton("Repetir") { _, _ -> restart() }
            .setOnCancelListener { finish() }
            .show()
    }

    private lateinit var previewView: PreviewView

    private fun restart() {
        done = false; candidate = null
        status.text = "Buscando tu mano…"; detail.text = ""
        tracker = newTracker().also { it.start() }
    }

    private fun newTracker() = Tracker(
        this, this, Mode.MANOS, previewView,
        onError = { msg -> runOnUiThread { status.text = "⚠️ $msg" } },
        onHand = { hand, t -> runOnUiThread { onHand(hand, t) } },
    )

    override fun onDestroy() {
        tracker?.stop(); tracker = null
        if (restartService && isFinishing) GestureService.start(applicationContext)
        super.onDestroy()
    }

    companion object { private const val HOLD_MS = 1500L }
}
