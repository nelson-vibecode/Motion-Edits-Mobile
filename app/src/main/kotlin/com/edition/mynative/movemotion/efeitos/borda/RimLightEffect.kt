package com.edition.mynative.movemotion

/**
 * Brilho de borda (categoria Desenho e Borda): uma luz, como a do sol, acende só a borda do objeto que está virada
 * para ela. O Ângulo muda de onde vem a luz (anime com keyframes para o sol passar). Em modo Sombra a mesma
 * borda escurece, como o lado de fora da luz. Desenhado na GPU (tipo 11 do shader "fxRim").
 */
object RimLightEffect : EffectDef {
    override val id = "rim_light"

    const val ANGLE = 0
    const val THICK = 1
    const val SPREAD = 2
    const val POWER = 3
    const val SOFT = 4
    const val MODE = 5
    const val HUE = 6
    const val SAT = 7

    override val params = listOf(
        ParamSpec("Ângulo da luz", 0f, 360f, 45f, 0.1f, 1, "°"),
        ParamSpec("Espessura", 0f, 50f, 8f, 0.1f, 1, "%"),
        ParamSpec("Abertura", 0f, 180f, 70f, 0.1f, 1, "°"),
        ParamSpec("Intensidade", 0f, 300f, 100f, 0.1f, 1, "%"),
        ParamSpec("Suavidade", 0f, 100f, 50f, 0.1f, 1, "%"),
        ParamSpec("Modo", 0f, 1f, 0f, 1f, 0, options = listOf("Brilho", "Sombra")),
        ParamSpec("Cor (matiz)", 0f, 360f, 40f, 0.1f, 1, "°", showIf = Pair(MODE, 0)),
        ParamSpec("Saturação da cor", 0f, 100f, 35f, 0.1f, 1, "%", showIf = Pair(MODE, 0))
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        val th = v[THICK] / 100f
        if (th <= 0.0001f || v[POWER] <= 0f) return false
        out[0] = 11f
        out[1] = th
        out[2] = Math.toRadians(v[ANGLE].toDouble()).toFloat()
        out[3] = Math.toRadians((v[SPREAD] / 2f).toDouble()).toFloat()
        out[4] = v[POWER] / 100f
        out[5] = v[SOFT] / 100f
        out[6] = if (v[MODE] >= 0.5f) 1f else 0f
        val rgb = android.graphics.Color.HSVToColor(floatArrayOf(((v[HUE] % 360f) + 360f) % 360f, v[SAT] / 100f, 1f))
        out[8] = ((rgb shr 16) and 255) / 255f
        out[9] = ((rgb shr 8) and 255) / 255f
        out[10] = (rgb and 255) / 255f
        return true
    }
}
