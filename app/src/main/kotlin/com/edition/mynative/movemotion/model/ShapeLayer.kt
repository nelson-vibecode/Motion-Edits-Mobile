package com.edition.mynative.movemotion

import android.graphics.Bitmap
import kotlin.math.abs

enum class LayerKind { SHAPE, TEXT, IMAGE, VIDEO, AUDIO, GROUP }

/** Estado de transformação num instante, em segundos RELATIVOS ao início do clipe. */
class Keyframe(
    override val t: Float,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val rotation: Float,
    val opacity: Float,
    val z: Float = 0f,
    val rotX: Float = 0f,
    val rotY: Float = 0f,
    val skewX: Float = 0f,
    val skewY: Float = 0f,
    /** Curva do trecho que COMEÇA neste keyframe (até o próximo): [x1, y1, x2, y2]. */
    override val curve: FloatArray = Curves.LINEAR,
    /** Curvar (Pivot Tail): ângulo da dobra em graus; anima junto com a sala Girar. */
    val bend: Float = 0f
) : CurveKey {
    /** Mesmo estado em outro instante. */
    fun at(newT: Float) =
        Keyframe(newT, x, y, w, h, rotation, opacity, z, rotX, rotY, skewX, skewY, curve.copyOf(), bend)

    /** Mesmo estado com outra curva para o trecho seguinte. */
    fun withCurve(c: FloatArray) =
        Keyframe(t, x, y, w, h, rotation, opacity, z, rotX, rotY, skewX, skewY, c.copyOf(), bend)

    /** Mesmo estado com outro ângulo de curvatura. */
    fun withBend(b: Float) =
        Keyframe(t, x, y, w, h, rotation, opacity, z, rotX, rotY, skewX, skewY, curve.copyOf(), b)
}

/**
 * "Salas" de keyframes: cada grupo de propriedades tem os PRÓPRIOS keyframes e curvas.
 * Um keyframe de Rotação não cria nem mexe nos de Movimento, e vice-versa.
 * (Cada [Keyframe] guarda o estado inteiro, mas a sala só lê os campos dela.)
 */
enum class Track(val labelRes: Int, val shape: Boolean = false) {
    MOVE(R.string.room_move),
    SCALE(R.string.room_scale),
    ROTATE(R.string.room_rotate),
    SKEW(R.string.room_skew),
    OPACITY(R.string.room_opacity),

    // "Editar forma": uma sala por linha do painel (o valor vai em x, e y no Tamanho)
    SIZE(R.string.sp_size, true),
    SP0(R.string.sp_param, true),
    SP1(R.string.sp_param, true),
    SP2(R.string.sp_param, true),
    SP3(R.string.sp_param, true),
    SP4(R.string.sp_param, true),

    // "Cor e preenchimento": cor sólida (x,y,w,h = R,G,B,opacidade da cor) e degradê
    // (rotation,opacity,z = R,G,B da 2ª cor; rotY = ângulo)
    COLOR(R.string.room_color);

    /** Grupo do editor de curva: 0 = transformação, 1 = forma, 2 = cor. */
    val group: Int get() = if (shape) 1 else if (this == COLOR) 2 else 0

    companion object {
        val ALL = values().toList()
    }
}

fun emptyTracks(): List<MutableList<Keyframe>> = Track.ALL.map { mutableListOf<Keyframe>() }

/** Efeitos básicos. Cada valor vai de 0 a 1; brilho, contraste e saturação são neutros em 0,5. */
object Fx {
    const val BRIGHTNESS = 0
    const val CONTRAST = 1
    const val SATURATION = 2
    const val SEPIA = 3
    const val INVERT = 4
    const val BLUR = 5
    const val PIXELATE = 6
    const val VIGNETTE = 7
    const val COUNT = 8

    val labels = intArrayOf(
        R.string.fx_brightness, R.string.fx_contrast, R.string.fx_saturation, R.string.fx_sepia,
        R.string.fx_invert, R.string.fx_blur, R.string.fx_pixelate, R.string.fx_vignette
    )

    fun defaults() = floatArrayOf(0.5f, 0.5f, 0.5f, 0f, 0f, 0f, 0f, 0f)
}

