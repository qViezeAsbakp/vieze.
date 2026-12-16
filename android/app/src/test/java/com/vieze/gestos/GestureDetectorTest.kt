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
    // Puntas dobladas hacia la palma (pulgar 4, índice 8, medio 12, anular 16, meñique 20).
    private val curled = mapOf(4 to (-.1f to .1f), 8 to (-.2f to .15f), 12 to (0f to .15f), 16 to (.18f to .17f), 20 to (.3f to .2f))

    private fun hand(cx: Float, cy: Float, s: Float, curl: Set<Int> = emptySet()) =
        base.mapIndexed { i, p -> val (x, y) = if (i in curl) curled.getValue(i) else p; P(cx + x * s, cy + y * s) }

    private fun seq(from: FloatArray, to: FloatArray, ms: Long, steps: Int = 10, t0: Long = 0, curl: Set<Int> = emptySet()) =
        (0..steps).map { i ->
            val k = i / steps.toFloat()
            (t0 + (k * ms).toLong()) to hand(
                from[0] + (to[0] - from[0]) * k, from[1] + (to[1] - from[1]) * k, from[2] + (to[2] - from[2]) * k, curl
            )
        }

    private fun run(frames: List<Pair<Long, List<P>>>, poses: Set<String> = emptySet()): List<String> {
        val d = GestureDetector().apply { customPoses = poses }
        return frames.mapNotNull { (t, lm) -> d.update(lm, t) }
    }

    private fun move(a: FloatArray, b: FloatArray, ms: Long = 200) = seq(a, a, 200) + seq(a, b, ms, 8, 200)

    @Test fun formaDeLaMano() {
        assertEquals("11111", Hand.fingers(hand(.5f, .5f, .2f)))
        assertEquals("00000", Hand.fingers(hand(.5f, .5f, .2f, setOf(4, 8, 12, 16, 20))))
        assertEquals("01100", Hand.fingers(hand(.5f, .5f, .2f, setOf(4, 16, 20))))
        assertEquals("10000", Hand.fingers(hand(.5f, .5f, .2f, setOf(8, 12, 16, 20))))
    }

    @Test fun direcciones() {
        // La imagen ya está en espejo: x mayor = derecha del usuario.
        assertEquals(listOf("mov:derecha"), run(move(floatArrayOf(.35f, .5f, .2f), floatArrayOf(.55f, .5f, .2f))))
        assertEquals(listOf("mov:izquierda"), run(move(floatArrayOf(.55f, .5f, .2f), floatArrayOf(.35f, .5f, .2f))))
        assertEquals(listOf("mov:arriba"), run(move(floatArrayOf(.5f, .65f, .2f), floatArrayOf(.5f, .45f, .2f))))
        assertEquals(listOf("mov:abajo"), run(move(floatArrayOf(.5f, .35f, .2f), floatArrayOf(.5f, .55f, .2f))))
        assertEquals(listOf("mov:adelante"), run(move(floatArrayOf(.5f, .5f, .16f), floatArrayOf(.5f, .5f, .22f))))
        assertEquals(listOf("mov:atras"), run(move(floatArrayOf(.5f, .5f, .22f), floatArrayOf(.5f, .5f, .16f))))
    }

    @Test fun movimientoMasCortoYRapido() {
        // 0.15 de la imagen en 150 ms ya cuenta (antes hacía falta 0.17+).
        assertEquals(listOf("mov:arriba"), run(move(floatArrayOf(.5f, .6f, .2f), floatArrayOf(.5f, .45f, .2f), 150)))
    }

    @Test fun sinFalsosPositivos() {
        val p = floatArrayOf(.5f, .5f, .2f)
        assertEquals(emptyList<String>(), run(seq(p, p, 2000)))
        assertEquals(emptyList<String>(), run(seq(floatArrayOf(.3f, .5f, .2f), floatArrayOf(.7f, .5f, .2f), 3000, 90)))
    }

    @Test fun regresoNoDisparaContrario() {
        val a = floatArrayOf(.35f, .5f, .2f); val b = floatArrayOf(.55f, .5f, .2f)
        assertEquals(listOf("mov:derecha"), run(move(a, b) + seq(b, a, 250, 8, 420)))
    }

    @Test fun dosGestosSeguidos() {
        val a = floatArrayOf(.5f, .65f, .2f); val b = floatArrayOf(.5f, .45f, .2f)
        // sube, pausa breve, baja la mano despacio, pausa, vuelve a subir
        val frames = move(a, b) + seq(b, b, 200, 6, 420) + seq(b, a, 700, 20, 640) + seq(a, a, 200, 6, 1360) + seq(a, b, 200, 8, 1580)
        assertEquals(listOf("mov:arriba", "mov:arriba"), run(frames))
    }

    @Test fun puno() {
        val p = floatArrayOf(.5f, .5f, .2f)
        assertEquals(listOf("pose:puno"), run(seq(p, p, 1000, 30, 0, setOf(4, 8, 12, 16, 20))))
    }

    @Test fun posePersonalizada() {
        val p = floatArrayOf(.5f, .5f, .2f)
        val paz = setOf(4, 16, 20)
        assertEquals(listOf("pose:01100"), run(seq(p, p, 1000, 30, 0, paz), setOf("01100")))
        // Sin grabarla, no hace nada ni dispara movimientos.
        assertEquals(emptyList<String>(), run(seq(p, p, 1000, 30, 0, paz)))
        // Pulgar arriba grabado no se confunde con el puño.
        assertEquals(listOf("pose:10000"), run(seq(p, p, 1000, 30, 0, setOf(8, 12, 16, 20)), setOf("10000")))
    }

    @Test fun sePuedenGrabar() {
        assertEquals(true, Hand.isRecordable("01100"))
        assertEquals(false, Hand.isRecordable("11111"))
        assertEquals(false, Hand.isRecordable("00000"))
        assertEquals(false, Hand.isRecordable("01?00"))
    }
}
