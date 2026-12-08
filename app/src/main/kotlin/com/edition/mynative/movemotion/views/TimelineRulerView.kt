package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.floor

/**
 * Régua do tempo: o instante atual fica sempre no centro (onde está a agulha) e as marcas
 * correm conforme o tempo passa. Arrastar na horizontal navega pelo tempo.
 */
class TimelineRulerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var time = 0f
        set(value) {
            field = value
            invalidate()
            onViewChanged?.invoke()
        }

    /** Avisa quando o tempo ou o zoom mudam (a camada de marcações se redesenha). */
    var onViewChanged: (() -> Unit)? = null

    /** Toque curto (sem arrastar), em px da régua. */
    var onTap: ((Float, Float) -> Unit)? = null

    /** Duração total; marcas fora de 0..duração ficam mais apagadas. */
    var duration = 1f
        set(value) {
            field = value
            invalidate()
        }

    var onScrubStart: (() -> Unit)? = null
    var onScrub: ((Float) -> Unit)? = null

    private val density = resources.displayMetrics.density
    /** Zoom da timeline: pixels por segundo. */
    var pixelsPerSecond = 100f * density
        set(value) {
            field = value
            invalidate()
            onViewChanged?.invoke()
        }

    private val on = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x99FFFFFF.toInt()
        strokeWidth = 1.2f * density
    }
    private val off = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x33FFFFFF
        strokeWidth = 1.2f * density
    }

    private var lastX = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragged = false
    private var multi = false
    private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val startT = time - cx / pixelsPerSecond
        val endT = time + cx / pixelsPerSecond
        val top = 10f * density

        // uma marca a cada 0,1 s; mais alta a cada 0,5 s e a cada 1 s
        var i = floor(startT * 10f).toInt()
        while (i / 10f <= endT) {
            val t = i / 10f
            val x = cx + (t - time) * pixelsPerSecond
            val h = when {
                i % 10 == 0 -> 24f
                i % 5 == 0 -> 16f
                else -> 10f
            } * density
            val paint = if (t >= 0f && t <= duration) on else off
            canvas.drawLine(x, top, x, top + h, paint)
            i++
        }
    }

    /** Pinça com dois dedos: fator de zoom (>1 aproxima). */
    var onZoom: ((Float) -> Unit)? = null

    private val scaler = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                // zoom só com DOIS dedos
                if (pointers < 2) return false
                onZoom?.invoke(d.scaleFactor)
                return true
            }
        }
    )

    private var pointers = 0

    init {
        // sem "toque duplo + arrastar" e sem caneta: davam zoom com um dedo só
        scaler.isQuickScaleEnabled = false
        if (android.os.Build.VERSION.SDK_INT >= 23) scaler.isStylusScaleEnabled = false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        pointers = e.pointerCount
        scaler.onTouchEvent(e)
        if (e.pointerCount > 1 || scaler.isInProgress) {
            multi = true
            lastX = e.x
            return true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x
                downX = e.x
                downY = e.y
                dragged = false
                multi = false
                parent?.requestDisallowInterceptTouchEvent(true)
                onScrubStart?.invoke()
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - lastX
                lastX = e.x
                if (kotlin.math.abs(e.x - downX) > slop) dragged = true
                onScrub?.invoke(time - dx / pixelsPerSecond)
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (!dragged && !multi) onTap?.invoke(e.x, e.y)
            }
            MotionEvent.ACTION_CANCEL ->
                parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }
}
