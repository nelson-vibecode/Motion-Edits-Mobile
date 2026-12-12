package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Deslocamento turbulento: empurra os pixels com um ruído que muda sozinho, como fumaça ou água. Complexidade soma camadas de detalhe.
 * O deslocamento dos pixels roda na GPU (shader do GlDrawer): sem textura extra, sem passada a mais.
 */
object TurbulentDisplaceEffect : EffectDef {
    override val id = "turbulent_displace"
    override val timeVarying get() = true

    const val AMOUNT = 0
    const val SIZE = 1
    const val OFFX = 2
    const val OFFY = 3
    const val COMPLEXITY = 4
    const val EVOLUTION = 5
    const val SPEED = 6
    const val SEED = 7
    const val PIN = 8

    override val params = listOf(
        ParamSpec("Quantidade", 0f, 100f, 6f, 0.1f, 1, "%"),
        ParamSpec("Tamanho", 1f, 400f, 40f, 0.1f, 1, "%"),
        ParamSpec("Deslocamento X", -1000f, 1000f, 0f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Deslocamento Y", -1000f, 1000f, 0f, 0.1f, 1, "%"),
        ParamSpec("Complexidade", 1f, 4f, 2f, 1f, 0),
        ParamSpec("Evolução", -1000f, 1000f, 0f, 0.01f, 2),
        ParamSpec("Velocidade da evolução", -10f, 10f, 0.25f, 0.01f, 2, "Hz"),
        ParamSpec("Semente aleatória", 0f, 1000f, 1f, 1f, 0),
        ParamSpec("Fixar bordas", 0f, 1f, 0f, 1f, 0, toggle = true)
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun warp(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 8f
        out[1] = v[AMOUNT] / 100f
        out[2] = max(v[SIZE] / 100f, 0.005f)
        out[3] = v[COMPLEXITY].roundToInt().coerceIn(1, 4).toFloat()
        val ang = 2.0 * PI * (v[EVOLUTION] + v[SPEED] * t)
        out[4] = cos(ang).toFloat()
        out[5] = sin(ang).toFloat()
        out[6] = v[OFFX] / 100f
        out[7] = v[OFFY] / 100f
        out[8] = v[SEED]
        out[9] = if (v[PIN] > 0.5f) 1f else 0f
        return true
    }
}
