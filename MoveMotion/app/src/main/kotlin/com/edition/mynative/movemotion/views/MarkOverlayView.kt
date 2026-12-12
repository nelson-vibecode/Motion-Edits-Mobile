package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View

/**
 * Desenha as marcações por cima da timeline: linha vertical colorida e uma bandeira com o nome no
 * topo. Não recebe toques (passam para a régua / clipes). Posição vem da régua (agulha no centro).
 */
class MarkOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var ruler: TimelineRulerView? = null
    var marks: List<Mark> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    private val d = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1.5f * d }
    private val flag = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF111111.toInt()
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10f, resources.displayMetrics)
        isFakeBoldText = true
    }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val r = ruler ?: return
        val pps = r.pixelsPerSecond
        val cx = width / 2f
        val h = height.toFloat()
        val flagTop = 2f * d
        val flagH = 16f * d
        for ((i, m) in marks.withIndex()) {
            val x = cx + (m.t - r.time) * pps
            val label = "Mark ${i + 1}"
            val fw = text.measureText(label) + 10f * d
            if (x > width + 2f * d || x + fw < 0f) continue
            line.color = (m.color and 0x00FFFFFF) or (0xB0 shl 24)
            canvas.drawLine(x, flagTop, x, h, line)
            flag.color = m.color
            rect.set(x, flagTop, x + fw, flagTop + flagH)
            canvas.drawRoundRect(rect, 3f * d, 3f * d, flag)
            canvas.drawText(label, x + 5f * d, flagTop + flagH - 4.5f * d, text)
        }
    }
}
