package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.atan2
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Gizmo de rotação com três anéis: X (vermelho), Y (verde) e Z (azul).
 * Arrastar ao longo de um anel gira só o eixo daquele anel; tocar fora dos anéis não faz nada.
 */
class RotationGizmoView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        const val AXIS_X = 0
        const val AXIS_Y = 1
        const val AXIS_Z = 2

        val COLORS = intArrayOf(0xFFFF5252.toInt(), 0xFF5BE35B.toInt(), 0xFF4D8DFF.toInt())
        private val NAMES = arrayOf("X", "Y", "Z")
    }

    /** Eixo girado e quanto girou, em graus (positivo = mesmo sentido dos campos X, Y e Z). */
    var onRotate: ((axis: Int, degrees: Float) -> Unit)? = null

    /** Dedo levantado depois de girar. */
    var onEnd: (() -> Unit)? = null

    /** Pivot Tail ligado: só o anel Z responde (X e Y ficam apagados). */
    var zOnly = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val density = resources.displayMetrics.density
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val labelBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFF1E1238.toInt()
    }
    private val labelText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
        textSize = 11f * density
    }
    private val oval = RectF()

    private var cx = 0f
    private var cy = 0f
    private var r = 0f

    private var active = -1
    private var lastAngle = 0f
    private var dragged = false

    // feedback do arrasto: onde começou (ângulo no anel) e quanto já girou (positivo = horário)
    private var startAngle = 0f
    private var sweep = 0f

    // ângulos atuais da camada, para a miniatura do centro
    private var curX = 0f
    private var curY = 0f
    private var curZ = 0f

    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isFakeBoldText = true
        textSize = 13f * density
    }
    private val hintText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF8A8A8A.toInt()
        textSize = 12f * density
    }
    private val path = Path()

    /** Ângulos atuais da camada (graus): a miniatura do centro acompanha. */
    fun setAngles(x: Float, y: Float, z: Float) {
        if (x == curX && y == curY && z == curZ) return
        curX = x
        curY = y
        curZ = z
        invalidate()
    }

    // semi-eixos (largura, altura) de cada anel
    private fun ax(axis: Int) = when (axis) {
        AXIS_X -> r * 0.32f
        AXIS_Y -> r * 0.82f
        else -> r
    }

    private fun ay(axis: Int) = when (axis) {
        AXIS_X -> r * 0.82f
        AXIS_Y -> r * 0.32f
        else -> r
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cx = w / 2f
        cy = h / 2f
        r = min(w, h) / 2f - 10f * density
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (r <= 0f) return

        drawPreview(canvas)

        // Z primeiro (fundo), depois Y e X por cima
        for (axis in intArrayOf(AXIS_Z, AXIS_Y, AXIS_X)) {
            val a = ax(axis)
            val b = ay(axis)
            oval.set(cx - a, cy - b, cx + a, cy + b)
            ring.color = if (zOnly && axis != AXIS_Z) dim(COLORS[axis]) else COLORS[axis]
            ring.strokeWidth = (if (axis == active) 5.5f else 3.5f) * density
            when (axis) {
                AXIS_Z -> canvas.drawOval(oval, ring)
                AXIS_Y -> {
                    // metade de trás (em cima) mais apagada, a da frente (embaixo) inteira
                    ring.alpha = 90
                    canvas.drawArc(oval, 180f, 180f, false, ring)
                    ring.alpha = 255
                    canvas.drawArc(oval, 0f, 180f, false, ring)
                }
                else -> {
                    ring.alpha = 90
                    canvas.drawArc(oval, 90f, 180f, false, ring)
                    ring.alpha = 255
                    canvas.drawArc(oval, -90f, 180f, false, ring)
                }
            }
        }

        if (active >= 0 && dragged) drawSweep(canvas)

        drawLabel(canvas, AXIS_X, cx, cy - ay(AXIS_X))
        drawLabel(canvas, AXIS_Y, cx + ax(AXIS_Y), cy)
        drawLabel(canvas, AXIS_Z, cx - r * 0.7071f, cy - r * 0.7071f)

        if (active >= 0 && dragged) drawBadge(canvas) else drawIdleHint(canvas)
    }

    /** Cor do eixo apagada (25% do eixo sobre o fundo do painel), opaca para não brigar com o alfa dos arcos. */
    private fun dim(c: Int): Int {
        val bg = 0x1E1238
        fun mix(sh: Int) = (((c shr sh) and 0xFF) / 4 + ((bg shr sh) and 0xFF) * 3 / 4) and 0xFF
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    /** Miniatura da camada no centro: gira junto, para ver o resultado sem olhar o preview. */
    private fun drawPreview(canvas: Canvas) {
        val h = r * 0.2f
        val save = canvas.save()
        canvas.translate(cx, cy)
        // mesma ordem do desenho: o giro X/Y no eixo do objeto primeiro, depois o Z no plano
        canvas.rotate(curZ)
        canvas.scale(cos(Math.toRadians(curY.toDouble())).toFloat(),
            cos(Math.toRadians(curX.toDouble())).toFloat())
        fill.color = 0x33FFFFFF
        canvas.drawRect(-h, -h, h, h, fill)
        // marca no topo: mostra para onde a camada está virada
        fill.color = 0xFFFFFFFF.toInt()
        path.reset()
        path.moveTo(0f, -h * 0.95f)
        path.lineTo(h * 0.45f, -h * 0.35f)
        path.lineTo(-h * 0.45f, -h * 0.35f)
        path.close()
        canvas.drawPath(path, fill)
        canvas.restoreToCount(save)
    }

    /** Arco do quanto já girou neste arrasto, com ponta de seta no sentido do movimento. */
    private fun drawSweep(canvas: Canvas) {
        val a = ax(active)
        val b = ay(active)
        val steps = (abs(sweep) / 4f).toInt().coerceAtLeast(1)
        path.reset()
        var px = 0f
        var py = 0f
        for (i in 0..steps) {
            val t = Math.toRadians((startAngle + sweep * i / steps).toDouble())
            px = cx + a * cos(t).toFloat()
            py = cy + b * sin(t).toFloat()
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        arc.color = COLORS[active]
        arc.alpha = 200
        arc.strokeWidth = 9f * density
        canvas.drawPath(path, arc)
        arc.alpha = 255

        // seta na ponta, apontando na direção do arrasto
        val t = Math.toRadians((startAngle + sweep).toDouble())
        val dir = if (sweep >= 0f) 1.0 else -1.0
        val tx = (-a * sin(t) * dir).toFloat()
        val ty = (b * cos(t) * dir).toFloat()
        val len = sqrt(tx * tx + ty * ty).takeIf { it > 0f } ?: return
        val ux = tx / len
        val uy = ty / len
        val size = 9f * density
        path.reset()
        path.moveTo(px + ux * size, py + uy * size)
        path.lineTo(px - ux * size * 0.4f - uy * size * 0.8f, py - uy * size * 0.4f + ux * size * 0.8f)
        path.lineTo(px - ux * size * 0.4f + uy * size * 0.8f, py - uy * size * 0.4f - ux * size * 0.8f)
        path.close()
        fill.color = COLORS[active]
        canvas.drawPath(path, fill)
    }

    /** Selo no canto: eixo, sentido (horário / anti-horário) e quanto girou. */
    private fun drawBadge(canvas: Canvas) {
        val dirText = context.getString(if (sweep >= 0f) R.string.tf_rot_cw else R.string.tf_rot_ccw)
        val text = "${NAMES[active]} · $dirText · ${abs(sweep).toInt()}°"
        val pad = 8f * density
        val w = badgeText.measureText(text) + pad * 2
        val h = badgeText.textSize + pad
        val left = 6f * density
        val top = 6f * density
        labelBg.color = 0xFF0D0818.toInt()
        canvas.drawRoundRect(left, top, left + w, top + h, h / 2f, h / 2f, labelBg)
        labelBg.color = 0xFF1E1238.toInt()
        badgeText.color = COLORS[active]
        val base = top + h / 2f - (badgeText.ascent() + badgeText.descent()) / 2f
        canvas.drawText(text, left + pad, base, badgeText)
    }

    private fun drawIdleHint(canvas: Canvas) {
        val text = context.getString(R.string.tf_rot_hint)
        val base = height - 8f * density
        canvas.drawText(text, 6f * density, base, hintText)
    }

    /** Letra do eixo sobre o anel, com fundo do painel para ler bem. */
    private fun drawLabel(canvas: Canvas, axis: Int, x: Float, y: Float) {
        canvas.drawCircle(x, y, 9f * density, labelBg)
        labelText.color = COLORS[axis]
        val baseline = y - (labelText.ascent() + labelText.descent()) / 2f
        canvas.drawText(NAMES[axis], x, baseline, labelText)
    }

    // ---- Toque ----

    /** Distância aproximada (px) do ponto ao anel do eixo. */
    private fun distanceTo(axis: Int, x: Float, y: Float): Float {
        val a = ax(axis)
        val b = ay(axis)
        val dx = x - cx
        val dy = y - cy
        val f = sqrt((dx * dx) / (a * a) + (dy * dy) / (b * b))
        if (f < 1e-4f) return Float.MAX_VALUE
        val gx = dx / (a * a * f)
        val gy = dy / (b * b * f)
        val g = sqrt(gx * gx + gy * gy)
        return abs(f - 1f) / g
    }

    private fun pick(x: Float, y: Float): Int {
        val slop = 20f * density
        var best = -1
        var bestD = slop
        for (axis in 0..2) {
            if (zOnly && axis != AXIS_Z) continue
            val d = distanceTo(axis, x, y)
            if (d < bestD) {
                bestD = d
                best = axis
            }
        }
        return best
    }

    /** Ângulo do dedo no anel (graus, y para baixo = sentido horário positivo). */
    private fun angleOn(axis: Int, x: Float, y: Float): Float {
        val a = ax(axis)
        val b = ay(axis)
        return Math.toDegrees(atan2(((y - cy) / b).toDouble(), ((x - cx) / a).toDouble())).toFloat()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                active = pick(e.x, e.y)
                dragged = false
                if (active >= 0) {
                    lastAngle = angleOn(active, e.x, e.y)
                    startAngle = lastAngle
                    sweep = 0f
                    parent?.requestDisallowInterceptTouchEvent(true)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (active < 0) return true
                val now = angleOn(active, e.x, e.y)
                var d = now - lastAngle
                if (d > 180f) d -= 360f
                if (d < -180f) d += 360f
                lastAngle = now
                if (d != 0f) {
                    dragged = true
                    sweep = (sweep + d).coerceIn(-360f, 360f)
                    invalidate()
                    // Z: horário = positivo. X e Y: a metade da frente andando para a
                    // direita/cima gira no sentido positivo, por isso o sinal invertido.
                    onRotate?.invoke(active, if (active == AXIS_Z) d else -d)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (dragged) onEnd?.invoke()
                active = -1
                dragged = false
                sweep = 0f
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(e)
    }
}
