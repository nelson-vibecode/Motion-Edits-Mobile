package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pinçar/saliências: estufa (valor positivo) ou aperta (negativo) a imagem em volta de um ponto, como uma lente.
 * O deslocamento dos pixels roda na GPU (shader do GlDrawer): sem textura extra, sem passada a mais.
 */
object PinchBulgeEffect : EffectDef {
    override val id = "pinch_bulge"

    const val CX = 0
    const val CY = 1
    const val RADIUS = 2
    const val AMOUNT = 3

    override val params = listOf(
        ParamSpec("Centro X", -100f, 200f, 50f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Centro Y", -100f, 200f, 50f, 0.1f, 1, "%"),
        ParamSpec("Raio", 1f, 400f, 50f, 0.1f, 1, "%"),
        ParamSpec("Quantidade", -100f, 100f, 60f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun warp(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 4f
        out[1] = v[CX] / 100f
        out[2] = v[CY] / 100f
        out[3] = max(v[RADIUS] / 100f, 0.001f)
        out[4] = (v[AMOUNT] / 100f).coerceIn(-1f, 1f) * 0.95f
        return true
    }
}
