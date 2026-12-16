package com.vieze.gestos

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Reconoce gestos a partir de los 21 puntos de la mano (imagen ya en espejo).
 *
 * Los movimientos se miden en "tamaños de mano", así funciona igual cerca o lejos
 * de la cámara.
 *
 * Ids:
 *   mano abierta:  "mov:arriba" "mov:abajo" "mov:izquierda" "mov:derecha" "mov:adelante" "mov:atras"
 *   un dedo (☝️):  "dedo:arriba" "dedo:abajo" "dedo:izquierda" "dedo:derecha"
 *                  "dedo:doblar" "dedo:estirar" (bajar / subir el índice sin mover la mano)
 *   muñeca:        "mov:girar_izq" "mov:girar_der"
 *   poses:         "pose:puno" o "pose:<dedos>" (p. ej. "pose:01100")
 */
class GestureDetector(sensitivity: Float = 1f) {
    private data class Sample(val t: Long, val x: Float, val y: Float, val size: Float)

    var sensitivity: Float = sensitivity
        set(v) { field = v.coerceIn(0.5f, 2f) }

    /** Patrones de dedos de las poses personalizadas. */
    @Volatile var customPoses: Set<String> = emptySet()
    /** Si es false no se reconocen los movimientos con un dedo (p. ej. en modo puntero). */
    @Volatile var fingerMoves: Boolean = true

    private val history = ArrayDeque<Sample>()
    private var family = ""          // "mov" o "dedo": si cambia, se reinicia el historial
    private var sx = Float.NaN; private var sy = 0f; private var ss = 0f
    private var cooldownUntil = 0L
    private var lastFired: String? = null
    private var lastFiredAt = -10_000L
    /** Tras un gesto, el mismo trazo no vuelve a contar hasta que la mano se frene o regrese. */
    private var strokeLocked = false
    private var poseId: String? = null
    private var poseSince = 0L
    private var poseFired = false
    private var idxState: Char? = null     // índice '1' estirado / '0' doblado (en pose ☝️)
    private var idxSeenAt = 0L
    private var fistBlockUntil = 0L
    private var twist: String? = null
    private var twistSince = 0L
    private var twistFired = false

    fun lost() {
        history.clear(); sx = Float.NaN; strokeLocked = false; idxState = null
        poseId = null; poseFired = false
        twist = null; twistFired = false
    }

    /** Ángulo de la mano: 0 = dedos hacia arriba; positivo = inclinada a tu derecha. */
    fun handAngle(lm: List<P>): Float {
        val dx = lm[9].x - lm[0].x
        val dy = lm[0].y - lm[9].y
        return Math.toDegrees(atan2(dx, dy).toDouble()).toFloat()
    }

