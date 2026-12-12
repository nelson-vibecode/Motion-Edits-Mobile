package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Caleidoscópio: repete uma fatia da imagem em volta de um ponto, com espelhos, formando um padrão.
 * O deslocamento dos pixels roda na GPU (shader do GlDrawer): sem textura extra, sem passada a mais.
 */
object KaleidoscopeEffect : EffectDef {
    override val id = "kaleidoscope"

    const val CX = 0
    const val CY = 1
    const val SEGMENTS = 2
    const val ROTATION = 3
    const val SOURCE = 4
    const val ZOOM = 5

    override val params = listOf(
        ParamSpec("Centro X", -100f, 200f, 50f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Centro Y", -100f, 200f, 50f, 0.1f, 1, "%"),
        ParamSpec("Segmentos", 1f, 48f, 6f, 1f, 0),
        ParamSpec("Rotação", -3600f, 3600f, 0f, 0.1f, 1, "°"),
        ParamSpec("Ângulo da fonte", -3600f, 3600f, 0f, 0.1f, 1, "°"),
        ParamSpec("Zoom", 10f, 1000f, 100f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun warp(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 10f
        out[1] = v[CX] / 100f
        out[2] = v[CY] / 100f
        out[3] = max(v[SEGMENTS].roundToInt(), 1).toFloat()
        out[4] = Math.toRadians(v[ROTATION].toDouble()).toFloat()
        out[5] = Math.toRadians(v[SOURCE].toDouble()).toFloat()
        out[6] = max(v[ZOOM] / 100f, 0.01f)
        return true
    }
}
