package com.edition.mynative.movemotion

import kotlin.math.max

/**
 * Perspectiva 3D (distorção): inclina a imagem como uma folha de papel no espaço. "Inclinar para frente/trás" e "Inclinar
 * para os lados" giram a folha; "Perspectiva" diz o quanto o lado perto fica maior e o lado longe menor; "Giro" roda
 * a imagem inteira; "Zoom" ajuda a caber. Funciona dentro de grupos e junto com as outras distorções.
 * Distorção do shader (tipo 18). Para um giro 3D simples de camada, existe também o giro 3D da ferramenta Transformar.
 */
object Perspective3DEffect : EffectDef {
    override val id = "perspective_3d"

    const val TILT_X = 0
    const val TILT_Y = 1
    const val ROLL = 2
    const val PERSP = 3
    const val ZOOM = 4

    override val params = listOf(
        ParamSpec("Inclinar para frente/trás", -80f, 80f, 35f, 0.1f, 1, "°"),
        ParamSpec("Inclinar para os lados", -80f, 80f, 0f, 0.1f, 1, "°"),
        ParamSpec("Giro", -180f, 180f, 0f, 0.1f, 1, "°"),
        ParamSpec("Perspectiva", 0f, 100f, 40f, 0.1f, 1, "%"),
        ParamSpec("Zoom", 10f, 300f, 100f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun warp(v: FloatArray, t: Float, out: FloatArray): Boolean {
        if (v[TILT_X] == 0f && v[TILT_Y] == 0f && v[ROLL] == 0f && v[ZOOM] == 100f) return false
        val p = v[PERSP] / 100f
        out[0] = 18f
        out[1] = Math.toRadians(v[TILT_X].toDouble()).toFloat()
        out[2] = Math.toRadians(v[TILT_Y].toDouble()).toFloat()
        out[3] = 1f / (0.02f + 0.8f * p) // distância da câmera (em lados menores da imagem)
        out[4] = Math.toRadians(v[ROLL].toDouble()).toFloat()
        out[5] = max(v[ZOOM], 10f) / 100f
        return true
    }
}
