package com.edition.mynative.movemotion

import kotlin.math.floor

/**
 * Deslocamento aleatório: a camada passeia, sem pulos, por posições sorteadas (ruído suave).
 * Propriedades: Magnitude (tamanho do passeio), Evolução (anda pelo ruído; animável),
 * Semente (outro sorteio), Dispersão (50% = normal; 0% = quieto, 100% = o dobro) e
 * Frequência (quantas posições novas por segundo).
 */
object RandomOffsetEffect : EffectDef {
    override val id = "random_offset"
    override val timeVarying get() = true

    const val MAGNITUDE = 0
    const val EVOLUTION = 1
    const val SEED = 2
    const val DISPERSION = 3
    const val FREQUENCY = 4

    override val params = listOf(
        ParamSpec("Magnitude", 0f, 1000f, 50f, 1f, 0),
        ParamSpec("Evolução", -200f, 200f, 0f, 0.05f, 2),
        ParamSpec("Semente", 0f, 1000f, 0f, 1f, 2),
        ParamSpec("Dispersão", 0f, 100f, 50f, 1f, 0, "%"),
        ParamSpec("Frequência", 0f, 30f, 1.5f, 0.1f, 1, " Hz")
    )

    override fun preset(presetId: String): FloatArray = when (presetId) {
        "float" -> floatArrayOf(30f, 0f, 0f, 50f, 0.6f)
        "handheld" -> floatArrayOf(12f, 0f, 0f, 40f, 6f)
        "chaos" -> floatArrayOf(150f, 0f, 0f, 100f, 5f)
        else -> params.map { it.def }.toFloatArray()
    }

    override fun displacement(v: FloatArray, t: Float, out: FloatArray) {
        val phase = v[EVOLUTION] + t * v[FREQUENCY]
        val seed = floor(v[SEED]).toInt()
        val amp = v[MAGNITUDE] * (v[DISPERSION] / 50f)
        out[0] = noise(phase, seed, 0) * amp
        out[1] = noise(phase, seed, 1) * amp
    }

    private fun hash(i: Int, seed: Int, axis: Int): Float {
        var h = i * 374761393 + seed * 668265263 + axis * 1274126177
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 8388607.5f - 1f
    }

    /** Ruído de valor 1D suave (quíntico), de -1 a 1, sem saltos. */
    private fun noise(p: Float, seed: Int, axis: Int): Float {
        val i = floor(p).toInt()
        val f = p - i
        val s = f * f * f * (f * (f * 6f - 15f) + 10f)
        val a = hash(i, seed, axis)
        val b = hash(i + 1, seed, axis)
        return a + (b - a) * s
    }
}
