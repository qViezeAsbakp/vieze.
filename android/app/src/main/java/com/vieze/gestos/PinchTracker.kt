package com.vieze.gestos

/**
 * "Pellizcar y arrastrar": juntas pulgar e índice y mueves la mano.
 * Devuelve eventos con el desplazamiento desde que empezó el pellizco
 * (en fracción de la imagen, ya suavizado).
 */
class PinchTracker {
    sealed class Event {
        object Start : Event()
        data class Move(val dx: Float, val dy: Float) : Event()
        object End : Event()
    }

    var pinching = false
        private set
    private var startX = 0f
    private var startY = 0f
    private var sx = 0f
    private var sy = 0f
    private var closeFrames = 0
    private var openFrames = 0

    fun reset(): Event? {
        closeFrames = 0; openFrames = 0
        if (pinching) { pinching = false; return Event.End }
        return null
    }

    /** Distancia pulgar-índice relativa al tamaño de la mano. */
    fun ratio(lm: List<P>): Float {
        val size = (Hand.d(lm[0], lm[9]) + Hand.d(lm[5], lm[17])) / 2f
        return Hand.d(lm[4], lm[8]) / size
    }

    fun update(lm: List<P>): Event? {
        if (lm.size < 21) return reset()
        val r = ratio(lm)
        val px = (lm[4].x + lm[8].x) / 2f
        val py = (lm[4].y + lm[8].y) / 2f

        if (!pinching) {
            // En la pose ☝️ (medio, anular y meñique doblados) el pulgar queda junto
            // al índice: doblar el índice NO es un pellizco.
            if (Hand.fingers(lm).substring(2) == "000") { closeFrames = 0; return null }
            closeFrames = if (r < CLOSE) closeFrames + 1 else 0
            if (closeFrames >= 2) {
                pinching = true; openFrames = 0
                startX = px; startY = py; sx = px; sy = py
                return Event.Start
            }
            return null
        }
        openFrames = if (r > OPEN) openFrames + 1 else 0
        if (openFrames >= 2) return reset()
        sx += (px - sx) * SMOOTH
        sy += (py - sy) * SMOOTH
        return Event.Move(sx - startX, sy - startY)
    }

    companion object {
        const val CLOSE = 0.30f   // pulgar e índice juntos
        const val OPEN = 0.45f    // separados de nuevo (histéresis)
        const val SMOOTH = 0.6f
    }
}
