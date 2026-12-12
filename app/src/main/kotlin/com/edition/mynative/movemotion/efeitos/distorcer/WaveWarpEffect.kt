package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Curvatura da onda: ondula a camada como uma bandeira. Tipo de onda, direção, altura, largura, velocidade e fase.
 * O deslocamento dos pixels roda na GPU (shader do GlDrawer): sem textura extra, sem passada a mais.
 */
object WaveWarpEffect : EffectDef {
    override val id = "wave_warp"
    override val timeVarying get() = true

    const val TYPE = 0
    const val ANGLE = 1
    const val HEIGHT = 2
    const val WIDTH = 3
    const val SPEED = 4
    const val PHASE = 5
    const val PIN = 6

    override val params = listOf(
        ParamSpec("Tipo de onda", 0f, 2f, 0f, 1f, 0, options = listOf("SENO", "TRIÂNGULO", "DENTE DE SERRA")),
        ParamSpec("Direção", -3600f, 3600f, 0f, 0.1f, 1, "°"),
        ParamSpec("Altura da onda", 0f, 100f, 6f, 0.1f, 1, "%"),
        ParamSpec("Largura da onda", 1f, 400f, 35f, 0.1f, 1, "%"),
        ParamSpec("Velocidade", -10f, 10f, 0.5f, 0.01f, 2, "Hz"),
        ParamSpec("Fase", -100f, 100f, 0f, 0.01f, 2),
        ParamSpec("Fixar bordas", 0f, 1f, 0f, 1f, 0, toggle = true)
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun warp(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 1f
        out[1] = -Math.toRadians(v[ANGLE].toDouble()).toFloat()
        out[2] = max(v[WIDTH] / 100f, 0.001f)
        out[3] = v[HEIGHT] / 100f
        out[4] = v[PHASE] + v[SPEED] * t
        out[5] = v[TYPE].roundToInt().toFloat()
        out[6] = if (v[PIN] > 0.5f) 1f else 0f
        return true
    }
}
