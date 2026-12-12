package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Azulejos: repete a imagem inteira como ladrilhos, com tamanho, ângulo e deslocamento. Espelhar alterna os ladrilhos em espelho.
 * O deslocamento dos pixels roda na GPU (shader do GlDrawer): sem textura extra, sem passada a mais.
 */
object TilesEffect : EffectDef {
    override val id = "tiles"

    const val SIZE = 0
    const val ANGLE = 1
    const val MIRROR = 2
    const val OFFX = 3
    const val OFFY = 4

    override val params = listOf(
        ParamSpec("Tamanho do azulejo", 5f, 300f, 40f, 0.1f, 1, "%"),
        ParamSpec("Ângulo", -3600f, 3600f, 20f, 0.1f, 1, "°"),
        ParamSpec("Espelhar", 0f, 1f, 0f, 1f, 0, toggle = true),
        ParamSpec("Deslocamento X", -1000f, 1000f, 0f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Deslocamento Y", -1000f, 1000f, 0f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun warp(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 14f
        out[1] = max(v[SIZE] / 100f, 0.01f)
        out[2] = Math.toRadians(v[ANGLE].toDouble()).toFloat()
        out[3] = if (v[MIRROR] > 0.5f) 1f else 0f
        out[4] = v[OFFX] / 100f
        out[5] = v[OFFY] / 100f
        return true
    }
}
