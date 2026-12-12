package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/** Ícone de uma forma para a grade do painel. */
class ShapeIconView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var shape: ShapeType = ShapeType.CIRCLE
        set(value) {
            field = value
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFBDBDBD.toInt() }
    private val rect = RectF()

    init {
        isClickable = true
        isFocusable = true
        val ta = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        background = ta.getDrawable(0)
        ta.recycle()
    }

    override fun onDraw(canvas: Canvas) {
        val side = minOf(width, height) * 0.72f
        val cx = width / 2f
        val cy = height / 2f
        rect.set(cx - side / 2f, cy - side / 2f, cx + side / 2f, cy + side / 2f)
        canvas.drawPath(shape.path(rect), paint)
    }
}
