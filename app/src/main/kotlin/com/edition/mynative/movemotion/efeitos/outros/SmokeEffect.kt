package com.edition.mynative.movemotion

/**
 * Fumaça: nuvens de fumaça que sobem e se desmancham por cima da camada (ruído fractal, sem imagem extra).
 * Dá para deixar mais escura ou clara, mais densa, com vento e com mais peso embaixo. Roda na GPU.
 */
object SmokeEffect : EffectDef {
    override val id = "smoke"
    override val timeVarying get() = true

    const val OPACITY = 0
    const val SIZE = 1
    const val TURB = 2
    const val COVER = 3
    const val BIAS = 4
    const val BRIGHT = 5
    const val SOFT = 6
    const val WIND = 7
    const val SPEED = 8
    const val SEED = 9

    override val params = listOf(
        ParamSpec("Opacidade", 0f, 100f, 70f, 0.1f, 1, "%"),
        ParamSpec("Tamanho", 10f, 400f, 100f, 0.1f, 1, "%"),
        ParamSpec("Turbulência", 0f, 100f, 60f, 0.1f, 1, "%"),
        ParamSpec("Cobertura", 0f, 100f, 55f, 0.1f, 1, "%"),
        ParamSpec("Mais densa embaixo", -100f, 100f, 60f, 0.1f, 1, "%"),
        ParamSpec("Brilho", 0f, 100f, 25f, 0.1f, 1, "%"),
        ParamSpec("Suavidade", 0f, 100f, 60f, 0.1f, 1, "%"),
        ParamSpec("Vento", -100f, 100f, 20f, 0.1f, 1, "%"),
        ParamSpec("Velocidade", 0f, 300f, 100f, 1f, 0, "%"),
        ParamSpec("Semente", 0f, 999f, 11f, 1f, 0)
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 3f
        out[1] = t * v[SPEED] / 100f
        out[2] = (v[OPACITY] / 100f).coerceAtLeast(0f)
        out[3] = 2.5f / (v[SIZE] / 100f).coerceAtLeast(0.05f)
        out[4] = v[TURB] / 100f
        out[5] = v[COVER] / 100f
        out[6] = v[BIAS] / 100f
        out[7] = v[BRIGHT] / 100f
        out[8] = v[SEED]
        out[9] = v[SOFT] / 100f
        out[10] = v[WIND] / 100f
        out[11] = 0f
        return true
    }
}
