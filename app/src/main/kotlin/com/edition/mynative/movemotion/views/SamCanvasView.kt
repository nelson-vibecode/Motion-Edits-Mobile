package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot

/**
 * Mostra o objeto, as áreas já recortadas (cada parte com uma cor) e os pontos tocados. Um toque curto chama
 * [onTap] com a posição em px da imagem; dois dedos dão zoom e mover.
 */
class SamCanvasView(context: Context, private val bg: Bitmap) : View(context) {

    /** Área e cor (ARGB) de cada máscara a desenhar por cima. */
    class Overlay(val mask: Bitmap, val color: Int, val alpha: Int)

    var onTap: ((Float, Float) -> Unit)? = null
    var overlays: List<Overlay> = emptyList()
        set(v) {
            field = v
            invalidate()
        }

    /** Pontos (x, y, rótulo) da parte atual, para mostrar onde você tocou. */
    var points: List<FloatArray> = emptyList()
        set(v) {
            field = v
            invalidate()
        }

    private val m = Matrix()
    private val inv = Matrix()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
    }
    private val vals = FloatArray(9)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var fitted = false

    private var downX = 0f
    private var downY = 0f
    private var downT = 0L
    private var moved = false
    private var multi = false
    private var lastFx = 0f
    private var lastFy = 0f

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            m.getValues(vals)
            val cur = vals[Matrix.MSCALE_X]
            val f = (cur * d.scaleFactor).coerceIn(0.2f, 24f) / cur
            m.postScale(f, f, d.focusX, d.focusY)
            invalidate()
            return true
        }
    })

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (!fitted && w > 0 && h > 0) {
            val s = minOf(w.toFloat() / bg.width, h.toFloat() / bg.height)
            m.reset()
            m.postScale(s, s)
            m.postTranslate((w - bg.width * s) / 2f, (h - bg.height * s) / 2f)
            fitted = true
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.parseColor("#120A20"))
        canvas.save()
        canvas.concat(m)
        canvas.drawBitmap(bg, 0f, 0f, paint)
        for (o in overlays) {
            val p = Paint(Paint.FILTER_BITMAP_FLAG)
            p.colorFilter = PorterDuffColorFilter(o.color, PorterDuff.Mode.SRC_IN)
            p.alpha = o.alpha
            canvas.drawBitmap(o.mask, null, android.graphics.RectF(0f, 0f, bg.width.toFloat(), bg.height.toFloat()), p)
        }
        m.getValues(vals)
        val s = vals[Matrix.MSCALE_X]
        val r = 9f * resources.displayMetrics.density / s
        ring.strokeWidth = 2f * resources.displayMetrics.density / s
        for (p in points) {
            dot.color = if (p[2] > 0.5f) Color.parseColor("#22DD66") else Color.parseColor("#FF3344")
            canvas.drawCircle(p[0], p[1], r, dot)
            canvas.drawCircle(p[0], p[1], r, ring)
        }
        canvas.restore()
    }

    private fun focus(e: MotionEvent, skip: Int): FloatArray {
        var sx = 0f
        var sy = 0f
        var n = 0
        for (i in 0 until e.pointerCount) {
            if (i == skip) continue
            sx += e.getX(i)
            sy += e.getY(i)
            n++
        }
        return if (n == 0) floatArrayOf(0f, 0f) else floatArrayOf(sx / n, sy / n)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaler.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                downY = e.y
                downT = e.eventTime
                moved = false
                multi = false
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                multi = true
                val f = focus(e, -1)
                lastFx = f[0]
                lastFy = f[1]
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val f = focus(e, e.actionIndex)
                lastFx = f[0]
                lastFy = f[1]
            }
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount >= 2) {
                    val f = focus(e, -1)
                    m.postTranslate(f[0] - lastFx, f[1] - lastFy)
                    lastFx = f[0]
                    lastFy = f[1]
                    invalidate()
                } else if (hypot(e.x - downX, e.y - downY) > slop) {
                    moved = true
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!multi && !moved && e.eventTime - downT < 500) {
                    val pt = floatArrayOf(e.x, e.y)
                    m.invert(inv)
                    inv.mapPoints(pt)
                    if (pt[0] >= 0f && pt[1] >= 0f && pt[0] < bg.width && pt[1] < bg.height) onTap?.invoke(pt[0], pt[1])
                }
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }
}
