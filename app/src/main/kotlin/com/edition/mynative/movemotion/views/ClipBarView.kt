package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.appcompat.widget.AppCompatTextView
import kotlin.math.abs

/**
 * Barra do clipe na timeline. Além do nome, desenha um losango em cada keyframe de TODAS as
 * salas: os da sala atual ficam fortes, os das outras salas ficam transparentes (só para
 * saber que existem). Tocar num losango abre o editor de curva daquela sala.
 */
class ClipBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatTextView(context, attrs) {

    /** Tocou no keyframe de índice [Int] (2º) da sala de índice [Int] (1º). */
    var onKeyTap: ((Int, Int) -> Unit)? = null

    /** Mostra as setas nas pontas (clipe selecionado): arrastar estica ou recorta. */
    var showHandles = false
        set(value) {
            field = value
            invalidate()
        }

    /** Setas: [Boolean] = ponta esquerda; px = quanto o dedo andou desde o último evento. */
    var onTrimStart: ((Boolean) -> Unit)? = null
    var onTrim: ((Boolean, Float) -> Unit)? = null
    var onTrimEnd: ((Boolean) -> Unit)? = null

    /** Segurar e arrastar: andou dx px (incremental) e dy px (total desde o início). */
    var onMoveStart: (() -> Unit)? = null
    var onMove: ((Float, Float) -> Unit)? = null
    var onMoveEnd: ((Float) -> Unit)? = null

