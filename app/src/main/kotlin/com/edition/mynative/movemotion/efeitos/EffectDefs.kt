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
    val showIf: Pair<Int, Int>? = null,
    /** Não aparece como linha no painel (editado por outro meio, ex.: partes do rig no preview). */
    val hidden: Boolean = false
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

    /**
     * Efeitos de "puxar um ponto" (vários por camada, até 24): preenche [out] (8 valores: x, y, raio, suavidade,
     * dx, dy, índice da área, reserva) e devolve true.
     */
    fun point(v: FloatArray, t: Float, out: FloatArray): Boolean = false

    /**
     * Efeitos desenhados POR CIMA da camada (Black Flash, Impacto, Fumaça, Aura, Cortes): preenche [out]
     * (12 valores: tipo do shader, depois os parâmetros) e devolve true. Até 3 por camada.
     */
    fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean = false

    /** O desenho da área vira o FORMATO do efeito (Aura): a área substitui a silhueta da camada. */
    val fxArea: Boolean get() = false

    /** Molde do Rig (0 humano, 1 stickman); -1 = não é um Rig. */
    val rigTemplate: Int get() = -1

    /** Deslocamento, giro e tamanho da área desenhada ([out] = dx, dy (fração da camada), giro (rad), escala). */
    fun areaXform(v: FloatArray, out: FloatArray) {
        out[0] = 0f; out[1] = 0f; out[2] = 0f; out[3] = 1f
    }

    /** Efeito de deformação pintada com o dedo (Dissolver): o campo pintado mora no LayerEffect. */
    val isLiquify: Boolean get() = false
}

/** Lista de todos os efeitos. Cada categoria mora na própria subpasta de `efeitos/`. */
object EffectRegistry {
    private val all: Map<String, EffectDef> = listOf<EffectDef>(RimLightEffect, NeonOutlineEffect, BorderRunnerEffect, ElectricEdgeEffect, HoloEdgeEffect, PunchZoomEffect, CameraShakeEffect, FrameStepEffect, LineBoilEffect, ShockwaveEffect, ChromaticAberrationEffect, GlowTotalEffect, CutoutEffect, ChromaKeyEffect, ShadeGradientEffect, HalftoneEffect, MangaBWEffect, HatchEffect, InkLineEffect, SpeedLinesEffect, FocusLinesEffect, KiraSparkleEffect, EmotionMarksEffect, ActionBackgroundEffect, DustFragmentsEffect, Parallax2DEffect, DepthLayerEffect, Perspective3DEffect, GaussianBlurEffect, RadialBlurEffect, RotationalBlurEffect, DirectionalBlurEffect, BrightContrastEffect, HueSaturationEffect, InvertColorsEffect, BlackWhiteEffect, TintEffect, BlinkEffect, PulseOpacityEffect, RandomOffsetEffect, ScaleAssistEffect, RasterTransformEffect, OscillateEffect, MotionBlurEffect,
        StretchPointEffect, LiquifyEffect, RigHumanEffect, RigStickEffect, BlackFlashEffect, ImpactEffect, SmokeEffect, CursedAuraEffect, SlashEffect, WaveWarpEffect, CircularRippleEffect, SwirlEffect, PinchBulgeEffect, InnerPinchBulgeEffect, SqueezeEffect, PixelateEffect, TurbulentDisplaceEffect, MirrorEffect, KaleidoscopeEffect, PolarCoordinatesEffect, TileRotateEffect, TileShiftEffect, TilesEffect, FractalWarpEffect
    ).associateBy { it.id }

    fun get(id: String): EffectDef? = all[id]

    private val kindCache = HashMap<String, Int>()

    /**
     * Que shader o efeito [id] usa: 1 = distorção, 2 = efeitos por cima (completo), 0 = nenhum dos dois (só movimento/
     * opacidade/cor simples). Descoberto uma vez, perguntando ao efeito com os valores padrão.
     */
    fun shaderKind(id: String): Int {
        synchronized(kindCache) {
            kindCache[id]?.let { return it }
            val d = all[id]
            var k = 0
            if (d != null) {
                val v = FloatArray(maxOf(d.params.size, 40)) { if (it < d.params.size) d.params[it].def else 0f }
                val o = FloatArray(16)
                try {
                    if (d.warp(v, 0.5f, o)) k = k or 1
                    o.fill(0f)
                    if (d.fx(v, 0.5f, o)) k = k or 2
                } catch (_: Throwable) {
                }
            }
            kindCache[id] = k
            return k
        }
    }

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

    /**
     * Quanto os efeitos da GPU devem economizar amostras (desfoques, brilho de borda, aura, ruído): 0 = cheio.
     * Na exportação é sempre 0; no preview segue o nível de qualidade (aparelho fraco começa mais alto).
     */
    fun effectLod(): Float = if (exporting.get() == true) 0f else qualityLevel.coerceIn(0, 4).toFloat()

