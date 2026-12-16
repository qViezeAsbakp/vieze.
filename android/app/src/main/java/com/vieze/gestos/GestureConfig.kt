package com.vieze.gestos

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Lo que puede hacer un gesto. */
enum class Action(val label: String) {
    NONE("Nada"),
    SWIPE_UP("Deslizar hacia arriba (siguiente)"),
    SWIPE_DOWN("Deslizar hacia abajo (anterior)"),
    SWIPE_LEFT("Deslizar a la izquierda"),
    SWIPE_RIGHT("Deslizar a la derecha"),
    BACK("Atrás"),
    HOME("Ir al inicio"),
    RECENTS("Apps recientes"),
    TAP_CENTER("Tocar el centro (pausar video)"),
    DOUBLE_TAP("Doble toque (me gusta)"),
    NOTIFICATIONS("Abrir notificaciones"),
    VOLUME_UP("Subir volumen"),
    VOLUME_DOWN("Bajar volumen"),
    PLAY_PAUSE("Música: reproducir / pausar"),
    NEXT_TRACK("Música: siguiente canción"),
    PREV_TRACK("Música: canción anterior"),
    SCREENSHOT("Captura de pantalla"),
    LOCK_SCREEN("Bloquear pantalla"),
    TOGGLE_PAUSE("Pausar / reanudar los gestos");

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: NONE
    }
}

data class CustomPose(val fingers: String, val name: String)

/** Gestos y acciones guardados en el celular. */
object GestureConfig {
    val MOVEMENTS = listOf(
        "mov:arriba" to "⬆️ Mover la mano arriba",
        "mov:abajo" to "⬇️ Mover la mano abajo",
        "mov:izquierda" to "⬅️ Mover la mano a la izquierda",
        "mov:derecha" to "➡️ Mover la mano a la derecha",
        "mov:atras" to "🔙 Echar la mano hacia atrás",
        "mov:adelante" to "🫸 Empujar la mano hacia la cámara",
        "mov:girar_izq" to "↪️ Girar la muñeca a la izquierda",
        "mov:girar_der" to "↩️ Girar la muñeca a la derecha",
        "dedo:arriba" to "☝️⬆️ Un dedo hacia arriba",
        "dedo:abajo" to "☝️⬇️ Un dedo hacia abajo",
        "dedo:izquierda" to "☝️⬅️ Un dedo a la izquierda",
        "dedo:derecha" to "☝️➡️ Un dedo a la derecha",
        "dedo:doblar" to "☝️👇 Bajar (doblar) el dedo índice",
        "dedo:estirar" to "☝️👆 Subir (estirar) el dedo índice",
        "pose:puno" to "✊ Puño (mantener)",
    )

    val FACE = listOf(
        "cara:boca" to "😮 Abrir la boca",
        "cara:cejas" to "🤨 Levantar las cejas",
        "cara:sonrisa" to "😁 Sonreír",
        "cara:guino_izq" to "😉 Guiñar el ojo izquierdo",
        "cara:guino_der" to "😉 Guiñar el ojo derecho",
        "cara:izquierda" to "⬅️ Girar la cabeza a la izquierda",
        "cara:derecha" to "➡️ Girar la cabeza a la derecha",
    )

    private val DEFAULTS = mapOf(
        "cara:boca" to Action.SWIPE_UP,
        "cara:cejas" to Action.SWIPE_DOWN,
        "cara:izquierda" to Action.BACK,
        "mov:arriba" to Action.SWIPE_UP,
        "mov:abajo" to Action.SWIPE_DOWN,
        "mov:izquierda" to Action.SWIPE_LEFT,
        "mov:derecha" to Action.SWIPE_RIGHT,
        "mov:atras" to Action.BACK,
        "mov:adelante" to Action.TAP_CENTER,
        "pose:puno" to Action.TOGGLE_PAUSE,
        "dedo:arriba" to Action.VOLUME_UP,
        "dedo:abajo" to Action.VOLUME_DOWN,
        "dedo:doblar" to Action.SWIPE_UP,
    )

    const val KEY_MAP = "mapa"
    const val KEY_POSES = "poses"

    private fun prefs(ctx: Context): SharedPreferences = Prefs.get(ctx)

    fun actions(p: SharedPreferences): Map<String, Action> {
        val out = DEFAULTS.toMutableMap()
        val raw = p.getString(KEY_MAP, null) ?: return out
        try {
            val o = JSONObject(raw)
            o.keys().forEach { k -> out[k] = Action.of(o.getString(k)) }
        } catch (_: Exception) { }
        return out
    }

    fun setAction(ctx: Context, gestureId: String, a: Action) {
        val p = prefs(ctx)
        val o = try { JSONObject(p.getString(KEY_MAP, "{}")!!) } catch (_: Exception) { JSONObject() }
        o.put(gestureId, a.name)
        p.edit().putString(KEY_MAP, o.toString()).apply()
    }

    fun poses(p: SharedPreferences): List<CustomPose> {
        val raw = p.getString(KEY_POSES, null) ?: return emptyList()
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).map { a.getJSONObject(it) }.map { CustomPose(it.getString("f"), it.getString("n")) }
        } catch (_: Exception) { emptyList() }
    }

    private fun savePoses(ctx: Context, list: List<CustomPose>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("f", it.fingers).put("n", it.name)) }
        prefs(ctx).edit().putString(KEY_POSES, a.toString()).apply()
    }

    fun addPose(ctx: Context, pose: CustomPose, action: Action) {
        val list = poses(prefs(ctx)).filter { it.fingers != pose.fingers } + pose
        savePoses(ctx, list)
        setAction(ctx, "pose:${pose.fingers}", action)
    }

    fun removePose(ctx: Context, fingers: String) {
        savePoses(ctx, poses(prefs(ctx)).filter { it.fingers != fingers })
    }

    fun resetAll(ctx: Context) {
        prefs(ctx).edit().remove(KEY_MAP).remove(KEY_POSES).apply()
    }
}
