package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.cos

/**
 * Paralaxe 2.5D: a imagem ganha profundidade quando a "câmera" se mexe. A profundidade vem da luz da própria imagem:
 * partes claras ficam perto e escuras ficam longe (ou o contrário). Mova a Câmera X/Y com keyframes, ou use o Balanço
 * para ela ir e voltar sozinha. Foco = a profundidade que não se mexe. Distorção do shader (tipo 17).
 */
object Parallax2DEffect : EffectDef {
    override val id = "parallax_25d"
    override val timeVarying get() = true

    const val CAMX = 0
    const val CAMY = 1
    const val DEPTH = 2
    const val FOCUS = 3
    const val MODE = 4
    const val CONTRAST = 5
    const val SWAY = 6
    const val HZ = 7

    override val params = listOf(
        ParamSpec("Câmera X", -100f, 100f, 0f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Câmera Y", -100f, 100f, 0f, 0.1f, 1, "%"),
        ParamSpec("Profundidade", 0f, 40f, 8f, 0.1f, 1, "%"),
        ParamSpec("Foco (o que não se mexe)", 0f, 100f, 50f, 0.1f, 1, "%"),
        ParamSpec("Perto é", 0f, 1f, 0f, 1f, 0, options = listOf("Claro", "Escuro")),
        ParamSpec("Contraste da profundidade", 20f, 400f, 150f, 1f, 0, "%"),
        ParamSpec("Balanço automático", 0f, 100f, 0f, 0.1f, 1, "%"),
        ParamSpec("Velocidade do balanço", 0.05f, 5f, 0.4f, 0.01f, 2, "Hz")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun warp(v: FloatArray, t: Float, out: FloatArray): Boolean {
        if (v[DEPTH] <= 0f) return false
        val a = (2.0 * PI * v[HZ] * t).toDouble()
        val cx = v[CAMX] / 100f + v[SWAY] / 100f * sin(a).toFloat()
        val cy = v[CAMY] / 100f + v[SWAY] / 100f * 0.5f * cos(a).toFloat()
        out[0] = 17f
        out[1] = cx
        out[2] = cy
        out[3] = v[DEPTH] / 100f
        out[4] = v[FOCUS] / 100f
        out[5] = if (v[MODE] >= 0.5f) 1f else 0f
        out[6] = max(v[CONTRAST], 20f) / 100f
        return true
    }
}

/**
 * Camada em profundidade: dá a esta camada uma distância (Z). Com a mesma Câmera X/Y (e Zoom) em todas as camadas, as de
 * perto andam mais e as de longe andam menos, e a cena parece ter profundidade (2.5D de camadas). Copie o efeito entre as
 * camadas e anime a câmera igual em todas; só o Z muda.
 */
object DepthLayerEffect : EffectDef {
    override val id = "depth_layer"

    const val Z = 0
    const val CAMX = 1
    const val CAMY = 2
    const val ZOOM = 3

    override val params = listOf(
        ParamSpec("Profundidade (Z)", -100f, 100f, 0f, 0.1f, 1),
        ParamSpec("Câmera X", -2000f, 2000f, 0f, 1f, 0, "px", pairedWithNext = true),
        ParamSpec("Câmera Y", -2000f, 2000f, 0f, 1f, 0, "px"),
        ParamSpec("Câmera zoom", -50f, 100f, 0f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun displacement(v: FloatArray, t: Float, out: FloatArray) {
        val w = max(EffectRegistry.compWidth, 1f)
        val k = v[Z] / 100f
        // câmera para a direita: o que está perto vai para a esquerda
        out[0] = -v[CAMX] * k / w * 1000f
        out[1] = -v[CAMY] * k / w * 1000f
    }

    override fun scale(v: FloatArray, t: Float, out: FloatArray) {
        val s = 1f + v[ZOOM] / 100f * v[Z] / 100f
        out[0] = s
        out[1] = s
    }
}
