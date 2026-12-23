package com.edition.mynative.movemotion

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Motor do desfoque de movimento. Desenha a camada N vezes em instantes dentro do "obturador" e mistura
 * (a cópia k entra com opacidade 1/k, o que dá uma média igual das N cópias).
 *
 * Feito para aparelhos fracos (Moto G5, A20s):
 *  - camada que não pode se mover (sem keyframes nem efeito animado) sai logo, sem custo nenhum;
 *  - camada parada (ou quase) = nada é desenhado a mais;
 *  - N cresce só com o tamanho do movimento em pixels e tem teto: 5 no preview, 12 na exportação, 3 em grupos;
 *  - o teto também cai com o tamanho da camada na tela (cada cópia é uma passada de preenchimento da GPU) e com
 *    o nível do controle de qualidade (aparelho a perder quadros = menos cópias);
 *  - sem textura, buffer ou lista nova por quadro: os vetores de trabalho são reaproveitados por thread.
 */
object MotionBlurSampler {

    private const val MIN_MOTION_PX = 1.5f

    /** Orçamento de preenchimento: quantas telas cheias de cópias podem ser desenhadas por camada. */
    private const val FILL_BUDGET_PREVIEW = 3f
    private const val FILL_BUDGET_EXPORT = 8f

    /** Um conjunto de vetores e valores salvos por thread (o preview e a exportação rodam em threads diferentes). */
    private class Scratch {
        val a = FloatArray(5)
        val b = FloatArray(5)
        val off = FloatArray(2)
        val sc = FloatArray(2)
        var sp = FloatArray(0)

        var x = 0f; var y = 0f; var w = 0f; var h = 0f; var z = 0f
        var rotation = 0f; var rotX = 0f; var rotY = 0f
        var skewX = 0f; var skewY = 0f; var bend = 0f
        var opacity = 0f; var color = 0; var fillAlpha = 0f
        var gradColor = 0; var gradAngle = 0f
        var fxTime = 0f

        fun save(l: ShapeLayer) {
            x = l.x; y = l.y; w = l.w; h = l.h; z = l.z
            rotation = l.rotation; rotX = l.rotX; rotY = l.rotY
            skewX = l.skewX; skewY = l.skewY; bend = l.bend
            opacity = l.opacity; color = l.color; fillAlpha = l.fillAlpha
            gradColor = l.gradColor; gradAngle = l.gradAngle
            if (sp.size != l.sp.size) sp = FloatArray(l.sp.size)
            l.sp.copyInto(sp)
            fxTime = l.fxTime
        }

        fun restore(l: ShapeLayer) {
            l.x = x; l.y = y; l.w = w; l.h = h; l.z = z
            l.rotation = rotation; l.rotX = rotX; l.rotY = rotY
            l.skewX = skewX; l.skewY = skewY; l.bend = bend
            l.opacity = opacity; l.color = color; l.fillAlpha = fillAlpha
            l.gradColor = gradColor; l.gradAngle = gradAngle
            sp.copyInto(l.sp)
            l.fxTime = fxTime
        }
    }

    private val scratch = ThreadLocal.withInitial { Scratch() }

    /** Teto de cópias para esta camada, pelo tipo, pela qualidade do aparelho e pelo tamanho na tela. */
    private fun cap(l: ShapeLayer, exporting: Boolean): Int {
        var c = when {
            l.kind == LayerKind.GROUP -> 3
            exporting -> 12
            else -> 5
        }
        if (!exporting) c -= EffectRegistry.qualityLevel // aparelho perdendo quadros: menos cópias
        val area = max(l.w * l.h, 0.04f) // fração da tela
        val budget = if (exporting) FILL_BUDGET_EXPORT else FILL_BUDGET_PREVIEW
        c = min(c, (budget / area).toInt())
        return c.coerceAtLeast(2)
    }

