package com.edition.mynative.movemotion

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Cores do anel de matiz; com reversedArray() ficam no sentido horário (0° vermelho à direita). */
private val HUES = intArrayOf(
    0xFFFF0000.toInt(), 0xFFFF00FF.toInt(), 0xFF0000FF.toInt(), 0xFF00FFFF.toInt(),
    0xFF00FF00.toInt(), 0xFFFFFF00.toInt(), 0xFFFF0000.toInt()
)

/** Xadrez do fundo transparente. */
private fun checker(density: Float): Shader {
    val s = (6 * density).toInt().coerceAtLeast(4)
    val bmp = Bitmap.createBitmap(s * 2, s * 2, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    c.drawColor(0xFFBBBBBB.toInt())
    val p = Paint().apply { color = 0xFFFFFFFF.toInt() }
    c.drawRect(0f, 0f, s.toFloat(), s.toFloat(), p)
    c.drawRect(s.toFloat(), s.toFloat(), s * 2f, s * 2f, p)
    return BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
}

private fun textOn(c: Int): Int {
    val lum = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f
    return if (lum > 0.55f) Color.BLACK else Color.WHITE
}

/** Ângulo (graus) do ponto em relação ao centro, 0° à direita, crescendo no sentido horário. */
private fun hueAt(x: Float, y: Float, cx: Float, cy: Float): Float {
    var a = Math.toDegrees(atan2((y - cy).toDouble(), (x - cx).toDouble())).toFloat()
    if (a < 0f) a += 360f
    return a.coerceIn(0f, 359.9f)
}

/**
 * Seletor de cor do painel (modo "quadrado"): quadrado de saturação/brilho, anel de matiz com
 * o hex no meio e barra vertical de opacidade, igual ao modelo.
 */
class ColorWheelView(context: Context) : View(context) {

    /** Mudou ao arrastar: (matiz, saturação, brilho), opacidade 0..1. */
    var onColor: ((FloatArray, Float) -> Unit)? = null

    /** Soltou o dedo. */
    var onEnd: (() -> Unit)? = null

    private val hsv = floatArrayOf(0f, 1f, 1f)
    private var alpha = 1f
    private val d = resources.displayMetrics.density

    private val sq = RectF()
    private var ringCx = 0f
    private var ringCy = 0f
    private var ringR = 0f
    private var ringW = 0f
    private val bar = RectF()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = 2f * d
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 12f * d
    }
    private val check = checker(d)
    private var dragging = 0 // 1 quadrado, 2 anel, 3 opacidade

    fun set(h: FloatArray, a: Float) {
        hsv[0] = h[0]; hsv[1] = h[1]; hsv[2] = h[2]
        alpha = a
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val pad = 10f * d
        val hh = h - pad * 2
        val barW = 14f * d
        bar.set(w - pad - barW, pad, w - pad, h - pad)
        ringW = 13f * d
        ringR = hh / 2f - ringW / 2f
        ringCx = bar.left - 16f * d - ringR - ringW / 2f
        ringCy = h / 2f
        val sqRight = ringCx - ringR - ringW / 2f - 14f * d
        val side = min(hh, sqRight - pad)
        sq.set(sqRight - side.coerceAtLeast(0f), pad, sqRight, pad + side.coerceAtLeast(0f))
        sq.offset(0f, (hh - sq.height()) / 2f)
    }

    override fun onDraw(c: Canvas) {
        val pure = Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f))
        val col = Color.HSVToColor(hsv)

        // quadrado: saturação (esquerda→direita) e brilho (cima→baixo)
        if (sq.width() > 0f) {
            val sat = LinearGradient(sq.left, 0f, sq.right, 0f, Color.WHITE, pure, Shader.TileMode.CLAMP)
            val dark = LinearGradient(0f, sq.top, 0f, sq.bottom, Color.WHITE, Color.BLACK, Shader.TileMode.CLAMP)
            paint.shader = ComposeShader(sat, dark, PorterDuff.Mode.MULTIPLY)
            c.drawRoundRect(sq, 6f * d, 6f * d, paint)
            paint.shader = null
            knob(c, sq.left + hsv[1] * sq.width(), sq.top + (1f - hsv[2]) * sq.height(), col)
        }

        // anel de matiz + miolo com a cor e o hex
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = ringW
        paint.shader = SweepGradient(ringCx, ringCy, HUES.reversedArray(), null)
        c.drawCircle(ringCx, ringCy, ringR, paint)
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = col
        val inner = ringR - ringW / 2f - 7f * d
        c.drawCircle(ringCx, ringCy, inner, paint)
        text.color = textOn(col)
        c.drawText(String.format("#%06X", col and 0xFFFFFF), ringCx, ringCy - 2f * d, text)
        c.drawText("(${(alpha * 100).roundToInt()}%)", ringCx, ringCy + 13f * d, text)
        val a = Math.toRadians(hsv[0].toDouble())
        knob(c, ringCx + (ringR * cos(a)).toFloat(), ringCy + (ringR * sin(a)).toFloat(), pure)

        // barra de opacidade (cima = 100%)
        paint.shader = check
        c.drawRoundRect(bar, 4f * d, 4f * d, paint)
        paint.shader = LinearGradient(
            0f, bar.top, 0f, bar.bottom, col or (0xFF shl 24), col and 0xFFFFFF, Shader.TileMode.CLAMP
        )
        c.drawRoundRect(bar, 4f * d, 4f * d, paint)
        paint.shader = null
        knob(c, bar.centerX(), bar.top + (1f - alpha) * bar.height(), col)
    }

    private fun knob(c: Canvas, x: Float, y: Float, fill: Int) {
        paint.color = fill or (0xFF shl 24)
        c.drawCircle(x, y, 9f * d, paint)
        c.drawCircle(x, y, 9f * d, stroke)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.x
        val y = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val slop = 14f * d
                dragging = when {
                    x >= bar.left - slop -> 3
                    hypot(x - ringCx, y - ringCy) >= ringR - ringW -> 2
                    x <= sq.right + slop -> 1
                    else -> 0
                }
                if (dragging == 0) return false
                parent?.requestDisallowInterceptTouchEvent(true)
                move(x, y)
            }
            MotionEvent.ACTION_MOVE -> move(x, y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging != 0) onEnd?.invoke()
                dragging = 0
            }
        }
        return true
    }

    private fun move(x: Float, y: Float) {
        when (dragging) {
            1 -> {
                hsv[1] = ((x - sq.left) / sq.width()).coerceIn(0f, 1f)
                hsv[2] = (1f - (y - sq.top) / sq.height()).coerceIn(0f, 1f)
            }
            2 -> hsv[0] = hueAt(x, y, ringCx, ringCy)
            3 -> alpha = (1f - (y - bar.top) / bar.height()).coerceIn(0f, 1f)
            else -> return
        }
        invalidate()
        onColor?.invoke(hsv.copyOf(), alpha)
    }
}