    fun update(lm: List<P>, t: Long): String? {
        if (lm.size < 21) { lost(); return null }
        val f = Hand.fingers(lm)

        // ---- Doblar / estirar el índice (medio, anular y meñique doblados) ----
        if (fingerMoves && f.substring(2) == "000" && f[1] != Hand.UNKNOWN) {
            val prev = idxState
            if (prev != null && f[1] != prev && t - idxSeenAt <= FLEX_MS && t >= cooldownUntil) {
                idxState = f[1]; idxSeenAt = t
                cooldownUntil = t + COOLDOWN_MS
                fistBlockUntil = t + FIST_BLOCK_MS
                poseId = null; history.clear(); sx = Float.NaN
                return if (f[1] == '0') "dedo:doblar" else "dedo:estirar"
            }
            idxState = f[1]; idxSeenAt = t
        } else if (f.substring(2) != "000") {
            idxState = null
        }

        // ---- Poses (mantener quieta) ----
        val pose = when {
            f in customPoses -> "pose:$f"
            Hand.isFist(f) && t >= fistBlockUntil -> "pose:puno"
            else -> null
        }
        if (pose == null && Hand.isFist(f)) { poseId = null; history.clear(); return null } // puño bloqueado
        if (pose != null) {
            if (pose != poseId) { poseId = pose; poseSince = t; poseFired = false }
            history.clear(); sx = Float.NaN
            if (!poseFired && t - poseSince >= POSE_HOLD_MS && t >= cooldownUntil) {
                poseFired = true
                cooldownUntil = t + POSE_COOLDOWN_MS
                return pose
            }
            return null
        }
        if (poseId != null && Hand.UNKNOWN in f && t - poseSince < POSE_HOLD_MS * 3) return null
        poseId = null; poseFired = false

        // ---- Familia del movimiento según la forma de la mano ----
        val fam = when {
            Hand.isOpenish(f) -> "mov"
            fingerMoves && isPointing(f) -> "dedo"
            else -> null
        }
        if (fam == null) { history.clear(); sx = Float.NaN; twist = null; return null }
        if (fam != family) { family = fam; history.clear(); sx = Float.NaN }

        // ---- Girar la muñeca (solo mano abierta) ----
        if (fam == "mov") {
            val a = handAngle(lm)
            val on = 38f / sensitivity.coerceAtMost(1.5f)
            val cur = when { a > on -> "mov:girar_der"; a < -on -> "mov:girar_izq"; else -> null }
            if (cur != null) {
                if (cur != twist) { twist = cur; twistSince = t; twistFired = false }
                history.clear(); sx = Float.NaN
                if (!twistFired && t - twistSince >= TWIST_HOLD_MS && t >= cooldownUntil) {
                    twistFired = true
                    cooldownUntil = t + COOLDOWN_MS
                    return cur
                }
                return null
            } else if (abs(a) < on * 0.5f) {
                twist = null; twistFired = false
            } else if (twist != null) {
                return null // todavía inclinada: no mezclar con deslizamientos
            }
        }

        // ---- Posición suavizada ----
        val idx = if (fam == "dedo") intArrayOf(8) else intArrayOf(0, 5, 9, 13, 17)
        val cx = idx.map { lm[it].x }.average().toFloat()
        val cy = idx.map { lm[it].y }.average().toFloat()
        val size = (Hand.d(lm[0], lm[9]) + Hand.d(lm[5], lm[17])) / 2f
        if (sx.isNaN()) { sx = cx; sy = cy; ss = size }
        else { sx += (cx - sx) * SMOOTH; sy += (cy - sy) * SMOOTH; ss += (size - ss) * SMOOTH }
        val s = Sample(t, sx, sy, ss)

        history.addLast(s)
        while (history.isNotEmpty() && t - history.first().t > WINDOW_MS) history.removeFirst()
        if (t < cooldownUntil) return null

        if (strokeLocked) {
            val recent = history.filter { t - it.t <= 100 }
            if (recent.size >= 2) {
                val a = recent.first(); val b = recent.last()
                val u = maxOf(a.size, 1e-4f)
                val (fx, fy) = dirVector(lastFired)
                val along = ((b.x - a.x) * fx + (b.y - a.y) * fy) / u   // avance en la dirección del gesto
                val r = b.size / a.size
                val depthStill = r in 0.95f..1.05f
                if (along < 0.12f && (fx != 0f || fy != 0f || depthStill)) {
                    strokeLocked = false
                    history.clear(); history.addLast(s)
                }
            }
            if (strokeLocked) return null
        }

        val first = history.first()
        if (history.size < 3 || t - first.t < MIN_SPAN_MS) return null
        val unit = maxOf(first.size, 1e-4f)          // tamaño de la mano
        val dx = (s.x - first.x) / unit
        val dy = (s.y - first.y) / unit
        val adx = abs(dx); val ady = abs(dy)
        val planar = hypot(dx, dy)
        val ratio = s.size / first.size

        val swipe = SWIPE_HANDS / sensitivity
        val depthUp = 1f + 0.28f / sensitivity
        val depthDown = 1f / depthUp

        var g: String? = null
        if (fam == "mov" && ratio >= depthUp && planar < swipe * 1.2f) g = "mov:adelante"
        else if (fam == "mov" && ratio <= depthDown && planar < swipe * 1.2f) g = "mov:atras"
        else if (maxOf(adx, ady) >= swipe) {
            val dir = when {
                adx >= ady * 1.3f -> if (dx > 0) "derecha" else "izquierda"
                ady >= adx * 1.3f -> if (dy > 0) "abajo" else "arriba"
                else -> null
            }
            if (dir != null) g = "$fam:$dir"
        }
        if (g == null) return null

        // El regreso de la mano (dirección contraria al último gesto) no cuenta.
        if (lastFired != null && g == opposite(lastFired!!) && t - lastFiredAt < RETURN_MS) {
            lastFiredAt = t // mientras el regreso sigue, se sigue ignorando
            history.clear(); history.addLast(s)
            return null
        }
        cooldownUntil = t + COOLDOWN_MS
        lastFired = g; lastFiredAt = t
        strokeLocked = true
        history.clear(); history.addLast(s)
        return g
    }

    private fun dirVector(id: String?): Pair<Float, Float> = when (id?.substringAfter(':')) {
        "arriba" -> 0f to -1f
        "abajo" -> 0f to 1f
        "izquierda" -> -1f to 0f
        "derecha" -> 1f to 0f
        else -> 0f to 0f
    }

    private fun isPointing(f: String) = f[1] != '0' && f[2] == '0' && f[3] == '0' && f[4] == '0'

    private fun opposite(id: String): String {
        val (fam, dir) = id.split(":")
        val o = when (dir) {
            "arriba" -> "abajo"; "abajo" -> "arriba"
            "izquierda" -> "derecha"; "derecha" -> "izquierda"
            "adelante" -> "atras"; "atras" -> "adelante"
            else -> return ""
        }
        return "$fam:$o"
    }

    companion object {
        const val WINDOW_MS = 280L
        const val MIN_SPAN_MS = 60L
        const val COOLDOWN_MS = 250L
        const val RETURN_MS = 900L
        const val POSE_HOLD_MS = 450L
        const val POSE_COOLDOWN_MS = 500L
        const val TWIST_HOLD_MS = 200L
        /** Tiempo máximo del cambio estirado↔doblado para contar como gesto. */
        const val FLEX_MS = 450L
        /** Tras doblar el índice, el puño se ignora este tiempo. */
        const val FIST_BLOCK_MS = 1200L
        const val SMOOTH = 0.6f
        /** Distancia del deslizamiento en tamaños de mano (con sensibilidad 1). */
        const val SWIPE_HANDS = 1.0f
    }
}
