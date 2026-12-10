package com.edition.mynative.movemotion

/** Uma propriedade de efeito: nome, faixa, valor padrão e como mostrar. */
class ParamSpec(
    val label: String,
    val min: Float,
    val max: Float,
    val def: Float,
    /** Menor passo ao arrastar. */
    val step: Float,
    val decimals: Int = 0,
    val suffix: String = ""
)

/** Definição de um efeito: propriedades, predefinições e (para efeitos de movimento) o deslocamento. */
interface EffectDef {
    val id: String
    val params: List<ParamSpec>
    /** Valores de cada predefinição pelo id ("default" = padrão). */
    fun preset(presetId: String): FloatArray
    /** Deslocamento em milésimos da largura da composição (dx, dy) no instante [t] (s). Efeitos sem movimento: 0. */
    fun displacement(v: FloatArray, t: Float, out: FloatArray) { out[0] = 0f; out[1] = 0f }
}

/** Lista de todos os efeitos. Cada categoria mora na própria subpasta de `efeitos/`. */
object EffectRegistry {
    private val all: Map<String, EffectDef> = listOf<EffectDef>(RandomOffsetEffect).associateBy { it.id }

    fun get(id: String): EffectDef? = all[id]

    fun create(id: String, presetId: String): LayerEffect? {
        val d = all[id] ?: return null
        return LayerEffect(id, true, d.preset(presetId))
    }

    /** Proporção largura/altura da composição (o deslocamento vertical usa a mesma medida em pixels do horizontal). */
    @Volatile var aspect = 1f

    private val tmp = ThreadLocal.withInitial { FloatArray(2) }
    private val vals = ThreadLocal.withInitial { FloatArray(16) }

    /** Soma dos deslocamentos (frações da largura e da altura) de todos os efeitos de [effects] no instante [time]. */
    fun offset(effects: List<LayerEffect>, time: Float, start: Float, out: FloatArray) {
        out[0] = 0f; out[1] = 0f
        if (effects.isEmpty()) return
        val rel = time - start
        val o = tmp.get()!!
        val v = vals.get()!!
        for (e in effects) {
            if (!e.enabled) continue
            val d = all[e.id] ?: continue
            e.valuesAt(rel, v)
            d.displacement(v, rel, o)
            out[0] += o[0] / 1000f
            out[1] += o[1] / 1000f * aspect
        }
    }
}
