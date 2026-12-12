package com.edition.mynative.movemotion

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Cartão de um efeito: ícone neon desenhado em código + nome. O ícone do "Deslocamento aleatório" mostra
 * a camada com duas cópias fantasma que saltam para posições sorteadas, como o próprio efeito faz.
 * Encolhe um pouco ao ser pressionado. A animação só roda enquanto o cartão está na tela.
 */
class EffectItemView(context: Context, val item: EffectItem) : View(context) {

    private val d = resources.displayMetrics.density
    private val round = 16f * d
    private val bounds = RectF()
    private val rect = RectF()

    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * d
        color = 0x55C25BFF
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textSize = 13f * d
    }
    private var titleLayout: StaticLayout? = null

    // geometria do ícone (calculada em onSizeChanged)
    private var cx = 0f
    private var cy = 0f
    private var sq = 0f
    private var frontShader: Shader? = null

    // posições sorteadas das duas cópias fantasma (dx, dy de cada uma, em múltiplos do lado do quadrado)
    private val rnd = Random(item.id.hashCode())
    private var from = FloatArray(4)
    private var to = FloatArray(4) { rndOff() }
    private var t = 1f

    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1100
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            t = it.animatedValue as Float
            invalidate()
        }
        addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationRepeat(animation: Animator) {
                from = to
                to = FloatArray(4) { rndOff() }
            }
        })
    }

    private fun rndOff(): Float = (if (rnd.nextBoolean()) 1f else -1f) * (0.14f + rnd.nextFloat() * 0.26f)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!anim.isStarted) anim.start()
    }

    override fun onDetachedFromWindow() {
        anim.cancel()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val wf = w.toFloat()
        val hf = h.toFloat()
        bounds.set(d, d, wf - d, hf - d)
        bg.shader = LinearGradient(0f, 0f, 0f, hf, 0xFF24133F.toInt(), 0xFF120A26.toInt(), Shader.TileMode.CLAMP)

        val pad = 10f * d
        @Suppress("DEPRECATION")
        titleLayout = StaticLayout(
            item.title, label, (wf - 2 * pad).toInt().coerceAtLeast(1),
            Layout.Alignment.ALIGN_CENTER, 1f, 0f, false
        )
        val titleH = titleLayout?.height?.toFloat() ?: 0f

        // o ícone ocupa a parte de cima, acima do nome
        val iconTop = 10f * d
        val iconH = (hf - titleH - 10f * d - 8f * d - iconTop).coerceAtLeast(20f * d)
        cx = wf / 2f
        cy = iconTop + iconH / 2f
        sq = min(wf * 0.30f, iconH * 0.56f)
        frontShader = LinearGradient(
            cx - sq / 2f, cy - sq / 2f, cx + sq / 2f, cy + sq / 2f,
            0xFFC25BFF.toInt(), 0xFF3CE0FF.toInt(), Shader.TileMode.CLAMP
        )
    }

    /** Traço com brilho neon: três passadas, da mais larga e fraca até a fina e forte. */
    private fun glowStroke(c: Canvas, r: RectF, radius: Float, color: Int, alpha: Float) {
        val passes = arrayOf(floatArrayOf(7f, 0.10f), floatArrayOf(4f, 0.22f), floatArrayOf(1.8f, 1f))
        for (p in passes) {
            line.strokeWidth = p[0] * d
            line.color = (color and 0xFFFFFF) or ((255 * p[1] * alpha).toInt().coerceIn(0, 255) shl 24)
            c.drawRoundRect(r, radius, radius, line)
        }
    }

    override fun onDraw(c: Canvas) {
        c.drawRoundRect(bounds, round, round, bg)
        c.drawRoundRect(bounds, round, round, edge)

        if (item.icon == EffectIconKind.RANDOM_OFFSET) drawRandomOffset(c)
        if (item.icon == EffectIconKind.SCALE_ASSIST) drawScaleAssist(c)
        if (item.icon == EffectIconKind.RASTER_TRANSFORM) drawRasterTransform(c)
        if (item.icon == EffectIconKind.OSCILLATE) drawOscillate(c)
        if (item.icon == EffectIconKind.MOTION_BLUR) drawMotionBlur(c)

        titleLayout?.let { tl ->
            c.save()
            c.translate(10f * d, height - 10f * d - tl.height)
            tl.draw(c)
            c.restore()
        }
    }

    /** Ícone do Desfoque de movimento: um quadrado correndo da esquerda para a direita, com rastro que some. */
    private fun drawMotionBlur(c: Canvas) {
        val k = (t % 1f)
        val x = cx + (k - 0.5f) * sq * 0.9f
        val r = sq * 0.22f
        for (i in 5 downTo 1) {
            val gx = x - i * sq * 0.14f
            rect.set(gx - sq / 2f, cy - sq / 2f, gx + sq / 2f, cy + sq / 2f)
            glowStroke(c, rect, r, 0xFF3CE0FF.toInt(), 0.5f * (1f - i / 6f))
        }
        rect.set(x - sq / 2f, cy - sq / 2f, x + sq / 2f, cy + sq / 2f)
        fill.shader = frontShader
        c.drawRoundRect(rect, r, r, fill)
        fill.shader = null
        line.strokeWidth = 1.4f * d
        line.color = 0xAAFFFFFF.toInt()
        c.drawRoundRect(rect, r, r, line)
    }

    /** Ícone de Oscilar: o quadrado vai e volta, deixando rastros pontilhados dos dois lados. */
    private fun drawOscillate(c: Canvas) {
        val x = sin(t * 6.283f) * sq * 0.42f
        val r = sq * 0.22f
        line.pathEffect = DashPathEffect(floatArrayOf(3f * d, 4f * d), 0f)
        line.strokeWidth = 1f * d
        line.color = 0x66FFFFFF
        c.drawLine(cx - sq * 0.55f, cy + sq * 0.62f, cx + sq * 0.55f, cy + sq * 0.62f, line)
        line.pathEffect = null
        for (k in 0..1) {
            val gx = cx + (if (k == 0) -1f else 1f) * sq * 0.42f
            rect.set(gx - sq / 2f, cy - sq / 2f, gx + sq / 2f, cy + sq / 2f)
            glowStroke(c, rect, r, if (k == 0) 0xFF3CE0FF.toInt() else 0xFFFF5BBE.toInt(), 0.35f)
        }
        rect.set(cx + x - sq / 2f, cy - sq / 2f, cx + x + sq / 2f, cy + sq / 2f)
        fill.shader = frontShader
        c.drawRoundRect(rect, r, r, fill)
        fill.shader = null
        line.strokeWidth = 1.4f * d
        line.color = 0xAAFFFFFF.toInt()
        c.drawRoundRect(rect, r, r, line)
    }

    /** Ícone da Transformação Raster: o quadrado gira e passeia, deixando o contorno pontilhado do lugar original. */
    private fun drawRasterTransform(c: Canvas) {
        val k = 0.5f + 0.5f * sin(t * 6.283f)
        val r = sq * 0.22f
        line.pathEffect = DashPathEffect(floatArrayOf(3f * d, 4f * d), 0f)
        line.strokeWidth = 1f * d
        line.color = 0x88FFFFFF.toInt()
        rect.set(cx - sq / 2f, cy - sq / 2f, cx + sq / 2f, cy + sq / 2f)
        c.drawRoundRect(rect, r, r, line)
        line.pathEffect = null
        c.save()
        c.translate(sq * 0.18f * k, -sq * 0.10f * k)
        c.rotate(35f * k, cx, cy)
        rect.set(cx - sq / 2f, cy - sq / 2f, cx + sq / 2f, cy + sq / 2f)
        glowStroke(c, rect, r, 0xFFFF5BBE.toInt(), 0.9f)
        fill.shader = frontShader
        c.drawRoundRect(rect, r, r, fill)
        fill.shader = null
        line.strokeWidth = 1.4f * d
        line.color = 0xAAFFFFFF.toInt()
        c.drawRoundRect(rect, r, r, line)
        c.restore()
    }

    /** Ícone da Assistência de Escala: o quadrado pulsa e um contorno pontilhado mostra o tamanho original. */
    private fun drawScaleAssist(c: Canvas) {
        val k = 0.5f + 0.5f * sin(t * 6.283f)
        val s = sq * (0.8f + 0.55f * k)
        val r = sq * 0.22f
        line.pathEffect = DashPathEffect(floatArrayOf(3f * d, 4f * d), 0f)
        line.strokeWidth = 1f * d
        line.color = 0x88FFFFFF.toInt()
        rect.set(cx - sq / 2f, cy - sq / 2f, cx + sq / 2f, cy + sq / 2f)
        c.drawRoundRect(rect, r, r, line)
        line.pathEffect = null
        rect.set(cx - s / 2f, cy - s / 2f, cx + s / 2f, cy + s / 2f)
        glowStroke(c, rect, r, 0xFF3CE0FF.toInt(), 0.9f)
        fill.shader = frontShader
        c.drawRoundRect(rect, r, r, fill)
        fill.shader = null
        line.strokeWidth = 1.4f * d
        line.color = 0xAAFFFFFF.toInt()
        c.drawRoundRect(rect, r, r, line)
    }

    private fun drawRandomOffset(c: Canvas) {
        // o salto é rápido no começo do ciclo e depois a cópia fica parada, esperando o próximo sorteio
        val k = (t / 0.30f).coerceIn(0f, 1f)
        val e = 1f - (1f - k) * (1f - k) * (1f - k)
        fun pos(i: Int) = from[i] + (to[i] - from[i]) * e

        val r = sq * 0.22f
        val g1x = cx + pos(0) * sq
        val g1y = cy + pos(1) * sq
        val g2x = cx + pos(2) * sq
        val g2y = cy + pos(3) * sq

        // rastros pontilhados da camada até as cópias
        line.pathEffect = DashPathEffect(floatArrayOf(3f * d, 4f * d), 0f)
        line.strokeWidth = 1f * d
        line.color = 0x66FFFFFF
        c.drawLine(cx, cy, g1x, g1y, line)
        c.drawLine(cx, cy, g2x, g2y, line)
        line.pathEffect = null

        // cópias fantasma (ciano e rosa)
        rect.set(g1x - sq / 2f, g1y - sq / 2f, g1x + sq / 2f, g1y + sq / 2f)
        glowStroke(c, rect, r, 0xFF3CE0FF.toInt(), 0.9f)
        rect.set(g2x - sq / 2f, g2y - sq / 2f, g2x + sq / 2f, g2y + sq / 2f)
        glowStroke(c, rect, r, 0xFFFF5BBE.toInt(), 0.9f)

        // a camada: quadrado cheio com degradê roxo-ciano e brilho no contorno
        rect.set(cx - sq / 2f, cy - sq / 2f, cx + sq / 2f, cy + sq / 2f)
        fill.shader = frontShader
        c.drawRoundRect(rect, r, r, fill)
        fill.shader = null
        line.strokeWidth = 1.4f * d
        line.color = 0xAAFFFFFF.toInt()
        c.drawRoundRect(rect, r, r, line)

        // faíscas em volta, piscando em fases diferentes
        fill.style = Paint.Style.FILL
        for (i in 0 until 6) {
            val ang = i * 1.047f + 0.5f
            val dist = sq * (0.95f + 0.18f * (i % 3))
            val twinkle = 0.35f + 0.65f * (0.5f + 0.5f * sin((t * 6.283f) + i * 1.7f))
            fill.color = (if (i % 2 == 0) 0xFF3CE0FF.toInt() else 0xFFFF5BBE.toInt()) and 0xFFFFFF or
                ((255 * twinkle).toInt().coerceIn(0, 255) shl 24)
            c.drawCircle(cx + cos(ang) * dist, cy + sin(ang) * dist * 0.8f, (1.2f + (i % 2) * 0.8f) * d, fill)
        }
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isClickable) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).start()
            MotionEvent.ACTION_UP -> {
                animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                if (e.x in 0f..width.toFloat() && e.y in 0f..height.toFloat()) performClick()
            }
            MotionEvent.ACTION_CANCEL -> animate().scaleX(1f).scaleY(1f).setDuration(120).start()
        }
        return true
    }
}
