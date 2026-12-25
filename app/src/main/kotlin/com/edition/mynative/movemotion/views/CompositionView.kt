package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Área de toque da composição (o player EGL desenha por baixo). Toque seleciona, arrastar move,
 * as 8 alças redimensionam e dois dedos escalam e giram a camada selecionada.
 * A moldura acompanha a rotação da camada.
 */
class CompositionView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var layers: List<ShapeLayer> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    var selectedId: String? = null
        set(value) {
            field = value
            invalidate()
        }

    /** Camadas da seleção múltipla ("Selecionar tudo"): bordas verdes e movem juntas. */
    var multiIds: Set<String> = emptySet()
        set(value) {
            field = value
            invalidate()
        }

    /** Chamado quando o toque escolhe uma camada (ou null ao tocar no vazio). */
    var onPick: ((ShapeLayer?) -> Unit)? = null

    /** Chamado enquanto a camada é movida/redimensionada (para redesenhar o player). */
    var onChanged: (() -> Unit)? = null

    /** Chamado ao soltar depois de mudar a camada (salvar, desfazer, keyframe). */
    var onCommit: (() -> Unit)? = null

    /** Só camadas visíveis no instante atual podem ser tocadas/selecionadas. */
    var isVisibleAt: (ShapeLayer) -> Boolean = { true }

    /** Pivot Tail em edição: mostra o ponto da cauda da camada selecionada e deixa arrastá-lo. */
    var pivotEdit = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    /** Aba Girar aberta: mostra o alvo do ponto de giro da camada selecionada e deixa arrastá-lo. */
    var anchorEdit = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    /** Falso quando o cadeado está fechado: o preview só mostra, sem selecionar nem mover. */
    var editable = true

    private val density = resources.displayMetrics.density
    private val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = 1.5f * density
    }
    private val multiFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x40D63FF0
    }
    private val multiFrame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFFD63FF0.toInt()
        strokeWidth = 2f * density
    }
    private val handleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val handleEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x66000000
        strokeWidth = 1f * density
    }

    private val pivotDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1DE9A0.toInt() }
    /** Ponto FIM da dobra: verde escuro. */
    private val pivotDotEnd = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0B6B4A.toInt() }
    private val pivotLink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF1DE9A0.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2f * resources.displayMetrics.density
    }
    /** Qual ponto está sendo arrastado: 0 = início, 1 = fim. */
    private var pivotWhich = 0
    private val pivotRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = 2f * density
    }

    private enum class Mode { NONE, MOVE, RESIZE, PINCH, PIVOT, ANCHOR }

    // ---- Encaixe (ímã) ao mover: gruda no centro, nas bordas do quadro e nas outras camadas ----
    /** Posição "solta" do centro (px) durante o arrasto, antes do encaixe. */
    private var rawCx = 0f
    private var rawCy = 0f
    private var rawInit = false

    /** Mostra (ou apaga, com NaN) as linhas-guia de encaixe; usado também pela ferramenta Mover. */
    fun setGuides(x: Float, y: Float) {
        if (guideX.isNaN() && guideY.isNaN() && x.isNaN() && y.isNaN()) return
        guideX = x
        guideY = y
        invalidate()
    }

    /** Linhas-guia visíveis enquanto encaixado (px da view; NaN = sem linha). */
    private var guideX = Float.NaN
    private var guideY = Float.NaN
    private var snappedX = false
    private var snappedY = false
    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF1DE9E0.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * resources.displayMetrics.density
        pathEffect = android.graphics.DashPathEffect(
            floatArrayOf(10f * resources.displayMetrics.density, 6f * resources.displayMetrics.density), 0f
        )
    }

    /**
     * Procura o alvo mais perto (até [thr] px) entre [targets] para qualquer ponto de [refs].
     * Devolve o quanto somar à posição e o alvo; null se nada estiver perto.
     */
    private fun nearestSnap(refs: FloatArray, targets: List<Float>, thr: Float): Pair<Float, Float>? {
        var bestD = thr + 1f
        var bestShift = 0f
        var bestT = 0f
        for (r in refs) for (t in targets) {
            val d = t - r
            if (kotlin.math.abs(d) < kotlin.math.abs(bestD)) {
                bestD = d
                bestShift = d
                bestT = t
            }
        }
        return if (kotlin.math.abs(bestD) <= thr) bestShift to bestT else null
    }

    private var mode = Mode.NONE
    private var handle = -1
    private var lastX = 0f
    private var lastY = 0f
    private var modified = false
    private var multiTapOutside = false

    // pinça: estado inicial
    private var pinchDist = 1f
    private var pinchAngle = 0f
    private var pinchW = 0f
    private var pinchH = 0f
    private var pinchRot = 0f

    private fun selectedLayer(): ShapeLayer? = selectedId?.let { id -> layers.firstOrNull { it.id == id } }

    private fun pickable(l: ShapeLayer) = l.shown && isVisibleAt(l)

    // ---- Geometria em pixels (a rotação é feita no espaço de pixels) ----

    // o que o pai manda ("Mover com") entra na geometria: a moldura fica onde o objeto aparece
    private fun cx(l: ShapeLayer) = (l.x + l.w / 2f + l.link[0]) * width
    private fun cy(l: ShapeLayer) = (l.y + l.h / 2f + l.link[1]) * height
    private fun hw(l: ShapeLayer) = l.w * l.link[2] * width / 2f
    private fun hh(l: ShapeLayer) = l.h * l.link[3] * height / 2f
    private fun rot(l: ShapeLayer) = l.rotation + l.link[4]
    private fun rad(l: ShapeLayer) = Math.toRadians(rot(l).toDouble())

    /** Alças: 0 TL, 1 T, 2 TR, 3 R, 4 BR, 5 B, 6 BL, 7 L (coordenadas locais, sem rotação). */
    private fun handleLocal(i: Int, hw: Float, hh: Float, out: FloatArray) {
        when (i) {
            0 -> { out[0] = -hw; out[1] = -hh }
            1 -> { out[0] = 0f; out[1] = -hh }
            2 -> { out[0] = hw; out[1] = -hh }
            3 -> { out[0] = hw; out[1] = 0f }
            4 -> { out[0] = hw; out[1] = hh }
            5 -> { out[0] = 0f; out[1] = hh }
            6 -> { out[0] = -hw; out[1] = hh }
            else -> { out[0] = -hw; out[1] = 0f }
        }
    }

    private val tmp = FloatArray(2)

    /** Boneco (Rig): alças para girar/mover/escalar as partes direto no preview. */
    val rigOv = RigOverlay(resources.displayMetrics.density).also {
        it.onChanged = { invalidate(); onChanged?.invoke() }
        it.onCommit = { onCommit?.invoke() }
        it.onSelect = { invalidate(); onRigSelect?.invoke() }
    }
    var onRigSelect: (() -> Unit)? = null
    private var rigTouching = false

    /** Liga/desliga a edição do boneco sobre [l] (null desliga). */
    fun setRig(l: ShapeLayer?, e: LayerEffect?, rel: () -> Float) {
        rigOv.layer = l
        rigOv.effect = e
        rigOv.relTime = rel
        invalidate()
    }

    private fun rigLayer(): ShapeLayer? {
        val l = rigOv.layer ?: return null
        if (!rigOv.active || l.id != selectedId || !pickable(l)) return null
        return layers.firstOrNull { it.id == l.id }
    }

    private fun rigTouch(e: MotionEvent, l: ShapeLayer): Boolean {
        toLocal(l, e.x, e.y, tmp)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                rigTouching = rigOv.down(tmp[0], tmp[1], hw(l), hh(l))
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> if (rigTouching) {
                rigOv.move(tmp[0], tmp[1])
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (rigTouching) rigOv.up()
                rigTouching = false
                invalidate()
            }
        }
        return true
    }

    private val nullPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB4B8C2.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
    }

    /** Marca do objeto Nulo (ele não desenha nada): círculo com cruz no centro. */
    private fun drawNullMarker(canvas: Canvas, l: ShapeLayer) {
        val x = cx(l)
        val y = cy(l)
        val r = 12f * density
        canvas.drawCircle(x, y, r, nullPaint)
        canvas.drawLine(x - r * 1.6f, y, x + r * 1.6f, y, nullPaint)
        canvas.drawLine(x, y - r * 1.6f, x, y + r * 1.6f, nullPaint)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (nl in layers) if (nl.isNull && pickable(nl)) drawNullMarker(canvas, nl)
        val rl = rigLayer()
        if (rl != null) {
            val sv = canvas.save()
            canvas.rotate(rot(rl), cx(rl), cy(rl))
            canvas.translate(cx(rl), cy(rl))
            rigOv.draw(canvas, hw(rl), hh(rl))
            canvas.restoreToCount(sv)
            return
        }
        if (!guideX.isNaN()) canvas.drawLine(guideX, 0f, guideX, height.toFloat(), guidePaint)
        if (!guideY.isNaN()) canvas.drawLine(0f, guideY, width.toFloat(), guideY, guidePaint)
        if (multiIds.isNotEmpty()) {
            for (l in layers) {
                if (l.id !in multiIds || !pickable(l)) continue
                val save = canvas.save()
                canvas.rotate(rot(l), cx(l), cy(l))
                canvas.drawRect(cx(l) - hw(l), cy(l) - hh(l), cx(l) + hw(l), cy(l) + hh(l), multiFill)
                canvas.drawRect(cx(l) - hw(l), cy(l) - hh(l), cx(l) + hw(l), cy(l) + hh(l), multiFrame)
                canvas.restoreToCount(save)
            }
            return
        }
        val sel = selectedLayer() ?: return
        if (!pickable(sel)) return
        val cx = cx(sel)
        val cy = cy(sel)
        val hw = hw(sel)
        val hh = hh(sel)
        val save = canvas.save()
        canvas.rotate(rot(sel), cx, cy)
        canvas.drawRect(cx - hw, cy - hh, cx + hw, cy + hh, frame)
        val radius = 7f * density
        for (i in 0 until 8) {
            handleLocal(i, hw, hh, tmp)
            canvas.drawCircle(cx + tmp[0], cy + tmp[1], radius, handleFill)
            canvas.drawCircle(cx + tmp[0], cy + tmp[1], radius, handleEdge)
        }
        if (pivotEdit && sel.pivotOn) {
            val px = cx + (sel.pivotX - 0.5f) * 2f * hw
            val py = cy + (sel.pivotY - 0.5f) * 2f * hh
            val ex = cx + (bendEndX(sel.pivotX, sel.pivot2X, 2f * hw, 2f * hh) - 0.5f) * 2f * hw
            val ey = cy + (bendEndY(sel.pivotY, sel.pivot2Y, 2f * hw, 2f * hh) - 0.5f) * 2f * hh
            val r = 9f * density
            // linha início -> fim (o eixo da dobra)
            canvas.drawLine(px, py, ex, ey, pivotLink)
            // fim: verde escuro
            canvas.drawCircle(ex, ey, r + 3f * density, pivotRing)
            canvas.drawCircle(ex, ey, r, pivotDotEnd)
            // início: verde claro com mira
            canvas.drawCircle(px, py, r + 3f * density, pivotRing)
            canvas.drawCircle(px, py, r, pivotDot)
            canvas.drawLine(px - r * 1.8f, py, px + r * 1.8f, py, pivotRing)
            canvas.drawLine(px, py - r * 1.8f, px, py + r * 1.8f, pivotRing)
        }
        if (anchorEdit && !sel.pivotOn) {
            val ax = cx + (sel.anchorX - 0.5f) * 2f * hw
            val ay = cy + (sel.anchorY - 0.5f) * 2f * hh
            val r = 9f * density
            canvas.drawCircle(ax, ay, r + 3f * density, pivotRing)
            canvas.drawCircle(ax, ay, r, pivotDot)
            canvas.drawCircle(ax, ay, r * 0.38f, pivotRing)
            canvas.drawLine(ax - r * 1.8f, ay, ax + r * 1.8f, ay, pivotRing)
            canvas.drawLine(ax, ay - r * 1.8f, ax, ay + r * 1.8f, pivotRing)
        }
        canvas.restoreToCount(save)
        drawParentLink(canvas, sel)
    }

    private val linkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
    }

    /** Objeto ligado a um pai ("Mover com"): uma seta cinza do filho até o pai. */
    private fun drawParentLink(canvas: Canvas, child: ShapeLayer) {
        val pid = child.parentId ?: return
        val parent = layers.firstOrNull { it.id == pid } ?: return
        val x0 = cx(child)
        val y0 = cy(child)
        val x1 = cx(parent)
        val y1 = cy(parent)
        val dx = x1 - x0
        val dy = y1 - y0
        val len = Math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (len < 4f * density) return
        canvas.drawLine(x0, y0, x1, y1, linkPaint)
        // ponta da seta no pai
        val ux = dx / len
        val uy = dy / len
        val a = 9f * density
        val bx = x1 - ux * a
        val by = y1 - uy * a
        canvas.drawLine(x1, y1, bx - uy * a * 0.55f, by + ux * a * 0.55f, linkPaint)
        canvas.drawLine(x1, y1, bx + uy * a * 0.55f, by - ux * a * 0.55f, linkPaint)
    }

    /** Ponto de tela -> coordenadas locais da camada (centro na origem, sem rotação). */
    private fun toLocal(l: ShapeLayer, px: Float, py: Float, out: FloatArray) {
        val dx = px - cx(l)
        val dy = py - cy(l)
        val r = rad(l)
        val c = cos(r).toFloat()
        val s = sin(r).toFloat()
        out[0] = c * dx + s * dy
        out[1] = -s * dx + c * dy
    }

    private fun hitHandle(l: ShapeLayer, x: Float, y: Float): Int {
        toLocal(l, x, y, tmp)
        val lx = tmp[0]
        val ly = tmp[1]
        val hw = hw(l)
        val hh = hh(l)
        val slop = 22f * density
        val h = FloatArray(2)
        for (i in 0 until 8) {
            handleLocal(i, hw, hh, h)
            if (hypot(lx - h[0], ly - h[1]) <= slop) return i
        }
        return -1
    }

    private fun hitLayer(l: ShapeLayer, x: Float, y: Float): Boolean {
        // Nulo não desenha nada: sem estar selecionado só a marca do centro recebe o toque (não rouba toques dos outros)
        if (l.isNull && l.id != selectedId) {
            return Math.hypot((x - cx(l)).toDouble(), (y - cy(l)).toDouble()) <= 26f * density
        }
        toLocal(l, x, y, tmp)
        val slop = 6f * density
        return kotlin.math.abs(tmp[0]) <= hw(l) + slop && kotlin.math.abs(tmp[1]) <= hh(l) + slop
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!editable) return false
        if (rigTouching || e.actionMasked == MotionEvent.ACTION_DOWN) {
            val rl = rigLayer()
            if (rl != null && multiIds.isEmpty()) return rigTouch(e, rl)
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = e.x
                lastY = e.y
                modified = false
                rawInit = false
                guideX = Float.NaN
                guideY = Float.NaN
                snappedX = false
                snappedY = false
                parent?.requestDisallowInterceptTouchEvent(true)

                if (multiIds.isNotEmpty()) {
                    // seleção múltipla: tocar em qualquer camada marcada arrasta todas juntas
                    // (arrastar de qualquer ponto do preview move o grupo; só um toque rápido
                    // fora das camadas desfaz a seleção)
                    mode = Mode.MOVE
                    multiTapOutside = layers.none { it.id in multiIds && pickable(it) && hitLayer(it, e.x, e.y) }
                    return true
                }

                val sel = selectedLayer()?.takeIf { pickable(it) }
                if (sel != null && anchorEdit && !sel.pivotOn) {
                    toLocal(sel, e.x, e.y, tmp)
                    val ax = (sel.anchorX - 0.5f) * 2f * hw(sel)
                    val ay = (sel.anchorY - 0.5f) * 2f * hh(sel)
                    if (hypot(tmp[0] - ax, tmp[1] - ay) <= 32f * density) {
                        mode = Mode.ANCHOR
                        return true
                    }
                }
                if (sel != null && pivotEdit && sel.pivotOn) {
                    toLocal(sel, e.x, e.y, tmp)
                    val bw2 = 2f * hw(sel)
                    val bh2 = 2f * hh(sel)
                    val pvx = (sel.pivotX - 0.5f) * bw2
                    val pvy = (sel.pivotY - 0.5f) * bh2
                    val pex = (bendEndX(sel.pivotX, sel.pivot2X, bw2, bh2) - 0.5f) * bw2
                    val pey = (bendEndY(sel.pivotY, sel.pivot2Y, bw2, bh2) - 0.5f) * bh2
                    val dStart = hypot(tmp[0] - pvx, tmp[1] - pvy)
                    val dEnd = hypot(tmp[0] - pex, tmp[1] - pey)
                    val reach = 32f * density
                    if (dStart <= reach || dEnd <= reach) {
                        // pega o ponto mais perto; o início ganha se estiverem empatados (colados)
                        pivotWhich = if (dEnd < dStart) 1 else 0
                        // ao mexer num ponto o outro vira fixo (sai do modo automático)
                        if (sel.pivot2X.isNaN() || sel.pivot2Y.isNaN()) {
                            sel.pivot2X = bendEndX(sel.pivotX, sel.pivot2X, bw2, bh2)
                            sel.pivot2Y = bendEndY(sel.pivotY, sel.pivot2Y, bw2, bh2)
                        }
                        mode = Mode.PIVOT
                        return true
                    }
                }
                if (sel != null) {
                    val i = hitHandle(sel, e.x, e.y)
                    if (i >= 0) {
                        mode = Mode.RESIZE
                        handle = i
                        return true
                    }
                    if (hitLayer(sel, e.x, e.y)) {
                        mode = Mode.MOVE
                        return true
                    }
                }
                val hit = layers.lastOrNull { pickable(it) && hitLayer(it, e.x, e.y) }
                if (hit != null) {
                    onPick?.invoke(hit)
                    mode = Mode.MOVE
                } else {
                    mode = Mode.NONE
                    if (selectedId != null) onPick?.invoke(null)
                }
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                val l = if (multiIds.isNotEmpty()) null else selectedLayer()
                if (l != null && e.pointerCount == 2) {
                    mode = Mode.PINCH
                    pinchDist = max(1f, hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0)))
                    pinchAngle = Math.toDegrees(
                        atan2((e.getY(1) - e.getY(0)).toDouble(), (e.getX(1) - e.getX(0)).toDouble())
                    ).toFloat()
                    pinchW = l.w
                    pinchH = l.h
                    pinchRot = l.rotation
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (mode == Mode.PINCH) {
                    mode = Mode.NONE
                    // o dedo que sobrou não deve arrastar a camada de repente
                    lastX = e.x
                    lastY = e.y
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (width == 0 || height == 0) return true
                if (multiIds.isNotEmpty()) {
                    val dx = e.x - lastX
                    val dy = e.y - lastY
                    lastX = e.x
                    lastY = e.y
                    if (mode == Mode.MOVE && (dx != 0f || dy != 0f)) {
                        for (m in layers) {
                            if (m.id !in multiIds) continue
                            m.x += dx / width
                            m.y += dy / height
                            val mx = (m.x + m.w / 2f).coerceIn(0f, 1f)
                            val my = (m.y + m.h / 2f).coerceIn(0f, 1f)
                            m.x = mx - m.w / 2f
                            m.y = my - m.h / 2f
                        }
                        modified = true
                        invalidate()
                        onChanged?.invoke()
                    }
                    return true
                }
                val l = selectedLayer() ?: return true

                if (mode == Mode.PINCH && e.pointerCount >= 2) {
                    val dist = max(1f, hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0)))
                    val ang = Math.toDegrees(
                        atan2((e.getY(1) - e.getY(0)).toDouble(), (e.getX(1) - e.getX(0)).toDouble())
                    ).toFloat()
                    val scale = dist / pinchDist
                    val ccx = l.x + l.w / 2f
                    val ccy = l.y + l.h / 2f
                    l.w = (pinchW * scale).coerceIn(0.02f, 4f)
                    l.h = (pinchH * scale).coerceIn(0.02f, 4f)
                    l.x = ccx - l.w / 2f
                    l.y = ccy - l.h / 2f
                    l.rotation = pinchRot + (ang - pinchAngle)
                    modified = true
                    invalidate()
                    onChanged?.invoke()
                    return true
                }

                val dxPx = e.x - lastX
                val dyPx = e.y - lastY
                lastX = e.x
                lastY = e.y
                when (mode) {
                    Mode.MOVE -> {
                        // posição solta (sem ímã) acumula o dedo; o encaixe só ajusta o que é mostrado
                        if (!rawInit) {
                            rawCx = cx(l)
                            rawCy = cy(l)
                            rawInit = true
                        }
                        rawCx = (rawCx + dxPx).coerceIn(0f, width.toFloat())
                        rawCy = (rawCy + dyPx).coerceIn(0f, height.toFloat())
                        val thr = 8f * density
                        val rot = ((l.rotation % 180f) + 180f) % 180f
                        val straight = rot < 0.5f || rot > 179.5f
                        val rx = if (straight) floatArrayOf(rawCx - hw(l), rawCx, rawCx + hw(l)) else floatArrayOf(rawCx)
                        val ry = if (straight) floatArrayOf(rawCy - hh(l), rawCy, rawCy + hh(l)) else floatArrayOf(rawCy)
                        val tx = ArrayList<Float>()
                        val ty = ArrayList<Float>()
                        tx.add(0f); tx.add(width / 2f); tx.add(width.toFloat())
                        ty.add(0f); ty.add(height / 2f); ty.add(height.toFloat())
                        for (o in layers) {
                            if (o.id == l.id || !pickable(o) || o.groupId != l.groupId) continue
                            val ox = cx(o)
                            val oy = cy(o)
                            tx.add(ox)
                            ty.add(oy)
                            val orot = ((o.rotation % 180f) + 180f) % 180f
                            if (orot < 0.5f || orot > 179.5f) {
                                tx.add(ox - hw(o)); tx.add(ox + hw(o))
                                ty.add(oy - hh(o)); ty.add(oy + hh(o))
                            }
                        }
                        val sx = nearestSnap(rx, tx, thr)
                        val sy = nearestSnap(ry, ty, thr)
                        val ccx = (rawCx + (sx?.first ?: 0f)).coerceIn(0f, width.toFloat())
                        val ccy = (rawCy + (sy?.first ?: 0f)).coerceIn(0f, height.toFloat())
                        guideX = sx?.second ?: Float.NaN
                        guideY = sy?.second ?: Float.NaN
                        // um toquinho de vibração quando gruda (só na hora que encaixa, não o tempo todo)
                        if (sx != null && !snappedX || sy != null && !snappedY) {
                            performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                        }
                        snappedX = sx != null
                        snappedY = sy != null
                        l.x = ccx / width - l.w / 2f
                        l.y = ccy / height - l.h / 2f
                    }
                    Mode.RESIZE -> resize(l, dxPx, dyPx)
                    Mode.ANCHOR -> {
                        toLocal(l, e.x, e.y, tmp)
                        val w2 = 2f * hw(l)
                        val h2 = 2f * hh(l)
                        if (w2 > 0f && h2 > 0f) moveAnchor(
                            l,
                            (tmp[0] / w2 + 0.5f).coerceIn(-0.5f, 1.5f),
                            (tmp[1] / h2 + 0.5f).coerceIn(-0.5f, 1.5f)
                        )
                    }
                    Mode.PIVOT -> {
                        toLocal(l, e.x, e.y, tmp)
                        val w2 = 2f * hw(l)
                        val h2 = 2f * hh(l)
                        if (w2 > 0f && h2 > 0f) {
                            // livre: pode passar um pouco da borda da camada
                            val fx = (tmp[0] / w2 + 0.5f).coerceIn(-0.5f, 1.5f)
                            val fy = (tmp[1] / h2 + 0.5f).coerceIn(-0.5f, 1.5f)
                            if (pivotWhich == 0) {
                                l.pivotX = fx
                                l.pivotY = fy
                            } else {
                                l.pivot2X = fx
                                l.pivot2Y = fy
                            }
                            modified = true
                        }
                    }
                    else -> Unit
                }
                if (mode == Mode.PIVOT || mode == Mode.ANCHOR) {
                    invalidate()
                    onChanged?.invoke()
                } else if (mode == Mode.MOVE || mode == Mode.RESIZE) {
                    if (dxPx != 0f || dyPx != 0f) modified = true
                    invalidate()
                    onChanged?.invoke()
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (multiIds.isNotEmpty() && multiTapOutside && !modified && e.actionMasked == MotionEvent.ACTION_UP) {
                    multiTapOutside = false
                    mode = Mode.NONE
                    parent?.requestDisallowInterceptTouchEvent(false)
                    onPick?.invoke(layers.lastOrNull { pickable(it) && hitLayer(it, e.x, e.y) })
                    return true
                }
                multiTapOutside = false
                guideX = Float.NaN
                guideY = Float.NaN
                rawInit = false
                invalidate()
                val changed = modified
                mode = Mode.NONE
                handle = -1
                modified = false
                parent?.requestDisallowInterceptTouchEvent(false)
                if (changed) onCommit?.invoke()
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    /**
     * Muda o ponto de giro da camada para ([fx], [fy]) (frações da caixa). Se a camada está girada, o desvio do
     * giro muda junto; para ela não pular, a posição guardada compensa na mesma medida (só quando o movimento
     * não tem keyframes, porque senão o valor guardado é recalculado a cada instante).
     */
    private fun moveAnchor(l: ShapeLayer, fx: Float, fy: Float) {
        val a = if (height > 0) width.toFloat() / height else 1f
        val before = FloatArray(2)
        val after = FloatArray(2)
        val rotNow = l.rotation + l.link[4]
        LayerLinks.anchorShift(l.anchorX, l.anchorY, l.w * l.link[2], l.h * l.link[3], rotNow, a, before)
        l.anchorX = fx
        l.anchorY = fy
        LayerLinks.anchorShift(l.anchorX, l.anchorY, l.w * l.link[2], l.h * l.link[3], rotNow, a, after)
        if (l.keys(Track.MOVE).isEmpty()) {
            l.x += before[0] - after[0]
            l.y += before[1] - after[1]
        }
        modified = true
    }

    /** Redimensiona pela alça no espaço local; o centro se desloca junto (camada girada). */
    private fun resize(l: ShapeLayer, dxPx: Float, dyPx: Float) {
        val r = rad(l)
        val c = cos(r).toFloat()
        val s = sin(r).toFloat()
        val ldx = c * dxPx + s * dyPx
        val ldy = -s * dxPx + c * dyPx

        var left = -hw(l)
        var right = hw(l)
        var top = -hh(l)
        var bottom = hh(l)
        when (handle) {
            0 -> { left += ldx; top += ldy }
            1 -> top += ldy
            2 -> { right += ldx; top += ldy }
            3 -> right += ldx
            4 -> { right += ldx; bottom += ldy }
            5 -> bottom += ldy
            6 -> { left += ldx; bottom += ldy }
            7 -> left += ldx
        }
        val minW = 0.04f * width
        val minH = 0.04f * height
        val movesLeft = handle == 0 || handle == 6 || handle == 7
        val movesTop = handle == 0 || handle == 1 || handle == 2
        if (right - left < minW) {
            if (movesLeft) left = right - minW else right = left + minW
        }
        if (bottom - top < minH) {
            if (movesTop) top = bottom - minH else bottom = top + minH
        }
        val lcx = (left + right) / 2f
        val lcy = (top + bottom) / 2f
        val newCx = cx(l) + c * lcx - s * lcy
        val newCy = cy(l) + s * lcx + c * lcy
        val newW = right - left
        val newH = bottom - top
        l.w = newW / width
        l.h = newH / height
        l.x = (newCx - newW / 2f) / width
        l.y = (newCy - newH / 2f) / height
    }
}
