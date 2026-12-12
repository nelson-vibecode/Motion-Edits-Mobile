package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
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
 * Propriedade com dois valores (ex.: Deslocamento X e Y): nome à esquerda, uma régua de arrastar
 * e duas caixas (X e Y). A caixa escolhida é a que a régua controla; toque nela de novo para digitar.
 */
class PairSliderView(context: Context, private val label: String, private val sx: ParamSpec, private val sy: ParamSpec) :
    LinearLayout(context) {

    /** 0 = X, 1 = Y. */
    var axis = 0
        private set
    private val vals = floatArrayOf(sx.def, sy.def)
    var onSelect: (Int) -> Unit = {}
    var onLive: (Int, Float) -> Unit = { _, _ -> }
    var onDone: () -> Unit = {}
    var onType: (Int) -> Unit = {}

    private val d = resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()
    private fun spec(a: Int) = if (a == 0) sx else sy

    private val title = TextView(context).apply {
        text = label
        textSize = 14f
        setTextColor(0xFFFFFFFF.toInt())
        gravity = Gravity.CENTER
        setBackgroundResource(R.drawable.bg_field)
        setOnClickListener { onSelect(axis) }
    }
    private val boxX = box("X:")
    private val boxY = box("Y:")

    private fun box(prefix: String) = TextView(context).apply {
        textSize = 16f
        gravity = Gravity.CENTER_VERTICAL or Gravity.END
        setPadding(dp(30), 0, dp(10), 0)
        tag = prefix
    }

    private val paintTick = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55FFFFFF; strokeWidth = d }
    private val paintBig = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xAAFFFFFF.toInt(); strokeWidth = 1.5f * d }
    private val paintMid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF4DE0A0.toInt(); strokeWidth = 2f * d }
    private val tickPx = dp(8).toFloat()
    private fun tickValue() = max(spec(axis).step, (spec(axis).max - spec(axis).min) / 300f)

    private val ruler = object : View(context) {
        private var downX = 0f
        private var startV = 0f
        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val mid = w / 2f
            val sp = spec(axis)
            val off = (vals[axis] - sp.min) / tickValue() * tickPx
            val first = floor((0f - mid + off) / tickPx).toInt() - 1
            val last = floor((w - mid + off) / tickPx).toInt() + 1
            for (n in first..last) {
                if (n < 0 || n * tickValue() > sp.max - sp.min + tickValue()) continue
                val px = mid + n * tickPx - off
                val big = n % 5 == 0
                c.drawLine(px, h * (if (big) 0.12f else 0.25f), px, h * (if (big) 0.88f else 0.75f), if (big) paintBig else paintTick)
            }
            c.drawLine(mid, 0f, mid, h, paintMid)
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.x
                    startV = vals[axis]
                    parent.requestDisallowInterceptTouchEvent(true)
                    onSelect(axis)
                }
                MotionEvent.ACTION_MOVE -> {
                    val sp = spec(axis)
                    val raw = startV - (e.x - downX) / tickPx * tickValue()
                    val nv = ((raw / sp.step).roundToInt() * sp.step).coerceIn(sp.min, sp.max)
                    if (nv != vals[axis]) {
                        vals[axis] = nv
                        refreshBoxes()
                        invalidate()
                        onLive(axis, nv)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> onDone()
            }
            return true
        }
    }

    fun setValues(x: Float, y: Float) {
        vals[0] = x
        vals[1] = y
        refreshBoxes()
        ruler.invalidate()
    }

    fun setKeyState(any: Int, selected: Boolean) {
        title.setTextColor(if (selected) 0xFF3DDC97.toInt() else 0xFFFFFFFF.toInt())
        title.text = when (any) { 2 -> "◆ $label"; 1 -> "◇ $label"; else -> label }
        title.background = if (selected) GradientDrawable().apply {
            cornerRadius = 14f * d
            setColor(0xFF14151F.toInt())
        } else resources.getDrawable(R.drawable.bg_field, null)
    }

    private fun fmt(a: Int) = String.format(Locale("pt", "BR"), "%.${spec(a).decimals}f", vals[a])

    private fun refreshBoxes() {
        for ((a, b) in listOf(0 to boxX, 1 to boxY)) {
            val on = a == axis
            b.text = (b.tag as String) + "  " + fmt(a)
            b.setTextColor(if (on) 0xFF3DDC97.toInt() else 0xFFFFFFFF.toInt())
            b.background = GradientDrawable().apply {
                cornerRadius = 10f * d
                setColor(if (on) 0xFF14151F.toInt() else 0xFF2A2E4B.toInt())
            }
        }
    }

    private fun pick(a: Int) {
        if (axis == a) { onType(a); return }
        axis = a
        refreshBoxes()
        ruler.invalidate()
        onSelect(a)
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(title, LayoutParams(dp(104), dp(64)).apply { marginEnd = dp(4) })
        addView(ruler, LayoutParams(0, dp(64), 1f))
        val col = LinearLayout(context).apply { orientation = VERTICAL }
        col.addView(boxX, LayoutParams(-1, 0, 1f).apply { bottomMargin = dp(2) })
        col.addView(boxY, LayoutParams(-1, 0, 1f).apply { topMargin = dp(2) })
        addView(col, LayoutParams(dp(110), dp(64)).apply { marginStart = dp(4) })
        boxX.setOnClickListener { pick(0) }
        boxY.setOnClickListener { pick(1) }
        refreshBoxes()
        layoutParams = LayoutParams(-1, dp(68))
    }
}
