package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pitada/dilatação interna: uma lupa redonda que amplia (positivo) ou encolhe (negativo) o que está dentro do círculo. Suavidade mistura a borda com o resto.
 * O deslocamento dos pixels roda na GPU (shader do GlDrawer): sem textura extra, sem passada a mais.
 */
object InnerPinchBulgeEffect : EffectDef {
    override val id = "inner_pinch_bulge"

    const val CX = 0
    const val CY = 1
    const val RADIUS = 2
    const val AMOUNT = 3
    const val SOFT = 4

    override val params = listOf(
        ParamSpec("Centro X", -100f, 200f, 50f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Centro Y", -100f, 200f, 50f, 0.1f, 1, "%"),
        ParamSpec("Raio", 1f, 400f, 30f, 0.1f, 1, "%"),
        ParamSpec("Quantidade", -100f, 100f, 60f, 0.1f, 1, "%"),
        ParamSpec("Suavidade da borda", 0f, 100f, 0f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun warp(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 5f
        out[1] = v[CX] / 100f
        out[2] = v[CY] / 100f
        out[3] = max(v[RADIUS] / 100f, 0.001f)
        val a = v[AMOUNT] / 100f
        out[4] = if (a >= 0f) 1f + a * 3f else 1f / (1f - a * 3f)
        out[5] = (v[SOFT] / 100f).coerceIn(0f, 1f)
        return true
    }
}