    private val slotTmp = ThreadLocal.withInitial { FloatArray(12) }
    private val ptTmp = ThreadLocal.withInitial { FloatArray(8) }
    private val xfTmp = ThreadLocal.withInitial { FloatArray(4) }
    private val tmp = ThreadLocal.withInitial { FloatArray(2) }
    private val vals = ThreadLocal.withInitial { FloatArray(96) }

    /** Soma dos deslocamentos (frações da largura e da altura) de todos os efeitos de [effects] no instante [time]. */
    /**
     * "Movimento em quadros": se a camada tem o efeito ligado, o tempo do movimento dela (posição, giro, tamanho e
     * keyframes) só avança N vezes por segundo. Sem o efeito devolve o próprio [time].
     */
    fun steppedTime(effects: List<LayerEffect>, time: Float, start: Float): Float {
        if (effects.isEmpty()) return time
        for (e in effects) {
            if (!e.enabled || e.id != FrameStepEffect.id) continue
            val fps = e.valuesAt(time - start, vals.get()!!).let { vals.get()!![FrameStepEffect.FPS] }.coerceAtLeast(1f)
            val rel = time - start
            return start + Math.floor((rel * fps + 0.0001f).toDouble()).toFloat() / fps
        }
        return time
    }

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
    /** Fase da onda: soma a Velocidade ao longo do tempo (com velocidade fixa dá o mesmo que velocidade x tempo). */
    private fun wavePhase(e: LayerEffect, rel: Float, phase: Float, size: Int): Float {
        val tmp = FloatArray(size)
        val steps = 64
        var sum = 0f
        for (i in 0 until steps) {
            e.valuesAt(rel * (i + 0.5f) / steps, tmp)
            sum += tmp[WaveWarpEffect.SPEED]
        }
        return phase + sum * rel / steps
    }

