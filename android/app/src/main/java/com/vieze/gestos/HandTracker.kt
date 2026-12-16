package com.vieze.gestos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Cámara frontal + detector de manos de MediaPipe.
 * Llama a [onHand] con los 21 puntos (ya en espejo) o null si no hay mano.
 */
class HandTracker(
    private val ctx: Context,
    private val owner: LifecycleOwner,
    private val preview: PreviewView? = null,
    private val shouldProcess: () -> Boolean = { true },
    private val onError: (String) -> Unit,
    private val onHand: (List<P>?, Long) -> Unit,
) {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private var landmarker: HandLandmarker? = null
    private var provider: ProcessCameraProvider? = null
    private var lastTs = 0L
    @Volatile private var closed = false

    fun start() {
        executor.execute { setupLandmarker() }
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            if (closed) return@addListener
            try {
                val p = future.get()
                provider = p
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder().setResolutionStrategy(
                            ResolutionStrategy(Size(480, 360), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
                        ).build()
                    )
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                analysis.setAnalyzer(executor) { analyze(it) }
                val selector = if (p.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA))
                    CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                p.unbindAll()
                if (preview != null) {
                    val pv = Preview.Builder().build().also { it.surfaceProvider = preview.surfaceProvider }
                    p.bindToLifecycle(owner, selector, pv, analysis)
                } else {
                    p.bindToLifecycle(owner, selector, analysis)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error de cámara", e)
                onError("No se pudo abrir la cámara. ¿La está usando otra app?")
            }
        }, ContextCompat.getMainExecutor(ctx))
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
                .setMinHandDetectionConfidence(0.55f)
                .setMinHandPresenceConfidence(0.55f)
                .setMinTrackingConfidence(0.5f)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setResultListener { result, _ ->
                    val hand = result.landmarks().firstOrNull()?.map { P(it.x(), it.y()) }
                    onHand(hand, SystemClock.uptimeMillis())
                }
                .setErrorListener { e -> Log.e(TAG, "MediaPipe", e) }
                .build()
            return HandLandmarker.createFromOptions(ctx, opts)
        }
        landmarker = try { build(Delegate.GPU) } catch (e: Throwable) {
            Log.w(TAG, "GPU no disponible, usando CPU", e)
            try { build(Delegate.CPU) } catch (e2: Throwable) {
                Log.e(TAG, "No se pudo cargar el detector", e2)
                onError("No se pudo cargar el detector de manos.")
                null
            }
        }
    }

    private fun analyze(image: ImageProxy) {
        image.use { img ->
            val lm = landmarker ?: return
            if (closed || !shouldProcess()) return
            val bmp = img.toBitmap()
            val m = Matrix().apply {
                postRotate(img.imageInfo.rotationDegrees.toFloat())
                postScale(-1f, 1f) // espejo: tu derecha = derecha en la imagen
            }
            val upright = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, false)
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

    fun stop() {
        closed = true
        try { provider?.unbindAll() } catch (_: Exception) { }
        executor.execute { landmarker?.close(); landmarker = null }
        executor.shutdown()
    }

    companion object { private const val TAG = "ViezeGestos" }
}
