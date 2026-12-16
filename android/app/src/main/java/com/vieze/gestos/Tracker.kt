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
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

enum class Mode { MANOS, CARA }

/** Lo que se ve de la cara en un cuadro. Coordenadas sin espejo (como te ve otra persona). */
class FaceData(val landmarks: List<P>, val shapes: Map<String, Float>) {
    fun shape(name: String) = shapes[name] ?: 0f
}

/**
 * Cámara frontal + detector de MediaPipe (manos o cara).
 * Manos: puntos en espejo (tu derecha = derecha). Cara: sin espejo.
 */
class Tracker(
    private val ctx: Context,
    private val owner: LifecycleOwner,
    val mode: Mode,
    private val preview: PreviewView? = null,
    private val shouldProcess: () -> Boolean = { true },
    private val onError: (String) -> Unit,
    private val onHand: (List<P>?, Long) -> Unit = { _, _ -> },
    private val onFace: (FaceData?, Long) -> Unit = { _, _ -> },
) {
    private interface Detector { fun detect(img: MPImage, ts: Long); fun close() }

    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private var detector: Detector? = null
    private var provider: ProcessCameraProvider? = null
    private var lastTs = 0L
    @Volatile private var closed = false

    fun start() {
        executor.execute { setupDetector() }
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

    private fun base(model: String, delegate: Delegate) =
        BaseOptions.builder().setModelAssetPath(model).setDelegate(delegate).build()

    private fun build(delegate: Delegate): Detector = when (mode) {
        Mode.MANOS -> {
            val lm = HandLandmarker.createFromOptions(
                ctx, HandLandmarker.HandLandmarkerOptions.builder()
                    .setBaseOptions(base("hand_landmarker.task", delegate))
                    .setNumHands(1)
                    .setMinHandDetectionConfidence(0.55f)
                    .setMinHandPresenceConfidence(0.55f)
                    .setMinTrackingConfidence(0.5f)
                    .setRunningMode(RunningMode.LIVE_STREAM)
                    .setResultListener { r, _ ->
                        onHand(r.landmarks().firstOrNull()?.map { P(it.x(), it.y()) }, SystemClock.uptimeMillis())
                    }
                    .setErrorListener { e -> Log.e(TAG, "MediaPipe", e) }
                    .build()
            )
            object : Detector {
                override fun detect(img: MPImage, ts: Long) = lm.detectAsync(img, ts)
                override fun close() = lm.close()
            }
        }
        Mode.CARA -> {
            val fl = FaceLandmarker.createFromOptions(
                ctx, FaceLandmarker.FaceLandmarkerOptions.builder()
                    .setBaseOptions(base("face_landmarker.task", delegate))
                    .setNumFaces(1)
                    .setMinFaceDetectionConfidence(0.5f)
                    .setMinFacePresenceConfidence(0.5f)
                    .setMinTrackingConfidence(0.5f)
                    .setOutputFaceBlendshapes(true)
                    .setRunningMode(RunningMode.LIVE_STREAM)
                    .setResultListener { r, _ ->
                        val pts = r.faceLandmarks().firstOrNull()
                        val data = if (pts == null) null else {
                            val shapes = r.faceBlendshapes().orElse(null)?.firstOrNull()
                                ?.associate { it.categoryName() to it.score() } ?: emptyMap()
                            FaceData(pts.map { P(it.x(), it.y()) }, shapes)
                        }
                        onFace(data, SystemClock.uptimeMillis())
                    }
                    .setErrorListener { e -> Log.e(TAG, "MediaPipe", e) }
                    .build()
            )
            object : Detector {
                override fun detect(img: MPImage, ts: Long) = fl.detectAsync(img, ts)
                override fun close() = fl.close()
            }
        }
    }

    private fun setupDetector() {
        detector = try { build(Delegate.GPU) } catch (e: Throwable) {
            Log.w(TAG, "GPU no disponible, usando CPU", e)
            try { build(Delegate.CPU) } catch (e2: Throwable) {
                Log.e(TAG, "No se pudo cargar el detector", e2)
                onError(if (mode == Mode.CARA) "No se pudo cargar el detector de cara." else "No se pudo cargar el detector de manos.")
                null
            }
        }
    }

    private fun analyze(image: ImageProxy) {
        image.use { img ->
            val det = detector ?: return
            if (closed || !shouldProcess()) return
            val bmp = img.toBitmap()
            val m = Matrix().apply {
                postRotate(img.imageInfo.rotationDegrees.toFloat())
                if (mode == Mode.MANOS) postScale(-1f, 1f) // espejo: tu derecha = derecha en la imagen
            }
            val upright = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, false)
            var ts = SystemClock.uptimeMillis()
            if (ts <= lastTs) ts = lastTs + 1
            lastTs = ts
            try {
                det.detect(BitmapImageBuilder(upright).build(), ts)
            } catch (e: Exception) {
                Log.w(TAG, "detectAsync", e)
            }
        }
    }

    fun stop() {
        closed = true
        try { provider?.unbindAll() } catch (_: Exception) { }
        executor.execute { detector?.close(); detector = null }
        executor.shutdown()
    }

    companion object { private const val TAG = "ViezeGestos" }
}