    /**
     * Devolve o desenho com desfoque (a última cópia, levando as anteriores em `pre`) ou null se a camada
     * não está se movendo o bastante. [build] cria o desenho da camada no estado atual com a opacidade
     * multiplicada por `mul` e, na última cópia, as anteriores.
     */
    fun sample(
        l: ShapeLayer,
        v: FloatArray,
        build: (mul: Float, pre: List<LayerSnap>?) -> LayerSnap
    ): LayerSnap? {
        val usePos = v[MotionBlurEffect.POSITION] > 0.5f
        val useScale = v[MotionBlurEffect.SCALE] > 0.5f
        val useAngle = v[MotionBlurEffect.ANGLE] > 0.5f
        if (!usePos && !useScale && !useAngle) return null
        val shutter = v[MotionBlurEffect.TUNING].coerceIn(0f, 10f) / 60f
        if (shutter <= 0.0001f) return null
        // nada pode se mexer: sem keyframes e sem efeito animado
        if (!l.hasKeys && !EffectRegistry.isAnimated(l.effects)) return null
        if (l.opacity <= 0.003f) return null

        val exporting = EffectRegistry.exporting.get() == true
        val wpx = max(EffectRegistry.compWidth, 1f)
        val hpx = wpx / max(EffectRegistry.aspect, 0.01f)
        val t0 = l.fxTime
        val s = scratch.get()!!
        s.save(l)

        /** Põe a camada no instante [tk], congelando o que não gera rastro. */
        fun setPose(tk: Float) {
            l.applyTime(tk)
            if (!usePos) { l.x = s.x; l.y = s.y; l.z = s.z }
            if (!useScale) { l.w = s.w; l.h = s.h }
            if (!useAngle) { l.rotation = s.rotation; l.rotX = s.rotX; l.rotY = s.rotY }
            l.fxTime = tk
        }

        /** cx, cy (px), largura, altura (px), giro (graus). */
        fun pose(tk: Float, out: FloatArray) {
            setPose(tk)
            EffectRegistry.offset(l.effects, tk, l.start, s.off)
            EffectRegistry.scaleOf(l.effects, tk, l.start, s.sc)
            val rot = EffectRegistry.rotationOf(l.effects, tk, l.start)
            out[0] = (l.x + l.w / 2f + s.off[0]) * wpx
            out[1] = (l.y + l.h / 2f + s.off[1]) * hpx
            out[2] = l.w * s.sc[0] * wpx
            out[3] = l.h * s.sc[1] * hpx
            out[4] = l.rotation + rot
        }

        try {
            val a = s.a
            val b = s.b
            pose(t0 - shutter / 2f, a)
            pose(t0 + shutter / 2f, b)
            val move = hypot(b[0] - a[0], b[1] - a[1])
            val grow = max(abs(b[2] - a[2]), abs(b[3] - a[3])) / 2f
            val spin = abs(b[4] - a[4]) * 0.01745f * 0.5f * max(max(a[2], b[2]), max(a[3], b[3]))
            val motion = max(move, max(grow, spin))
            if (motion < MIN_MOTION_PX) return null

            // uma cópia a cada ~4 px no preview e a cada ~2,5 px na exportação (mais suave)
            // aparelho fraco / engasgando: uma cópia a cada mais px (cada cópia é um desenho inteiro da camada)
            val pxPerSample = if (exporting) 2.5f else 4f + EffectRegistry.qualityLevel.coerceIn(0, 4)
            val n = min(cap(l, exporting), ceil(motion / pxPerSample).toInt() + 1).coerceAtLeast(2)
            val pre = ArrayList<LayerSnap>(n - 1)
            for (k in 0 until n - 1) {
                setPose(t0 - shutter / 2f + shutter * k / (n - 1))
                pre.add(build(1f / (k + 1), null))
            }
            setPose(t0 + shutter / 2f)
            return build(1f / n, pre)
        } finally {
            s.restore(l)
        }
    }
}
