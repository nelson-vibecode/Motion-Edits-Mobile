package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.exp

/**
 * Gráfico da curva do trecho entre dois keyframes: arrastar os dois pontos brancos muda a
 * Bézier. A linha tracejada e o ponto mostram onde a agulha está dentro do trecho.
 */
class CurveEditorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onChange: ((FloatArray) -> Unit)? = null
    var onEnd: (() -> Unit)? = null

    private var curve = FloatArray(8).also { it[2] = 1f; it[3] = 1f }

    /** 0..1 dentro do trecho; negativo esconde. */
    var progress = -1f
        set(value) {
            field = value
            invalidate()
        }

    fun setCurve(c: FloatArray) {
        curve = FloatArray(8)
        System.arraycopy(c, 0, curve, 0, minOf(c.size, 8))
        invalidate()
    }

    private val type get() = Curves.typeOf(curve)

    /** Ponto amarelo das curvas dinâmicas: arrastar muda os parâmetros (saltos, ondas, degraus...). */
    private fun handlePos(): Pair<Float, Float> {
        val a = curve[5]
        return when (type) {
            Curves.T_BOUNCE -> Pair(1f / a.coerceIn(1f, 12f), 0f)
            Curves.T_STEPS -> {
                val n = a.coerceIn(2f, 24f)
                Pair(1f / n, 1f / n)
            }
            Curves.T_WAVE -> Pair(0.5f / a.coerceIn(1f, 10f), 1f)
            Curves.T_SPRING -> {
                val n = a.coerceIn(1f, 10f)
                val k = curve[6].coerceIn(0.5f, 10f)
                Pair(0.5f / n, 1f + exp(-k * 0.5f / n))
            }
            else -> Pair(0.5f, 0.5f + a.coerceIn(0f, 0.5f)) // ruído
        }
    }

    /** Arraste livre, sem ímã: o ponto segue o dedo e os parâmetros mudam de forma contínua. */
    private fun dragDynamic(x: Float, y: Float) {
        val fx = x.coerceAtLeast(0.01f)
        when (type) {
            Curves.T_BOUNCE -> curve[5] = (1f / fx).coerceIn(1f, 12f)
            Curves.T_STEPS -> curve[5] = (1f / fx).coerceIn(2f, 24f)
            Curves.T_WAVE -> curve[5] = (0.5f / fx).coerceIn(1f, 10f)
            Curves.T_SPRING -> {
                val n = (0.5f / fx).coerceIn(1f, 10f)
                val peak = (y - 1f).coerceIn(0.02f, 0.95f)
                curve[5] = n
                curve[6] = (-ln(peak) * 2f * n).coerceIn(0.5f, 10f)
            }
            else -> {
                curve[5] = abs(y - 0.5f).coerceIn(0f, 0.5f)
                curve[6] = (3f + (0.95f - x.coerceIn(0.05f, 0.95f)) / 0.9f * 45f).coerceIn(3f, 48f)
            }
        }
    }

    private val density = resources.displayMetrics.density
    private val accent = 0xFFD63FF0.toInt()
    private val grid = Paint().apply {
        color = 0xFF1C1233.toInt()
        strokeWidth = 1f
    }
    private val dashed = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF777777.toInt()
        strokeWidth = 1.2f * density
        pathEffect = DashPathEffect(floatArrayOf(6f * density, 5f * density), 0f)
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = accent
        strokeWidth = 3.5f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val handleLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = accent
        strokeWidth = 2f * density
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()

    private var gl = 0f
    private var gt = 0f
    private var gr = 0f
    private var gb = 0f
    private var active = -1

    /** true enquanto um dos pontos está sendo arrastado. */
    val isDragging: Boolean get() = active >= 0

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        gl = 22f * density
        gr = w - 22f * density
        gt = 8f * density
        gb = h - 8f * density
    }

    private fun px(x: Float) = gl + x * (gr - gl)
    private fun py(y: Float) = gb - (y - Curves.Y_MIN) / (Curves.Y_MAX - Curves.Y_MIN) * (gb - gt)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(0xFF09050F.toInt())
        if (gr <= gl) return

        // grade leve
        for (i in 0..10) {
            val x = px(i / 10f)
            canvas.drawLine(x, gt, x, gb, grid)
        }
        for (i in 0..8) {
            val y = gt + (gb - gt) * i / 8f
            canvas.drawLine(gl, y, gr, y, grid)
        }
        // níveis 0 e 1 (início e fim do valor)
        canvas.drawLine(gl, py(0f), gr, py(0f), dashed)
        canvas.drawLine(gl, py(1f), gr, py(1f), dashed)

        // curva
        path.reset()
        if (type == Curves.T_BEZIER) {
            val steps = 64
            for (i in 0..steps) {
                val s = i / steps.toFloat()
                val x = Curves.bez(curve[0], curve[2], s)
                val y = Curves.bez(curve[1], curve[3], s)
                if (i == 0) path.moveTo(px(x), py(y)) else path.lineTo(px(x), py(y))
            }
        } else {
            val steps = 400
            for (i in 0..steps) {
                val s = i / steps.toFloat()
                val y = Curves.eval(curve, s).coerceIn(Curves.Y_MIN, Curves.Y_MAX)
                if (i == 0) path.moveTo(px(s), py(y)) else path.lineTo(px(s), py(y))
            }
        }
        canvas.drawPath(path, line)

        dot.color = accent
        canvas.drawCircle(px(0f), py(0f), 5f * density, dot)
        canvas.drawCircle(px(1f), py(1f), 5f * density, dot)
        if (type == Curves.T_BEZIER) {
            // alças
            canvas.drawLine(px(0f), py(0f), px(curve[0]), py(curve[1]), handleLine)
            canvas.drawLine(px(1f), py(1f), px(curve[2]), py(curve[3]), handleLine)
        }

        // posição da agulha dentro do trecho
        if (progress >= 0f) {
            val u = progress.coerceIn(0f, 1f)
            val x = px(u)
            canvas.drawLine(x, gt, x, gb, dashed)
            dot.color = 0xFFFFFFFF.toInt()
            canvas.drawCircle(x, py(Curves.eval(curve, u)), 6f * density, dot)
        }

        if (type == Curves.T_BEZIER) {
            dot.color = 0xFFFFFFFF.toInt()
            canvas.drawCircle(px(curve[0]), py(curve[1]), 11f * density, dot)
            canvas.drawCircle(px(curve[2]), py(curve[3]), 11f * density, dot)
        } else {
            val h = handlePos()
            dot.color = 0xFFFFD24D.toInt()
            canvas.drawCircle(px(h.first), py(h.second.coerceIn(Curves.Y_MIN, Curves.Y_MAX)), 12f * density, dot)
        }
    }

    private fun pick(x: Float, y: Float): Int {
        if (type != Curves.T_BEZIER) {
            val h = handlePos()
            val d = hypot(x - px(h.first), y - py(h.second.coerceIn(Curves.Y_MIN, Curves.Y_MAX)))
            return if (d <= 44f * density) 0 else -1
        }
        val d0 = hypot(x - px(curve[0]), y - py(curve[1]))
        val d1 = hypot(x - px(curve[2]), y - py(curve[3]))
        val slop = 40f * density
        return when {
            d0 > slop && d1 > slop -> -1
            d0 <= d1 -> 0
            else -> 1
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                active = pick(e.x, e.y)
                if (active >= 0) parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (active < 0 || gr <= gl) return true
                val x = ((e.x - gl) / (gr - gl)).coerceIn(0f, 1f)
                val y = (Curves.Y_MIN + (gb - e.y) / (gb - gt) * (Curves.Y_MAX - Curves.Y_MIN))
                    .coerceIn(Curves.Y_MIN, Curves.Y_MAX)
                if (type != Curves.T_BEZIER) {
                    dragDynamic(x, y)
                } else if (active == 0) {
                    curve[0] = x
                    curve[1] = y
                } else {
                    curve[2] = x
                    curve[3] = y
                }
                invalidate()
                onChange?.invoke(curve.copyOf())
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (active >= 0) onEnd?.invoke()
                active = -1
                return true
            }
        }
        return super.onTouchEvent(e)
    }
}
