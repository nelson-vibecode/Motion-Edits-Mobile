package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * Curvas de suavização de um trecho entre dois keyframes. A curva é um FloatArray:
 * [x1, y1, x2, y2, tipo, a, b, c]. Com tipo 0 (ou só 4 números, projetos antigos) é uma Bézier
 * cúbica como no CSS. Os outros tipos usam a, b, c como parâmetros:
 *  - Saltar: a = número de saltos
 *  - Mola: a = oscilações, b = amortecimento
 *  - Onda: a = ondas
 *  - Ruído: a = intensidade, b = detalhe (pontos), c = semente
 *  - Degraus: a = número de degraus
 */
object Curves {
    const val T_BEZIER = 0
    const val T_BOUNCE = 1
    const val T_SPRING = 2
    const val T_WAVE = 3
    const val T_NOISE = 4
    const val T_STEPS = 5

    val LINEAR = floatArrayOf(0f, 0f, 1f, 1f)

    const val Y_MIN = -0.5f
    const val Y_MAX = 1.5f

    class Preset(val nameRes: Int, val c: FloatArray)

    fun make(type: Int, a: Float, b: Float = 0f, c: Float = 0f) =
        floatArrayOf(0f, 0f, 1f, 1f, type.toFloat(), a, b, c)

    /** Bézier prontas. */
    val PRESETS = listOf(
        Preset(R.string.curve_linear, LINEAR),
        Preset(R.string.curve_smooth, floatArrayOf(0.42f, 0f, 0.58f, 1f)),
        Preset(R.string.curve_in, floatArrayOf(0.42f, 0f, 1f, 1f)),
        Preset(R.string.curve_out, floatArrayOf(0f, 0f, 0.58f, 1f)),
        Preset(R.string.curve_fast, floatArrayOf(0.25f, 0.1f, 0.25f, 1f)),
        Preset(R.string.curve_back, floatArrayOf(0.68f, -0.45f, 0.27f, 1.4f)),
        Preset(R.string.curve_overshoot, floatArrayOf(0.34f, 1.4f, 0.64f, 1f))
    )

    /** Dinâmicas: Saltar, Mola, Onda e Ruído. */
    val DYNAMIC = listOf(
        Preset(R.string.curve_bounce, make(T_BOUNCE, 5f)),
        Preset(R.string.curve_spring, make(T_SPRING, 3f, 3.5f)),
        Preset(R.string.curve_wave, make(T_WAVE, 3f)),
        Preset(R.string.curve_noise, make(T_NOISE, 0.15f, 14f, 7f))
    )

    val STEPS = listOf(
        Preset(R.string.curve_steps_3, make(T_STEPS, 3f)),
        Preset(R.string.curve_steps_5, make(T_STEPS, 5f)),
        Preset(R.string.curve_steps_8, make(T_STEPS, 8f))
    )

    /** Grupos da coluna da direita: 0 Bézier, 1 Dinâmicas, 2 Degraus. */
    val GROUPS = listOf(PRESETS, DYNAMIC, STEPS)

    fun typeOf(c: FloatArray): Int = if (c.size > 4) c[4].toInt() else T_BEZIER

    fun groupOf(c: FloatArray): Int = when (typeOf(c)) {
        T_BEZIER -> 0
        T_STEPS -> 2
        else -> 1
    }

    fun typeNameRes(type: Int): Int = when (type) {
        T_BOUNCE -> R.string.curve_bounce
        T_SPRING -> R.string.curve_spring
        T_WAVE -> R.string.curve_wave
        T_NOISE -> R.string.curve_noise
        T_STEPS -> R.string.curve_steps
        else -> R.string.curve_custom
    }

    /** Nome da curva: o da pronta igual, o do tipo (parâmetros mexidos) ou "Personalizada". */
    fun nameRes(c: FloatArray): Int {
        GROUPS.forEach { g -> g.firstOrNull { same(it.c, c) }?.let { return it.nameRes } }
        return typeNameRes(typeOf(c))
    }

