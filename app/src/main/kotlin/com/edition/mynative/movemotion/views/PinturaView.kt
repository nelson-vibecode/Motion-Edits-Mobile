package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Tela de pintura de uma parte recortada. Mostra o objeto apagado ao fundo ([ref]), a parte recortada ([part]) por cima
 * e a pintura nova ([layer], com a transparência dela) por cima de tudo.
 * Ferramentas: pincel, borracha (só apaga a pintura), conta-gotas e "Auto" (preenche por onde o dedo passa com a cor do entorno).
 * Facilitadores do celular: mira deslocada (o pincel pinta acima do dedo) e suavização do traço.
 * Dois dedos: zoom e mover.
 */
class PinturaView(context: Context, private val ref: Bitmap, private val part: Bitmap) : View(context) {

    companion object {
        const val BRUSH = 0
        const val ERASER = 1
        const val PICK = 2
        const val AUTO = 3
        private const val MAX_UNDO = 8
    }

    var tool = BRUSH
        set(v) {
            field = v
            invalidate()
        }
    var color = Color.WHITE
    var size = 24f // px da imagem
    var stabilizer = 0.4f // 0 a 0,92: quanto o traço demora para alcançar o dedo
    var aimOffset = false
    var onPick: ((Int) -> Unit)? = null
    var onMessage: ((String) -> Unit)? = null
    var onHistory: (() -> Unit)? = null

    private val iw = ref.width
    private val ih = ref.height
    private val ks = min(1f, 1024f / max(iw, ih))
    private val lw = max(1, (iw * ks).roundToInt())
    private val lh = max(1, (ih * ks).roundToInt())
    private val layer = Bitmap.createBitmap(lw, lh, Bitmap.Config.ARGB_8888)
    private val layerCanvas = Canvas(layer)
    private val partSmall: Bitmap = Bitmap.createScaledBitmap(part, lw, lh, true)
    private var foot: Bitmap? = null
    private var footCanvas: Canvas? = null

    private val undoList = ArrayList<Bitmap>()
    private val redoList = ArrayList<Bitmap>()
    private var pending: Bitmap? = null

