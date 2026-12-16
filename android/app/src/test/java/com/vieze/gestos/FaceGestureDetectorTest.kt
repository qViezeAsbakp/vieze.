package com.vieze.gestos

import org.junit.Assert.assertEquals
import org.junit.Test

class FaceGestureDetectorTest {
    /** Cara sintética sin espejo: tu ojo derecho queda a la izquierda de la imagen. */
    private fun face(
        shapes: Map<String, Float> = emptyMap(),
        imgLeftEyeOpen: Float = 0.3f, imgRightEyeOpen: Float = 0.3f, noseX: Float = 0.5f,
    ): FaceData {
        val pts = MutableList(478) { P(0.5f, 0.5f) }
        // ojo en la mitad izquierda de la imagen (33-133, 159/145)
        pts[33] = P(0.35f, 0.4f); pts[133] = P(0.45f, 0.4f)
        pts[159] = P(0.4f, 0.4f - imgLeftEyeOpen * 0.05f); pts[145] = P(0.4f, 0.4f + imgLeftEyeOpen * 0.05f)
        // ojo en la mitad derecha (263-362, 386/374)
        pts[263] = P(0.65f, 0.4f); pts[362] = P(0.55f, 0.4f)
        pts[386] = P(0.6f, 0.4f - imgRightEyeOpen * 0.05f); pts[374] = P(0.6f, 0.4f + imgRightEyeOpen * 0.05f)
        pts[234] = P(0.3f, 0.5f); pts[454] = P(0.7f, 0.5f); pts[1] = P(noseX, 0.5f)
        return FaceData(pts, shapes)
    }

    private fun run(frames: List<FaceData>, stepMs: Long = 33): List<String> {
        val d = FaceGestureDetector()
        return frames.mapIndexedNotNull { i, f -> d.update(f, i * stepMs) }
    }

    private fun hold(f: FaceData, ms: Long) = List((ms / 33).toInt()) { f }

    @Test fun neutralNoHaceNada() {
        assertEquals(emptyList<String>(), run(hold(face(), 3000)))
    }

    @Test fun abrirBocaUnaVezPorApertura() {
        val open = face(mapOf("jawOpen" to 0.8f))
        assertEquals(listOf("cara:boca"), run(hold(open, 1500)))
        // abrir, cerrar, abrir = dos veces
        assertEquals(listOf("cara:boca", "cara:boca"), run(hold(open, 500) + hold(face(), 500) + hold(open, 500)))
    }

    @Test fun bocaMuyBreveNoCuenta() {
        assertEquals(emptyList<String>(), run(hold(face(mapOf("jawOpen" to 0.8f)), 120) + hold(face(), 500)))
    }

    @Test fun cejas() {
        assertEquals(listOf("cara:cejas"), run(hold(face(mapOf("browInnerUp" to 0.9f)), 800)))
    }

    @Test fun guinos() {
        // Sin espejo, el ojo de la mitad derecha de la imagen es TU ojo izquierdo.
        assertEquals(listOf("cara:guino_izq"), run(hold(face(imgRightEyeOpen = 0.05f), 800)))
        assertEquals(listOf("cara:guino_der"), run(hold(face(imgLeftEyeOpen = 0.05f), 800)))
        // Parpadeo (los dos ojos) no cuenta.
        assertEquals(emptyList<String>(), run(hold(face(imgLeftEyeOpen = 0.05f, imgRightEyeOpen = 0.05f), 800)))
    }

    @Test fun girarCabeza() {
        // Nariz hacia la izquierda de la imagen = giras a TU derecha.
        assertEquals(listOf("cara:derecha"), run(hold(face(noseX = 0.36f), 600)))
        assertEquals(listOf("cara:izquierda"), run(hold(face(noseX = 0.64f), 600)))
    }
}
