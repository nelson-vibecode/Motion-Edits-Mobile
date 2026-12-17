package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.sin

/** Piscar: a camada liga e desliga na [Velocidade] (vezes por segundo). */
object BlinkEffect : EffectDef {
    override val id = "opacity_blink"
    override val timeVarying get() = true
    override val params = listOf(
        ParamSpec("Velocidade", 0.1f, 30f, 4f, 0.1f, 1, " Hz"),
        ParamSpec("Opacidade mínima", 0f, 100f, 0f, 0.1f, 1, "%"),
        ParamSpec("Tempo ligada", 5f, 95f, 50f, 0.1f, 1, "%")
    )
    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()
    override fun opacity(v: FloatArray, t: Float, out: FloatArray) {
        val ph = t * v[0]
        val f = ph - Math.floor(ph.toDouble()).toFloat()
        out[0] = if (f < v[2] / 100f) 1f else v[1] / 100f
        out[1] = 1f
    }
}

/** Pulsar: a opacidade sobe e desce suavemente. */
object PulseOpacityEffect : EffectDef {
    override val id = "opacity_pulse"
    override val timeVarying get() = true
    override val params = listOf(
        ParamSpec("Velocidade", 0.05f, 20f, 1f, 0.05f, 2, " Hz"),
        ParamSpec("Opacidade mínima", 0f, 100f, 20f, 0.1f, 1, "%")
    )
    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()
    override fun opacity(v: FloatArray, t: Float, out: FloatArray) {
        val mn = v[1] / 100f
        out[0] = mn + (1f - mn) * (0.5f + 0.5f * sin(2.0 * PI * v[0] * t).toFloat())
        out[1] = 1f
    }
}