/** Anel de matiz grande da tela cheia: graus no meio, tracinhos e a cor atual. */
class HueRingView(context: Context) : View(context) {

    var onHue: ((Float) -> Unit)? = null
    var onEnd: (() -> Unit)? = null
    var onCenterTap: (() -> Unit)? = null

    private val hsv = floatArrayOf(0f, 1f, 1f)
    private var alpha = 1f
    private val d = resources.displayMetrics.density
    private var cx = 0f
    private var cy = 0f
    private var r = 0f
    private var ringW = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = 3f * d
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Color.WHITE
    }
    private val swatch = RectF()
    private var dragging = false

    fun set(h: FloatArray, a: Float) {
        hsv[0] = h[0]; hsv[1] = h[1]; hsv[2] = h[2]
        alpha = a
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        ringW = 34f * d
        r = min(w, h) / 2f - ringW / 2f - 4f * d
        cx = w / 2f
        cy = h / 2f
        swatch.set(cx - 40f * d, cy - 30f * d + 10f * d, cx + 40f * d, cy + 30f * d + 10f * d)
    }

    override fun onDraw(c: Canvas) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = ringW
        paint.shader = SweepGradient(cx, cy, HUES.reversedArray(), null)
        c.drawCircle(cx, cy, r, paint)
        paint.shader = null

        // tracinhos a cada 30°, coloridos
        paint.strokeWidth = 1.5f * d
        val inR = r - ringW / 2f - 14f * d
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0)
            paint.color = Color.HSVToColor(floatArrayOf(i * 30f, 1f, 1f))
            val ca = cos(a).toFloat()
            val sa = sin(a).toFloat()
            c.drawLine(cx + inR * ca, cy + inR * sa, cx + (inR - 8f * d) * ca, cy + (inR - 8f * d) * sa, paint)
        }

        paint.style = Paint.Style.FILL
        text.textSize = 40f * d
        c.drawText("${hsv[0].roundToInt()}°", cx, cy - 55f * d, text)

        val col = Color.HSVToColor(hsv)
        paint.color = col
        c.drawRoundRect(swatch, 6f * d, 6f * d, paint)
        // "+" (adicionar a "Minhas cores")
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f * d
        paint.color = textOn(col)
        val px = swatch.right - 12f * d
        val py = swatch.bottom - 12f * d
        c.drawRect(px - 7f * d, py - 7f * d, px + 7f * d, py + 7f * d, paint)
        c.drawLine(px - 4f * d, py, px + 4f * d, py, paint)
        c.drawLine(px, py - 4f * d, px, py + 4f * d, paint)
        paint.style = Paint.Style.FILL

        text.textSize = 16f * d
        c.drawText(
            String.format("#%06X (%d%%)", col and 0xFFFFFF, (alpha * 100).roundToInt()),
            cx, swatch.bottom + 26f * d, text
        )

        val a = Math.toRadians(hsv[0].toDouble())
        val kx = cx + (r * cos(a)).toFloat()
        val ky = cy + (r * sin(a)).toFloat()
        paint.color = Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f))
        c.drawCircle(kx, ky, 14f * d, paint)
        c.drawCircle(kx, ky, 14f * d, stroke)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val dist = hypot(e.x - cx, e.y - cy)
                if (dist >= r - ringW) {
                    dragging = true
                    move(e.x, e.y)
                } else if (swatch.contains(e.x, e.y)) {
                    onCenterTap?.invoke()
                    return false
                } else return false
            }
            MotionEvent.ACTION_MOVE -> if (dragging) move(e.x, e.y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) onEnd?.invoke()
                dragging = false
            }
        }
        return true
    }

    private fun move(x: Float, y: Float) {
        hsv[0] = hueAt(x, y, cx, cy)
        invalidate()
        onHue?.invoke(hsv[0])
    }
}

