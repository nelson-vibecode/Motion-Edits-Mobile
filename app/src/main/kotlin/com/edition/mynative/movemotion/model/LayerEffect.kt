package com.edition.mynative.movemotion

/** Qualquer keyframe com curva (o editor de curvas usa os dois tipos: das ferramentas e dos efeitos). */
interface CurveKey {
    val t: Float
    val curve: FloatArray
}

/** Keyframe de UMA propriedade de um efeito. [t] é relativo ao início da camada; [curve] vale até o próximo keyframe. */
class EffKey(override var t: Float, var v: Float, override var curve: FloatArray = Curves.fromLegacy(1)) : CurveKey

/**
 * Um efeito aplicado a uma camada: qual efeito ([id]), se está ligado, os valores das propriedades e os
 * keyframes de cada propriedade (lista vazia = valor fixo). A matemática de cada efeito fica em `efeitos/`.
 */
class LayerEffect(
    val id: String,
    var enabled: Boolean = true,
    val values: FloatArray,
    val keys: Array<MutableList<EffKey>> = Array(values.size) { mutableListOf<EffKey>() }
) {
    /** Área desenhada onde o efeito age (só efeitos de distorção); null = a camada toda. Só o canal alfa importa. */
    var mask: android.graphics.Bitmap? = null

    /** Suavidade da borda da área desenhada, 0..1. */
    var maskSoft: Float = 0.25f

    /** Deformação pintada com o dedo (só o Dissolver); null = ainda não pintou nada. */
    var field: DispField? = null

    /** Partes e juntas do Rig de boneco (só os efeitos de Rig); null = ainda não recortou as partes. */
    var rig: RigData? = null

    /** Valor da propriedade [i] no instante [rel] (s, relativo ao início da camada). */
    fun valueAt(i: Int, rel: Float): Float {
        val k = keys[i]
        if (k.isEmpty()) return values[i]
        if (rel <= k.first().t) return k.first().v
        if (rel >= k.last().t) return k.last().v
        var j = 0
        while (j < k.size - 2 && rel >= k[j + 1].t) j++
        val a = k[j]
        val b = k[j + 1]
        val span = (b.t - a.t).coerceAtLeast(1e-6f)
        val f = Curves.eval(a.curve, (rel - a.t) / span)
        return a.v + (b.v - a.v) * f
    }

    /** Valores de todas as propriedades no instante [rel]. */
    fun valuesAt(rel: Float, out: FloatArray = FloatArray(values.size)): FloatArray {
        for (i in values.indices) out[i] = valueAt(i, rel)
        return out
    }

    fun keyAt(i: Int, rel: Float, eps: Float = 0.02f): EffKey? = keys[i].firstOrNull { kotlin.math.abs(it.t - rel) <= eps }

    fun copy(): LayerEffect {
        val c = LayerEffect(
            id, enabled, values.copyOf(),
            Array(keys.size) { i -> keys[i].map { EffKey(it.t, it.v, it.curve.copyOf()) }.toMutableList() }
        )
        c.mask = mask // a área é imutável depois de pronta (o editor cria uma nova), então pode ser compartilhada
        c.maskSoft = maskSoft
        c.field = field // imutável: pode ser compartilhado
        c.rig = rig // imutável: pode ser compartilhado
        return c
    }
}
