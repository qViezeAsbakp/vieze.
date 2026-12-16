package com.vieze.gestos

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Reconoce gestos a partir de los 21 puntos de la mano (imagen ya en espejo).
 *
 * Devuelve un id de gesto:
 *   movimientos (con la mano abierta): "mov:arriba", "mov:abajo", "mov:izquierda",
 *                                      "mov:derecha", "mov:adelante", "mov:atras"
 *   poses (mantener quieta un momento): "pose:puno" o "pose:<dedos>" (p. ej. "pose:01100")
 */
class GestureDetector(sensitivity: Float = 1f) {
    private data class Sample(val t: Long, val x: Float, val y: Float, val size: Float)

    var sensitivity: Float = sensitivity
        set(v) { field = v.coerceIn(0.5f, 2f) }

    /** Patrones de dedos de las poses personalizadas que se deben reconocer. */
    @Volatile var customPoses: Set<String> = emptySet()

    private val history = ArrayDeque<Sample>()
    private var cooldownUntil = 0L
    private var armed = true
    private var poseId: String? = null
    private var poseSince = 0L
    private var poseFired = false

    fun lost() {
        history.clear(); armed = true
        poseId = null; poseFired = false
    }

    fun update(lm: List<P>, t: Long): String? {
        if (lm.size < 21) { lost(); return null }
        val f = Hand.fingers(lm)

        // ---- Poses ----
        val pose = when {
            f in customPoses -> "pose:$f"
            Hand.isFist(f) -> "pose:puno"
            else -> null
        }
        if (pose != null) {
            if (pose != poseId) { poseId = pose; poseSince = t; poseFired = false }
            history.clear()
            if (!poseFired && t - poseSince >= POSE_HOLD_MS && t >= cooldownUntil) {
                poseFired = true
                cooldownUntil = t + POSE_COOLDOWN_MS
                armed = true
                return pose
            }
            return null
        }
        // Tolerar un cuadro dudoso sin perder la pose que se está manteniendo.
        if (poseId != null && Hand.UNKNOWN in f && t - poseSince < POSE_HOLD_MS * 3) return null
        poseId = null; poseFired = false

        // ---- Movimientos: solo con la mano abierta ----
        if (!Hand.isOpenish(f)) { history.clear(); return null }

        val idx = intArrayOf(0, 5, 9, 13, 17)
        val cx = idx.map { lm[it].x }.average().toFloat()
        val cy = idx.map { lm[it].y }.average().toFloat()
        val size = (Hand.d(lm[0], lm[9]) + Hand.d(lm[5], lm[17])) / 2f
        val s = Sample(t, cx, cy, size)

        if (t < cooldownUntil) return null
        history.addLast(s)
        while (history.isNotEmpty() && t - history.first().t > WINDOW_MS) history.removeFirst()

        val swipe = 0.13f / sensitivity
        val depthUp = 1f + 0.28f / sensitivity
        val depthDown = 1f / depthUp

        // Tras un movimiento, esperar a que la mano se frene (evita que el
        // regreso de la mano dispare el gesto contrario).
        if (!armed) {
            val recent = history.filter { t - it.t <= STILL_MS }
            if (recent.size >= 2 && recent.last().t - recent.first().t >= STILL_MS * 0.6) {
                val a = recent.first(); val b = recent.last()
                val move = hypot(b.x - a.x, b.y - a.y)
                val r = b.size / a.size
                if (move < swipe * 0.4f && r in 0.88f..1.12f) {
                    armed = true; history.clear(); history.addLast(s)
                }
            }
            return null
        }

        val first = history.first()
        if (history.size < 3 || t - first.t < MIN_SPAN_MS) return null
        val dx = s.x - first.x
        val dy = s.y - first.y
        val adx = abs(dx); val ady = abs(dy)
        val planar = hypot(dx, dy)
        val ratio = s.size / first.size

        if (ratio >= depthUp && planar < swipe * 1.2f) return fire("mov:adelante", t)
        if (ratio <= depthDown && planar < swipe * 1.2f) return fire("mov:atras", t)
        if (maxOf(adx, ady) >= swipe) {
            if (adx >= ady * 1.3f) return fire(if (dx > 0) "mov:derecha" else "mov:izquierda", t)
            if (ady >= adx * 1.3f) return fire(if (dy > 0) "mov:abajo" else "mov:arriba", t)
        }
        return null
    }

    private fun fire(id: String, t: Long): String {
        cooldownUntil = t + COOLDOWN_MS
        history.clear()
        armed = false
        return id
    }

    companion object {
        const val WINDOW_MS = 300L
        const val MIN_SPAN_MS = 60L
        const val COOLDOWN_MS = 300L
        const val STILL_MS = 90L
        const val POSE_HOLD_MS = 450L
        const val POSE_COOLDOWN_MS = 500L
    }
}
