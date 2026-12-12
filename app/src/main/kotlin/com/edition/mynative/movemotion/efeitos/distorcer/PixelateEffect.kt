package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pixelate: transforma a imagem em blocos quadrados. Largura e altura do bloco em % do menor lado da camada.
 * O deslocamento dos pixels roda na GPU (shader do GlDrawer): sem textura extra, sem passada a mais.
 */
object PixelateEffect : EffectDef {
    override val id = "pixelate"

    const val W = 0
    const val H = 1

    override val params = listOf(
        ParamSpec("Largura do pixel", 0.2f, 100f, 4f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Altura do pixel", 0.2f, 100f, 4f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun warp(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 7f
        out[1] = max(v[W] / 100f, 0.002f)
        out[2] = max(v[H] / 100f, 0.002f)
        return true
    }
}
