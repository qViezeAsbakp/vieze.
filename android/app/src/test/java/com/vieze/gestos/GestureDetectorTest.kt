package com.vieze.gestos

import org.junit.Assert.assertEquals
import org.junit.Test

class GestureDetectorTest {
    private val base = listOf(
        0f to .5f, -.25f to .35f, -.4f to .2f, -.5f to .05f, -.6f to -.05f,
        -.2f to 0f, -.22f to -.3f, -.24f to -.45f, -.25f to -.6f,
        0f to 0f, 0f to -.33f, 0f to -.5f, 0f to -.65f,
        .18f to .02f, .2f to -.28f, .21f to -.43f, .22f to -.56f,
        .33f to .08f, .36f to -.15f, .38f to -.28f, .4f to -.38f
    )
    private val fistTips = mapOf(8 to (-.2f to .15f), 12 to (0f to .15f), 16 to (.18f to .17f), 20 to (.3f to .2f))

    private fun hand(cx: Float, cy: Float, s: Float, fist: Boolean = false) =
        base.mapIndexed { i, p -> val (x, y) = if (fist) fistTips[i] ?: p else p; P(cx + x * s, cy + y * s) }

    private fun seq(from: FloatArray, to: FloatArray, ms: Long, steps: Int = 10, t0: Long = 0, fist: Boolean = false) =
        (0..steps).map { i ->
            val k = i / steps.toFloat()
            (t0 + (k * ms).toLong()) to hand(
                from[0] + (to[0] - from[0]) * k, from[1] + (to[1] - from[1]) * k, from[2] + (to[2] - from[2]) * k, fist
            )
        }

    private fun run(frames: List<Pair<Long, List<P>>>): List<Gesture> {
        val d = GestureDetector()
        return frames.mapNotNull { (t, lm) -> d.update(lm, t) }
    }

    private fun move(a: FloatArray, b: FloatArray) = seq(a, a, 200) + seq(a, b, 250, 8, 200)

    @Test fun direcciones() {
        // La imagen ya está en espejo: x mayor = derecha del usuario.
        assertEquals(listOf(Gesture.DERECHA), run(move(floatArrayOf(.3f, .5f, .2f), floatArrayOf(.6f, .5f, .2f))))
        assertEquals(listOf(Gesture.IZQUIERDA), run(move(floatArrayOf(.6f, .5f, .2f), floatArrayOf(.3f, .5f, .2f))))
        assertEquals(listOf(Gesture.ARRIBA), run(move(floatArrayOf(.5f, .7f, .2f), floatArrayOf(.5f, .4f, .2f))))
        assertEquals(listOf(Gesture.ABAJO), run(move(floatArrayOf(.5f, .3f, .2f), floatArrayOf(.5f, .65f, .2f))))
        assertEquals(listOf(Gesture.ADELANTE), run(move(floatArrayOf(.5f, .5f, .15f), floatArrayOf(.5f, .5f, .24f))))
        assertEquals(listOf(Gesture.ATRAS), run(move(floatArrayOf(.5f, .5f, .24f), floatArrayOf(.5f, .5f, .15f))))
    }

    @Test fun sinFalsosPositivos() {
        val p = floatArrayOf(.5f, .5f, .2f)
        assertEquals(emptyList<Gesture>(), run(seq(p, p, 2000)))
        assertEquals(emptyList<Gesture>(), run(seq(floatArrayOf(.3f, .5f, .2f), floatArrayOf(.7f, .5f, .2f), 3000, 90)))
    }

    @Test fun regresoNoDisparaContrario() {
        val a = floatArrayOf(.3f, .5f, .2f); val b = floatArrayOf(.6f, .5f, .2f)
        assertEquals(listOf(Gesture.DERECHA), run(move(a, b) + seq(b, a, 300, 9, 480)))
    }

    @Test fun puno() {
        val p = floatArrayOf(.5f, .5f, .2f)
        assertEquals(listOf(Gesture.PUNO), run(seq(p, p, 1000, 30, 0, fist = true)))
    }
}
