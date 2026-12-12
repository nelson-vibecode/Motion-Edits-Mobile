package com.edition.mynative.movemotion

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs

/**
 * Pré-visualização da tela do projeto: um retângulo com a proporção escolhida, preenchido com a cor
 * de fundo, que muda de forma com uma animação curta e mostra o tamanho em pixels no centro.
 */
class CanvasPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density

    private var aspect = 1f // largura / altura que está sendo desenhada agora
    private var targetAspect = 1f
    private var fill = Color.BLACK
    private var caption = ""
    private var animator: ValueAnimator? = null

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f * density
        color = 0x33D63FF0
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        color = 0xFFD63FF0.toInt()
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val rect = RectF()

    /** Define o tamanho (px) e a cor de fundo; a proporção anima até o novo valor. */
    fun setCanvas(w: Int, h: Int, color: Int) {
        val a = w.toFloat() / h.coerceAtLeast(1)
        caption = "$w × $h"
        fill = color
        if (abs(a - targetAspect) > 0.001f) {
            targetAspect = a
            animator?.cancel()
            animator = ValueAnimator.ofFloat(aspect, a).apply {
                duration = 180
                addUpdateListener {
                    aspect = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pad = 14f * density
        val availW = width - 2 * pad
        val availH = height - 2 * pad
        if (availW <= 0f || availH <= 0f || aspect <= 0f) return

        var w = availW
        var h = w / aspect
        if (h > availH) {
            h = availH
            w = h * aspect
        }
        val left = (width - w) / 2f
        val top = (height - h) / 2f
        rect.set(left, top, left + w, top + h)
        val radius = 10f * density

        fillPaint.color = fill
        canvas.drawRoundRect(rect, radius, radius, glowPaint)
        canvas.drawRoundRect(rect, radius, radius, fillPaint)
        canvas.drawRoundRect(rect, radius, radius, strokePaint)

        // texto com contraste e que sempre cabe dentro do retângulo
        val lum = (0.299f * Color.red(fill) + 0.587f * Color.green(fill) + 0.114f * Color.blue(fill)) / 255f
        textPaint.color = if (lum > 0.55f) 0xFF151515.toInt() else Color.WHITE
        textPaint.textSize = 12f * density
        val maxW = w - 10f * density
        val tw = textPaint.measureText(caption)
        if (tw > maxW && maxW > 0f) textPaint.textSize *= maxW / tw
        canvas.drawText(caption, width / 2f, height / 2f + textPaint.textSize / 3f, textPaint)
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}