/**
 * Camada da composição: forma, texto, imagem, vídeo ou áudio. Posição e tamanho são frações (0..1)
 * da composição, então a camada acompanha qualquer proporção/resolução escolhida.
 * Com keyframes, os valores de x/y/w/h/rotation/opacity são recalculados a cada instante.
 */
class ShapeLayer(
    val id: String,
    var type: ShapeType,
    var name: String,
    var x: Float,
    var y: Float,
    var w: Float,
    var h: Float,
    var color: Int,
    /** Início e duração na timeline, em segundos. */
    var start: Float = 0f,
    var duration: Float = 5f,
    /** Opacidade 0..1. */
    var opacity: Float = 1f,
    /** Borda: cor e espessura (0 = sem borda, 1 = máxima). */
    var borderColor: Int = 0xFFFFFFFF.toInt(),
    var borderWidth: Float = 0f,
    var kind: LayerKind = LayerKind.SHAPE,
    /** Rotação em graus (horário). */
    var rotation: Float = 0f,
    var uri: String? = null,
    var text: String = "",
    /** Velocidade (1 = normal). A duração na timeline já considera a velocidade. */
    @set:JvmName("setSpeedValue")
    var speed: Float = 1f,
    /** Ponto da fonte (s) onde o clipe começa — muda ao cortar o início. */
    var srcStart: Float = 0f,
    var muted: Boolean = false,
    /** Suavização entre keyframes: 0 linear, 1 suave, 2 entrada, 3 saída. */
    var easing: Int = 0,
    val fx: FloatArray = Fx.defaults(),
    /** Keyframes de cada sala, na ordem de [Track] (use [keys]). */
    val tracks: List<MutableList<Keyframe>> = emptyTracks(),
    /** Profundidade (fração da largura da composição; + = mais perto da câmera). */
    var z: Float = 0f,
    /** Giro 3D em graus ao redor dos eixos da tela, e inclinação (cisalhamento) em graus. */
    var rotX: Float = 0f,
    var rotY: Float = 0f,
    var skewX: Float = 0f,
    var skewY: Float = 0f,
    /** Parâmetros da forma (raio, pontos, ângulo...): ver [ShapeParams]. */
    val sp: FloatArray = ShapeParams.defaults(type),
    /**
     * Preenchimento: 0 nenhum, 1 cor sólida, 2 degradê, 3 imagem. -1 = padrão do tipo: imagem e vídeo começam
     * SEM preenchimento (o fundo atrás da mídia é opcional); o resto começa com cor sólida.
     */
    var fillMode: Int = -1,
    /** Degradê: segunda cor (a primeira é [color]), ângulo em graus e tipo (linear/radial). */
    var gradColor: Int = 0xFF000000.toInt(),
    var gradAngle: Float = 0f,
    var gradRadial: Boolean = false,
    /** Imagem de preenchimento e ajuste (0 cobrir, 1 esticar). */
    var fillUri: String? = null,
    var fillFit: Int = 0,
    /** Opacidade só do preenchimento (0..1); a borda e o resto da camada não mudam. */
    var fillAlpha: Float = 1f
) {

    init {
        if (fillMode < 0) fillMode = if (kind == LayerKind.IMAGE || kind == LayerKind.VIDEO) 0 else 1
    }

    /** Se esta camada faz parte de um grupo: id da camada GROUP. Membros desenham dentro do grupo. */
    var groupId: String? = null

    /** Objeto Nulo: aparece na timeline e no preview (só uma marca), mas não desenha nada. Serve de pai ("Mover com"). */
    var isNull: Boolean = false

    /** "Mover com": id da camada pai. Este objeto acompanha o que o pai faz (ver [LayerLinks]). */
    var parentId: String? = null

    /** Pose do pai (centro X, centro Y, largura, altura, rotação) e a curva (bend) dele no instante da ligação. */
    val linkRef = FloatArray(6)

    /** Efeito da ligação neste quadro: deslocamento do centro (x, y), escala (x, y) e rotação extra. */
    @Transient val link = floatArrayOf(0f, 0f, 1f, 1f, 0f)

    fun resetLink() {
        link[0] = 0f
        link[1] = 0f
        link[2] = 1f
        link[3] = 1f
        link[4] = 0f
    }

    /**
     * Curvar com Pivot Tail: [bend] é o ângulo total da dobra (graus) ao longo do lado maior da camada;
     * a cauda fica presa no ponto ([pivotX], [pivotY]) — frações 0..1 da caixa da camada — e não sai do lugar.
     * Com [pivotOn] ligado o ângulo Z da aba Girar controla a curva em vez de girar a camada.
     */
    var bend: Float = 0f
    var pivotOn: Boolean = false
    var pivotX: Float = 0f
    var pivotY: Float = 0.5f

    /**
     * Ponto de giro: o ponto da camada (frações 0..1 da caixa; 0,5 / 0,5 = o centro) em volta do qual ela gira.
     * Não mexe nos valores de posição: o desvio que o giro causa entra no [link] (ver [LayerLinks.update]).
     */
    var anchorX: Float = 0.5f
    var anchorY: Float = 0.5f
    val anchorMoved: Boolean get() = anchorX != 0.5f || anchorY != 0.5f

    /**
     * Ponto FIM (verde escuro): junto com o INÍCIO ([pivotX], [pivotY]) define a direção e o comprimento do
     * trecho que dobra; nele o ângulo da curva é o [bend]. Frações da caixa (podem sair um pouco dela).
     * NaN = automático (ponta da frente do lado maior, como era antes de existir o ponto fim).
     */
    var pivot2X: Float = Float.NaN
    var pivot2Y: Float = Float.NaN

    /** Cauda no começo do lado maior (esquerda se for mais larga, embaixo se for mais alta). */
    fun resetPivot() {
        pivot2X = Float.NaN
        pivot2Y = Float.NaN
        if (w >= h) {
            pivotX = 0f
            pivotY = 0.5f
        } else {
            pivotX = 0.5f
            pivotY = 1f
        }
    }

    /** Só em GROUP: 0 só agrupar, 1 a forma de cima recorta (fica o que está dentro), 2 a forma de cima apaga. */
    var maskMode: Int = 0

    /** Só em GROUP: região (frações da composição) que os membros ocupam; x/y/w/h do grupo partem dela. */
    var baseX: Float = 0f
    var baseY: Float = 0f
    var baseW: Float = 0f
    var baseH: Float = 0f

    val hasVisual get() = kind != LayerKind.AUDIO

    /** Olho da timeline: camada escondida não aparece no preview, não é tocada e não vai pro vídeo. */
    var hidden: Boolean = false

    /** Volume do clipe de vídeo/áudio: 1 = original (100%), 0 = mudo, até 2 (200%). Vale no preview e no vídeo exportado. */
    var volume: Float = 1f

    val shown get() = hasVisual && !hidden

    /** Efeitos da camada (ver `efeitos/`), na ordem da lista. */
    val effects = mutableListOf<LayerEffect>()

    /** Instante (s) da última [applyTime]: os efeitos animados por tempo usam. */
    @Transient var fxTime: Float = 0f

    /** Keyframes da sala [t]. */
    fun keys(t: Track): MutableList<Keyframe> = tracks[t.ordinal]

    /** Alguma sala tem keyframe? */
    val hasKeys get() = tracks.any { it.isNotEmpty() }

    /**
     * Recalcula a transformação para o instante [time]. Cada sala com keyframes controla só os
     * seus campos; salas vazias deixam o valor como está. Movimento anima o CENTRO, então a
     * Escala pode animar sozinha sem empurrar a camada para o lado.
     */
    fun applyTime(time: Float) {
        fxTime = time
        if (!hasKeys) return
        // "Movimento em quadros": o movimento (keyframes) anda em degraus; os efeitos continuam lisos
        val rel = (if (effects.isEmpty()) time else EffectRegistry.steppedTime(effects, time, start)) - start
        var cx = x + w / 2f
        var cy = y + h / 2f
        sample(keys(Track.SCALE), rel) { p, q, f ->
            w = lerp(p.w, q.w, f)
            h = lerp(p.h, q.h, f)
        }
        sample(keys(Track.MOVE), rel) { p, q, f ->
            cx = lerp(p.x + p.w / 2f, q.x + q.w / 2f, f)
            cy = lerp(p.y + p.h / 2f, q.y + q.h / 2f, f)
            z = lerp(p.z, q.z, f)
        }
        x = cx - w / 2f
        y = cy - h / 2f
        sample(keys(Track.ROTATE), rel) { p, q, f ->
            rotation = lerp(p.rotation, q.rotation, f)
            rotX = lerp(p.rotX, q.rotX, f)
            rotY = lerp(p.rotY, q.rotY, f)
            bend = lerp(p.bend, q.bend, f)
        }
        sample(keys(Track.SKEW), rel) { p, q, f ->
            skewX = lerp(p.skewX, q.skewX, f)
            skewY = lerp(p.skewY, q.skewY, f)
        }
        sample(keys(Track.OPACITY), rel) { p, q, f ->
            opacity = lerp(p.opacity, q.opacity, f)
        }
        sample(keys(Track.COLOR), rel) { p, q, f ->
            color = rgb(lerp(p.x, q.x, f), lerp(p.y, q.y, f), lerp(p.w, q.w, f))
            fillAlpha = lerp(p.h, q.h, f).coerceIn(0f, 1f)
            gradColor = rgb(lerp(p.rotation, q.rotation, f), lerp(p.opacity, q.opacity, f), lerp(p.z, q.z, f))
            gradAngle = lerp(p.rotY, q.rotY, f)
        }
        for (t in Track.ALL) {
            if (!t.shape) continue
            val list = keys(t)
            if (list.isEmpty()) continue
            val slot = ShapeParams.slotOf(t)
            sample(list, rel) { p, q, f ->
                sp[slot] = lerp(p.x, q.x, f)
                if (t == Track.SIZE) sp[ShapeParams.SIZE_Y] = lerp(p.y, q.y, f)
            }
        }
    }

    /** Cor: o "(100%)" do cabeçalho e o canal de opacidade do seletor. */
    private fun ch(c: Int, shift: Int) = ((c shr shift) and 0xFF).toFloat()

    private fun rgb(r: Float, g: Float, b: Float): Int =
        (0xFF shl 24) or (r.toInt().coerceIn(0, 255) shl 16) or
            (g.toInt().coerceIn(0, 255) shl 8) or b.toInt().coerceIn(0, 255)

    /** Grava na sala Cor a cor atual (sólida + degradê) no instante [time]. */
    fun captureColorKey(time: Float) {
        val list = keys(Track.COLOR)
        val rel = (time - start).coerceIn(0f, duration)
        val old = list.firstOrNull { abs(it.t - rel) < 0.02f }
        val curve = old?.curve
            ?: list.lastOrNull { it.t < rel }?.curve
            ?: Curves.LINEAR
        list.removeAll { abs(it.t - rel) < 0.02f }
        list.add(
            Keyframe(
                rel,
                ch(color, 16), ch(color, 8), ch(color, 0), fillAlpha,
                ch(gradColor, 16), ch(gradColor, 8), ch(gradColor, 0), 0f, gradAngle, 0f, 0f,
                curve.copyOf()
            )
        )
        list.sortBy { it.t }
    }

    /** Troca o desenho: parâmetros voltam ao padrão da nova forma e os keyframes deles saem. */
    fun changeType(newType: ShapeType) {
        type = newType
        val d = ShapeParams.defaults(newType)
        for (i in 0 until ShapeParams.N) sp[i] = d[i]
        for (t in Track.ALL) if (t.shape) keys(t).clear()
    }

    /** Grava na sala [t] (linha de parâmetro) o valor atual no instante [time]. */
    fun captureParamKey(t: Track, time: Float) {
        val list = keys(t)
        val rel = (time - start).coerceIn(0f, duration)
        val old = list.firstOrNull { abs(it.t - rel) < 0.02f }
        val curve = old?.curve
            ?: list.lastOrNull { it.t < rel }?.curve
            ?: Curves.LINEAR
        list.removeAll { abs(it.t - rel) < 0.02f }
        val vx = sp[ShapeParams.slotOf(t)]
        val vy = if (t == Track.SIZE) sp[ShapeParams.SIZE_Y] else 0f
        list.add(Keyframe(rel, vx, vy, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, curve.copyOf()))
        list.sortBy { it.t }
    }

    private fun lerp(a: Float, b: Float, f: Float) = a + (b - a) * f

    /** Acha o trecho de [k] no instante [rel] e entrega (início, fim, progresso com curva). */
    private inline fun sample(
        k: List<Keyframe>, rel: Float, apply: (Keyframe, Keyframe, Float) -> Unit
    ) {
        if (k.isEmpty()) return
        if (rel <= k.first().t) {
            apply(k.first(), k.first(), 0f)
            return
        }
        if (rel >= k.last().t) {
            apply(k.last(), k.last(), 0f)
            return
        }
        var i = 0
        while (i < k.size - 2 && rel >= k[i + 1].t) i++
        val p = k[i]
        val q = k[i + 1]
        val span = (q.t - p.t).coerceAtLeast(0.0001f)
        apply(p, q, Curves.eval(p.curve, ((rel - p.t) / span).coerceIn(0f, 1f)))
    }

    private fun state() = Keyframe(0f, x, y, w, h, rotation, opacity, z, rotX, rotY, skewX, skewY, bend = bend)

    private fun set(k: Keyframe) {
        x = k.x
        y = k.y
        w = k.w
        h = k.h
        rotation = k.rotation
        opacity = k.opacity
        z = k.z
        rotX = k.rotX
        rotY = k.rotY
        skewX = k.skewX
        skewY = k.skewY
        bend = k.bend
    }

    /** Já existe keyframe da sala [t] (com folga de 0,02 s) no instante [time] da timeline? */
    fun hasKeyframeAt(t: Track, time: Float): Boolean {
        val rel = (time - start).coerceIn(0f, duration)
        return keys(t).any { abs(it.t - rel) < 0.02f }
    }

    /** Remove o keyframe da sala [t] no instante [time], se houver. */
    fun removeKeyframeAt(t: Track, time: Float) {
        val rel = (time - start).coerceIn(0f, duration)
        keys(t).removeAll { abs(it.t - rel) < 0.02f }
    }

    /** Grava (ou substitui) na sala [t] um keyframe com a transformação atual no instante [time]. */
    fun captureKeyframe(t: Track, time: Float) {
        val list = keys(t)
        val rel = (time - start).coerceIn(0f, duration)
        // regravar um keyframe mantém a curva do trecho; um novo herda a do trecho anterior
        val old = list.firstOrNull { abs(it.t - rel) < 0.02f }
        val curve = old?.curve
            ?: list.lastOrNull { it.t < rel }?.curve
            ?: Curves.fromLegacy(easing)
        list.removeAll { abs(it.t - rel) < 0.02f }
        list.add(
            Keyframe(rel, x, y, w, h, rotation, opacity, z, rotX, rotY, skewX, skewY, curve.copyOf(), bend)
        )
        list.sortBy { it.t }
    }

    /**
     * Depois de uma edição: grava keyframe só nas salas que JÁ têm keyframes e cujos valores
     * mudaram. Mexer na posição não cria keyframe na Rotação, e assim por diante.
     */
    fun captureChanged(time: Float) {
        if (!hasKeys) return
        val edited = state()
        applyTime(time)
        val animated = state()
        set(edited)
        for (t in Track.ALL) {
            if (t.group == 0 && keys(t).isNotEmpty() && changed(t, edited, animated)) captureKeyframe(t, time)
        }
    }

    private fun changed(t: Track, a: Keyframe, b: Keyframe): Boolean {
        fun d(u: Float, v: Float) = abs(u - v) > 0.0001f
        return when (t) {
            Track.MOVE -> d(a.x + a.w / 2f, b.x + b.w / 2f) || d(a.y + a.h / 2f, b.y + b.h / 2f) ||
                d(a.z, b.z)
            Track.SCALE -> d(a.w, b.w) || d(a.h, b.h)
            Track.ROTATE -> d(a.rotation, b.rotation) || d(a.rotX, b.rotX) || d(a.rotY, b.rotY) || d(a.bend, b.bend)
            Track.SKEW -> d(a.skewX, b.skewX) || d(a.skewY, b.skewY)
            Track.OPACITY -> d(a.opacity, b.opacity)
            else -> false
        }
    }

    /** Muda a velocidade mantendo o trecho da fonte; a duração e os keyframes se ajustam. */
    fun setSpeed(newSpeed: Float) {
        val s = newSpeed.coerceIn(0.25f, 4f)
        val oldDur = duration
        val newDur = (oldDur * speed / s).coerceAtLeast(0.1f)
        val ratio = newDur / oldDur
        for (list in tracks) {
            val scaled = list.map { it.at(it.t * ratio) }
            list.clear()
            list.addAll(scaled)
        }
        // keyframes dos efeitos (inclusive o Rig) também acompanham a velocidade
        for (e in effects) for (ks in e.keys) for (k in ks) k.t *= ratio
        speed = s
        duration = newDur
    }

    /** Ao cortar o início do clipe, os keyframes andam junto (tempos relativos ao novo início). */
    fun shiftKeyframes(delta: Float) {
        for (list in tracks) {
            val moved = list.map { it.at(it.t - delta) }
            list.clear()
            list.addAll(moved)
        }
        for (e in effects) for (ks in e.keys) for (k in ks) k.t -= delta
    }

    /** Cópia independente (usada ao dividir ou duplicar o clipe). */
    fun copy(newId: String) = ShapeLayer(
        id = newId, type = type, name = name, x = x, y = y, w = w, h = h, color = color,
        start = start, duration = duration, opacity = opacity,
        borderColor = borderColor, borderWidth = borderWidth, kind = kind, rotation = rotation,
        uri = uri, text = text, speed = speed, srcStart = srcStart, muted = muted, easing = easing,
        fx = fx.copyOf(), tracks = tracks.map { list -> list.map { it.at(it.t) }.toMutableList() },
        z = z, rotX = rotX, rotY = rotY, skewX = skewX, skewY = skewY, sp = sp.copyOf(),
        fillMode = fillMode, gradColor = gradColor, gradAngle = gradAngle, gradRadial = gradRadial,
        fillUri = fillUri, fillFit = fillFit, fillAlpha = fillAlpha
    ).also {
        it.hidden = hidden
        it.volume = volume
        it.maskMode = maskMode
        it.baseX = baseX
        it.baseY = baseY
        it.baseW = baseW
        it.baseH = baseH
        it.bend = bend
        it.pivotOn = pivotOn
        it.anchorX = anchorX
        it.anchorY = anchorY
        it.pivotX = pivotX
        it.pivotY = pivotY
        it.pivot2X = pivot2X
        it.pivot2Y = pivot2Y
        // quem é membro de um grupo continua sendo (exportar, dividir e duplicar não podem soltá-lo)
        it.groupId = groupId
        it.parentId = parentId
        it.isNull = isNull
        linkRef.copyInto(it.linkRef)
        effects.forEach { e -> it.effects.add(e.copy()) }
    }

    /** Tempo da fonte (s) correspondente ao instante [time] da timeline. */
    fun sourceTime(time: Float): Float = srcStart + (time - start) * speed

    fun toSnap(source: MediaSource?, fillBmp: Bitmap? = null, group: GroupSnap? = null): LayerSnap {
        // efeitos de cópia (Transformação Raster): a camada original fica no lugar, desenhada antes da cópia
        val ghost = if (EffectRegistry.hasGhost(effects)) snapFor(source, fillBmp, group, null, true) else null
        // desfoque de movimento: várias cópias em instantes próximos (só se a camada estiver se movendo)
        val mb = effects.firstOrNull { it.enabled && it.id == MotionBlurEffect.id }
        if (mb != null) {
            val blurred = MotionBlurSampler.sample(this, mb.valuesAt(fxTime - start)) { mul, pre ->
                snapFor(source, fillBmp, group, if (pre != null) ghost else null, false, mul, pre ?: emptyList())
            }
            if (blurred != null) return blurred
        }
        return snapFor(source, fillBmp, group, ghost, false)
    }

    private fun snapFor(
        source: MediaSource?, fillBmp: Bitmap?, group: GroupSnap?, ghost: LayerSnap?, original: Boolean,
        opMul: Float = 1f, pre: List<LayerSnap> = emptyList()
    ): LayerSnap {
        val effects = if (original) EffectRegistry.forOriginal(this.effects) else this.effects
        // efeitos de movimento (ex.: deslocamento aleatório) somam um desvio à posição só no desenho
        val off = FloatArray(2)
        val sc = floatArrayOf(1f, 1f)
        var fxRot = 0f
        val op = floatArrayOf(1f, 1f)
        if (effects.isNotEmpty()) {
            fxRot = EffectRegistry.rotationOf(effects, fxTime, start)
            EffectRegistry.opacityOf(effects, fxTime, start, op)
            EffectRegistry.offset(effects, fxTime, start, off)
            EffectRegistry.scaleOf(effects, fxTime, start, sc)
        }
        // "Mover com": o que o pai manda soma ao desvio, à escala e à rotação do desenho
        if (parentId != null || anchorMoved) {
            off[0] += link[0]
            off[1] += link[1]
            sc[0] *= link[2]
            sc[1] *= link[3]
            fxRot += link[4]
        }
        val origA = if (original) EffectRegistry.originalOpacityOf(this.effects, fxTime, start) else 1f
        val warp = if (effects.isNotEmpty()) EffectRegistry.warpsOf(effects, fxTime, start) else null
        return buildSnap(source, fillBmp, group, off[0], off[1], sc[0], sc[1], fxRot, op[0] * origA * opMul, op[1], ghost, pre, warp)
    }

    private fun buildSnap(
        source: MediaSource?, fillBmp: Bitmap?, group: GroupSnap?,
        fxDx: Float, fxDy: Float, fxSx: Float, fxSy: Float, fxRot: Float, fxA: Float, fxF: Float, ghost: LayerSnap?, pre: List<LayerSnap>, warp: WarpData?
    ) = LayerSnap(
        type = type,
        // Tamanho (%) e escala dos efeitos mudam a forma em torno do centro, sem redesenhar
        x = x + w / 2f - w * sp[ShapeParams.SIZE_X] * fxSx / 200f + fxDx,
        y = y + h / 2f - h * sp[ShapeParams.SIZE_Y] * fxSy / 200f + fxDy,
        w = w * sp[ShapeParams.SIZE_X] * fxSx / 100f,
        h = h * sp[ShapeParams.SIZE_Y] * fxSy / 100f,
        color = color,
        opacity = opacity * fxA, borderColor = borderColor, borderWidth = borderWidth,
        rotation = rotation + fxRot, source = source,
        z = z, rotX = rotX, rotY = rotY, skewX = skewX, skewY = skewY,
        adjB = fx[Fx.BRIGHTNESS] - 0.5f,
        adjC = fx[Fx.CONTRAST] * 2f,
        adjS = fx[Fx.SATURATION] * 2f,
        sepia = fx[Fx.SEPIA],
        invert = fx[Fx.INVERT],
        blur = fx[Fx.BLUR] * 0.03f,
        pixel = if (fx[Fx.PIXELATE] < 0.01f) 0f else 64f - fx[Fx.PIXELATE] * 60f,
        vignette = fx[Fx.VIGNETTE],
        sp = sp.copyOf(),
        fillMode = fillMode, color2 = gradColor, gradAngle = gradAngle, gradRadial = gradRadial,
        fillBmp = fillBmp, fillId = (fillUri?.hashCode() ?: 0).toLong(), fillFit = fillFit,
        fillAlpha = fillAlpha * fxF,
        group = group,
        bend = bend, pivotX = pivotX, pivotY = pivotY, pivot2X = pivot2X, pivot2Y = pivot2Y,
        media = kind == LayerKind.IMAGE || kind == LayerKind.VIDEO,
        ghost = ghost,
        pre = pre,
        warp = warp
    )
}

/** Fim do trecho que dobra (fração X): o valor guardado ou, se automático, a ponta da frente do lado maior. */
fun bendEndX(pivotX: Float, end: Float, bw: Float, bh: Float): Float =
    if (!end.isNaN()) end else if (bw >= bh) 1f else pivotX

/** Fim do trecho que dobra (fração Y); ver [bendEndX]. */
fun bendEndY(pivotY: Float, end: Float, bw: Float, bh: Float): Float =
    if (!end.isNaN()) end else if (bw >= bh) pivotY else 0f
