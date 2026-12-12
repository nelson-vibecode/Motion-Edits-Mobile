package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Ondulação circular: ondas que saem de um ponto, como uma gota na água. Raio limita até onde as ondas chegam e Atenuação as apaga com a distância.
 * O deslocamento dos pixels roda na GPU (shader do GlDrawer): sem textura extra, sem passada a mais.
 */
object CircularRippleEffect : EffectDef {
    override val id = "circular_ripple"
    override val timeVarying get() = true

    const val CX = 0
    const val CY = 1
    const val HEIGHT = 2
    const val WIDTH = 3
    const val SPEED = 4
    const val PHASE = 5
    const val RADIUS = 6
    const val DECAY = 7

    override val params = listOf(
        ParamSpec("Centro X", -100f, 200f, 50f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Centro Y", -100f, 200f, 50f, 0.1f, 1, "%"),
        ParamSpec("Altura da onda", 0f, 100f, 4f, 0.1f, 1, "%"),
        ParamSpec("Largura da onda", 1f, 400f, 18f, 0.1f, 1, "%"),
        ParamSpec("Velocidade", -10f, 10f, 0.6f, 0.01f, 2, "Hz"),
        ParamSpec("Fase", -100f, 100f, 0f, 0.01f, 2),
        ParamSpec("Raio (0 = sem limite)", 0f, 400f, 70f, 0.1f, 1, "%"),
        ParamSpec("Atenuação", 0f, 100f, 0f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun warp(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 2f
        out[1] = v[CX] / 100f
        out[2] = v[CY] / 100f
        out[3] = v[HEIGHT] / 100f
        out[4] = max(v[WIDTH] / 100f, 0.001f)
        out[5] = v[PHASE] + v[SPEED] * t
        out[6] = v[RADIUS] / 100f
        out[7] = v[DECAY] / 100f * 8f
        return true
    }
}
