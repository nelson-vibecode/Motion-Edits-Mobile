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
    val suffix: String = "",
    /** Se não for nulo, a propriedade é uma escolha (valor = posição na lista) e não um slider. */
    val options: List<String>? = null,
    /** Interruptor ligado/desligado (valor 0 ou 1). */
    val toggle: Boolean = false,
    /** Esta propriedade e a seguinte aparecem juntas numa linha só (X e Y). */
    val pairedWithNext: Boolean = false,
    /** Só aparece quando a propriedade de índice `first` tem o valor `second` (ex.: Ângulo só na Direção "Ângulo"). */
    val showIf: Pair<Int, Int>? = null
)

/** Definição de um efeito: propriedades, predefinições e (para efeitos de movimento) o deslocamento. */
interface EffectDef {
    val id: String
    val params: List<ParamSpec>
    /** Valores de cada predefinição pelo id ("default" = padrão). */
    fun preset(presetId: String): FloatArray
    /** Deslocamento em milésimos da largura da composição (dx, dy) no instante [t] (s). Efeitos sem movimento: 0. */
    fun displacement(v: FloatArray, t: Float, out: FloatArray) { out[0] = 0f; out[1] = 0f }
    /** Multiplicador de escala (x, y) no instante [t]; 1 = sem mudança. */
    fun scale(v: FloatArray, t: Float, out: FloatArray) { out[0] = 1f; out[1] = 1f }
    /** Giro extra em graus no instante [t]. */
    fun rotation(v: FloatArray, t: Float): Float = 0f
    /** Multiplicadores de opacidade: out[0] = alfa da camada, out[1] = só do preenchimento (1 = sem mudança). */
    fun opacity(v: FloatArray, t: Float, out: FloatArray) { out[0] = 1f; out[1] = 1f }
    /** O efeito desenha uma CÓPIA transformada e deixa a camada original no lugar (ex.: Transformação Raster). */
    val keepsOriginal: Boolean get() = false
    /** O resultado muda com o tempo mesmo sem keyframes (ex.: tremer, oscilar). */
    val timeVarying: Boolean get() = false
    /** Opacidade (0..1) com que a camada original fica quando [keepsOriginal]. */
    fun originalOpacity(v: FloatArray, t: Float): Float = 1f
    /**
     * Efeitos de Distorção: preenche [out] (12 valores: tipo do shader, depois os parâmetros já convertidos) e
     * devolve true. O deslocamento dos pixels é feito na GPU (ver GlDrawer). Os demais efeitos devolvem false.
     */
    fun warp(v: FloatArray, t: Float, out: FloatArray): Boolean = false
}

/** Lista de todos os efeitos. Cada categoria mora na própria subpasta de `efeitos/`. */
object EffectRegistry {
    private val all: Map<String, EffectDef> = listOf<EffectDef>(RandomOffsetEffect, ScaleAssistEffect, RasterTransformEffect, OscillateEffect, MotionBlurEffect,
        WaveWarpEffect, CircularRippleEffect, SwirlEffect, PinchBulgeEffect, InnerPinchBulgeEffect, SqueezeEffect, PixelateEffect, TurbulentDisplaceEffect, MirrorEffect, KaleidoscopeEffect, PolarCoordinatesEffect, TileRotateEffect, TileShiftEffect, TilesEffect, FractalWarpEffect
    ).associateBy { it.id }

    fun get(id: String): EffectDef? = all[id]

    fun create(id: String, presetId: String): LayerEffect? {
        val d = all[id] ?: return null
        return LayerEffect(id, true, d.preset(presetId))
    }

    /** Proporção largura/altura da composição (o deslocamento vertical usa a mesma medida em pixels do horizontal). */
    @Volatile var aspect = 1f

    /** Largura da composição em pixels (efeitos com valores em px). */
    @Volatile var compWidth = 1080f

    /** Nível do controle de qualidade do preview (0 = aparelho folgado; maior = perdendo quadros). */
    @Volatile var qualityLevel = 0

    /** Verdadeiro na thread que exporta o vídeo: efeitos podem usar mais amostras (qualidade) que no preview. */
    val exporting: ThreadLocal<Boolean> = ThreadLocal.withInitial { false }

