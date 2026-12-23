package com.edition.mynative.movemotion

import kotlin.math.floor

/** Cor da tinta (matiz 0..360, saturação 0..100, brilho 0..100) escrita em out[8..10]. */
internal fun putInk(out: FloatArray, hue: Float, sat: Float, value: Float) {
    val rgb = android.graphics.Color.HSVToColor(
        floatArrayOf(((hue % 360f) + 360f) % 360f, (sat / 100f).coerceIn(0f, 1f), (value / 100f).coerceIn(0f, 1f))
    )
    out[8] = ((rgb shr 16) and 255) / 255f
    out[9] = ((rgb shr 8) and 255) / 255f
    out[10] = (rgb and 255) / 255f
}

/**
 * Retícula (screentone): as sombras viram pontinhos, como a tinta impressa do mangá. Quanto mais escuro, maior o ponto.
 * Modo "Tinta" põe pontos de tinta no papel; modo "Cor" mantém a cor da imagem nos pontos. Desenhado na GPU (tipo 18).
 */
object HalftoneEffect : EffectDef {
    override val id = "halftone"

    const val SIZE = 0
    const val ANGLE = 1
    const val GAMMA = 2
    const val MODE = 3
    const val PAPER = 4
    const val SOFT = 5
    const val MIXV = 6
    const val HUE = 7
    const val SAT = 8
    const val VAL = 9

    override val params = listOf(
        ParamSpec("Tamanho do ponto", 0.5f, 20f, 3f, 0.05f, 2, "%"),
        ParamSpec("Ângulo da retícula", 0f, 180f, 45f, 0.1f, 1, "°"),
        ParamSpec("Contraste", 20f, 300f, 100f, 1f, 0, "%"),
        ParamSpec("Modo", 0f, 1f, 0f, 1f, 0, options = listOf("Tinta no papel", "Cor da imagem")),
        ParamSpec("Papel", 0f, 100f, 100f, 0.1f, 1, "%"),
        ParamSpec("Suavidade do ponto", 0f, 100f, 25f, 0.1f, 1, "%"),
        ParamSpec("Intensidade", 0f, 100f, 100f, 0.1f, 1, "%"),
        ParamSpec("Tinta (matiz)", 0f, 360f, 0f, 0.1f, 1, "°", showIf = MODE to 0),
        ParamSpec("Tinta (saturação)", 0f, 100f, 0f, 0.1f, 1, "%", showIf = MODE to 0),
        ParamSpec("Tinta (brilho)", 0f, 100f, 6f, 0.1f, 1, "%", showIf = MODE to 0)
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        if (v[MIXV] <= 0f) return false
        out[0] = 18f
        out[1] = v[SIZE] / 100f
        out[2] = Math.toRadians(v[ANGLE].toDouble()).toFloat()
        out[3] = v[MIXV] / 100f
        out[4] = 100f / v[GAMMA].coerceAtLeast(20f)
        out[5] = if (v[MODE] >= 0.5f) 1f else 0f
        out[6] = v[PAPER] / 100f
        out[7] = 0.02f + v[SOFT] / 100f * 0.35f
        putInk(out, v[HUE], v[SAT], v[VAL])
        return true
    }
}

/**
 * Preto e branco de mangá: só tinta e papel, sem cinza (ou com 3 e 4 níveis para sombras chapadas). Limiar escolhe o que
 * vira preto. Papel transparente deixa só a tinta, para por cima de outro fundo. Desenhado na GPU (tipo 19).
 */
object MangaBWEffect : EffectDef {
    override val id = "manga_bw"

    const val THRESH = 0
    const val SOFT = 1
    const val LEVELS = 2
    const val INVERT = 3
    const val CLEAR = 4

    override val params = listOf(
        ParamSpec("Limiar", 0f, 100f, 50f, 0.1f, 1, "%"),
        ParamSpec("Suavidade", 0f, 50f, 2f, 0.1f, 1, "%"),
        ParamSpec("Níveis de cinza", 2f, 5f, 2f, 1f, 0),
        ParamSpec("Inverter", 0f, 1f, 0f, 1f, 0, toggle = true),
        ParamSpec("Papel transparente", 0f, 1f, 0f, 1f, 0, toggle = true)
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 19f
        out[1] = v[THRESH] / 100f
        out[2] = v[SOFT] / 100f
        out[3] = if (v[INVERT] >= 0.5f) 1f else 0f
        out[4] = v[LEVELS].coerceIn(2f, 5f)
        out[5] = if (v[CLEAR] >= 0.5f) 1f else 0f
        return true
    }
}

/**
 * Hachura: as sombras viram riscos de caneta, cruzando por camadas (quanto mais escuro, mais camadas). Pode ficar por
 * cima da imagem ou no papel branco, e tremer a cada quadro. Desenhado na GPU (tipo 20).
 */
object HatchEffect : EffectDef {
    override val id = "hatching"
    override val timeVarying get() = true

    const val SPACING = 0
    const val ANGLE = 1
    const val THICK = 2
    const val LAYERS = 3
    const val CROSS = 4
    const val OVER = 5
    const val MIXV = 6
    const val FPS = 7
    const val HUE = 8
    const val SAT = 9
    const val VAL = 10

    override val params = listOf(
        ParamSpec("Espaçamento", 0.5f, 10f, 2.5f, 0.05f, 2, "%"),
        ParamSpec("Ângulo", 0f, 180f, 45f, 0.1f, 1, "°"),
        ParamSpec("Espessura do risco", 5f, 90f, 35f, 0.1f, 1, "%"),
        ParamSpec("Camadas", 1f, 3f, 3f, 1f, 0),
        ParamSpec("Ângulo entre camadas", 0f, 90f, 60f, 0.1f, 1, "°"),
        ParamSpec("Sobre a imagem", 0f, 1f, 1f, 1f, 0, toggle = true),
        ParamSpec("Intensidade", 0f, 100f, 100f, 0.1f, 1, "%"),
        ParamSpec("Tremida (0 = parada)", 0f, 24f, 0f, 1f, 0, "fps"),
        ParamSpec("Tinta (matiz)", 0f, 360f, 0f, 0.1f, 1, "°"),
        ParamSpec("Tinta (saturação)", 0f, 100f, 0f, 0.1f, 1, "%"),
        ParamSpec("Tinta (brilho)", 0f, 100f, 8f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        if (v[MIXV] <= 0f) return false
        out[0] = 20f
        out[1] = v[SPACING] / 100f
        out[2] = Math.toRadians(v[ANGLE].toDouble()).toFloat()
        out[3] = v[THICK] / 100f
        out[4] = v[MIXV] / 100f
        out[5] = v[LAYERS].coerceIn(1f, 3f)
        out[6] = Math.toRadians(v[CROSS].toDouble()).toFloat()
        out[7] = if (v[FPS] >= 1f) (floor((t * v[FPS]).toDouble()).toFloat() % 997f) + 1f else 0f
        putInk(out, v[HUE], v[SAT], v[VAL])
        out[11] = if (v[OVER] >= 0.5f) 1f else 0f
        return true
    }
}
