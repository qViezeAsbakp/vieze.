package com.vieze.gestos

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import com.vieze.gestos.Ui.addSpaced

/** "Mis gestos": elegir qué hace cada gesto y administrar las poses propias. */
class GesturesActivity : Activity() {

    private lateinit var root: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BG
        root = Ui.column(this)
        setContentView(ScrollView(this).apply { setBackgroundColor(Ui.BG); addView(root) })
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        root.removeAllViews()
        val prefs = Prefs.get(this)
        val actions = GestureConfig.actions(prefs)
        val poses = GestureConfig.poses(prefs)

        root.addSpaced(Ui.text(this, "Mis gestos", 26f, bold = true))
        root.addSpaced(Ui.text(this, "Toca un gesto para elegir qué hace. Se guarda al instante, aunque la app esté funcionando.", 15f, Ui.MUTED))

        val moves = Ui.card(this, Ui.text(this, "Gestos con la mano (modo ✋ Manos)", 17f, bold = true))
        GestureConfig.MOVEMENTS.forEach { (id, name) ->
            moves.addView(row(name, actions[id] ?: Action.NONE) { pickAction(id, name) })
        }
        root.addSpaced(moves)

        val face = Ui.card(
            this,
            Ui.text(this, "Gestos con la cara (modo 🙂 Cara)", 17f, bold = true),
            Ui.text(this, "Se usan cuando eliges el modo Cara en la pantalla principal.", 14f, Ui.MUTED)
        )
        GestureConfig.FACE.forEach { (id, name) ->
            face.addView(row(name, actions[id] ?: Action.NONE) { pickAction(id, name) })
        }
        root.addSpaced(face)

        val custom = Ui.card(
            this,
            Ui.text(this, "Mis poses de la mano", 17f, bold = true),
            Ui.text(this, "Graba poses con tu mano (✌️, 👍, ☝️, 🤟…). Mantenlas quietas medio segundo para activarlas.", 14f, Ui.MUTED)
        )
        if (poses.isEmpty()) custom.addView(Ui.text(this, "Todavía no tienes poses grabadas.", 14f, Ui.MUTED))
        poses.forEach { p ->
            val id = "pose:${p.fingers}"
            custom.addView(row("${p.name}  ·  ${Hand.describe(p.fingers)}", actions[id] ?: Action.NONE) {
                AlertDialog.Builder(this)
                    .setTitle(p.name)
                    .setItems(arrayOf("Cambiar acción", "Borrar pose")) { _, which ->
                        if (which == 0) pickAction(id, p.name)
                        else {
                            GestureConfig.removePose(this, p.fingers)
                            render()
                        }
                    }
                    .show()
            })
        }
        custom.addView(Ui.button(this, "＋  Grabar una pose nueva", primary = true) {
            startActivity(Intent(this, RecordPoseActivity::class.java))
        })
        root.addSpaced(custom)

        root.addSpaced(Ui.button(this, "Restablecer gestos originales") {
            AlertDialog.Builder(this)
                .setMessage("¿Volver a los gestos originales y borrar tus poses?")
                .setPositiveButton("Restablecer") { _, _ -> GestureConfig.resetAll(this); render() }
                .setNegativeButton("Cancelar", null)
                .show()
        })
    }

    private fun row(name: String, action: Action, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, Ui.dp(context, 10), 0, Ui.dp(context, 10))
        addView(Ui.text(context, name, 15f, bold = true))
        addView(Ui.text(context, "→ " + action.label, 14f, if (action == Action.NONE) Ui.MUTED else Ui.OK))
        isClickable = true
        setBackgroundResource(android.R.drawable.list_selector_background)
        setOnClickListener { onClick() }
    }

    private fun pickAction(id: String, name: String) {
        val all = Action.entries
        val current = GestureConfig.actions(Prefs.get(this))[id] ?: Action.NONE
        AlertDialog.Builder(this)
            .setTitle(name)
            .setSingleChoiceItems(all.map { it.label }.toTypedArray(), all.indexOf(current)) { d, which ->
                GestureConfig.setAction(this, id, all[which])
                d.dismiss()
                render()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
