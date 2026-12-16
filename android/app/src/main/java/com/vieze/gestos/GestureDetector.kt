package com.vieze.gestos

import kotlin.math.abs
import kotlin.math.hypot

/** Punto normalizado (0..1) de la mano. */
data class P(val x: Float, val y: Float)

enum class Gesture(val label: String) {
    ARRIBA("⬆️ Arriba"), ABAJO("⬇️ Abajo"), IZQUIERDA("⬅️ Izquierda"), DERECHA("➡️ Derecha"),
    ADELANTE("🫸 Adelante"), ATRAS("🔙 Atrás"), PUNO("✊ Puño")
}

/**
 * Reconoce gestos a partir de los 21 puntos de la mano (imagen ya en espejo).
 * Misma lógica que la versión web (gestures.js).
 */
class GestureDetector(sensitivity: Float = 1f) {
    private data class Sample(val t: Long, val x: Float, val y: Float, val size: Float)

    var sensitivity: Float = sensitivity
        set(v) { field = v.coerceIn(0.5f, 2f) }

    private val history = ArrayDeque<Sample>()
    private var cooldownUntil = 0L
    private var armed = true
    private var fistSince: Long? = null
    private var fistFired = false

    fun lost() {
        history.clear(); fistSince = null; fistFired = false; armed = true
    }

    private fun d(a: P, b: P) = hypot(a.x - b.x, a.y - b.y)

    private fun isFist(lm: List<P>): Boolean {
        val w = lm[0]
        return listOf(8 to 6, 12 to 10, 16 to 14, 20 to 18).all { (tip, pip) -> d(lm[tip], w) < d(lm[pip], w) }
    }

    fun update(lm: List<P>, t: Long): Gesture? {
        if (lm.size < 21) { lost(); return null }

        if (isFist(lm)) {
            if (fistSince == null) fistSince = t
            if (!fistFired && t - fistSince!! >= FIST_HOLD_MS && t >= cooldownUntil) {
                fistFired = true
                return fire(Gesture.PUNO, t)
            }
            history.clear()
            return null
        }
        fistSince = null; fistFired = false

        val idx = intArrayOf(0, 5, 9, 13, 17)
        val cx = idx.map { lm[it].x }.average().toFloat()
        val cy = idx.map { lm[it].y }.average().toFloat()
        val size = (d(lm[0], lm[9]) + d(lm[5], lm[17])) / 2f
        val s = Sample(t, cx, cy, size)

        if (t < cooldownUntil) return null
        history.addLast(s)
        while (history.isNotEmpty() && t - history.first().t > WINDOW_MS) history.removeFirst()

        val swipe = 0.17f / sensitivity
        val depthUp = 1f + 0.32f / sensitivity
        val depthDown = 1f / depthUp

        if (!armed) {
            val recent = history.filter { t - it.t <= STILL_MS }
            if (recent.size >= 3 && recent.last().t - recent.first().t >= STILL_MS * 0.7) {
                val f = recent.first(); val l = recent.last()
                val move = hypot(l.x - f.x, l.y - f.y)
                val r = l.size / f.size
                if (move < swipe * 0.25f && r in 0.92f..1.08f) {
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

        if (ratio >= depthUp && planar < swipe * 1.1f) return fire(Gesture.ADELANTE, t)
        if (ratio <= depthDown && planar < swipe * 1.1f) return fire(Gesture.ATRAS, t)
        if (maxOf(adx, ady) >= swipe) {
            if (adx >= ady * 1.4f) return fire(if (dx > 0) Gesture.DERECHA else Gesture.IZQUIERDA, t)
            if (ady >= adx * 1.4f) return fire(if (dy > 0) Gesture.ABAJO else Gesture.ARRIBA, t)
        }
        return null
    }

    private fun fire(g: Gesture, t: Long): Gesture {
        cooldownUntil = t + COOLDOWN_MS
        history.clear()
        armed = g == Gesture.PUNO
        return g
    }

    companion object {
        const val WINDOW_MS = 380L
        const val MIN_SPAN_MS = 90L
        const val COOLDOWN_MS = 650L
        const val STILL_MS = 140L
        const val FIST_HOLD_MS = 650L
    }
}
