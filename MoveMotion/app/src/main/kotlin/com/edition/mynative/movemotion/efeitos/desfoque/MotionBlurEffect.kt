package com.edition.mynative.movemotion

/**
 * Desfoque de movimento: borra o rastro por onde a camada passou. Não mexe nos pixels: a camada é desenhada
 * em vários instantes bem próximos (ver [MotionBlurSampler]) e as cópias são misturadas, o que é muito mais
 * leve que um desfoque de imagem e só custa quando a camada está de fato se movendo.
 *
 * Sintonia: tamanho do rastro (1 = um sessenta avos de segundo, como um obturador de câmera).
 * Posição, Escala e Ângulo: quais movimentos geram rastro.
 */
object MotionBlurEffect : EffectDef {
    override val id = "motion_blur"

    const val TUNING = 0
    const val POSITION = 1
    const val SCALE = 2
    const val ANGLE = 3

    override val params = listOf(
        ParamSpec("Sintonia", 0f, 10f, 1.4f, 0.01f, 2),
        ParamSpec("Posição", 0f, 1f, 1f, 1f, 0, toggle = true),
        ParamSpec("Escala", 0f, 1f, 1f, 1f, 0, toggle = true),
        ParamSpec("Ângulo", 0f, 1f, 1f, 1f, 0, toggle = true)
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()
}
