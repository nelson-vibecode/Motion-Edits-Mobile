package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * Janelinha de controle do Pivot Tail: mostra a caixa da camada em miniatura com os pontos INÍCIO (verde)
 * e FIM (verde escuro). Arrastar dentro dela move o ponto escolhido ([active]); quem escolhe é o botão ao lado.
 * A janela enxerga um pouco além da caixa (de -0.25 a 1.25) para os pontos poderem sair da camada.
 */
class PivotPadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /** Novo valor (frações da caixa) do ponto [which] (0 = início, 1 = fim) durante o arrasto. */
    var onMove: ((which: Int, fx: Float, fy: Float) -> Unit)? = null

    /** Dedo levantado depois de arrastar. */
    var onEnd: (() -> Unit)? = null

    /** Ponto que o arrasto move: 0 = início, 1 = fim. */
    var active = 0
        set(value) {
            field = value
            invalidate()
        }

    private var aspect = 1f
    private var sx = 0f
    private var sy = 0.5f
    private var ex = 1f
    private var ey = 0.5f

    /** Atualiza o desenho: largura/altura da camada (px) e os dois pontos. */
    fun setState(bw: Float, bh: Float, startX: Float, startY: Float, endX: Float, endY: Float) {
        aspect = (bw / max(bh, 1f)).coerceIn(0.1f, 10f)
        sx = startX; sy = startY; ex = endX; ey = endY
        invalidate()
    }

    private val density = resources.displayMetrics.density
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0D0818.toInt() }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF5A4A80.toInt()
        strokeWidth = 1f * density
    }
    private val box = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFFE0E0E0.toInt()
        strokeWidth = 1.5f * density
    }
    private val boxFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x22FFFFFF }
    private val link = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF1DE9A0.toInt()
        strokeWidth = 1.5f * density
    }
    private val dotStart = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1DE9A0.toInt() }
    private val dotEnd = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0B6B4A.toInt() }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFFFFFFFF.toInt()
        strokeWidth = 2f * density
    }
    private val rect = RectF()

    // caixa da camada dentro da janela
    private var lx = 0f
    private var ly = 0f
    private var lw = 1f
    private var lh = 1f

    private fun layout() {
        val ext = 1.5f // de -0.25 a 1.25
        val m = 4f * density
        val aw = width - 2 * m
        val ah = height - 2 * m
        lh = min(ah / ext, aw / (ext * aspect))
        lw = lh * aspect
        lx = (width - lw) / 2f
        ly = (height - lh) / 2f
    }

    private fun px(f: Float) = lx + f * lw
    private fun py(f: Float) = ly + f * lh

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        layout()
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(rect, 8f * density, 8f * density, bg)
        canvas.drawRoundRect(rect, 8f * density, 8f * density, edge)
        rect.set(lx, ly, lx + lw, ly + lh)
        canvas.drawRect(rect, boxFill)
        canvas.drawRect(rect, box)
        canvas.drawLine(px(sx), py(sy), px(ex), py(ey), link)
        val r = 5f * density
        canvas.drawCircle(px(ex), py(ey), r, dotEnd)
        canvas.drawCircle(px(sx), py(sy), r, dotStart)
        // anel branco no ponto que o dedo vai mover
        if (active == 0) canvas.drawCircle(px(sx), py(sy), r + 3f * density, ring)
        else canvas.drawCircle(px(ex), py(ey), r + 3f * density, ring)
    }

    private var lastX = 0f
    private var lastY = 0f

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                lastX = e.x
                lastY = e.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                layout()
                if (lw <= 0f || lh <= 0f) return true
                // arrasto relativo: o ponto anda junto com o dedo, sem pular para onde tocou
                val dx = (e.x - lastX) / lw
                val dy = (e.y - lastY) / lh
                lastX = e.x
                lastY = e.y
                val cx = if (active == 0) sx else ex
                val cy = if (active == 0) sy else ey
                val nx = (cx + dx).coerceIn(-0.25f, 1.25f)
                val ny = (cy + dy).coerceIn(-0.25f, 1.25f)
                if (active == 0) { sx = nx; sy = ny } else { ex = nx; ey = ny }
                invalidate()
                onMove?.invoke(active, nx, ny)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                onEnd?.invoke()
                return true
            }
        }
        return super.onTouchEvent(e)
    }
}
