package com.vieze.gestos

import kotlin.math.hypot

/** Punto normalizado (0..1) de la mano. */
data class P(val x: Float, val y: Float)

/** Utilidades para leer la forma de la mano a partir de sus 21 puntos. */
object Hand {
    const val UNKNOWN = '?'
    val FINGER_NAMES = listOf("pulgar", "índice", "medio", "anular", "meñique")

    fun d(a: P, b: P) = hypot(a.x - b.x, a.y - b.y)

    /**
     * Estado de cada dedo, de pulgar a meñique: '1' estirado, '0' doblado, '?' dudoso.
     * Ej.: "01100" = ✌️ (índice y medio arriba).
     */
    fun fingers(lm: List<P>): String {
        val sb = StringBuilder()
        // Pulgar: la punta se aleja de la base del meñique cuando está estirado.
        val tip = d(lm[4], lm[17]); val base = d(lm[2], lm[17])
        sb.append(
            when {
                tip > base * 1.15f -> '1'
                tip < base * 0.95f -> '0'
                else -> UNKNOWN
            }
        )
        val w = lm[0]
        for ((t, p) in listOf(8 to 6, 12 to 10, 16 to 14, 20 to 18)) {
            val dt = d(lm[t], w); val dp = d(lm[p], w)
            sb.append(
                when {
                    dt > dp * 1.12f -> '1'
                    dt < dp * 1.0f -> '0'
                    else -> UNKNOWN
                }
            )
        }
        return sb.toString()
    }

    /** Puño: los cuatro dedos doblados y el pulgar no estirado. */
    fun isFist(f: String) = f.substring(1) == "0000" && f[0] != '1'

    /** Mano abierta (la que se usa para los movimientos): al menos 3 dedos no doblados. */
    fun isOpenish(f: String) = f.substring(1).count { it != '0' } >= 3

    /** Una pose que se puede guardar: sin dudas, no es mano abierta ni puño. */
    fun isRecordable(f: String) =
        UNKNOWN !in f && f.substring(1).count { it == '1' } < 4 && !isFist(f)

    fun describe(f: String): String {
        val up = f.withIndex().filter { it.value == '1' }.map { FINGER_NAMES[it.index] }
        return if (up.isEmpty()) "ningún dedo estirado" else "estirados: " + up.joinToString(", ")
    }

    fun emojiFor(f: String) = when (f) {
        "01100" -> "✌️"
        "10000" -> "👍"
        "01000" -> "☝️"
        "11001" -> "🤟"
        "01001" -> "🤘"
        "10001" -> "🤙"
        "11000" -> "👆"
        "01110" -> "🖖"
        "00001" -> "🤏"
        else -> "✋"
    }
}
