package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Redemoinho: torce a imagem em espiral em volta de um ponto. O giro é máximo no centro e some na borda do raio.
 * O deslocamento dos pixels roda na GPU (shader do GlDrawer): sem textura extra, sem passada a mais.
 */
object SwirlEffect : EffectDef {
    override val id = "swirl"

    const val CX = 0
    const val CY = 1
    const val RADIUS = 2
    const val ANGLE = 3
    const val STRETCH_X = 4
    const val STRETCH_Y = 5

    override val params = listOf(
        ParamSpec("Centro X", -100f, 200f, 50f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Centro Y", -100f, 200f, 50f, 0.1f, 1, "%"),
        ParamSpec("Raio", 1f, 400f, 50f, 0.1f, 1, "%"),
        ParamSpec("Ângulo", -3600f, 3600f, 180f, 1f, 0, "°"),
        ParamSpec("Esticar raio X", 5f, 1000f, 100f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Esticar raio Y", 5f, 1000f, 100f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun warp(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 3f
        out[1] = v[CX] / 100f
        out[2] = v[CY] / 100f
        out[3] = max(v[RADIUS] / 100f, 0.001f)
        out[4] = Math.toRadians(v[ANGLE].toDouble()).toFloat()
        out[5] = max(v[STRETCH_X] / 100f, 0.01f)
        out[6] = max(v[STRETCH_Y] / 100f, 0.01f)
        return true
    }
}