    private val slotTmp = ThreadLocal.withInitial { FloatArray(12) }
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

    /**
     * Distorções ligadas de [effects] no instante [time], empacotadas para o shader: 3 vetores A, B, C de 3 slots
     * (36 valores). Passam só os 3 primeiros efeitos de distorção. null = nenhuma.
     */
    fun warpsOf(effects: List<LayerEffect>, time: Float, start: Float): FloatArray? {
        var res: FloatArray? = null
        var n = 0
        val rel = time - start
        val v = vals.get()!!
        val slot = slotTmp.get()!!
        for (e in effects) {
            if (!e.enabled || n >= 3) continue
            val d = all[e.id] ?: continue
            e.valuesAt(rel, v)
            java.util.Arrays.fill(slot, 0f)
            if (!d.warp(v, rel, slot)) continue
            val r = res ?: FloatArray(36).also { res = it }
            for (i in 0 until 4) {
                r[n * 4 + i] = slot[i]
                r[12 + n * 4 + i] = slot[4 + i]
                r[24 + n * 4 + i] = slot[8 + i]
            }
            n++
        }
        return res
    }

    /** Algum efeito (fora o próprio desfoque de movimento) muda com o tempo: por relógio ou por keyframes. */
    fun isAnimated(effects: List<LayerEffect>): Boolean {
        for (e in effects) {
            if (!e.enabled || e.id == MotionBlurEffect.id) continue
            if (all[e.id]?.timeVarying == true) return true
            for (k in e.keys) if (k.isNotEmpty()) return true
        }
        return false
    }

    fun hasGhost(effects: List<LayerEffect>): Boolean = effects.any { it.enabled && all[it.id]?.keepsOriginal == true }

    /** Efeitos que valem para a camada original (todos menos os que só desenham a cópia). */
    fun forOriginal(effects: List<LayerEffect>): List<LayerEffect> = effects.filter { all[it.id]?.keepsOriginal != true }

    /** Opacidade da camada original deixada no lugar pelos efeitos de cópia. */
    fun originalOpacityOf(effects: List<LayerEffect>, time: Float, start: Float): Float {
        val rel = time - start
        val v = vals.get()!!
        var a = 1f
        for (e in effects) {
            if (!e.enabled) continue
            val d = all[e.id] ?: continue
            if (!d.keepsOriginal) continue
            e.valuesAt(rel, v)
            a *= d.originalOpacity(v, rel)
        }
        return a
    }

    /** Produto dos multiplicadores de opacidade (alfa, preenchimento) dos efeitos ligados. */
    fun opacityOf(effects: List<LayerEffect>, time: Float, start: Float, out: FloatArray) {
        out[0] = 1f; out[1] = 1f
        if (effects.isEmpty()) return
        val rel = time - start
        val o = tmp.get()!!
        val v = vals.get()!!
        for (e in effects) {
            if (!e.enabled) continue
            val d = all[e.id] ?: continue
            e.valuesAt(rel, v)
            d.opacity(v, rel, o)
            out[0] *= o[0]
            out[1] *= o[1]
        }
    }

    /** Soma dos giros extras (graus) dos efeitos ligados de [effects] no instante [time]. */
    fun rotationOf(effects: List<LayerEffect>, time: Float, start: Float): Float {
        if (effects.isEmpty()) return 0f
        val rel = time - start
        val v = vals.get()!!
        var r = 0f
        for (e in effects) {
            if (!e.enabled) continue
            val d = all[e.id] ?: continue
            e.valuesAt(rel, v)
            r += d.rotation(v, rel)
        }
        return r
    }

    /** Produto das escalas extras de todos os efeitos ligados de [effects] no instante [time]. */
    fun scaleOf(effects: List<LayerEffect>, time: Float, start: Float, out: FloatArray) {
        out[0] = 1f; out[1] = 1f
        if (effects.isEmpty()) return
        val rel = time - start
        val o = tmp.get()!!
        val v = vals.get()!!
        for (e in effects) {
            if (!e.enabled) continue
            val d = all[e.id] ?: continue
            e.valuesAt(rel, v)
            d.scale(v, rel, o)
            out[0] *= o[0]
            out[1] *= o[1]
        }
    }
}
