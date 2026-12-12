package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Linha de propriedade de efeito: nome à esquerda (toque seleciona), régua de arrastar no meio
 * (as marcas andam com o dedo) e o valor à direita (toque para digitar).
 */
class PropSliderView(context: Context, private val spec: ParamSpec) : LinearLayout(context) {

    var value = spec.def
        set(v) {
            field = v.coerceIn(spec.min, spec.max)
            valueText.text = format(field)
            ruler.invalidate()
        }
    var onLive: (Float) -> Unit = {}
    var onDone: () -> Unit = {}
    var onSelect: () -> Unit = {}
    var onTypeValue: () -> Unit = {}

    private val d = resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()

    private val label = TextView(context).apply {
        text = spec.label
        textSize = 14f
        setTextColor(0xFFFFFFFF.toInt())
        gravity = Gravity.CENTER
        setBackgroundResource(R.drawable.bg_field)
        setOnClickListener { onSelect() }
    }
    private val valueText = TextView(context).apply {
        textSize = 17f
        setTextColor(0xFFFFFFFF.toInt())
        gravity = Gravity.CENTER_VERTICAL or Gravity.END
        setPadding(dp(8), 0, dp(12), 0)
        setBackgroundResource(R.drawable.bg_field)
        setOnClickListener { onTypeValue() }
    }
    private val tickValue = max(spec.step, (spec.max - spec.min) / 300f)
    private val tickPx = dp(8).toFloat()
    private val paintTick = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55FFFFFF; strokeWidth = d }
    private val paintBig = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xAAFFFFFF.toInt(); strokeWidth = 1.5f * d }
    private val paintMid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF4DE0A0.toInt(); strokeWidth = 2f * d }

    private val ruler = object : View(context) {
        private var downX = 0f
        private var startV = 0f
        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val mid = w / 2f
            val off = (value - spec.min) / tickValue * tickPx
            // marcas: a posição de cada marca é mid + n * tickPx - off; desenha as que cabem
            val first = floor((0f - mid + off) / tickPx).toInt() - 1
            val last = floor((w - mid + off) / tickPx).toInt() + 1
            for (n in first..last) {
                val px = mid + n * tickPx - off
                val big = n % 5 == 0
                val inRange = n >= 0 && n * tickValue <= spec.max - spec.min + tickValue
                if (!inRange) continue
                c.drawLine(px, h * (if (big) 0.12f else 0.25f), px, h * (if (big) 0.88f else 0.75f), if (big) paintBig else paintTick)
            }
            c.drawLine(mid, 0f, mid, h, paintMid)
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.x
                    startV = value
                    parent.requestDisallowInterceptTouchEvent(true)
                    onSelect()
                }
                MotionEvent.ACTION_MOVE -> {
                    val dv = -(e.x - downX) / tickPx * tickValue
                    val nv = snap(startV + dv)
                    if (nv != value) {
                        value = nv
                        onLive(value)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> onDone()
            }
            return true
        }
    }

    private fun snap(v: Float): Float {
        val s = spec.step
        return ((v / s).roundToInt() * s).coerceIn(spec.min, spec.max)
    }

    fun format(v: Float): String =
        String.format(Locale("pt", "BR"), "%.${spec.decimals}f", v) + spec.suffix

    /** Marca visual: 0 sem keyframe, 1 animado, 2 keyframe neste instante. */
    fun setKeyState(state: Int, selected: Boolean) {
        label.setTextColor(if (selected) 0xFF3DDC97.toInt() else 0xFFFFFFFF.toInt())
        label.background = if (selected) android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = 14f * d
            setColor(0xFF14151F.toInt())
        } else resources.getDrawable(R.drawable.bg_field, null)
        label.text = when (state) { 2 -> "◆ " + spec.label; 1 -> "◇ " + spec.label; else -> spec.label }
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(label, LayoutParams(dp(104), dp(56)).apply { marginEnd = dp(4) })
        addView(ruler, LayoutParams(0, dp(56), 1f))
        addView(valueText, LayoutParams(dp(92), dp(56)).apply { marginStart = dp(4) })
        value = spec.def
        layoutParams = LayoutParams(-1, dp(60))
    }

    @Suppress("unused")
    private val rect = RectF()
}
