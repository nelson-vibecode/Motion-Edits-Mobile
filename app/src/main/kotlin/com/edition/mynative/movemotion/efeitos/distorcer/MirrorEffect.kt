package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Espelhar: reflete um lado da imagem sobre o outro, a partir de uma linha com centro e ângulo escolhidos.
 * O deslocamento dos pixels roda na GPU (shader do GlDrawer): sem textura extra, sem passada a mais.
 */
object MirrorEffect : EffectDef {
    override val id = "mirror"

    const val CX = 0
    const val CY = 1
    const val ANGLE = 2
    const val FLIP = 3

    override val params = listOf(
        ParamSpec("Centro X", -100f, 200f, 50f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Centro Y", -100f, 200f, 50f, 0.1f, 1, "%"),
        ParamSpec("Ângulo", -3600f, 3600f, 0f, 0.1f, 1, "°"),
        ParamSpec("Inverter lado", 0f, 1f, 0f, 1f, 0, toggle = true)
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun warp(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 9f
        out[1] = v[CX] / 100f
        out[2] = v[CY] / 100f
        out[3] = -Math.toRadians(v[ANGLE].toDouble()).toFloat()
        out[4] = if (v[FLIP] > 0.5f) 1f else 0f
        return true
    }
}
