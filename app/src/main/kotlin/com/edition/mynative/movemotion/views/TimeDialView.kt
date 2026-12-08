package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * Botão giratório (como um relógio) para acertar o tempo do trecho com precisão.
 * Cada [DEGREES_PER_STEP] graus de giro = 1 passo (o painel converte o passo em 0,1 s).
 * Girar para a direita aumenta o tempo; para a esquerda diminui. O texto no centro mostra [label].
 */
class TimeDialView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        const val DEGREES_PER_STEP = 20f
    }

    /** Começou a girar. */
    var onStart: (() -> Unit)? = null

    /** Passos desde o começo do giro (negativo = esquerda). */
    var onSteps: ((steps: Int) -> Unit)? = null

    /** Dedo levantado. */
    var onEnd: (() -> Unit)? = null

    /** Texto do centro (ex.: "1,20 s"). */
    var label: String = ""
        set(v) {
            field = v
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private var angle = 0f
    private var lastTouch = 0f
    private var total = 0f
    private var lastSteps = 0
    private var dragging = false

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = 0xFF3A3A3A.toInt()
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFF150C24.toInt()
    }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1.5f * density
        color = 0xFF8A8A8A.toInt()
    }
    private val hand = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 3f * density
        strokeCap = Paint.Cap.ROUND
        color = 0xFFFFFFFF.toInt()
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 11f * density
        color = 0xFFFFFFFF.toInt()
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(cx, cy) - 3f * density
        c.drawCircle(cx, cy, r, fill)
        c.drawCircle(cx, cy, r, ring)
        // marcas: uma por passo, girando junto com o botão
        val n = (360f / DEGREES_PER_STEP).toInt()
        for (i in 0 until n) {
            val a = Math.toRadians((i * DEGREES_PER_STEP + angle - 90f).toDouble())
            val long = i == 0
            val r0 = r - (if (long) 9f else 5f) * density
            c.drawLine(
                cx + cos(a).toFloat() * r0, cy + sin(a).toFloat() * r0,
                cx + cos(a).toFloat() * (r - 2f * density), cy + sin(a).toFloat() * (r - 2f * density),
                if (long) hand else tick
            )
        }
        // ponteiro fixo no topo (o que lê o valor)
        tick.color = 0xFFB07CFF.toInt()
        c.drawLine(cx, cy - r - 1f * density, cx, cy - r + 8f * density, tick)
        tick.color = 0xFF8A8A8A.toInt()
        c.drawText(label, cx, cy + text.textSize / 3f, text)
    }

    private fun touchAngle(x: Float, y: Float) =
        Math.toDegrees(atan2((y - height / 2f).toDouble(), (x - width / 2f).toDouble())).toFloat()

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                dragging = true
                lastTouch = touchAngle(e.x, e.y)
                total = 0f
                lastSteps = 0
                angle = 0f
                onStart?.invoke()
                return true
            }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                val a = touchAngle(e.x, e.y)
                var d = a - lastTouch
                if (d > 180f) d -= 360f
                if (d < -180f) d += 360f
                lastTouch = a
                total += d
                angle = total
                val steps = floor(total / DEGREES_PER_STEP + 0.5f).toInt()
                if (steps != lastSteps) {
                    lastSteps = steps
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onSteps?.invoke(steps)
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                angle = 0f
                invalidate()
                onEnd?.invoke()
                return true
            }
        }
        return super.onTouchEvent(e)
    }
}