    fun warpsOf(effects: List<LayerEffect>, time: Float, start: Float): WarpData? {
        var res: FloatArray? = null
        var masks: Array<WarpMask?>? = null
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
            if (d === WaveWarpEffect) slot[4] = wavePhase(e, rel, v[WaveWarpEffect.PHASE], v.size)
            val r = res ?: FloatArray(36).also { res = it }
            val em = e.mask
            if (em != null && !maskEditing) {
                slot[11] = 1f // este slot só age na área desenhada
                val ms = masks ?: arrayOfNulls<WarpMask>(3).also { masks = it }
                ms[n] = WarpMask(em, e.maskSoft)
            }
            for (i in 0 until 4) {
                r[n * 4 + i] = slot[i]
                r[12 + n * 4 + i] = slot[4 + i]
                r[24 + n * 4 + i] = slot[8 + i]
            }
            n++
        }
        // pontos de esticar: até 24 por camada; as áreas desenhadas usam as vagas de máscara que sobraram (0..2)
        var pts: FloatArray? = null
        var np = 0
        var nextMask = n
        val pt = ptTmp.get()!!
        for (e in effects) {
            if (!e.enabled || np >= 24) continue
            val d = all[e.id] ?: continue
            e.valuesAt(rel, v)
            java.util.Arrays.fill(pt, 0f)
            if (!d.point(v, rel, pt)) continue
            val arr = pts ?: FloatArray(24 * 8).also { pts = it }
            val em = e.mask
            if (em != null && !maskEditing && nextMask < 3) {
                val ms = masks ?: arrayOfNulls<WarpMask>(3).also { masks = it }
                ms[nextMask] = WarpMask(em, e.maskSoft)
                pt[6] = nextMask.toFloat()
                nextMask++
            } else {
                pt[6] = -1f
            }
            System.arraycopy(pt, 0, arr, np * 8, 8)
            np++
        }
        // deformação pintada (Dissolver): quantos quiser por camada; vários viram um campo só, na ordem da lista
        var field: DispField? = null
        var fieldAmount = 0f
        if (!maskEditing) {
            var fl: ArrayList<DispField>? = null
            var am: ArrayList<Float>? = null
            for (e in effects) {
                if (!e.enabled) continue
                val f = e.field ?: continue
                val d = all[e.id] ?: continue
                if (!d.isLiquify) continue
                e.valuesAt(rel, v)
                val l = fl ?: ArrayList<DispField>().also { fl = it }
                val a = am ?: ArrayList<Float>().also { am = it }
                l.add(f)
                a.add(v[0] / 100f)
            }
            val l = fl
            val a = am
            if (l != null && a != null) {
                if (l.size == 1) {
                    field = l[0]
                    fieldAmount = a[0]
                } else {
                    field = DispField.composeCached(l, a.toFloatArray())
                    fieldAmount = 1f
                }
            }
        }
        // efeitos desenhados por cima (JJK etc.): até 3 por camada
        var fxv: FloatArray? = null
        val xf = xfTmp.get()!!
        var fxm: FloatArray? = null
        var fxt: FloatArray? = null
        var fxp: FloatArray? = null
        var nf = 0
        if (!maskEditing) {
            for (e in effects) {
                if (!e.enabled || nf >= 3) continue
                val d = all[e.id] ?: continue
                e.valuesAt(rel, v)
                java.util.Arrays.fill(slot, 0f)
                if (!d.fx(v, rel, slot)) continue
                val r = fxv ?: FloatArray(36).also { fxv = it }
                val fm = fxm ?: floatArrayOf(-1f, -1f, -1f).also { fxm = it }
                val em = e.mask
                if (d.fxArea && em != null && !maskEditing && nextMask < 3) {
                    val ms = masks ?: arrayOfNulls<WarpMask>(3).also { masks = it }
                    ms[nextMask] = WarpMask(em, e.maskSoft)
                    fm[nf] = nextMask.toFloat()
                    val ft = fxt ?: floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f).also { fxt = it }
                    val fp = fxp ?: floatArrayOf(0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f).also { fxp = it }
                    d.areaXform(v, xf)
                    System.arraycopy(xf, 0, ft, nf * 4, 4)
                    val c = maskCenter(em)
                    fp[nf * 2] = c[0]
                    fp[nf * 2 + 1] = c[1]
                    nextMask++
                }
                for (i in 0 until 4) {
                    r[nf * 4 + i] = slot[i]
                    r[12 + nf * 4 + i] = slot[4 + i]
                    r[24 + nf * 4 + i] = slot[8 + i]
                }
                nf++
            }
        }
        // Rig: o primeiro efeito de boneco com partes recortadas (um por camada)
        var rig: RigData? = null
        var rigV: FloatArray? = null
        if (!maskEditing) {
            for (e in effects) {
                if (!e.enabled) continue
                val d = all[e.id] ?: continue
                val rg = e.rig
                if (d.rigTemplate < 0 || rg == null || !rg.hasParts()) continue
                e.valuesAt(rel, v)
                rig = rg
                rigV = v.copyOf(e.values.size)
                break
            }
        }
        if (res == null && np == 0 && field == null && nf == 0 && rig == null) return null
        val out = res ?: FloatArray(36)
        return WarpData(out, masks ?: arrayOfNulls<WarpMask>(3), pts, np, field, fieldAmount, fxv, nf, fxm, fxt, fxp, rig, rigV)
    }

    /** O editor da área está aberto: o efeito some do preview para você ver o objeto limpo. */
    @Volatile
    var maskEditing = false

    private val centers = java.util.WeakHashMap<android.graphics.Bitmap, FloatArray>()

    /** Centro (0..1 da camada) do desenho da área: ponto em volta do qual a área gira e muda de tamanho. */
    fun maskCenter(bmp: android.graphics.Bitmap): FloatArray {
        synchronized(centers) {
            centers[bmp]?.let { return it }
        }
        val res = floatArrayOf(0.5f, 0.5f)
        try {
            val sw = 64
            val sh = 64
            val sm = android.graphics.Bitmap.createScaledBitmap(bmp, sw, sh, true)
            val px = IntArray(sw * sh)
            sm.getPixels(px, 0, sw, 0, 0, sw, sh)
            var sx = 0.0
            var sy = 0.0
            var sa = 0.0
            for (y in 0 until sh) for (x in 0 until sw) {
                val a = (px[y * sw + x] ushr 24) / 255.0
                sx += a * (x + 0.5)
                sy += a * (y + 0.5)
                sa += a
            }
            if (sa > 0.0001) {
                res[0] = (sx / sa / sw).toFloat()
                res[1] = (sy / sa / sh).toFloat()
            }
            if (sm !== bmp) sm.recycle()
        } catch (_: Throwable) {
        }
        synchronized(centers) { centers[bmp] = res }
        return res
    }

    /** Este efeito é um Rig de boneco? */
    fun isRig(id: String): Boolean = (all[id]?.rigTemplate ?: -1) >= 0

    /** A área desenhada deste efeito é o formato dele (Aura)? */
    fun isFxArea(id: String): Boolean = all[id]?.fxArea == true

    /** Este efeito é o Dissolver (deformar com o dedo)? */
    fun isLiquify(id: String): Boolean = all[id]?.isLiquify == true

    /** Efeitos que podem ter uma área desenhada (os de distorção). */
    fun hasArea(id: String): Boolean = all[id]?.let { d ->
        // distorção = o efeito preenche o slot do shader
        val dv = FloatArray(96) { i -> d.params.getOrNull(i)?.def ?: 0f }
        d.warp(dv, 0f, FloatArray(12)) || d.point(dv, 0f, FloatArray(8)) || d.fxArea
    } ?: false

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
