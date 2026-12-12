package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Girar a peça: divide a imagem em quadrados e gira o conteúdo de cada um. Aleatoriedade faz cada quadrado girar um ângulo diferente.
 * O deslocamento dos pixels roda na GPU (shader do GlDrawer): sem textura extra, sem passada a mais.
 */
object TileRotateEffect : EffectDef {
    override val id = "tile_rotate"

    const val SIZE = 0
    const val ANGLE = 1
    const val RANDOM = 2
    const val SEED = 3

    override val params = listOf(
        ParamSpec("Tamanho do bloco", 2f, 100f, 20f, 0.1f, 1, "%"),
        ParamSpec("Ângulo", -3600f, 3600f, 45f, 0.1f, 1, "°"),
        ParamSpec("Aleatoriedade", 0f, 100f, 100f, 0.1f, 1, "%"),
        ParamSpec("Semente aleatória", 0f, 1000f, 1f, 1f, 0)
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun warp(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 12f
        out[1] = max(v[SIZE] / 100f, 0.01f)
        out[2] = Math.toRadians(v[ANGLE].toDouble()).toFloat()
        out[3] = (v[RANDOM] / 100f).coerceIn(0f, 1f)
        out[4] = v[SEED]
        return true
    }
}
