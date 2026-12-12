package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/** Miniatura de uma curva pronta; a selecionada fica com borda verde. */
class CurveThumbView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var curve: FloatArray = Curves.LINEAR
        set(value) {
            field = value
            invalidate()
        }

    var selectedThumb = false
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val box = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val m = 5f * density
        val l = m
        val r = width - m
        val t = m
        val b = height - m
        val color = if (selectedThumb) 0xFFD63FF0.toInt() else 0xFFE0E0E0.toInt()
        box.color = if (selectedThumb) color else 0xFF555555.toInt()
        rect.set(l, t, r, b)
        canvas.drawRoundRect(rect, 6f * density, 6f * density, box)

        line.color = color
        path.reset()
        val inset = 7f * density
        val gl = l + inset
        val gr = r - inset
        val gt = t + inset
        val gb = b - inset
        val steps = 70
        for (i in 0..steps) {
            val s = i / steps.toFloat()
            val x = s
            // y limitado à caixa para não vazar da miniatura (curvas elásticas)
            val y = Curves.eval(curve, s).coerceIn(-0.25f, 1.25f)
            val px = gl + x * (gr - gl)
            val py = gb - (y + 0.25f) / 1.5f * (gb - gt)
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        canvas.drawPath(path, line)
    }
}
