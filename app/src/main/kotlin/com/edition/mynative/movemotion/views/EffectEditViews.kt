package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

/** Moldura do preview da tela de edição de efeito: borda branca, alças nos cantos e meios e ponto no centro. */
class EffectPreviewFrameView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val d = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * d
        color = 0xFFFFFFFF.toInt()
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val dotRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * d
        color = 0xFF000000.toInt()
    }
    private val center = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3A3A3A.toInt() }

    override fun onDraw(c: Canvas) {
        val l = 1f * d
        val t = 1f * d
        val r = width - 1f * d
        val b = height - 1f * d
        c.drawRect(l, t, r, b, line)
        val mx = (l + r) / 2f
        val my = (t + b) / 2f
        val rad = 5f * d
        for (x in floatArrayOf(l, mx, r)) {
            for (y in floatArrayOf(t, my, b)) {
                if (x == mx && y == my) continue
                c.drawCircle(x, y, rad, dot)
                c.drawCircle(x, y, rad, dotRing)
            }
        }
        c.drawCircle(mx, my, 2f * d, center)
    }
}

/** Régua pequena da timeline da tela de edição de efeito (só os risquinhos, por enquanto parada). */
class EffectMiniRulerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val d = resources.displayMetrics.density
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1f * d
        color = 0xFF6F6A80.toInt()
    }

    override fun onDraw(c: Canvas) {
        val step = 6f * d
        var i = 0
        var x = 0f
        while (x < width) {
            val big = i % 8 == 0
            val h = if (big) 14f * d else 7f * d
            c.drawLine(x, height - h, x, height.toFloat(), tick)
            i++
            x += step
        }
    }
}
