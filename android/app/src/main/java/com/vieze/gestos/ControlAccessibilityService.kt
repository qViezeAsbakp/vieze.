package com.vieze.gestos

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Servicio de accesibilidad: es lo que permite deslizar, tocar y pulsar
 * "Atrás" dentro de otras apps (lector de manga, Reels, etc.).
 */
class ControlAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: android.content.Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onDestroy() { instance = null; super.onDestroy() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    private fun stroke(path: Path, start: Long, ms: Long) = GestureDescription.StrokeDescription(path, start, ms)

    private fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long = 180) {
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        dispatchGesture(GestureDescription.Builder().addStroke(stroke(path, 0, ms)).build(), null, null)
    }

    private fun taps(x: Float, y: Float, count: Int) {
        val b = GestureDescription.Builder()
        repeat(count) { i -> b.addStroke(stroke(Path().apply { moveTo(x, y) }, i * 110L, 40)) }
        dispatchGesture(b.build(), null, null)
    }

    private fun mediaKey(code: Int) {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val now = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
    }

    private fun volume(dir: Int) {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
    }

    /** Ejecuta una acción. Devuelve false si no se pudo. */
    fun perform(a: Action): Boolean {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        return when (a) {
            Action.SWIPE_UP -> { swipe(cx, h * 0.72f, cx, h * 0.28f); true }
            Action.SWIPE_DOWN -> { swipe(cx, h * 0.28f, cx, h * 0.72f); true }
            Action.SWIPE_LEFT -> { swipe(w * 0.82f, cy, w * 0.18f, cy); true }
            Action.SWIPE_RIGHT -> { swipe(w * 0.18f, cy, w * 0.82f, cy); true }
            Action.TAP_CENTER -> { taps(cx, cy, 1); true }
            Action.DOUBLE_TAP -> { taps(cx, cy, 2); true }
            Action.BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            Action.HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            Action.RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            Action.NOTIFICATIONS -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            Action.SCREENSHOT -> Build.VERSION.SDK_INT >= 28 && performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
            Action.LOCK_SCREEN -> Build.VERSION.SDK_INT >= 28 && performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            Action.VOLUME_UP -> { volume(AudioManager.ADJUST_RAISE); true }
            Action.VOLUME_DOWN -> { volume(AudioManager.ADJUST_LOWER); true }
            Action.PLAY_PAUSE -> { mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); true }
            Action.NEXT_TRACK -> { mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT); true }
            Action.PREV_TRACK -> { mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS); true }
            Action.NONE, Action.TOGGLE_PAUSE -> true
        }
    }

    // ---------- Arrastre continuo (pellizcar y arrastrar) ----------

    private val dragCb = object : GestureResultCallback() {
        override fun onCompleted(d: GestureDescription?) { dragBusy = false; dragStep() }
        override fun onCancelled(d: GestureDescription?) { dragBusy = false; dragStroke = null; dragActive = false }
    }
    private var dragActive = false
    private var dragEnding = false
    private var dragBusy = false
    private var dragStroke: GestureDescription.StrokeDescription? = null
    private var curX = 0f; private var curY = 0f
    private var tgtX = 0f; private var tgtY = 0f
    private var originX = 0f; private var originY = 0f

    /**
     * Apoya el "dedo" en el centro de la pantalla y lo empieza a mover ya hacia
     * donde va la mano, para que la app lo tome como desplazamiento y no como
     * una pulsación larga.
     */
    fun dragBegin(dx: Float, dy: Float, gain: Float) {
        val dm = resources.displayMetrics
        originX = dm.widthPixels / 2f; originY = dm.heightPixels / 2f
        curX = originX; curY = originY
        dragStroke = null; dragEnding = false; dragActive = true
        dragMove(dx, dy, gain)
        if (!dragBusy) dragStep()
    }

    /** Mueve el "dedo" según el desplazamiento de la mano (fracción de la imagen). */
    fun dragMove(dx: Float, dy: Float, gain: Float) {
        if (!dragActive) return
        val dm = resources.displayMetrics
        val m = dm.density * 8
        tgtX = (originX + dx * dm.widthPixels * gain).coerceIn(m, dm.widthPixels - m)
        tgtY = (originY + dy * dm.heightPixels * gain).coerceIn(m, dm.heightPixels - m)
    }

    /** Levanta el "dedo". */
    fun dragEnd() { if (dragActive) dragEnding = true }

    private fun dragStep() {
        if (!dragActive || dragBusy) return
        val path = Path().apply { moveTo(curX, curY); lineTo(tgtX, tgtY) }
        val keep = !dragEnding
        val prev = dragStroke
        val stroke = try {
            if (prev == null) GestureDescription.StrokeDescription(path, 0, SEGMENT_MS, keep)
            else prev.continueStroke(path, 0, SEGMENT_MS, keep)
        } catch (e: Exception) { dragActive = false; dragStroke = null; return }
        curX = tgtX; curY = tgtY
        dragStroke = if (keep) stroke else null
        if (!keep) dragActive = false
        dragBusy = true
        if (!dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), dragCb, null)) {
            dragBusy = false; dragActive = false; dragStroke = null
        }
    }

    companion object {
        private const val SEGMENT_MS = 35L

        @Volatile var instance: ControlAccessibilityService? = null
            private set
        val isActive get() = instance != null
    }
}
