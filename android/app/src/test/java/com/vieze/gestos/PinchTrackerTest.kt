package com.vieze.gestos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinchTrackerTest {
    private val base = listOf(
        0f to .5f, -.25f to .35f, -.4f to .2f, -.5f to .05f, -.6f to -.05f,
        -.2f to 0f, -.22f to -.3f, -.24f to -.45f, -.25f to -.6f,
        0f to 0f, 0f to -.33f, 0f to -.5f, 0f to -.65f,
        .18f to .02f, .2f to -.28f, .21f to -.43f, .22f to -.56f,
        .33f to .08f, .36f to -.15f, .38f to -.28f, .4f to -.38f
    )

    private fun hand(cx: Float, cy: Float, pinched: Boolean, s: Float = .2f) = base.mapIndexed { i, (x0, y0) ->
        var x = x0; var y = y0
        if (pinched && i == 4) { x = -.3f; y = -.35f }
        if (pinched && i == 8) { x = -.28f; y = -.38f }
        P(cx + x * s, cy + y * s)
    }

    @Test fun manoAbiertaNoPellizca() {
        val t = PinchTracker()
        repeat(10) { assertEquals(null, t.update(hand(.5f, .5f, false))) }
    }

    @Test fun pellizcarMoverYSoltar() {
        val t = PinchTracker()
        val events = mutableListOf<PinchTracker.Event>()
        repeat(3) { t.update(hand(.5f, .5f, true))?.let(events::add) }
        assertEquals(PinchTracker.Event.Start, events.first())
        for (i in 1..10) t.update(hand(.5f, .5f - i * .02f, true))?.let(events::add)
        val last = events.last() as PinchTracker.Event.Move
        assertTrue("la mano subió: dy debe ser negativo (${last.dy})", last.dy < -0.15f)
        assertTrue(kotlin.math.abs(last.dx) < 0.01f)
        repeat(3) { t.update(hand(.5f, .3f, false))?.let(events::add) }
        assertEquals(PinchTracker.Event.End, events.last())
        assertEquals(false, t.pinching)
    }

    @Test fun dobladoEnPoseUnDedoNoEsPellizco() {
        // medio, anular y meñique doblados + pulgar junto al índice = bajar el dedo, no pellizco
        val t = PinchTracker()
        val curled = mapOf(12 to (0f to .15f), 16 to (.18f to .17f), 20 to (.3f to .2f))
        val h = hand(.5f, .5f, true).mapIndexed { i, p ->
            curled[i]?.let { (x, y) -> P(.5f + x * .2f, .5f + y * .2f) } ?: p
        }
        repeat(5) { assertEquals(null, t.update(h)) }
    }

    @Test fun perderLaManoSuelta() {
        val t = PinchTracker()
        repeat(3) { t.update(hand(.5f, .5f, true)) }
        assertEquals(PinchTracker.Event.End, t.reset())
    }
}
