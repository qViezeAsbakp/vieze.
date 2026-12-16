package com.vieze.gestos

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

/**
 * Servicio de accesibilidad: es lo que permite deslizar y pulsar "Atrás"
 * dentro de otras apps (lector de manga, Reels, etc.).
 */
class ControlAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: android.content.Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onDestroy() { instance = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    private fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long = 220) {
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, ms))
            .build()
        dispatchGesture(g, null, null)
    }

    private fun tap(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        dispatchGesture(
            GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 50)).build(),
            null, null
        )
    }

    /** Ejecuta la acción del gesto. Devuelve false si el servicio no puede actuar. */
    fun perform(g: Gesture, invertVertical: Boolean): Boolean {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        var gesture = g
        if (invertVertical) gesture = when (g) {
            Gesture.ARRIBA -> Gesture.ABAJO
            Gesture.ABAJO -> Gesture.ARRIBA
            else -> g
        }
        when (gesture) {
            // Mano arriba = deslizar el dedo hacia arriba: siguiente reel / bajar en el manga.
            Gesture.ARRIBA -> swipe(cx, h * 0.72f, cx, h * 0.28f)
            Gesture.ABAJO -> swipe(cx, h * 0.28f, cx, h * 0.72f)
            Gesture.IZQUIERDA -> swipe(w * 0.82f, cy, w * 0.18f, cy)
            Gesture.DERECHA -> swipe(w * 0.18f, cy, w * 0.82f, cy)
            Gesture.ATRAS -> return performGlobalAction(GLOBAL_ACTION_BACK)
            Gesture.ADELANTE -> tap(cx, cy) // pausar / reanudar un video
            Gesture.PUNO -> {} // lo maneja GestureService (pausa)
        }
        return true
    }

    companion object {
        @Volatile var instance: ControlAccessibilityService? = null
            private set
        val isActive get() = instance != null
    }
}
