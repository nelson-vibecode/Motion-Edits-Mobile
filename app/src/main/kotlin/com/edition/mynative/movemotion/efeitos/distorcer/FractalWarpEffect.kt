package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Curvatura do fractal: dobra a imagem várias vezes em ondas cada vez menores, formando um desenho orgânico.
 * O deslocamento dos pixels roda na GPU (shader do GlDrawer): sem textura extra, sem passada a mais.
 */
object FractalWarpEffect : EffectDef {
    override val id = "fractal_warp"
    override val timeVarying get() = true

    const val AMOUNT = 0
    const val SIZE = 1
    const val ITER = 2
    const val PHASE = 3
    const val SPEED = 4

    override val params = listOf(
        ParamSpec("Quantidade", 0f, 100f, 5f, 0.1f, 1, "%"),
        ParamSpec("Tamanho", 1f, 400f, 40f, 0.1f, 1, "%"),
        ParamSpec("Iterações", 1f, 4f, 3f, 1f, 0),
        ParamSpec("Fase", -1000f, 1000f, 0f, 0.01f, 2),
        ParamSpec("Velocidade", -10f, 10f, 0.2f, 0.01f, 2, "Hz")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun warp(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 15f
        out[1] = v[AMOUNT] / 100f
        out[2] = max(v[SIZE] / 100f, 0.005f)
        out[3] = v[ITER].roundToInt().coerceIn(1, 4).toFloat()
        out[4] = (2.0 * PI * (v[PHASE] + v[SPEED] * t)).toFloat()
        return true
    }
}
