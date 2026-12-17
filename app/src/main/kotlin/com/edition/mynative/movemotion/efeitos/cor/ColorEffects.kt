package com.edition.mynative.movemotion

/**
 * Efeitos da categoria Cor e luz: mexem só nas cores, na GPU (tipo 10 do shader "fxColor").
 * Cada efeito preenche só o que é dele; o resto fica neutro. Usam um dos 3 espaços de efeitos por cima da camada.
 */
abstract class ColorBase(override val id: String) : EffectDef {
    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    /** Neutro: brilho 0, contraste 1, matiz 0, saturação 1, inverter 0, preto e branco 0, tom 0. */
    protected fun neutral(out: FloatArray) {
        out[0] = 10f
        out[1] = 0f; out[2] = 1f; out[3] = 0f
        out[4] = 1f; out[5] = 0f; out[6] = 0f; out[7] = 0f
        out[8] = 1f; out[9] = 1f; out[10] = 1f; out[11] = 0f
    }
}

object BrightContrastEffect : ColorBase("color_bright_contrast") {
    override val params = listOf(
        ParamSpec("Brilho", -100f, 100f, 0f, 0.1f, 1, "%"),
        ParamSpec("Contraste", -100f, 100f, 0f, 0.1f, 1, "%")
    )
    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        neutral(out)
        out[1] = v[0] / 100f
        out[2] = 1f + v[1] / 100f * (if (v[1] >= 0f) 2f else 1f)
        return true
    }
}

object HueSaturationEffect : ColorBase("color_hue_saturation") {
    override val params = listOf(
        ParamSpec("Matiz", -180f, 180f, 0f, 0.1f, 1, "°"),
        ParamSpec("Saturação", -100f, 100f, 0f, 0.1f, 1, "%")
    )
    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        neutral(out)
        out[3] = Math.toRadians(v[0].toDouble()).toFloat()
        out[4] = 1f + v[1] / 100f * (if (v[1] >= 0f) 2f else 1f)
        return true
    }
}

object InvertColorsEffect : ColorBase("color_invert") {
    override val params = listOf(ParamSpec("Quantidade", 0f, 100f, 100f, 0.1f, 1, "%"))
    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        neutral(out)
        out[5] = v[0] / 100f
        return true
    }
}

object BlackWhiteEffect : ColorBase("color_black_white") {
    override val params = listOf(
        ParamSpec("Quantidade", 0f, 100f, 100f, 0.1f, 1, "%"),
        ParamSpec("Contraste", 0f, 100f, 0f, 0.1f, 1, "%")
    )
    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        neutral(out)
        out[6] = v[0] / 100f
        out[2] = 1f + v[1] / 100f * 2f
        return true
    }
}

object TintEffect : ColorBase("color_tint") {
    override val params = listOf(
        ParamSpec("Cor (matiz)", 0f, 360f, 210f, 0.1f, 1, "°"),
        ParamSpec("Quantidade", 0f, 100f, 60f, 0.1f, 1, "%")
    )
    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        neutral(out)
        val rgb = android.graphics.Color.HSVToColor(floatArrayOf(((v[0] % 360f) + 360f) % 360f, 1f, 1f))
        out[8] = ((rgb shr 16) and 255) / 255f
        out[9] = ((rgb shr 8) and 255) / 255f
        out[10] = (rgb and 255) / 255f
        out[7] = v[1] / 100f
        return true
    }
}
