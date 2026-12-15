package com.edition.mynative.movemotion

/**
 * Cortes (Desmantelar): riscos retos e finos, brancos com brilho colorido, que cruzam a camada num ângulo
 * e piscam a 12 quadros por segundo, como os cortes do Sukuna. Roda na GPU (ver GlDrawer).
 */
object SlashEffect : EffectDef {
    override val id = "slash"
    override val timeVarying get() = true

    const val INTENSITY = 0
    const val COUNT = 1
    const val THICK = 2
    const val CX = 3
    const val CY = 4
    const val ANGLE = 5
    const val GLOW = 6
    const val LENGTH = 7
    const val HUE = 8
    const val SPEED = 9
    const val SEED = 10

    override val params = listOf(
        ParamSpec("Intensidade", 0f, 100f, 100f, 0.1f, 1, "%"),
        ParamSpec("Cortes", 1f, 10f, 3f, 1f, 0),
        ParamSpec("Espessura", 0f, 100f, 35f, 0.1f, 1, "%"),
        ParamSpec("Centro X", -100f, 200f, 50f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Centro Y", -100f, 200f, 50f, 0.1f, 1, "%"),
        ParamSpec("Ângulo", 0f, 360f, 35f, 0.1f, 1, "°"),
        ParamSpec("Brilho", 0f, 100f, 50f, 0.1f, 1, "%"),
        ParamSpec("Comprimento", 10f, 300f, 100f, 0.1f, 1, "%"),
        ParamSpec("Cor do brilho", 0f, 360f, 200f, 1f, 0, "°"),
        ParamSpec("Velocidade", 0f, 300f, 100f, 1f, 0, "%"),
        ParamSpec("Semente", 0f, 999f, 2f, 1f, 0)
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 5f
        out[1] = t * v[SPEED] / 100f
        out[2] = (v[INTENSITY] / 100f).coerceAtLeast(0f)
        out[3] = v[COUNT]
        out[4] = v[THICK] / 100f
        out[5] = v[CX] / 100f
        out[6] = v[CY] / 100f
        out[7] = Math.toRadians(v[ANGLE].toDouble()).toFloat()
        out[8] = v[SEED]
        out[9] = v[GLOW] / 100f
        out[10] = v[LENGTH] / 100f
        out[11] = v[HUE] / 360f
        return true
    }
}
