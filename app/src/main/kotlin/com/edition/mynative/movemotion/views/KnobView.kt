package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Botão giratório (knob): gire com o dedo em volta do centro, como um botão de mesa de som, e o valor muda
 * dentro de [min]..[max]. O arco de 270° mostra quanto já foi girado; o valor aparece no centro e o nome embaixo.
 * Diferente do relógio de passos: aqui o giro tem começo e fim e o valor é contínuo.
 */
class KnobView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        private const val START = 135f   // canto de baixo à esquerda
        private const val SWEEP = 270f
    }

    var min = 0f
    var max = 1f

    /** Nome embaixo do botão. */
    var title: String = ""
        set(v) {
            field = v
            invalidate()
        }

    /** Como o valor aparece no centro. */
    var format: (Float) -> String = { String.format("%.0f%%", it * 100f) }

    /** O valor mudou girando (não é chamado quando o painel só atualiza o botão). */
    var onChange: ((Float) -> Unit)? = null

    /** Dedo levantado. */
    var onEnd: (() -> Unit)? = null

    var value = 0f
        private set

    /** Muda o valor sem avisar [onChange] (o painel sincroniza o botão com a curva). */
    fun setValueSilently(v: Float) {
        value = v.coerceIn(min, max)
        invalidate()
    }

    private val density = resources.displayMetrics.density
    private var dragging = false
    private var lastTouch = 0f
    private var lastTick = -1

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f * density
        strokeCap = Paint.Cap.ROUND
        color = 0xFF2E2440.toInt()
    }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f * density
        strokeCap = Paint.Cap.ROUND
        color = 0xFFD63FF0.toInt()
    }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFF150C24.toInt()
    }
    private val hand = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        strokeCap = Paint.Cap.ROUND
        color = 0xFFFFFFFF.toInt()
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 11f * density
        color = 0xFFFFFFFF.toInt()
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 10f * density
        color = 0xFFB9B0C9.toInt()
    }
    private val oval = RectF()

    private fun frac() = if (max > min) ((value - min) / (max - min)).coerceIn(0f, 1f) else 0f

    override fun onDraw(c: Canvas) {
        val labelH = 14f * density
        val cx = width / 2f
        val size = min(width.toFloat(), height - labelH)
        val cy = size / 2f
        val r = size / 2f - 5f * density
        oval.set(cx - r, cy - r, cx + r, cy + r)
        c.drawArc(oval, START, SWEEP, false, track)
        c.drawArc(oval, START, SWEEP * frac(), false, arc)
        c.drawCircle(cx, cy, r - 7f * density, body)
        // ponteiro
        val a = Math.toRadians((START + SWEEP * frac()).toDouble())
        val r0 = r - 7f * density
        c.drawLine(
            cx + cos(a).toFloat() * r0 * 0.55f, cy + sin(a).toFloat() * r0 * 0.55f,
            cx + cos(a).toFloat() * r0 * 0.92f, cy + sin(a).toFloat() * r0 * 0.92f, hand
        )
        c.drawText(format(value), cx, cy + valuePaint.textSize / 3f + 5f * density, valuePaint)
        c.drawText(title, cx, height - 3f * density, titlePaint)
    }

    private fun touchAngle(x: Float, y: Float): Float {
        val labelH = 14f * density
        val cy = min(width.toFloat(), height - labelH) / 2f
        return Math.toDegrees(atan2((y - cy).toDouble(), (x - width / 2f).toDouble())).toFloat()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                dragging = true
                lastTouch = touchAngle(e.x, e.y)
                lastTick = (frac() * 20f).toInt()
                return true
            }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                val a = touchAngle(e.x, e.y)
                var d = a - lastTouch
                if (d > 180f) d -= 360f
                if (d < -180f) d += 360f
                lastTouch = a
                val f = (frac() + d / SWEEP).coerceIn(0f, 1f)
                val nv = min + f * (max - min)
                if (nv != value) {
                    value = nv
                    val tk = (f * 20f).toInt()
                    if (tk != lastTick) {
                        lastTick = tk
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    invalidate()
                    onChange?.invoke(value)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                onEnd?.invoke()
                return true
            }
        }
        return super.onTouchEvent(e)
    }
}
