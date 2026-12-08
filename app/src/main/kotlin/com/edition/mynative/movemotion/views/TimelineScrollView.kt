package com.edition.mynative.movemotion

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import android.widget.ScrollView
import kotlin.math.abs

/**
 * Lista de clipes: rola na vertical como um ScrollView normal, mas um arrasto
 * horizontal vira navegação no tempo (como na régua). Toques nos clipes continuam funcionando.
 */
class TimelineScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : ScrollView(context, attrs) {

    /** Começou um arrasto horizontal. */
    var onDragStart: (() -> Unit)? = null

    /** Deslocamento horizontal, em pixels, desde o último evento. */
    var onDrag: ((Float) -> Unit)? = null

    /** Pinça com dois dedos: fator de zoom (>1 aproxima). */
    var onZoom: ((Float) -> Unit)? = null

    /** Pinça na VERTICAL: fator para a altura das linhas (<1 diminui os objetos). */
    var onZoomRows: ((Float) -> Unit)? = null

    private val scaler = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                // zoom só com DOIS dedos (nada de zoom com um dedo)
                if (pointers < 2) return false
                // dedos mais afastados na vertical = altura das linhas; senão, zoom do tempo
                if (d.currentSpanY > d.currentSpanX) onZoomRows?.invoke(d.scaleFactor)
                else onZoom?.invoke(d.scaleFactor)
                return true
            }
        }
    )

    /** Quantos dedos estão na tela neste evento. */
    private var pointers = 0

    init {
        // sem "toque duplo + arrastar" e sem caneta: esses gestos davam zoom com um dedo só
        scaler.isQuickScaleEnabled = false
        if (android.os.Build.VERSION.SDK_INT >= 23) scaler.isStylusScaleEnabled = false
    }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var dragging = false

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        pointers = e.pointerCount
        scaler.onTouchEvent(e)
        if (e.pointerCount > 1 || scaler.isInProgress) {
            lastX = e.x
            return true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                downY = e.y
                lastX = e.x
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) {
                    val dx = e.x - downX
                    val dy = e.y - downY
                    if (abs(dx) > slop && abs(dx) > abs(dy)) {
                        dragging = true
                        lastX = e.x
                        parent?.requestDisallowInterceptTouchEvent(true)
                        onDragStart?.invoke()
                    }
                }
                if (dragging) return true
            }
        }
        return super.onInterceptTouchEvent(e)
    }

    /**
     * Quando o toque começa numa área vazia (nenhum clipe), o ScrollView recebe os MOVEs direto
     * aqui, sem passar por onInterceptTouchEvent. Por isso a detecção horizontal também fica aqui.
     */
    override fun onTouchEvent(e: MotionEvent): Boolean {
        pointers = e.pointerCount
        scaler.onTouchEvent(e)
        if (e.pointerCount > 1 || scaler.isInProgress) {
            lastX = e.x
            return true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                downY = e.y
                lastX = e.x
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> if (!dragging) {
                val dx = e.x - downX
                val dy = e.y - downY
                if (abs(dx) > slop && abs(dx) > abs(dy)) {
                    dragging = true
                    lastX = e.x
                    parent?.requestDisallowInterceptTouchEvent(true)
                    // encerra qualquer rolagem vertical que o ScrollView tenha começado
                    val cancel = MotionEvent.obtain(e)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.onTouchEvent(cancel)
                    cancel.recycle()
                    onDragStart?.invoke()
                }
            }
        }

        if (dragging) {
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.x - lastX
                    lastX = e.x
                    onDrag?.invoke(dx)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
            return true
        }
        return super.onTouchEvent(e)
    }
}
