package com.vieze.gestos

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private val bg = Color.parseColor("#0F1218")
    private val card = Color.parseColor("#181C25")
    private val muted = Color.parseColor("#9AA4B5")
    private val accent = Color.parseColor("#3B6EF0")
    private val okColor = Color.parseColor("#3CCF8E")
    private val errColor = Color.parseColor("#FF6B6B")

    private lateinit var camStatus: TextView
    private lateinit var camBtn: Button
    private lateinit var notifRow: View
    private lateinit var notifStatus: TextView
    private lateinit var accStatus: TextView
    private lateinit var accBtn: Button
    private lateinit var startBtn: Button
    private lateinit var stateText: TextView
    private lateinit var modeText: TextView
    private lateinit var modeButtons: Pair<Button, Button>

    private fun setMode(m: Mode) {
        prefs.edit().putString("mode", m.name).apply()
        updateUi()
    }
    private val prefs by lazy { Prefs.get(this) }
    private val refresh: () -> Unit = { runOnUiThread { updateUi() } }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun text(s: String, size: Float = 15f, color: Int = Color.WHITE, bold: Boolean = false) =
        TextView(this).apply {
            text = s; textSize = size; setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setLineSpacing(0f, 1.15f)
        }

    private fun button(s: String, primary: Boolean = false, onClick: () -> Unit) = Button(this).apply {
        text = s; isAllCaps = false; textSize = 15f
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(if (primary) accent else Color.parseColor("#2A3142"))
        }
        setPadding(dp(14), dp(10), dp(14), dp(10))
        setOnClickListener { onClick() }
    }

    private fun cardView(vararg children: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(card) }
        setPadding(dp(16), dp(14), dp(16), dp(14))
        children.forEach { c ->
            addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(24), dp(18), dp(24))
            setBackgroundColor(bg)
        }
        fun add(v: View) = root.addView(v, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

        add(text("Vieze Gestos", 26f, bold = true))
        add(text("Controla tu lector de manga, Reels, TikTok y otras apps moviendo la mano frente a la cámara, aunque estés fuera de esta app.", 15f, muted))

        // Paso 1: cámara
        camStatus = text("", 15f, bold = true)
        camBtn = button("Dar permiso de cámara") { askCamera() }
        add(cardView(text("1 · Cámara", 17f, bold = true), camStatus, camBtn))

        // Paso 2: notificaciones (Android 13+)
        notifStatus = text("", 15f, bold = true)
        notifRow = cardView(
            text("2 · Notificaciones", 17f, bold = true),
            text("Para mostrar el aviso con los botones Pausar y Detener.", 14f, muted),
            notifStatus,
            button("Permitir notificaciones") {
                if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
            }
        )
        add(notifRow)

        // Paso 3: accesibilidad
        accStatus = text("", 15f, bold = true)
        accBtn = button("Activar accesibilidad") { showAccessibilityHelp() }
        add(cardView(
            text("3 · Permiso para controlar otras apps", 17f, bold = true),
            text("Android pide activar \"Vieze Gestos\" en Accesibilidad para poder deslizar y pulsar Atrás por ti. La app no lee lo que hay en tu pantalla.", 14f, muted),
            accStatus, accBtn
        ))

        // Iniciar / detener
        stateText = text("", 16f, bold = true).apply { gravity = Gravity.CENTER }
        startBtn = button("▶  Iniciar control por gestos", primary = true) { toggleService() }.apply { textSize = 18f }
        add(cardView(stateText, startBtn))

        // Modo
        modeText = text("", 15f)
        val manosBtn = button("✋  Manos") { setMode(Mode.MANOS) }
        val caraBtn = button("🙂  Cara") { setMode(Mode.CARA) }
        modeButtons = manosBtn to caraBtn
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(manosBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
            addView(caraBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6) })
        }
        add(cardView(
            text("Controlar con", 17f, bold = true), modeRow, modeText,
            button("👀  Probar detección (ver qué detecta)") {
                startActivity(Intent(this, TestActivity::class.java))
            }
        ))

        // Gestos
        add(cardView(
            text("Gestos con la mano", 17f, bold = true),
            text(
                "⬆️ ⬇️  Mano arriba / abajo → deslizar (siguiente / anterior)\n" +
                "☝️  Un dedo arriba / abajo → volumen\n" +
                "☝️👇  Doblar el índice (bajar el dedo) → siguiente\n" +
                "🔄  Girar la muñeca → asígnale lo que quieras\n" +
                "⬅️ ➡️  Mano a un lado → pasar página\n" +
                "🔙  Echa la mano hacia atrás → Atrás\n" +
                "✊  Puño medio segundo → pausar / reanudar\n" +
                "🤏  Junta pulgar e índice y mueve la mano → arrastra la pantalla como con el dedo\n" +
                "✌️  ¡Y tus propias poses!",
                15f
            ),
            button("✏️  Cambiar gestos y grabar mis poses", primary = true) {
                startActivity(Intent(this, GesturesActivity::class.java))
            },
            text("Consejo: celular frente a ti, mano a 30–50 cm y buena luz. Movimientos cortos y rápidos con la mano abierta.", 13f, muted)
        ))

        // Ajustes
        val sensLabel = text("", 15f)
        fun setSensLabel(v: Float) { sensLabel.text = "Sensibilidad: %.1f (más alto = movimientos más cortos)".format(v) }
        setSensLabel(Prefs.sensitivity(prefs))
        val seek = SeekBar(this).apply {
            max = 15
            progress = ((Prefs.sensitivity(prefs) - 0.5f) * 10).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = 0.5f + p / 10f
                    setSensLabel(v)
                    prefs.edit().putFloat("sens", v).apply()
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        val vib = Switch(this).apply {
            text = "Vibrar al detectar un gesto"; textSize = 15f; setTextColor(Color.WHITE)
            isChecked = Prefs.vibrate(prefs)
            setOnCheckedChangeListener { _: CompoundButton, c: Boolean -> prefs.edit().putBoolean("vibrate", c).apply() }
        }
        val pinchSw = Switch(this).apply {
            text = "🤏 Pellizcar y arrastrar"; textSize = 15f; setTextColor(Color.WHITE)
            isChecked = Prefs.pinch(prefs)
            setOnCheckedChangeListener { _: CompoundButton, c: Boolean -> prefs.edit().putBoolean("pinch", c).apply() }
        }
        val cursorSw = Switch(this).apply {
            text = "🎯 Puntero en el aire (☝️ mueve, pellizco rápido = tocar)"; textSize = 15f; setTextColor(Color.WHITE)
            isChecked = Prefs.cursor(prefs)
            setOnCheckedChangeListener { _: CompoundButton, c: Boolean -> prefs.edit().putBoolean("cursor", c).apply() }
        }
        add(cardView(text("Ajustes", 17f, bold = true), sensLabel, seek, pinchSw, cursorSw, vib))

        setContentView(ScrollView(this).apply { setBackgroundColor(bg); addView(root) })
    }

    override fun onResume() {
        super.onResume()
        GestureService.listeners.add(refresh)
        updateUi()
    }

    override fun onPause() {
        GestureService.listeners.remove(refresh)
        super.onPause()
    }

    private fun hasCamera() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    private fun hasNotif() = Build.VERSION.SDK_INT < 33 ||
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun accessibilityEnabled(): Boolean {
        if (ControlAccessibilityService.isActive) return true
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return enabled.split(':').any { it.startsWith("$packageName/") }
    }

    private fun updateUi() {
        val mode = Prefs.mode(prefs)
        fun paint(b: Button, on: Boolean) {
            b.background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(if (on) accent else Color.parseColor("#2A3142"))
            }
        }
        paint(modeButtons.first, mode == Mode.MANOS)
        paint(modeButtons.second, mode == Mode.CARA)
        modeText.text = if (mode == Mode.CARA)
            "😮 Boca abierta → siguiente · 🤨 Cejas arriba → anterior · ⬅️ Girar la cabeza → Atrás. Cámbialos en \"Mis gestos\"."
        else
            "Mueve la mano, pellizca y arrastra, usa tus poses o activa el 🎯 puntero en Ajustes."
        modeText.setTextColor(muted)

        val cam = hasCamera()
        camStatus.text = if (cam) "✅ Permiso concedido" else "❌ Falta el permiso"
        camStatus.setTextColor(if (cam) okColor else errColor)
        camBtn.visibility = if (cam) View.GONE else View.VISIBLE

        notifRow.visibility = if (Build.VERSION.SDK_INT >= 33 && !hasNotif()) View.VISIBLE else View.GONE
        notifStatus.text = "❌ Sin permiso (opcional, recomendado)"
        notifStatus.setTextColor(errColor)

        val acc = accessibilityEnabled()
        accStatus.text = if (acc) "✅ Activado" else "❌ Desactivado"
        accStatus.setTextColor(if (acc) okColor else errColor)
        accBtn.visibility = if (acc) View.GONE else View.VISIBLE

        val running = GestureService.running
        startBtn.text = if (running) "■  Detener" else "▶  Iniciar control por gestos"
        stateText.text = when {
            GestureService.lastError != null && !running -> "⚠️ " + GestureService.lastError
            running && GestureService.paused -> "⏸ En pausa (cierra el puño para seguir)"
            running -> "🟢 Activo: ya puedes salir de la app\n" + (GestureService.lastGesture ?: "")
            else -> "Detenido"
        }
        stateText.setTextColor(if (GestureService.lastError != null && !running) errColor else Color.WHITE)
    }

    private fun toggleService() {
        if (GestureService.running) { GestureService.stop(this); return }
        if (!hasCamera()) { askCamera(); return }
        if (!accessibilityEnabled()) {
            AlertDialog.Builder(this)
                .setTitle("Falta un permiso")
                .setMessage("Sin el permiso de Accesibilidad la app ve tu mano pero no puede deslizar ni pulsar Atrás en otras apps.")
                .setPositiveButton("Activarlo") { _, _ -> showAccessibilityHelp() }
                .setNegativeButton("Iniciar igual") { _, _ -> startService() }
                .show()
            return
        }
        startService()
    }

    private fun startService() {
        GestureService.lastError = null
        try {
            GestureService.start(this)
            Toast.makeText(this, "Listo. Ya puedes abrir tu app de manga o Reels.", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            GestureService.lastError = "No se pudo iniciar: ${e.message}"
        }
        updateUi()
    }

    private fun askCamera() {
        if (hasCamera()) return
        val denied = prefs.getBoolean("camAsked", false) && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
        if (denied) {
            AlertDialog.Builder(this)
                .setTitle("Permiso de cámara bloqueado")
                .setMessage("Abre Permisos → Cámara y elige \"Permitir solo mientras se usa la app\".")
                .setPositiveButton("Abrir ajustes") { _, _ -> openAppSettings() }
                .setNegativeButton("Cancelar", null)
                .show()
        } else {
            prefs.edit().putBoolean("camAsked", true).apply()
            requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_CAMERA)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_CAMERA && grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Sin cámara la app no puede ver tu mano", Toast.LENGTH_LONG).show()
        }
        updateUi()
    }

    private fun showAccessibilityHelp() {
        val restricted = if (Build.VERSION.SDK_INT >= 33)
            "\n\nSi aparece \"Ajuste restringido\" (pasa con apps instaladas fuera de la Play Store):\n" +
            "  a) Pulsa \"Info de la app\" abajo.\n" +
            "  b) Toca el menú ⋮ (arriba a la derecha) → \"Permitir ajustes restringidos\".\n" +
            "  c) Vuelve y actívalo de nuevo."
        else ""
        AlertDialog.Builder(this)
            .setTitle("Activar en Accesibilidad")
            .setMessage(
                "1. Pulsa \"Abrir Accesibilidad\".\n" +
                "2. Busca \"Vieze Gestos\" (a veces dentro de \"Apps instaladas\" o \"Servicios descargados\").\n" +
                "3. Actívalo y acepta." + restricted
            )
            .setPositiveButton("Abrir Accesibilidad") { _, _ ->
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            .setNeutralButton("Info de la app") { _, _ -> openAppSettings() }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun openAppSettings() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }

    companion object {
        private const val REQ_CAMERA = 1
        private const val REQ_NOTIF = 2
    }
}
