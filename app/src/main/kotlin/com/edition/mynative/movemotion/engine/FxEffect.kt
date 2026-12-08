package com.edition.mynative.movemotion.engine

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/**
 * Um efeito do motor (Claude FX). Os números dos tipos são os mesmos do C++ (fx_core.h).
 * Medidas em pixels (raio, bloco, deslocamento) são na resolução da imagem original; o motor
 * multiplica por `scale` quando processa uma versão reduzida.
 */
class FxEffect private constructor(val type: Int, val p: FloatArray) {

    override fun equals(other: Any?) = other is FxEffect && type == other.type && p.contentEquals(other.p)
    override fun hashCode() = 31 * type + p.contentHashCode()
    override fun toString() = "FxEffect($type, ${p.joinToString(",")})"

    companion object {
        const val STRIDE = 8

        const val ADJUST = 1
        const val SEPIA = 2
        const val INVERT = 3
        const val BLUR = 4
        const val PIXELATE = 5
        const val VIGNETTE = 6
        const val GLOW = 7
        const val SHADOW = 8
        const val RGB_SPLIT = 9

        private fun make(type: Int, vararg v: Float): FxEffect {
            val a = FloatArray(STRIDE)
            for (i in v.indices) a[i] = v[i]
            return FxEffect(type, a)
        }

        private fun c01(v: Float) = v.coerceIn(0f, 1f)
        private fun c11(v: Float) = v.coerceIn(-1f, 1f)

        /** Brilho, contraste e saturação, cada um de -1 a 1 (0 = sem mudança). */
        fun adjust(brightness: Float = 0f, contrast: Float = 0f, saturation: Float = 0f) =
            make(ADJUST, c11(brightness), c11(contrast), c11(saturation))

        fun sepia(amount: Float) = make(SEPIA, c01(amount))
        fun invert(amount: Float = 1f) = make(INVERT, c01(amount))

        /** Desfoque; [radius] em px (até 200). */
        fun blur(radius: Float) = make(BLUR, radius.coerceIn(0f, 200f))

        fun pixelate(block: Float) = make(PIXELATE, block.coerceIn(1f, 400f))

        fun vignette(strength: Float, softness: Float = 0.5f) = make(VIGNETTE, c01(strength), c01(softness))

        /** Brilho (glow): só o que passa do [threshold] brilha. */
        fun glow(radius: Float, intensity: Float = 1f, threshold: Float = 0.3f) =
            make(GLOW, radius.coerceIn(0f, 200f), intensity.coerceIn(0f, 3f), threshold.coerceIn(0f, 0.99f))

        /** Sombra: [color] é ARGB (o alfa dele é ignorado, use [alpha]). */
        fun shadow(radius: Float, dx: Float, dy: Float, alpha: Float = 0.6f, color: Int = 0xFF000000.toInt()) =
            make(
                SHADOW, radius.coerceIn(0f, 200f), dx.coerceIn(-400f, 400f), dy.coerceIn(-400f, 400f), c01(alpha),
                ((color shr 16) and 0xFF) / 255f, ((color shr 8) and 0xFF) / 255f, (color and 0xFF) / 255f
            )

        fun rgbSplit(dx: Float, dy: Float = 0f) = make(RGB_SPLIT, dx.coerceIn(-200f, 200f), dy.coerceIn(-200f, 200f))
    }
}

/** Lista de efeitos de uma camada ou grupo, aplicados na ordem. */
class FxStack(val effects: List<FxEffect>) {

    val isEmpty: Boolean get() = effects.isEmpty()

    fun ops(): IntArray = IntArray(effects.size) { effects[it].type }

    fun params(): FloatArray {
        val a = FloatArray(effects.size * FxEffect.STRIDE)
        effects.forEachIndexed { i, e -> System.arraycopy(e.p, 0, a, i * FxEffect.STRIDE, FxEffect.STRIDE) }
        return a
    }

    /** Identifica este conjunto de efeitos (parte da chave do cache). */
    fun hash(): Int = effects.fold(7) { h, e -> 31 * h + e.hashCode() }

    /**
     * Quantos pixels de borda a imagem precisa ganhar para o efeito não ser cortado (o desfoque e a sombra
     * se espalham para fora da imagem). [scale] é a escala em que o motor vai trabalhar.
     */
    fun margin(scale: Float): Int {
        var m = 0f
        for (e in effects) {
            val p = e.p
            m += when (e.type) {
                FxEffect.BLUR, FxEffect.GLOW -> p[0] * 0.5f * 3f * scale
                FxEffect.SHADOW -> p[0] * 0.5f * 3f * scale + max(abs(p[1]), abs(p[2])) * scale
                FxEffect.RGB_SPLIT -> max(abs(p[0]), abs(p[1])) * scale
                FxEffect.PIXELATE -> p[0] * scale
                else -> 0f
            }
        }
        return ceil(m).toInt().coerceIn(0, 384)
    }
}
