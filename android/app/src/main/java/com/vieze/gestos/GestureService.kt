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
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Servicio en primer plano: mantiene la cámara frontal encendida aunque estés
 * en otra app, detecta la mano y manda las acciones al servicio de accesibilidad.
 */
class GestureService : LifecycleService(), SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var prefs: SharedPreferences
    private lateinit var executor: ExecutorService
    private val main = Handler(Looper.getMainLooper())
    private var landmarker: HandLandmarker? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private val detector = GestureDetector()
    private var lastHandSeen = 0L
    private var handVisible = false

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs.get(this)
        prefs.registerOnSharedPreferenceChangeListener(this)
        detector.sensitivity = Prefs.sensitivity(prefs)
        executor = Executors.newSingleThreadExecutor()
        createChannel()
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
            executor.execute { setupLandmarker() }
            startCamera()
        }
        return START_STICKY
    }

    private fun setupLandmarker() {
        fun build(delegate: Delegate): HandLandmarker {
            val base = BaseOptions.builder()
                .setModelAssetPath("hand_landmarker.task")
                .setDelegate(delegate)
                .build()
            val opts = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(base)
                .setNumHands(1)
                .setMinHandDetectionConfidence(0.6f)
                .setMinHandPresenceConfidence(0.6f)
                .setMinTrackingConfidence(0.5f)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setResultListener { result, _ -> onResult(result) }
                .setErrorListener { e -> Log.e(TAG, "MediaPipe", e) }
                .build()
            return HandLandmarker.createFromOptions(this, opts)
        }
        landmarker = try { build(Delegate.GPU) } catch (e: Throwable) {
            Log.w(TAG, "GPU no disponible, usando CPU", e)
            try { build(Delegate.CPU) } catch (e2: Throwable) {
                Log.e(TAG, "No se pudo cargar el detector", e2)
                main.post {
                    lastError = "No se pudo cargar el detector de manos."
                    stopSelf()
                }
                null
            }
        }
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
                            ).build()
                    )
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                analysis.setAnalyzer(executor) { analyze(it) }
                val selector = if (provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA))
                    CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                provider.unbindAll()
                provider.bindToLifecycle(this, selector, analysis)
            } catch (e: Exception) {
                Log.e(TAG, "Error de cámara", e)
                lastError = "No se pudo abrir la cámara. ¿La está usando otra app?"
                stopSelf()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private val power by lazy { getSystemService(Context.POWER_SERVICE) as PowerManager }
    private var lastTs = 0L

    private fun analyze(image: ImageProxy) {
        image.use { img ->
            val lm = landmarker ?: return
            if (!power.isInteractive) return // pantalla apagada: no hacer nada
            val bmp = img.toBitmap()
            val m = Matrix().apply {
                postRotate(img.imageInfo.rotationDegrees.toFloat())
                postScale(-1f, 1f) // espejo: tu derecha = derecha en la imagen
            }
            val upright = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            var ts = SystemClock.uptimeMillis()
            if (ts <= lastTs) ts = lastTs + 1
            lastTs = ts
            try {
                lm.detectAsync(BitmapImageBuilder(upright).build(), ts)
            } catch (e: Exception) {
                Log.w(TAG, "detectAsync", e)
            }
        }
    }

    private fun onResult(result: HandLandmarkerResult) {
        val now = SystemClock.uptimeMillis()
        val hand = result.landmarks().firstOrNull()
        if (hand == null) {
            detector.lost()
            if (handVisible && now - lastHandSeen > 400) { handVisible = false; main.post { notifyState() } }
            return
        }
        lastHandSeen = now
        if (!handVisible) { handVisible = true; main.post { notifyState() } }
        val pts = hand.map { P(it.x(), it.y()) }
        val g = detector.update(pts, now) ?: return
        main.post { handle(g) }
    }

    private fun handle(g: Gesture) {
        if (g == Gesture.PUNO) {
            setPaused(!paused)
            vibrate(if (paused) 2 else 1)
            return
        }
        if (paused) return
        val acc = ControlAccessibilityService.instance
        val ok = acc?.perform(g, Prefs.invert(prefs)) ?: false
        lastGesture = if (ok) g.label else "${g.label} (activa la accesibilidad)"
        if (ok) vibrate(1)
        notifyState()
    }

    private fun setPaused(p: Boolean) {
        paused = p
        detector.lost()
        lastGesture = if (p) "✊ En pausa" else "✊ Reanudado"
        notifyState()
    }

    private fun vibrate(times: Int) {
        if (!Prefs.vibrate(prefs)) return
        val v = getSystemService(Vibrator::class.java) ?: return
        val effect = if (times == 1) VibrationEffect.createOneShot(30, VibrationEffect.DEFAULT_AMPLITUDE)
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
            paused -> "En pausa · cierra el puño para seguir"
            !ControlAccessibilityService.isActive -> "Falta activar la accesibilidad"
            handVisible -> "Mano detectada ✋"
            else -> "Gestos activos · muestra tu mano"
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title)
            .setContentText(lastGesture ?: "Arriba/abajo: deslizar · Mano atrás: volver · Puño: pausa")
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
        detector.sensitivity = Prefs.sensitivity(p)
    }

    override fun onDestroy() {
        running = false
        paused = false
        handVisible = false
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        cameraProvider?.unbindAll()
        executor.execute { landmarker?.close(); landmarker = null }
        executor.shutdown()
        listeners.forEach { it() }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ViezeGestos"
        private const val CHANNEL = "gestos"
        private const val NOTIF_ID = 7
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
