package com.vieze.gestos

import kotlin.math.abs

/**
 * Gestos con la cara. Cada gesto se activa al pasar un umbral durante un
 * momento y no se repite hasta que la cara vuelve a la normalidad.
 *
 * Ids: "cara:boca", "cara:cejas", "cara:sonrisa", "cara:guino_izq",
 *      "cara:guino_der", "cara:izquierda", "cara:derecha"
 */
class FaceGestureDetector(sensitivity: Float = 1f) {

    /** Valores medidos en un cuadro (0..1 aprox.), útiles también para mostrarlos. */
    data class Reading(
        val boca: Float, val cejas: Float, val sonrisa: Float,
        val ojoIzq: Float, val ojoDer: Float, // apertura de cada ojo (TU izquierdo/derecho)
        val giro: Float,                      // -1 = cabeza a tu izquierda ... +1 = a tu derecha
    )

    var sensitivity: Float = sensitivity
        set(v) { field = v.coerceIn(0.5f, 2f) }

    private class State { var since = -1L; var fired = false }
    private val states = HashMap<String, State>()
    private var cooldownUntil = 0L

    fun lost() { states.clear() }

    companion object {
        val IDS = listOf("cara:boca", "cara:cejas", "cara:sonrisa", "cara:guino_izq", "cara:guino_der", "cara:izquierda", "cara:derecha")
        const val COOLDOWN_MS = 350L

        fun read(f: FaceData): Reading {
            val lm = f.landmarks
            // Apertura del ojo = alto / ancho. Sin espejo: el ojo con x mayor es tu ojo izquierdo.
            fun ear(top: Int, bottom: Int, a: Int, b: Int) =
                Hand.d(lm[top], lm[bottom]) / Hand.d(lm[a], lm[b]).coerceAtLeast(1e-4f)
            val earA = ear(159, 145, 33, 133)   // ojo en la mitad izquierda de la imagen
            val earB = ear(386, 374, 263, 362)  // ojo en la mitad derecha de la imagen
            val aIsLeftOfImage = lm[33].x < lm[263].x
            val tuIzq = if (aIsLeftOfImage) earB else earA
            val tuDer = if (aIsLeftOfImage) earA else earB

            // Giro: posición de la nariz entre los dos lados de la cara.
            val l = lm[234].x; val r = lm[454].x
            val w = abs(r - l).coerceAtLeast(1e-4f)
            val ratio = (lm[1].x - minOf(l, r)) / w          // 0.5 = de frente
            val giro = ((0.5f - ratio) * 4f).coerceIn(-1f, 1f) // nariz hacia la izquierda de la imagen = tu derecha

            val cejas = maxOf(f.shape("browInnerUp"), (f.shape("browOuterUpLeft") + f.shape("browOuterUpRight")) / 2f)
            val sonrisa = (f.shape("mouthSmileLeft") + f.shape("mouthSmileRight")) / 2f
            return Reading(f.shape("jawOpen"), cejas, sonrisa, tuIzq, tuDer, giro)
        }
    }

    /** Umbral escalado por la sensibilidad (más sensible = umbral más bajo). */
    private fun th(base: Float) = (base / sensitivity).coerceIn(0.12f, 0.95f)

    private fun check(id: String, on: Boolean, off: Boolean, holdMs: Long, t: Long): String? {
        val s = states.getOrPut(id) { State() }
        if (on) {
            if (s.since < 0) s.since = t
            if (!s.fired && t - s.since >= holdMs && t >= cooldownUntil) {
                s.fired = true
                cooldownUntil = t + COOLDOWN_MS
                return id
            }
        } else if (off) {
            s.since = -1; s.fired = false
        } else {
            s.since = -1 // zona intermedia: no cuenta tiempo, pero tampoco re-arma
        }
        return null
    }

    fun update(f: FaceData?, t: Long): String? {
        if (f == null || f.landmarks.size < 468) { lost(); return null }
        val r = read(f)
        val results = mutableListOf<String?>()

        results += check("cara:boca", r.boca > th(0.45f), r.boca < th(0.45f) * 0.5f, 200, t)
        results += check("cara:cejas", r.cejas > th(0.55f), r.cejas < th(0.55f) * 0.6f, 250, t)
        results += check("cara:sonrisa", r.sonrisa > th(0.6f), r.sonrisa < th(0.6f) * 0.6f, 300, t)

        // Guiño: un ojo cerrado y el otro abierto (un parpadeo normal cierra los dos).
        val closedL = r.ojoIzq < 0.6f * r.ojoDer && r.ojoIzq < 0.16f
        val closedR = r.ojoDer < 0.6f * r.ojoIzq && r.ojoDer < 0.16f
        results += check("cara:guino_izq", closedL, r.ojoIzq > 0.2f, 300, t)
        results += check("cara:guino_der", closedR, r.ojoDer > 0.2f, 300, t)

        val g = th(0.45f)
        results += check("cara:izquierda", r.giro < -g, r.giro > -g * 0.4f, 150, t)
        results += check("cara:derecha", r.giro > g, r.giro < g * 0.4f, 150, t)

        return results.firstOrNull { it != null }
    }
}