    /** 0 nada, 1 seta esquerda, 2 seta direita, 3 movendo o clipe. */
    private var mode = 0
    private var downRawY = 0f
    private var lastRawX = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPress = Runnable {
        if (mode == 0) {
            mode = 3
            isPressed = true
            alpha = 0.85f
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            parent?.requestDisallowInterceptTouchEvent(true)
            onMoveStart?.invoke()
        }
    }
    private val handleRect = RectF()
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xFFFFFFFF.toInt() }
    private val chevron = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = 0xFF222222.toInt()
    }

    /** Tempos dos keyframes de cada sala (na ordem de [Track]). */
    private var keys: List<List<Float>> = emptyList()
    private var room = 0
    private var clipDuration = 1f
    private var playRel = -1f
    private var downX = 0f

    private val density = resources.displayMetrics.density

    /** Margem de cada lado, onde ficam as alças brancas (fora do clipe, para ver onde ele termina). */
    val inset: Int get() = insetPx(resources.displayMetrics.density)

    init {
        // o texto fica dentro do clipe, longe das alças
        setPadding(paddingLeft + inset, paddingTop, paddingRight + inset, paddingBottom)
    }

    /** O fundo roxo só cobre o clipe; as margens ficam livres para as alças. */
    override fun setBackground(background: Drawable?) {
        val d = insetPx(resources.displayMetrics.density)
        super.setBackground(
            if (background == null || background is InsetDrawable) background else InsetDrawable(background, d, 0, d, 0)
        )
    }
    private val half = 7f * density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = 0xFF333333.toInt()
    }
    private val diamond = Path()

    private val hasKeys get() = keys.any { it.isNotEmpty() }

    fun setKeys(times: List<List<Float>>, duration: Float) {
        keys = times
        clipDuration = duration.coerceAtLeast(0.0001f)
        invalidate()
    }

    /** Sala atual (índice de [Track]): os losangos dela ficam fortes. */
    fun setRoom(index: Int) {
        if (index == room) return
        room = index
        invalidate()
    }

    /** Instante atual relativo ao início do clipe: o losango sob a agulha fica verde. */
    fun setPlayhead(rel: Float) {
        if (!hasKeys || rel == playRel) {
            playRel = rel
            return
        }
        playRel = rel
        invalidate()
    }

    private fun keyX(t: Float): Float {
        val cw = (width - 2 * inset).coerceAtLeast(1)
        return (inset + t / clipDuration * cw).coerceIn(inset + half, (width - inset - half).coerceAtLeast(inset + half))
    }

    private fun drawDiamond(canvas: Canvas, t: Float, cy: Float, size: Float, strong: Boolean) {
        val cx = keyX(t)
        diamond.reset()
        diamond.moveTo(cx, cy - size)
        diamond.lineTo(cx + size * 0.8f, cy)
        diamond.lineTo(cx, cy + size)
        diamond.lineTo(cx - size * 0.8f, cy)
        diamond.close()
        val onHead = abs(t - playRel) < 0.02f
        val a = if (strong) 0xFF else 0x55
        fill.color = (a shl 24) or (if (onHead) 0xD63FF0 else 0xFFFFFF)
        stroke.alpha = a
        canvas.drawPath(diamond, fill)
        canvas.drawPath(diamond, stroke)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawKeys(canvas)
        if (showHandles) drawHandles(canvas)
    }

    /** Largura da alça: cabe na margem, com um respiro entre ela e o clipe. */
    private fun handleWidth() = inset - 3f * density

    /** Setas brancas FORA do clipe, uma de cada lado: "<" à esquerda e ">" à direita. */
    private fun drawHandles(canvas: Canvas) {
        val hw = handleWidth()
        val r = 10f * density
        val h = height.toFloat()
        val grow = 1f
        for (left in booleanArrayOf(true, false)) {
            if (left) handleRect.set(0f, 0f, hw, h) else handleRect.set(width - hw, 0f, width.toFloat(), h)
            canvas.drawRoundRect(handleRect, r, r, handlePaint)
            val cx = handleRect.centerX()
            val cy = h / 2f
            val a = 4.4f * density * grow
            val dir = if (left) -1f else 1f
            canvas.drawLine(cx - dir * a * 0.6f, cy - a * 1.3f, cx + dir * a * 0.6f, cy, chevron)
            canvas.drawLine(cx + dir * a * 0.6f, cy, cx - dir * a * 0.6f, cy + a * 1.3f, chevron)
        }
    }

    private fun drawKeys(canvas: Canvas) {
        if (!hasKeys) return
        val cy = height / 2f
        // primeiro as outras salas (transparentes e menores), depois a atual por cima
        keys.forEachIndexed { i, list ->
            if (i != room) for (t in list) drawDiamond(canvas, t, cy, half * 0.75f, strong = false)
        }
        keys.getOrNull(room)?.forEach { t -> drawDiamond(canvas, t, cy, half, strong = true) }
    }

    /** Losango sob o dedo: a sala atual tem prioridade; senão o mais perto de outra sala. */
    private fun keyAt(x: Float): Pair<Int, Int>? {
        val radius = 18f * density
        fun nearest(list: List<Float>): Pair<Int, Float>? {
            var best = -1
            var bestD = radius
            list.forEachIndexed { i, t ->
                val d = abs(keyX(t) - x)
                if (d < bestD) {
                    bestD = d
                    best = i
                }
            }
            return if (best >= 0) best to bestD else null
        }
        keys.getOrNull(room)?.let { list -> nearest(list)?.let { return room to it.first } }
        var hit: Pair<Int, Int>? = null
        var hitD = Float.MAX_VALUE
        keys.forEachIndexed { r, list ->
            if (r == room) return@forEachIndexed
            nearest(list)?.let { (i, d) ->
                if (d < hitD) {
                    hitD = d
                    hit = r to i
                }
            }
        }
        return hit
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x
                downRawY = e.rawY
                lastRawX = e.rawX
                mode = 0
                // as setas pegam o toque na hora (só no clipe selecionado)
                // área de toque maior que a alça, mas sempre sobra o meio do clipe para arrastar
                val zone = inset + 6f * density
                if (showHandles && (e.x <= zone || e.x >= width - zone)) {
                    mode = if (e.x <= zone) 1 else 2
                    parent?.requestDisallowInterceptTouchEvent(true)
                    onTrimStart?.invoke(mode == 1)
                    invalidate()
                    return true
                }
                removeCallbacks(longPress)
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> when (mode) {
                1, 2 -> {
                    // coordenadas da TELA: a ponta esquerda anda junto com o dedo
                    val dx = e.rawX - lastRawX
                    lastRawX = e.rawX
                    if (dx != 0f) onTrim?.invoke(mode == 1, dx)
                    return true
                }
                3 -> {
                    val dx = e.rawX - lastRawX
                    lastRawX = e.rawX
                    onMove?.invoke(dx, e.rawY - downRawY)
                    return true
                }
                else -> if (kotlin.math.abs(e.x - downX) > slop || kotlin.math.abs(e.rawY - downRawY) > slop) {
                    removeCallbacks(longPress)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                val m = mode
                if (m != 0) {
                    mode = 0
                    parent?.requestDisallowInterceptTouchEvent(false)
                    if (m == 3) {
                        isPressed = false
                        alpha = 1f
                        onMoveEnd?.invoke(e.rawY - downRawY)
                    } else {
                        onTrimEnd?.invoke(m == 1)
                        invalidate()
                    }
                    return true
                }
            }
        }
        if (e.actionMasked == MotionEvent.ACTION_UP && onKeyTap != null &&
            abs(e.x - downX) < 8f * density
        ) {
            val hit = keyAt(e.x)
            if (hit != null) {
                isPressed = false
                onKeyTap?.invoke(hit.first, hit.second)
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    companion object {
        /** Margem de cada lado do clipe (dp -> px): quem calcula a largura da barra soma 2 vezes isto. */
        fun insetPx(density: Float): Int = (24f * density).toInt()
    }
}
