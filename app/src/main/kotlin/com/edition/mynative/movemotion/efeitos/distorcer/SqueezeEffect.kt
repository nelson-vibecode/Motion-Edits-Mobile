package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Apertar: comprime a imagem no meio, curvando as bordas para dentro (positivo) ou para fora (negativo).
 * O deslocamento dos pixels roda na GPU (shader do GlDrawer): sem textura extra, sem passada a mais.
 */
object SqueezeEffect : EffectDef {
    override val id = "squeeze"

    const val AXIS = 0
    const val AMOUNT = 1
    const val CENTER = 2

    override val params = listOf(
        ParamSpec("Direção", 0f, 1f, 0f, 1f, 0, options = listOf("VERTICAL", "HORIZONTAL")),
        ParamSpec("Quantidade", -100f, 100f, 60f, 0.1f, 1, "%"),
        ParamSpec("Centro", -100f, 200f, 50f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun warp(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 6f
        out[1] = v[AXIS].roundToInt().toFloat()
        val a = v[AMOUNT] / 100f
        out[2] = if (a >= 0f) a * 1.5f else a * 0.95f
        out[3] = v[CENTER] / 100f
        return true
    }
}
