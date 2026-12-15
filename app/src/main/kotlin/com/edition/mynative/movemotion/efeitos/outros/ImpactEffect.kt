package com.edition.mynative.movemotion

/**
 * Impacto (Hit): linhas de velocidade saindo de um ponto, cores invertidas / preto e branco de alto contraste
 * e um clarão branco, como no quadro de um soco de anime. Desenhado na GPU (ver GlDrawer).
 * Use keyframes na Intensidade para o impacto durar só alguns quadros.
 */
object ImpactEffect : EffectDef {
    override val id = "impact_hit"
    override val timeVarying get() = true

    const val INTENSITY = 0
    const val LINES = 1
    const val START = 2
    const val CX = 3
    const val CY = 4
    const val INVERT = 5
    const val CONTRAST = 6
    const val FLASH = 7
    const val LINE_COLOR = 8
    const val SPEED = 9
    const val SEED = 10

    override val params = listOf(
        ParamSpec("Intensidade", 0f, 100f, 100f, 0.1f, 1, "%"),
        ParamSpec("Linhas de velocidade", 0f, 100f, 60f, 0.1f, 1, "%"),
        ParamSpec("Início das linhas", 0f, 100f, 25f, 0.1f, 1, "%"),
        ParamSpec("Centro X", -100f, 200f, 50f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Centro Y", -100f, 200f, 50f, 0.1f, 1, "%"),
        ParamSpec("Inverter cores", 0f, 100f, 100f, 0.1f, 1, "%"),
        ParamSpec("Preto e branco", 0f, 100f, 70f, 0.1f, 1, "%"),
        ParamSpec("Clarão", 0f, 100f, 40f, 0.1f, 1, "%"),
        ParamSpec("Cor das linhas", 0f, 1f, 0f, 1f, 0, options = listOf("BRANCO", "PRETO")),
        ParamSpec("Velocidade", 0f, 300f, 100f, 1f, 0, "%"),
        ParamSpec("Semente", 0f, 999f, 3f, 1f, 0)
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 2f
        out[1] = t * v[SPEED] / 100f
        out[2] = (v[INTENSITY] / 100f).coerceAtLeast(0f)
        out[3] = v[LINES]
        out[4] = v[START] / 100f * 0.8f
        out[5] = v[CX] / 100f
        out[6] = v[CY] / 100f
        out[7] = v[INVERT] / 100f
        out[8] = v[CONTRAST] / 100f
        out[9] = v[FLASH] / 100f
        out[10] = v[SEED]
        out[11] = if (v[LINE_COLOR] > 0.5f) 1f else 0f
        return true
    }
}
