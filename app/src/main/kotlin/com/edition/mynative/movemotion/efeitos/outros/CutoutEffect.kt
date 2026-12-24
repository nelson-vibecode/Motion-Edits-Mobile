package com.edition.mynative.movemotion

/**
 * Recorte: só o que foi desenhado continua visível. Criado pelo botão flutuante "Recortar"; o original não é
 * alterado (excluir o efeito desfaz). Na GPU é o tipo 29, aplicado depois de todos os outros efeitos.
 */
object CutoutEffect : EffectDef {
    override val id = "cutout"
    override val fxArea get() = true

    override val params = listOf(ParamSpec("Inverter recorte", 0f, 1f, 0f, 1f, 0, toggle = true))

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 29f
        out[1] = v[0]
        return true
    }
}
