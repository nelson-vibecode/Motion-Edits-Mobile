package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Coordenadas polares: converte a imagem de retângulo para círculo (ou o contrário). Interpolação mistura com a imagem original.
 * O deslocamento dos pixels roda na GPU (shader do GlDrawer): sem textura extra, sem passada a mais.
 */
object PolarCoordinatesEffect : EffectDef {
    override val id = "polar_coordinates"

    const val MODE = 0
    const val BLEND = 1
    const val CX = 2
    const val CY = 3

    override val params = listOf(
        ParamSpec("Tipo", 0f, 1f, 0f, 1f, 0, options = listOf("RETANGULAR PARA POLAR", "POLAR PARA RETANGULAR")),
        ParamSpec("Interpolação", 0f, 100f, 100f, 0.1f, 1, "%"),
        ParamSpec("Centro X", -100f, 200f, 50f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Centro Y", -100f, 200f, 50f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun warp(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 11f
        out[1] = v[CX] / 100f
        out[2] = v[CY] / 100f
        out[3] = v[MODE].roundToInt().toFloat()
        out[4] = (v[BLEND] / 100f).coerceIn(0f, 1f)
        return true
    }
}
