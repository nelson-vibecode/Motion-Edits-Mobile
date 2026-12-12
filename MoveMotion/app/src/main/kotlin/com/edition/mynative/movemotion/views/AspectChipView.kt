package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import androidx.core.content.ContextCompat

/**
 * Botão de proporção: caixa com cantos em "colchete" (ou borda verde quando selecionado).
 * Se [isCustom] for true, desenha o ícone de pincel (resolução manual).
 */
class AspectChipView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var label: String = ""
    var ratioW: Int = 1
    var ratioH: Int = 1
    var isCustom: Boolean = false

    private val dp = resources.displayMetrics.density
    private val unit = 36f * dp
    private val accent = ContextCompat.getColor(context, R.color.accent)
    private val fieldBg = ContextCompat.getColor(context, R.color.field_bg)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fieldBg }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * dp
        strokeCap = Paint.Cap.SQUARE
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, 12f, resources.displayMetrics
        )
        typeface = Typeface.DEFAULT
    }
    private val brush = ContextCompat.getDrawable(context, R.drawable.ic_brush)?.mutate()
    private val rect = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w: Float
        val h: Float
        if (ratioW >= ratioH) {
            h = unit
            w = unit * ratioW / ratioH
        } else {
            w = unit
            h = unit * ratioH / ratioW
        }
        setMeasuredDimension(w.toInt(), h.toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val inset = 1f * dp
        val r = 4f * dp
        val color = if (isSelected) accent else 0xFFFFFFFF.toInt()

        rect.set(inset, inset, w - inset, h - inset)
        canvas.drawRoundRect(rect, r, r, fill)

        stroke.color = color
        if (isSelected) {
            canvas.drawRoundRect(rect, r, r, stroke)
        } else {
            // quatro cantos em "colchete"
            val l = 7f * dp
            val x0 = rect.left; val y0 = rect.top
            val x1 = rect.right; val y1 = rect.bottom
            canvas.drawLine(x0, y0, x0 + l, y0, stroke); canvas.drawLine(x0, y0, x0, y0 + l, stroke)
            canvas.drawLine(x1, y0, x1 - l, y0, stroke); canvas.drawLine(x1, y0, x1, y0 + l, stroke)
            canvas.drawLine(x0, y1, x0 + l, y1, stroke); canvas.drawLine(x0, y1, x0, y1 - l, stroke)
            canvas.drawLine(x1, y1, x1 - l, y1, stroke); canvas.drawLine(x1, y1, x1, y1 - l, stroke)
        }

        if (isCustom) {
            brush?.let {
                val s = (18f * dp).toInt()
                val left = ((w - s) / 2f).toInt()
                val top = ((h - s) / 2f).toInt()
                it.setBounds(left, top, left + s, top + s)
                it.setTint(if (isSelected) accent else 0xFFB0B0B5.toInt())
                it.draw(canvas)
            }
        } else {
            text.color = color
            val y = h / 2f - (text.descent() + text.ascent()) / 2f
            canvas.drawText(label, w / 2f, y, text)
        }
    }
}
