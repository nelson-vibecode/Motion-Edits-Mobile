package com.edition.mynative.movemotion

/**
 * Dissolver: deforma a imagem com o dedo, como a Caneta de Dissolver do ibisPaint. A deformação é pintada numa
 * tela própria (empurrar, encolher, inchar, girar, restaurar) e guardada no efeito; aqui só fica a Quantidade
 * (0% = imagem normal, 100% = como foi pintado, mais que isso exagera), que pode ter keyframes.
 */
object LiquifyEffect : EffectDef {
    override val id = "liquify"

    override val params = listOf(
        ParamSpec("Quantidade", 0f, 300f, 100f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override val isLiquify: Boolean get() = true
}
