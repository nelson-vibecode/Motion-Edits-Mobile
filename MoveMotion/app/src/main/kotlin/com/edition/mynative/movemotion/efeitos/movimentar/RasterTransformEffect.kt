package com.edition.mynative.movemotion

import kotlin.math.max

/**
 * Transformação Raster: escala, gira e desloca a camada DEPOIS de tudo (como Mover e Transformar, mas sobre o
 * resultado já pronto, efeitos anteriores incluídos). Escala é um multiplicador (1 = igual), Ângulo em graus em
 * volta do centro, Deslocamento em pixels da composição. alfa é a opacidade da cópia transformada e
 * Preencher a da camada original, que continua no lugar (como no efeito de referência). "Máscara para Camada" (cortar o resultado nos limites originais da camada) e "Amostragem" (mais próximo / linear) são
 * guardadas mas ainda não agem no desenho.
 */
object RasterTransformEffect : EffectDef {
    override val id = "raster_transform"

    const val SCALE = 0
    const val ANGLE = 1
    const val OFF_X = 2
    const val OFF_Y = 3
    const val MASK = 4
    const val ALPHA = 5
    const val FILL = 6
    const val SAMPLING = 7

    override val params = listOf(
        ParamSpec("Escala", 0f, 20f, 1f, 0.01f, 2),
        ParamSpec("Ângulo", -3600f, 3600f, 0f, 0.1f, 1, "°"),
        ParamSpec("X", -5000f, 5000f, 0f, 1f, 0, pairedWithNext = true),
        ParamSpec("Y", -5000f, 5000f, 0f, 1f, 0),
        ParamSpec("Máscara para Camada", 0f, 1f, 0f, 1f, 0, toggle = true),
        ParamSpec("alfa", 0f, 100f, 100f, 1f, 0, "%"),
        ParamSpec("Preencher", 0f, 100f, 100f, 1f, 0, "%"),
        ParamSpec("Amostragem", 0f, 1f, 1f, 1f, 0, options = listOf("MAIS PRÓXIMO", "LINEAR"))
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun displacement(v: FloatArray, t: Float, out: FloatArray) {
        // pixels -> milésimos da largura (o Y usa a mesma distância em pixels)
        val w = max(EffectRegistry.compWidth, 1f)
        out[0] = v[OFF_X] / w * 1000f
        out[1] = v[OFF_Y] / w * 1000f
    }

    override fun scale(v: FloatArray, t: Float, out: FloatArray) {
        val s = max(v[SCALE], 0.001f)
        out[0] = s
        out[1] = s
    }

    override fun rotation(v: FloatArray, t: Float): Float = v[ANGLE]

    /** A cópia transformada usa o alfa; a camada original que fica no lugar usa Preencher. */
    override val keepsOriginal get() = true

    override fun opacity(v: FloatArray, t: Float, out: FloatArray) {
        out[0] = (v[ALPHA] / 100f).coerceIn(0f, 1f)
        out[1] = 1f
    }

    override fun originalOpacity(v: FloatArray, t: Float): Float = (v[FILL] / 100f).coerceIn(0f, 1f)
}
