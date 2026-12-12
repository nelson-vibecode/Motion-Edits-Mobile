package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/** Régua de deslizar de uma linha do painel Editar forma: arrastar na horizontal muda o valor. */
class RulerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /** Dedo andou [Float] px na horizontal. */
    var onDrag: ((Float) -> Unit)? = null
    var onStart: (() -> Unit)? = null
    var onEnd: (() -> Unit)? = null

    var highlighted = false
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val tick = Paint().apply { strokeWidth = 1.5f * density }
    private val center = Paint().apply {
        color = 0xFFF08CFF.toInt()
        strokeWidth = 2.5f * density
    }
    private var phase = 0f
    private var lastX = 0f
    private var moved = false

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val gap = 12f * density
        val cx = width / 2f
        val half = (width / 2f).coerceAtLeast(1f)
        val top = height * 0.12f
        val bottom = height * 0.88f
        var x = ((phase % gap) + gap) % gap
        while (x < width) {
            val fade = (1f - abs(x - cx) / half).coerceIn(0.08f, 1f)
            tick.color = ((fade * (if (highlighted) 255 else 180)).toInt() shl 24) or 0xE0E0E0
            canvas.drawLine(x, top, x, bottom, tick)
            x += gap
        }
        canvas.drawLine(cx, 0f, cx, height.toFloat(), center)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x
                moved = false
                parent?.requestDisallowInterceptTouchEvent(true)
                onStart?.invoke()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - lastX
                lastX = e.x
                if (dx != 0f) {
                    moved = true
                    phase += dx
                    invalidate()
                    onDrag?.invoke(dx)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (moved) onEnd?.invoke()
                return true
            }
        }
        return super.onTouchEvent(e)
    }
}
