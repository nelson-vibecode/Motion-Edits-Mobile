package com.edition.mynative.movemotion

import kotlin.math.exp
import kotlin.math.floor

/**
 * Aberração cromática: o vermelho e o azul se separam do verde, como numa lente de câmera ou no golpe de um anime.
 * Direção em linha (ângulo) ou radial (cresce para as bordas). "Batida" faz a separação vir forte e acalmar.
 * Desenhado na GPU (tipo 16 do shader "fxChroma"); lê a imagem original da camada.
 */
object ChromaticAberrationEffect : EffectDef {
    override val id = "chromatic_aberration"
    override val timeVarying get() = true

    const val AMOUNT = 0
    const val MODE = 1
    const val ANGLE = 2
    const val BEAT = 3
    const val DECAY = 4

    override val params = listOf(
        ParamSpec("Distância", 0f, 15f, 1.5f, 0.01f, 2, "%"),
        ParamSpec("Modo", 0f, 1f, 0f, 1f, 0, options = listOf("Direção", "Radial")),
        ParamSpec("Ângulo", 0f, 360f, 0f, 0.1f, 1, "°", showIf = MODE to 0),
        ParamSpec("Batida (0 = sempre)", 0f, 10f, 0f, 0.01f, 2, "Hz"),
        ParamSpec("Queda da batida", 1f, 40f, 14f, 0.1f, 1)
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        if (v[AMOUNT] <= 0f) return false
        var k = 1f
        val hz = v[BEAT]
        if (hz > 0.001f) {
            val c = t * hz
            val tau = (c - floor(c)) / hz
            k = exp((-v[DECAY] * tau).toDouble()).toFloat()
        }
        out[0] = 16f
        out[1] = v[AMOUNT] / 100f
        out[2] = if (v[MODE] >= 0.5f) 1f else 0f
        out[3] = Math.toRadians(v[ANGLE].toDouble()).toFloat()
        out[4] = k
        return true
    }
}
