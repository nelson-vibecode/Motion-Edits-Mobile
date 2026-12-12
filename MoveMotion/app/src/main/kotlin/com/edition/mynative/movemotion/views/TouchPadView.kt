package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/**
 * Pad de toque do painel de transformação: mostra a dica no centro e quatro cantos,
 * e entrega o quanto o dedo andou (em pixels de tela) a cada movimento.
 */
class TouchPadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var hint: String = ""
        set(value) {
            field = value
            layout = null
            invalidate()
        }

    /** Cor dos cantos (o modo Z do mover usa azul). */
    var tint: Int = 0xFFB5B5B5.toInt()
        set(value) {
            field = value
            corner.color = value
            invalidate()
        }

    /** Dedo andou (dx, dy) desde o último evento. */
    var onDelta: ((Float, Float) -> Unit)? = null

    /** Dedo levantado depois de arrastar. */
    var onEnd: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val corner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFFB5B5B5.toInt()
        strokeWidth = 2.5f * density
        strokeCap = Paint.Cap.SQUARE
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF8A8A8A.toInt()
        textSize = android.util.TypedValue.applyDimension(
            android.util.TypedValue.COMPLEX_UNIT_SP, 15f, resources.displayMetrics
        )
    }
    private var layout: StaticLayout? = null
    private var lastX = 0f
    private var lastY = 0f
    private var dragged = false

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val m = 4f * density
        val len = 14f * density
        val w = width.toFloat()
        val h = height.toFloat()
        // cantos: cada um é um "L"
        canvas.drawLine(m, m, m + len, m, corner)
        canvas.drawLine(m, m, m, m + len, corner)
        canvas.drawLine(w - m, m, w - m - len, m, corner)
        canvas.drawLine(w - m, m, w - m, m + len, corner)
        canvas.drawLine(m, h - m, m + len, h - m, corner)
        canvas.drawLine(m, h - m, m, h - m - len, corner)
        canvas.drawLine(w - m, h - m, w - m - len, h - m, corner)
        canvas.drawLine(w - m, h - m, w - m, h - m - len, corner)

        if (hint.isEmpty()) return
        val avail = (w - 48f * density).toInt()
        if (avail <= 0) return
        var l = layout
        if (l == null || l.width != avail) {
            @Suppress("DEPRECATION")
            l = StaticLayout(hint, textPaint, avail, Layout.Alignment.ALIGN_CENTER, 1f, 0f, false)
            layout = l
        }
        val save = canvas.save()
        canvas.translate((w - avail) / 2f, (h - l.height) / 2f)
        l.draw(canvas)
        canvas.restoreToCount(save)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x
                lastY = e.y
                dragged = false
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - lastX
                val dy = e.y - lastY
                lastX = e.x
                lastY = e.y
                if (dx != 0f || dy != 0f) {
                    dragged = true
                    onDelta?.invoke(dx, dy)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (dragged) onEnd?.invoke()
                dragged = false
                return true
            }
        }
        return super.onTouchEvent(e)
    }
}