/** Barra horizontal com degradê e bolinha (saturação, brilho, opacidade, R, G, B). */
class GradientBarView(context: Context) : View(context) {

    var onValue: ((Float) -> Unit)? = null
    var onEnd: (() -> Unit)? = null

    var value = 1f
        set(v) {
            field = v.coerceIn(0f, 1f)
            invalidate()
        }
    private var from = Color.WHITE
    private var to = Color.RED
    private var checkered = false
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = 3f * d
    }
    private val check = checker(d)
    private val track = RectF()

    fun colors(a: Int, b: Int, transparentBg: Boolean = false) {
        from = a
        to = b
        checkered = transparentBg
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val pad = 16f * d
        track.set(pad, h / 2f - 7f * d, w - pad, h / 2f + 7f * d)
    }

    override fun onDraw(c: Canvas) {
        val rr = track.height() / 2f
        if (checkered) {
            paint.shader = check
            c.drawRoundRect(track, rr, rr, paint)
        }
        paint.shader = LinearGradient(track.left, 0f, track.right, 0f, from, to, Shader.TileMode.CLAMP)
        c.drawRoundRect(track, rr, rr, paint)
        paint.shader = null
        val x = track.left + value * track.width()
        paint.color = to or (0xFF shl 24)
        c.drawCircle(x, track.centerY(), 14f * d, paint)
        c.drawCircle(x, track.centerY(), 14f * d, stroke)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                value = (e.x - track.left) / track.width()
                onValue?.invoke(value)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> onEnd?.invoke()
        }
        return true
    }
}

/**
 * Lupa do conta-gotas, por cima do preview: arraste para escolher a cor que está embaixo do
 * centro (a cor é lida de uma foto do preview tirada quando o conta-gotas foi ligado).
 */
class LoupeView(context: Context, private val frame: Bitmap?) : View(context) {

    /** Cor sob o centro da lupa mudou. */
    var onPick: ((Int) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private var px = -1f
    private var py = -1f
    private var picked = Color.BLACK
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = 1.2f * d
    }
    private var downX = 0f
    private var downY = 0f
    private var startX = 0f
    private var startY = 0f

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (px < 0f) {
            px = w / 2f
            py = h * 0.72f
            sample()
        }
    }

    private fun sample() {
        val bmp = frame ?: return
        if (width == 0 || height == 0) return
        val bx = (px / width * bmp.width).toInt().coerceIn(0, bmp.width - 1)
        val by = (py / height * bmp.height).toInt().coerceIn(0, bmp.height - 1)
        picked = bmp.getPixel(bx, by) or (0xFF shl 24)
        onPick?.invoke(picked)
    }

    override fun onDraw(c: Canvas) {
        val r = 34f * d
        ring.strokeWidth = 8f * d
        ring.color = picked
        c.drawCircle(px, py, r - 4f * d, ring)
        ring.strokeWidth = 2f * d
        ring.color = Color.WHITE
        c.drawCircle(px, py, r, ring)
        val s = 6f * d
        c.drawLine(px - s, py, px + s, py, line)
        c.drawLine(px, py - s, px, py + s, line)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; startX = px; startY = py
            }
            MotionEvent.ACTION_MOVE -> {
                // arrasta a lupa (o dedo não cobre o ponto escolhido)
                px = (startX + e.x - downX).coerceIn(0f, width.toFloat())
                py = (startY + e.y - downY).coerceIn(0f, height.toFloat())
                sample()
                invalidate()
            }
        }
        return true
    }
}
