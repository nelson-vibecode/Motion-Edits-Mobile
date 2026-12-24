package com.edition.mynative.movemotion

/**
 * Chroma key (categoria Fosco/máscara/chave): apaga a cor escolhida (verde por padrão) e limpa o reflexo dela
 * nas bordas. Compara só o tom, então sombras no fundo verde também saem. Na GPU é o tipo 30 ("fxKey").
 */
object ChromaKeyEffect : EffectDef {
    override val id = "chroma_key"

    const val R = 0
    const val G = 1
    const val B = 2
    const val TOL = 3
    const val SOFT = 4
    const val SPILL = 5

    override val params = listOf(
        ParamSpec("Cor: vermelho", 0f, 255f, 0f, 1f, 0),
        ParamSpec("Cor: verde", 0f, 255f, 255f, 1f, 0),
        ParamSpec("Cor: azul", 0f, 255f, 0f, 1f, 0),
        ParamSpec("Tolerância", 0f, 100f, 40f, 0.1f, 1, "%"),
        ParamSpec("Suavidade", 0f, 100f, 20f, 0.1f, 1, "%"),
        ParamSpec("Tirar reflexo da cor", 0f, 100f, 70f, 1f, 0, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 30f
        out[1] = v[TOL] / 100f * 0.6f
        out[2] = v[SOFT] / 100f * 0.4f
        out[3] = v[SPILL] / 100f
        out[4] = v[R] / 255f
        out[5] = v[G] / 255f
        out[6] = v[B] / 255f
        return true
    }
}
