package com.edition.mynative.movemotion

import kotlin.math.PI

/**
 * Sombra em degradê (categoria Cor e luz): um degradê de sombra DENTRO do objeto, que escurece um lado e
 * some suave para o outro. O Ângulo gira o lado da sombra, a Posição empurra o degradê pelo objeto e o Tamanho
 * decide quão suave ele é. "Luz no lado oposto" clareia o lado sem sombra. Não passa da borda do desenho.
 * Na GPU é o tipo 31 do shader ("fxShade").
 */
object ShadeGradientEffect : EffectDef {
    override val id = "shade_gradient"

    const val POWER = 0
    const val ANGLE = 1
    const val POS = 2
    const val SIZE = 3
    const val LIGHT = 4
    const val HUE = 5
    const val SAT = 6
    const val VAL = 7

    override val params = listOf(
        ParamSpec("Intensidade da sombra", 0f, 100f, 60f, 0.1f, 1, "%"),
        ParamSpec("Ângulo (lado da sombra)", 0f, 360f, 90f, 0.1f, 1, "°"),
        ParamSpec("Posição do degradê", 0f, 100f, 50f, 0.1f, 1, "%"),
        ParamSpec("Tamanho do degradê", 0f, 100f, 60f, 0.1f, 1, "%"),
        ParamSpec("Luz no lado oposto", 0f, 100f, 0f, 0.1f, 1, "%"),
        ParamSpec("Cor da sombra (matiz)", 0f, 360f, 0f, 0.1f, 1, "°"),
        ParamSpec("Saturação da cor", 0f, 100f, 0f, 0.1f, 1, "%"),
        ParamSpec("Claridade da cor", 0f, 100f, 0f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        if (v[POWER] <= 0f && v[LIGHT] <= 0f) return false
        out[0] = 31f
        out[1] = v[POWER] / 100f
        out[2] = (v[ANGLE] * PI / 180.0).toFloat()
        out[3] = v[POS] / 100f
        out[4] = v[SIZE] / 100f
        out[5] = v[LIGHT] / 100f
        val rgb = android.graphics.Color.HSVToColor(
            floatArrayOf(((v[HUE] % 360f) + 360f) % 360f, (v[SAT] / 100f).coerceIn(0f, 1f), (v[VAL] / 100f).coerceIn(0f, 1f))
        )
        out[8] = ((rgb shr 16) and 255) / 255f
        out[9] = ((rgb shr 8) and 255) / 255f
        out[10] = (rgb and 255) / 255f
        return true
    }
}