    private val m = Matrix()
    private val inv = Matrix()
    private val vals = FloatArray(9)
    private var fitted = false
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val refPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 80 }
    private val brushPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val footTint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = PorterDuffColorFilter(0xFFD63FF0.toInt(), PorterDuff.Mode.SRC_IN)
        alpha = 130
    }
    private val dst = RectF(0f, 0f, iw.toFloat(), ih.toFloat())
    private val density = resources.displayMetrics.density

    // estado do traço
    private var stroking = false
    private var multi = false
    private var changed = false
    private var sx = 0f
    private var sy = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var aimX = 0f
    private var aimY = 0f
    private var touching = false
    private var fingerX = 0f
    private var fingerY = 0f
    private var lastFx = 0f
    private var lastFy = 0f
    private var dirty = RectF()
    private var hasDirty = false

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            m.getValues(vals)
            val cur = vals[Matrix.MSCALE_X]
            val f = (cur * d.scaleFactor).coerceIn(0.2f, 30f) / cur
            m.postScale(f, f, d.focusX, d.focusY)
            invalidate()
            return true
        }
    })

    val canUndo get() = undoList.isNotEmpty()
    val canRedo get() = redoList.isNotEmpty()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (!fitted && w > 0 && h > 0) {
            val s = min(w.toFloat() / iw, h.toFloat() / ih)
            m.reset()
            m.postScale(s, s)
            m.postTranslate((w - iw * s) / 2f, (h - ih * s) / 2f)
            fitted = true
        }
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.parseColor("#120A20"))
        c.save()
        c.concat(m)
        c.drawBitmap(ref, null, dst, refPaint)
        c.drawBitmap(part, null, dst, paint)
        c.drawBitmap(layer, null, dst, paint)
        foot?.let { if (tool == AUTO) c.drawBitmap(it, null, dst, footTint) }
        if (touching && tool != PICK) {
            m.getValues(vals)
            val s = vals[Matrix.MSCALE_X]
            cursorPaint.strokeWidth = 2f * density / s
            cursorPaint.color = Color.BLACK
            c.drawCircle(aimX, aimY, size / 2f + 1f / s, cursorPaint)
            cursorPaint.color = Color.WHITE
            c.drawCircle(aimX, aimY, size / 2f, cursorPaint)
        }
        c.restore()
        if (touching && aimOffset && tool != PICK) {
            val p = floatArrayOf(aimX, aimY)
            m.mapPoints(p)
            cursorPaint.strokeWidth = 1.5f * density
            cursorPaint.color = 0xAAFFFFFF.toInt()
            c.drawLine(fingerX, fingerY, p[0], p[1], cursorPaint)
        }
    }

    // ---- coordenadas ----

    /** Toque na tela -> ponto na imagem (com a mira deslocada, o ponto fica acima do dedo). */
    private fun toImage(x: Float, y: Float): FloatArray {
        val p = floatArrayOf(x, if (aimOffset) y - 64f * density else y)
        m.invert(inv)
        inv.mapPoints(p)
        return p
    }

    // ---- gestos ----

    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaler.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                multi = false
                parent?.requestDisallowInterceptTouchEvent(true)
                startStroke(e.x, e.y)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                multi = true
                cancelStroke()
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
                } else if (stroking && !multi) {
                    moveStroke(e.x, e.y)
                }
            }
            MotionEvent.ACTION_UP -> {
                if (stroking && !multi) endStroke(e.x, e.y)
                touching = false
                invalidate()
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelStroke()
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }

    private fun focus(e: MotionEvent, skip: Int): FloatArray {
        var fx = 0f
        var fy = 0f
        var n = 0
        for (i in 0 until e.pointerCount) {
            if (i == skip) continue
            fx += e.getX(i)
            fy += e.getY(i)
            n++
        }
        return if (n == 0) floatArrayOf(0f, 0f) else floatArrayOf(fx / n, fy / n)
    }

    // ---- traço ----

    private fun startStroke(x: Float, y: Float) {
        touching = true
        fingerX = x
        fingerY = y
        val p = toImage(x, y)
        aimX = p[0]
        aimY = p[1]
        stroking = true
        changed = false
        hasDirty = false
        if (tool == PICK) {
            pickAt(p[0], p[1])
            invalidate()
            return
        }
        pending = layer.copy(Bitmap.Config.ARGB_8888, false)
        sx = p[0] * ks
        sy = p[1] * ks
        lastX = sx
        lastY = sy
        segment(sx, sy, sx, sy)
        invalidate()
    }

    private fun moveStroke(x: Float, y: Float) {
        fingerX = x
        fingerY = y
        val p = toImage(x, y)
        aimX = p[0]
        aimY = p[1]
        if (tool == PICK) {
            pickAt(p[0], p[1])
            invalidate()
            return
        }
        val tx = p[0] * ks
        val ty = p[1] * ks
        val k = 1f - stabilizer.coerceIn(0f, 0.92f)
        sx += (tx - sx) * k
        sy += (ty - sy) * k
        segment(lastX, lastY, sx, sy)
        lastX = sx
        lastY = sy
        invalidate()
    }

    private fun endStroke(x: Float, y: Float) {
        stroking = false
        if (tool == PICK) {
            invalidate()
            return
        }
        // o traço suavizado alcança o ponto onde o dedo parou
        val p = toImage(x, y)
        segment(lastX, lastY, p[0] * ks, p[1] * ks)
        if (tool == AUTO) autoFill()
        val snap = pending
        pending = null
        if (changed && snap != null) {
            undoList.add(snap)
            if (undoList.size > MAX_UNDO) undoList.removeAt(0).recycle()
            for (b in redoList) b.recycle()
            redoList.clear()
            onHistory?.invoke()
        } else {
            snap?.recycle()
        }
        invalidate()
    }

    private fun cancelStroke() {
        if (!stroking) return
        stroking = false
        touching = false
        val snap = pending
        pending = null
        if (snap != null) {
            if (tool != AUTO) restore(snap)
            snap.recycle()
        }
        foot?.eraseColor(0)
        invalidate()
    }

    private fun segment(x0: Float, y0: Float, x1: Float, y1: Float) {
        val w = max(1f, size * ks)
        brushPaint.strokeWidth = w
        when (tool) {
            BRUSH -> {
                brushPaint.xfermode = null
                brushPaint.color = color
                layerCanvas.drawLine(x0, y0, x1, y1, brushPaint)
            }
            ERASER -> {
                brushPaint.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
                brushPaint.color = Color.BLACK
                layerCanvas.drawLine(x0, y0, x1, y1, brushPaint)
                brushPaint.xfermode = null
            }
            AUTO -> {
                if (foot == null) {
                    foot = Bitmap.createBitmap(lw, lh, Bitmap.Config.ARGB_8888)
                    footCanvas = Canvas(foot!!)
                }
                brushPaint.xfermode = null
                brushPaint.color = Color.WHITE
                footCanvas!!.drawLine(x0, y0, x1, y1, brushPaint)
            }
        }
        changed = true
        val half = w / 2f + 2f
        val r = RectF(min(x0, x1) - half, min(y0, y1) - half, max(x0, x1) + half, max(y0, y1) + half)
        if (hasDirty) dirty.union(r) else {
            dirty = r
            hasDirty = true
        }
    }

    // ---- conta-gotas ----

    private fun over(src: Int, dstC: Int): Int {
        val sa = (src ushr 24) / 255f
        if (sa >= 0.999f) return src
        val da = (dstC ushr 24) / 255f
        val oa = sa + da * (1f - sa)
        if (oa <= 0f) return 0
        fun ch(s: Int, d: Int) = ((s * sa + d * da * (1f - sa)) / oa).roundToInt().coerceIn(0, 255)
        return ((oa * 255f).roundToInt() shl 24) or
            (ch((src shr 16) and 255, (dstC shr 16) and 255) shl 16) or
            (ch((src shr 8) and 255, (dstC shr 8) and 255) shl 8) or
            ch(src and 255, dstC and 255)
    }

    private fun pickAt(ix: Float, iy: Float) {
        val x = ix.toInt().coerceIn(0, iw - 1)
        val y = iy.toInt().coerceIn(0, ih - 1)
        val lx = (ix * ks).toInt().coerceIn(0, lw - 1)
        val ly = (iy * ks).toInt().coerceIn(0, lh - 1)
        var c = ref.getPixel(x, y)
        c = over(part.getPixel(x, y), c)
        c = over(layer.getPixel(lx, ly), c)
        if ((c ushr 24) > 0) onPick?.invoke(c or (0xFF shl 24))
    }

    // ---- "Auto": preenche pelo entorno ----

    private fun autoFill() {
        val ft = foot ?: return
        if (!hasDirty) return
        val pad = 14
        val x0 = (dirty.left.toInt() - pad).coerceIn(0, lw - 1)
        val y0 = (dirty.top.toInt() - pad).coerceIn(0, lh - 1)
        val x1 = (dirty.right.toInt() + pad).coerceIn(x0 + 1, lw)
        val y1 = (dirty.bottom.toInt() + pad).coerceIn(y0 + 1, lh)
        val bw = x1 - x0
        val bh = y1 - y0
        val n = bw * bh
        val fp = IntArray(n)
        ft.getPixels(fp, 0, bw, x0, y0, bw, bh)
        // o que já existe nessa caixa: parte recortada + pintura
        val cmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val cc = Canvas(cmp)
        cc.translate(-x0.toFloat(), -y0.toFloat())
        cc.drawBitmap(partSmall, 0f, 0f, null)
        cc.drawBitmap(layer, 0f, 0f, null)
        val px = IntArray(n)
        cmp.getPixels(px, 0, bw, 0, 0, bw, bh)
        cmp.recycle()

        val inR = BooleanArray(n)
        var cnt = 0
        for (i in 0 until n) if ((fp[i] ushr 24) > 40) {
            inR[i] = true
            cnt++
        }
        if (cnt == 0) {
            ft.eraseColor(0)
            return
        }
        // fontes: pixels opacos em volta da área (sem os muito escuros, que são traços de contorno)
        val isS = BooleanArray(n)
        val lums = ArrayList<Float>()
        for (i in 0 until n) {
            if (inR[i] || (px[i] ushr 24) < 200) continue
            isS[i] = true
            lums.add(lum(px[i]))
        }
        if (lums.isEmpty()) {
            onMessage?.invoke("Não há cor em volta para preencher")
            ft.eraseColor(0)
            pending?.let { restoreKeep(it) }
            changed = false
            return
        }
        lums.sort()
        val med = lums[lums.size / 2]
        if (med > 0.35f) for (i in 0 until n) if (isS[i] && lum(px[i]) < 0.72f * med) isS[i] = false
        val r = FloatArray(n)
        val g = FloatArray(n)
        val b = FloatArray(n)
        val known = BooleanArray(n)
        val queue = IntArray(n)
        var head = 0
        var tail = 0
        for (i in 0 until n) if (isS[i]) {
            r[i] = ((px[i] shr 16) and 255).toFloat()
            g[i] = ((px[i] shr 8) and 255).toFloat()
            b[i] = (px[i] and 255).toFloat()
            known[i] = true
            queue[tail++] = i
        }
        if (tail == 0) {
            ft.eraseColor(0)
            changed = false
            return
        }
        // 1) cada pixel da área começa com a cor da fonte mais próxima
        while (head < tail) {
            val i = queue[head++]
            val x = i % bw
            val y = i / bw
            for (k in 0 until 4) {
                val j = when (k) {
                    0 -> if (x > 0) i - 1 else -1
                    1 -> if (x < bw - 1) i + 1 else -1
                    2 -> if (y > 0) i - bw else -1
                    else -> if (y < bh - 1) i + bw else -1
                }
                if (j < 0 || !inR[j] || known[j]) continue
                r[j] = r[i]; g[j] = g[i]; b[j] = b[i]
                known[j] = true
                queue[tail++] = j
            }
        }
        // 2) suaviza: cada pixel vira a média dos vizinhos (as fontes ficam fixas)
        repeat(40) {
            for (y in 0 until bh) for (x in 0 until bw) {
                val i = y * bw + x
                if (!inR[i] || !known[i]) continue
                var sr = 0f
                var sg = 0f
                var sb = 0f
                var c = 0
                for (k in 0 until 4) {
                    val j = when (k) {
                        0 -> if (x > 0) i - 1 else -1
                        1 -> if (x < bw - 1) i + 1 else -1
                        2 -> if (y > 0) i - bw else -1
                        else -> if (y < bh - 1) i + bw else -1
                    }
                    if (j < 0 || !(isS[j] || (inR[j] && known[j]))) continue
                    sr += r[j]; sg += g[j]; sb += b[j]
                    c++
                }
                if (c > 0) {
                    r[i] = sr / c
                    g[i] = sg / c
                    b[i] = sb / c
                }
            }
        }
        // 3) grava na pintura (a borda do traço entra com a transparência dele)
        val out = IntArray(n)
        layer.getPixels(out, 0, bw, x0, y0, bw, bh)
        for (i in 0 until n) {
            if (!inR[i] || !known[i]) continue
            val a = (fp[i] ushr 24)
            val col = (a shl 24) or (r[i].roundToInt().coerceIn(0, 255) shl 16) or
                (g[i].roundToInt().coerceIn(0, 255) shl 8) or b[i].roundToInt().coerceIn(0, 255)
            out[i] = over(col, out[i])
        }
        layer.setPixels(out, 0, bw, x0, y0, bw, bh)
        ft.eraseColor(0)
    }

    private fun lum(c: Int): Float =
        (0.299f * ((c shr 16) and 255) + 0.587f * ((c shr 8) and 255) + 0.114f * (c and 255)) / 255f

    // ---- histórico ----

    private fun restore(bmp: Bitmap) {
        layerCanvas.drawColor(0, PorterDuff.Mode.CLEAR)
        layerCanvas.drawBitmap(bmp, 0f, 0f, null)
    }

    private fun restoreKeep(bmp: Bitmap) = restore(bmp)

    fun undo() {
        if (undoList.isEmpty()) return
        redoList.add(layer.copy(Bitmap.Config.ARGB_8888, false))
        val b = undoList.removeAt(undoList.size - 1)
        restore(b)
        b.recycle()
        onHistory?.invoke()
        invalidate()
    }

    fun redo() {
        if (redoList.isEmpty()) return
        undoList.add(layer.copy(Bitmap.Config.ARGB_8888, false))
        val b = redoList.removeAt(redoList.size - 1)
        restore(b)
        b.recycle()
        onHistory?.invoke()
        invalidate()
    }

    fun clearAll() {
        if (!hasPaint()) return
        undoList.add(layer.copy(Bitmap.Config.ARGB_8888, false))
        if (undoList.size > MAX_UNDO) undoList.removeAt(0).recycle()
        for (b in redoList) b.recycle()
        redoList.clear()
        layerCanvas.drawColor(0, PorterDuff.Mode.CLEAR)
        onHistory?.invoke()
        invalidate()
    }

    fun hasPaint(): Boolean {
        val px = IntArray(lw * lh)
        layer.getPixels(px, 0, lw, 0, 0, lw, lh)
        for (p in px) if ((p ushr 24) > 8) return true
        return false
    }

    /** A pintura no tamanho do objeto (transparente onde não há tinta). */
    fun exportPaint(): Bitmap = Bitmap.createScaledBitmap(layer, iw, ih, true)
}
