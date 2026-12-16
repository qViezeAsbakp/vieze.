package com.vieze.gestos

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService

/**
 * Servicio en primer plano: mantiene la cámara frontal encendida aunque estés
 * en otra app, detecta los gestos y ejecuta la acción que elegiste para cada uno.
 */
class GestureService : LifecycleService(), SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var prefs: SharedPreferences
    private val main = Handler(Looper.getMainLooper())
    private var tracker: Tracker? = null
    private val detector = GestureDetector()
    private val faceDetector = FaceGestureDetector()
    private val pinch = PinchTracker()
    @Volatile private var pinchEnabled = true
    @Volatile private var cursorEnabled = false
    private var curX = Float.NaN; private var curY = 0f
    private var pinchStartAt = 0L
    @Volatile private var actions: Map<String, Action> = emptyMap()
    private var names: Map<String, String> = emptyMap()
    private var lastHandSeen = 0L
    private var handVisible = false
    private val power by lazy { getSystemService(Context.POWER_SERVICE) as PowerManager }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs.get(this)
        prefs.registerOnSharedPreferenceChangeListener(this)
        loadConfig()
        createChannel()
    }

    private fun loadConfig() {
        detector.sensitivity = Prefs.sensitivity(prefs)
        faceDetector.sensitivity = Prefs.sensitivity(prefs)
        pinchEnabled = Prefs.pinch(prefs) || Prefs.cursor(prefs)
        cursorEnabled = Prefs.cursor(prefs)
        detector.fingerMoves = !cursorEnabled
        if (!cursorEnabled) main.post { ControlAccessibilityService.instance?.cursorHide() }
        actions = GestureConfig.actions(prefs)
        val poses = GestureConfig.poses(prefs)
        detector.customPoses = poses.map { it.fingers }.toSet()
        names = GestureConfig.MOVEMENTS.toMap() + GestureConfig.FACE.toMap() + poses.associate { "pose:${it.fingers}" to it.name }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            ACTION_TOGGLE_PAUSE -> { setPaused(!paused); return START_NOT_STICKY }
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            stopSelf(); return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(
                this, NOTIF_ID, buildNotification(),
                if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0
            )
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo iniciar en primer plano", e)
            lastError = "Android no dejó iniciar la cámara en segundo plano. Abre la app y pulsa Iniciar."
            notifyState(); stopSelf(); return START_NOT_STICKY
        }
        if (!running) {
            running = true
            paused = false
            lastError = null
            notifyState()
            startTracker()
        }
        return START_STICKY
    }

    private fun startTracker() {
        tracker?.stop()
        detector.lost(); faceDetector.lost()
        tracker = Tracker(
            this, this, Prefs.mode(prefs),
            shouldProcess = { power.isInteractive }, // pantalla apagada: no hacer nada
            onError = { msg -> main.post { lastError = msg; stopSelf() } },
            onHand = { hand, t -> onHand(hand, t) },
            onFace = { face, t -> onFace(face, t) },
        ).also { it.start() }
        notifyState()
    }

    private fun onFace(face: FaceData?, now: Long) {
        if (face == null) {
            faceDetector.lost()
            if (handVisible && now - lastHandSeen > 400) { handVisible = false; main.post { notifyState() } }
            return
        }
        lastHandSeen = now
        if (!handVisible) { handVisible = true; main.post { notifyState() } }
        val id = faceDetector.update(face, now) ?: return
        main.post { handle(id) }
    }

    private fun onHand(hand: List<P>?, now: Long) {
        if (hand == null) {
            detector.lost()
            pinch.reset()?.let { ev -> main.post { handlePinch(ev) } }
            if (cursorEnabled && now - lastHandSeen > 800 && !curX.isNaN()) {
                curX = Float.NaN
                main.post { ControlAccessibilityService.instance?.cursorHide() }
            }
            if (handVisible && now - lastHandSeen > 400) { handVisible = false; main.post { notifyState() } }
            return
        }
        lastHandSeen = now
        if (!handVisible) { handVisible = true; main.post { notifyState() } }
        if (cursorEnabled && !pinch.pinching && !paused) moveCursor(hand)
        if (pinchEnabled) {
            val ev = pinch.update(hand)
            if (ev != null) main.post { handlePinch(ev) }
            if (pinch.pinching || ev is PinchTracker.Event.End) { detector.lost(); return }
        }
        val id = detector.update(hand, now) ?: return
        main.post { handle(id) }
    }

    private fun handle(id: String) {
        val action = actions[id] ?: Action.NONE
        val name = names[id] ?: id
        if (action == Action.TOGGLE_PAUSE) {
            setPaused(!paused)
            vibrate(if (paused) 2 else 1)
            return
        }
        if (paused || action == Action.NONE) return
        val acc = ControlAccessibilityService.instance
        val ok = acc?.perform(action) ?: false
        lastGesture = if (ok) "$name → ${action.label}" else "$name (activa la accesibilidad)"
        if (ok) vibrate(1)
        notifyState()
    }

    private var dragging = false

    /** El puntero sigue la punta del índice (zona central de la cámara = toda la pantalla). */
    private fun moveCursor(hand: List<P>) {
        val tx = ((hand[8].x - 0.15f) / 0.7f).coerceIn(0f, 1f)
        val ty = ((hand[8].y - 0.15f) / 0.6f).coerceIn(0f, 1f)
        if (curX.isNaN()) { curX = tx; curY = ty }
        else {
            // Suavizado adaptativo: quieto = estable, rápido = sigue sin retraso.
            val speed = kotlin.math.hypot(tx - curX, ty - curY)
            val a = (0.2f + speed * 6f).coerceIn(0.2f, 0.85f)
            curX += (tx - curX) * a; curY += (ty - curY) * a
        }
        val x = curX; val y = curY
        main.post { ControlAccessibilityService.instance?.cursorShow(x, y) }
    }

    private fun handlePinch(ev: PinchTracker.Event) {
        val acc = ControlAccessibilityService.instance
        val gain = 1.6f * Prefs.sensitivity(prefs)
        when (ev) {
            is PinchTracker.Event.Start -> {
                // Todavía no tocamos la pantalla: esperamos a ver si la mano se mueve
                // (arrastrar) o se suelta rápido (tocar, en modo puntero).
                dragging = false
                pinchStartAt = android.os.SystemClock.uptimeMillis()
                if (paused || acc == null) return
                if (cursorEnabled) acc.cursorPressed(true)
                vibrate(1)
                lastGesture = if (cursorEnabled) "🎯 Pellizco: suelta para tocar o mueve para arrastrar" else "🤏 Pellizco: mueve la mano"
                notifyState()
            }
            is PinchTracker.Event.Move -> {
                if (paused || acc == null) return
                if (!dragging) {
                    if (kotlin.math.hypot(ev.dx, ev.dy) < START_MOVE) return
                    dragging = true
                    if (cursorEnabled) acc.dragBegin(ev.dx, ev.dy, gain, acc.cursorX, acc.cursorY)
                    else acc.dragBegin(ev.dx, ev.dy, gain)
                    lastGesture = "🤏 Arrastrando…"
                    notifyState()
                } else {
                    acc.dragMove(ev.dx, ev.dy, gain)
                }
            }
            is PinchTracker.Event.End -> {
                if (dragging) acc?.dragEnd()
                else if (cursorEnabled && !paused && acc != null &&
                    android.os.SystemClock.uptimeMillis() - pinchStartAt < TAP_MS) {
                    acc.tapAt(acc.cursorX, acc.cursorY)
                    lastGesture = "🎯 Toque"
                    notifyState()
                }
                acc?.cursorPressed(false)
                dragging = false
            }
        }
    }

    private fun setPaused(p: Boolean) {
        paused = p
        detector.lost()
        lastGesture = if (p) "⏸ En pausa" else "▶️ Reanudado"
        notifyState()
    }

    private fun vibrate(times: Int) {
        if (!Prefs.vibrate(prefs)) return
        val v = getSystemService(Vibrator::class.java) ?: return
        val effect = if (times == 1) VibrationEffect.createOneShot(25, VibrationEffect.DEFAULT_AMPLITUDE)
        else VibrationEffect.createWaveform(longArrayOf(0, 30, 80, 30), -1)
        v.vibrate(effect)
    }

    // ---------- Notificación ----------

    private fun createChannel() {
        val ch = NotificationChannel(CHANNEL, "Control por gestos", NotificationManager.IMPORTANCE_LOW)
        ch.description = "Se muestra mientras la cámara detecta tus gestos"
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    private fun pending(action: String, code: Int): PendingIntent =
        PendingIntent.getService(
            this, code, Intent(this, GestureService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val title = when {
            paused -> "En pausa"
            !ControlAccessibilityService.isActive -> "Falta activar la accesibilidad"
            handVisible -> if (Prefs.mode(prefs) == Mode.CARA) "Cara detectada 🙂" else "Mano detectada ✋"
            Prefs.mode(prefs) == Mode.CARA -> "Gestos con la cara activos"
            else -> "Gestos activos · muestra tu mano"
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title)
            .setContentText(lastGesture ?: "Toca para cambiar tus gestos")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, if (paused) "Reanudar" else "Pausar", pending(ACTION_TOGGLE_PAUSE, 1))
            .addAction(0, "Detener", pending(ACTION_STOP, 2))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun notifyState() {
        if (running) {
            try {
                getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
            } catch (_: SecurityException) { }
        }
        listeners.forEach { it() }
    }

    override fun onSharedPreferenceChanged(p: SharedPreferences, key: String?) {
        loadConfig()
        if (key == "mode" && running && tracker?.mode != Prefs.mode(p)) startTracker()
    }

    override fun onDestroy() {
        running = false
        paused = false
        handVisible = false
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        tracker?.stop(); tracker = null
        ControlAccessibilityService.instance?.cursorHide()
        listeners.forEach { it() }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ViezeGestos"
        private const val CHANNEL = "gestos"
        private const val NOTIF_ID = 7
        /** Cuánto mover la mano pellizcada (fracción de la imagen) antes de tocar la pantalla. */
        private const val START_MOVE = 0.03f
        /** Pellizco más corto que esto (sin mover) = tocar donde está el puntero. */
        private const val TAP_MS = 600L
        const val ACTION_STOP = "com.vieze.gestos.STOP"
        const val ACTION_TOGGLE_PAUSE = "com.vieze.gestos.TOGGLE_PAUSE"

        @Volatile var running = false; private set
        @Volatile var paused = false; private set
        @Volatile var lastGesture: String? = null; private set
        @Volatile var lastError: String? = null
        val listeners = mutableSetOf<() -> Unit>()

        fun start(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, GestureService::class.java))
        }
        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, GestureService::class.java))
        }
    }
}