    /** A pronta [p] é a que está em uso? Nas dinâmicas basta ser do mesmo tipo (os parâmetros mudam). */
    fun isKind(p: FloatArray, c: FloatArray): Boolean {
        val t = typeOf(c)
        if (typeOf(p) != t) return false
        return when (t) {
            T_BEZIER -> same(p, c)
            T_STEPS -> p[5].toInt() == c[5].toInt()
            else -> true
        }
    }

    /** Suavização antiga (uma por camada): 0 linear, 1 suave, 2 entrada, 3 saída. */
    fun fromLegacy(easing: Int): FloatArray = PRESETS[easing.coerceIn(0, 3)].c.copyOf()

    /** Uma coordenada da Bézier com extremos em 0 e 1 e controles [a] e [b]. */
    fun bez(a: Float, b: Float, s: Float): Float {
        val m = 1f - s
        return 3f * m * m * s * a + 3f * m * s * s * b + s * s * s
    }

    private fun noiseAt(i: Int, seed: Float): Float {
        val h = sin(i * 127.1 + seed * 311.7) * 43758.5453
        return ((h - floor(h)) * 2.0 - 1.0).toFloat()
    }

    /** Progresso suavizado (pode passar de 0..1 em curvas dinâmicas) para o progresso linear [u0]. */
    fun eval(c: FloatArray, u0: Float): Float {
        val type = typeOf(c)
        val u = u0.coerceIn(0f, 1f)
        if (type == T_BEZIER || c.size < 8) {
            if (u <= 0f) return 0f
            if (u >= 1f) return 1f
            var lo = 0f
            var hi = 1f
            var s = u
            repeat(24) {
                s = (lo + hi) / 2f
                if (bez(c[0], c[2], s) < u) lo = s else hi = s
            }
            return bez(c[1], c[3], s)
        }
        val a = c[5]
        val b = c[6]
        val d = c[7]
        return when (type) {
            // pula até o alto e volta, n vezes (vales redondos, picos em ponta)
            T_BOUNCE -> (1.0 - abs(cos(PI * a.coerceIn(1f, 12f) * u))).toFloat()
            // oscila em volta de 1 e vai se acalmando; termina exatamente em 1
            T_SPRING -> {
                val n = a.coerceIn(1f, 10f)
                val k = b.coerceIn(0.5f, 10f)
                val raw = 1.0 - exp(-k * u.toDouble()) * cos(2.0 * PI * n * u)
                (raw + exp(-k.toDouble()) * cos(2.0 * PI * n) * u).toFloat()
            }
            T_WAVE -> (0.5 - 0.5 * cos(2.0 * PI * a.coerceIn(1f, 10f) * u)).toFloat()
            // linha reta com tremida suave; as pontas ficam em 0 e 1
            T_NOISE -> {
                val amp = a.coerceIn(0f, 0.5f)
                val k = b.coerceIn(3f, 60f).toInt()
                val x = u * (k - 1)
                val i = floor(x).toInt().coerceIn(0, k - 2)
                val f = x - i
                val sm = f * f * (3f - 2f * f)
                val n0 = noiseAt(i, d)
                val n1 = noiseAt(i + 1, d)
                u + amp * (n0 + (n1 - n0) * sm) * sin(PI * u).toFloat()
            }
            T_STEPS -> {
                val n = a.coerceIn(2f, 24f).toInt()
                min(1f, floor(u * n) / n)
            }
            else -> u
        }
    }

    private fun n8(c: FloatArray): FloatArray {
        if (c.size >= 8) return c
        val r = FloatArray(8)
        for (i in c.indices) r[i] = c[i]
        return r
    }

    fun same(a: FloatArray, b: FloatArray): Boolean {
        val x = n8(a)
        val y = n8(b)
        for (i in 0..7) if (abs(x[i] - y[i]) > 0.005f) return false
        return true
    }

    fun isLinear(c: FloatArray) = typeOf(c) == T_BEZIER && same(c, LINEAR)
}
