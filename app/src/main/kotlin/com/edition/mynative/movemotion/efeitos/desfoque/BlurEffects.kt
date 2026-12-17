package com.edition.mynative.movemotion

/**
 * Desfoques de imagem (categoria Desfoque): lidos na GPU, no desenho da camada (ver GlDrawer, "fxBlur").
 * Cada um usa um dos 3 espaços de efeitos por cima da camada. Tipos do shader: 6 gaussiano, 7 radial, 8 rotacional,
 * 9 direcional. Fora da caixa do objeto conta como vazio, então a borda do objeto suaviza para dentro.
 */
abstract class BlurBase(override val id: String, private val kind: Int) : EffectDef {
    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    /** Quanto desfocar em unidades do shader, a partir do valor [v] do efeito. */
    protected abstract fun amount(v: FloatArray): Float
    protected open fun angle(v: FloatArray): Float = 0f
    protected open fun cx(v: FloatArray): Float = 0.5f
    protected open fun cy(v: FloatArray): Float = 0.5f

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        val a = amount(v)
        if (a <= 0.00001f) return false
        out[0] = kind.toFloat()
        out[1] = a
        out[2] = cx(v)
        out[3] = cy(v)
        out[4] = angle(v)
        return true
    }
}

/** Desfoque gaussiano: borra em todas as direções por igual. */
object GaussianBlurEffect : BlurBase("blur_gaussian", 6) {
    override val params = listOf(ParamSpec("Desfoque", 0f, 100f, 20f, 0.1f, 1, "%"))
    override fun amount(v: FloatArray) = v[0] / 100f * 0.12f
}

/** Desfoque radial (zoom): borra do centro para fora, como um zoom rápido. */
object RadialBlurEffect : BlurBase("blur_radial", 7) {
    override val params = listOf(
        ParamSpec("Quantidade", 0f, 100f, 30f, 0.1f, 1, "%"),
        ParamSpec("Centro X", -100f, 200f, 50f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Centro Y", -100f, 200f, 50f, 0.1f, 1, "%")
    )
    override fun amount(v: FloatArray) = v[0] / 100f * 0.5f
    override fun cx(v: FloatArray) = v[1] / 100f
    override fun cy(v: FloatArray) = v[2] / 100f
}

/** Desfoque rotacional: borra girando em volta do centro. */
object RotationalBlurEffect : BlurBase("blur_rotational", 8) {
    override val params = listOf(
        ParamSpec("Ângulo", 0f, 90f, 12f, 0.1f, 1, "°"),
        ParamSpec("Centro X", -100f, 200f, 50f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Centro Y", -100f, 200f, 50f, 0.1f, 1, "%")
    )
    override fun amount(v: FloatArray) = Math.toRadians(v[0].toDouble()).toFloat()
    override fun cx(v: FloatArray) = v[1] / 100f
    override fun cy(v: FloatArray) = v[2] / 100f
}

/** Desfoque direcional: borra em linha reta, na direção do ângulo. */
object DirectionalBlurEffect : BlurBase("blur_directional", 9) {
    override val params = listOf(
        ParamSpec("Comprimento", 0f, 100f, 25f, 0.1f, 1, "%"),
        ParamSpec("Ângulo", -180f, 180f, 0f, 0.1f, 1, "°")
    )
    override fun amount(v: FloatArray) = v[0] / 100f * 0.3f
    override fun angle(v: FloatArray) = Math.toRadians(v[1].toDouble()).toFloat()
}
