package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.cos

/**
 * Brilho total (categoria Cor e luz): a luz toma a imagem inteira, as partes claras estouram e as bordas ficam
 * com um brilho desfocado. A área desenhada (opcional) escolhe onde o brilho aparece. Cores escolhidas em
 * vermelho, verde e azul. Desenhado na GPU (tipo 28 do shader "fxGlowTotal").
 */
object GlowTotalEffect : EffectDef {
    override val id = "glow_total"
    override val timeVarying get() = true
    override val fxArea get() = true

    const val POWER = 0
    const val COVER = 1
    const val BLOOM = 2
    const val WIDTH = 3
    const val SOFT = 4
    const val PULSE = 5
    const val LIGHT_R = 6
    const val EDGE_R = 9

    override val params = listOf(
        ParamSpec("Intensidade", 0f, 200f, 70f, 1f, 0, "%"),
        ParamSpec("Cobrir a imagem", 0f, 100f, 0f, 1f, 0, "%"),
        ParamSpec("Estouro das partes claras", 0f, 200f, 0f, 1f, 0, "%"),
        ParamSpec("Tamanho da borda", 1f, 40f, 12f, 0.1f, 1, "%"),
        ParamSpec("Desfoque da borda", 0f, 100f, 70f, 1f, 0, "%"),
        ParamSpec("Pulsar (0 = parado)", 0f, 5f, 0f, 0.01f, 2, "Hz"),
        ParamSpec("Luz: vermelho", 0f, 255f, 255f, 1f, 0),
        ParamSpec("Luz: verde", 0f, 255f, 240f, 1f, 0),
        ParamSpec("Luz: azul", 0f, 255f, 210f, 1f, 0),
        ParamSpec("Borda: vermelho", 0f, 255f, 120f, 1f, 0),
        ParamSpec("Borda: verde", 0f, 255f, 200f, 1f, 0),
        ParamSpec("Borda: azul", 0f, 255f, 255f, 1f, 0)
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        if (v[POWER] <= 0f) return false
        var k = 1f
        val hz = v[PULSE]
        if (hz > 0.001f) k = 0.65f + 0.35f * cos(t * hz * 2f * PI.toFloat())
        out[0] = 28f
        out[1] = v[POWER] / 100f * k
        out[2] = v[COVER] / 100f
        out[3] = v[WIDTH] / 100f
        out[4] = v[SOFT] / 100f
        for (i in 0 until 3) out[5 + i] = (v[LIGHT_R + i] / 255f).coerceIn(0f, 1f)
        out[8] = v[BLOOM] / 100f
        for (i in 0 until 3) out[9 + i] = (v[EDGE_R + i] / 255f).coerceIn(0f, 1f)
        return true
    }
}
