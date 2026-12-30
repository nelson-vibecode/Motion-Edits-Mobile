package com.edition.mynative.movemotion

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Desenho vetorial com MIRA: a mira fica parada no centro da tela e você arrasta o desenho por baixo dela até o alvo
 * ficar certo; o botão "+ Ponto" põe o ponto exatamente na mira. Pontos retos ou suaves (curva), fechar a forma,
 * mover pontos e alças, zoom, cor e contorno. Devolve [RESULT_OK] com "vec_path" (PNG do desenho, recortado no
 * tamanho dele) e "vec_box" (esquerda, topo, largura, altura em fração da composição).
 * Extras de entrada: "comp_w" e "comp_h" (tamanho da composição em pixels).
 */
class VectorEditorActivity : AppCompatActivity() {

    private lateinit var canvasView: VectorCanvasView
    private lateinit var smoothBtn: Button
    private lateinit var moveBtn: Button
    private lateinit var previewBtn: Button
    private lateinit var infoText: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun styleBtn(b: Button, selected: Boolean = false, primary: Boolean = false) {
        val d = GradientDrawable()
        d.cornerRadius = dp(12).toFloat()
        when {
            primary -> {
                d.setColor(Color.parseColor("#7C3AED"))
                d.setStroke(dp(1), Color.parseColor("#D63FF0"))
            }
            selected -> {
                d.setColor(Color.parseColor("#5B2E96"))
                d.setStroke(dp(2), Color.parseColor("#D63FF0"))
            }
            else -> {
                d.setColor(Color.parseColor("#1A1030"))
                d.setStroke(dp(1), Color.parseColor("#3B1766"))
            }
        }
        b.background = d
        b.stateListAnimator = null
        b.isAllCaps = false
        b.textSize = 13f
        b.minHeight = 0
        b.minimumHeight = 0
        b.setPadding(dp(8), dp(6), dp(8), dp(6))
        b.setTextColor(if (selected || primary) Color.WHITE else Color.parseColor("#E9C6FF"))
    }

    private fun btn(label: String, weight: Float = 1f, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = label
        styleBtn(b)
        b.setOnClickListener { onClick() }
        b.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight).apply {
            setMargins(dp(3), dp(3), dp(3), dp(3))
        }
        return b
    }

    private val palette = intArrayOf(
        0, Color.WHITE, Color.BLACK, 0xFFE53935.toInt(), 0xFFFB8C00.toInt(), 0xFFFDD835.toInt(), 0xFF43A047.toInt(),
        0xFF00ACC1.toInt(), 0xFF1E88E5.toInt(), 0xFF5E35B1.toInt(), 0xFFD63FF0.toInt(), 0xFFEC407A.toInt(), 0xFF8D6E63.toInt()
    )

    private fun paletteRow(title: String, current: Int, onPick: (Int) -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }
        row.addView(TextView(this).apply {
            text = title
            setTextColor(Color.parseColor("#E9C6FF"))
            textSize = 12f
        }, LinearLayout.LayoutParams(dp(70), ViewGroup.LayoutParams.WRAP_CONTENT))
        val scroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val inner = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val dots = ArrayList<TextView>()
        fun paint(sel: Int) {
            dots.forEachIndexed { i, t ->
                val d = GradientDrawable()
                d.shape = GradientDrawable.OVAL
                d.setColor(if (palette[i] == 0) Color.parseColor("#1A1030") else palette[i])
                d.setStroke(if (palette[i] == sel) dp(3) else dp(1), if (palette[i] == sel) Color.parseColor("#D63FF0") else Color.parseColor("#6B5A8A"))
                t.background = d
            }
        }
        palette.forEach { c ->
            val t = TextView(this).apply {
                text = if (c == 0) "✕" else ""
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#E9C6FF"))
                textSize = 13f
                setOnClickListener {
                    onPick(c)
                    paint(c)
                }
            }
            dots.add(t)
            inner.addView(t, LinearLayout.LayoutParams(dp(30), dp(30)).apply { setMargins(dp(3), dp(2), dp(3), dp(2)) })
        }
        paint(current)
        scroll.addView(inner)
        row.addView(scroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return row
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cw = intent.getFloatExtra("comp_w", 1920f).coerceAtLeast(16f)
        val ch = intent.getFloatExtra("comp_h", 1080f).coerceAtLeast(16f)
        canvasView = VectorCanvasView(this, cw, ch)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0612"))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            insets
        }

        // barra de cima
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0B0614"))
            setPadding(dp(6), 0, dp(8), 0)
        }
        bar.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_back)
            setBackgroundResource(android.R.color.transparent)
            contentDescription = "Voltar"
            setOnClickListener { confirmExit() }
        }, LinearLayout.LayoutParams(dp(44), dp(48)))
        bar.addView(TextView(this).apply {
            text = "Desenho vetorial"
            setTextColor(Color.WHITE)
            textSize = 16f
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val done = Button(this).apply {
            text = "Pronto"
            styleBtn(this, primary = true)
            setOnClickListener { finishWithShape() }
        }
        bar.addView(done, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)))
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))

        // área do desenho com os botões de zoom por cima
        val stage = FrameLayout(this)
        stage.addView(canvasView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        infoText = TextView(this).apply {
            setTextColor(Color.parseColor("#B9B0C9"))
            textSize = 11f
            setPadding(dp(8), dp(4), dp(8), 0)
        }
        stage.addView(infoText, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START))
        val zoomCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun zbtn(t: String, f: () -> Unit) {
            val b = Button(this)
            b.text = t
            styleBtn(b)
            b.textSize = 16f
            b.setOnClickListener { f() }
            zoomCol.addView(b, LinearLayout.LayoutParams(dp(44), dp(44)).apply { setMargins(0, dp(3), 0, dp(3)) })
        }
        zbtn("+") { canvasView.zoomBy(1.5f) }
        zbtn("−") { canvasView.zoomBy(1f / 1.5f) }
        zbtn("⌂") { canvasView.fit() }
        stage.addView(zoomCol, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = dp(6) })
        root.addView(stage, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // ferramentas
        val tools = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B0614"))
            setPadding(dp(4), dp(2), dp(4), dp(4))
        }
        val r1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val add = btn("＋ Ponto na mira", 2f) {
            canvasView.addPointAtCross()?.let { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() }
        }
        styleBtn(add, primary = true)
        add.textSize = 15f
        r1.addView(add)
        r1.addView(btn("Desfazer") { canvasView.undo() })
        r1.addView(btn("Fechar") {
            Toast.makeText(this, canvasView.closePath() ?: "Forma fechada", Toast.LENGTH_SHORT).show()
        })
        previewBtn = btn("Prévia") { canvasView.fullPreview = !canvasView.fullPreview; canvasView.invalidate(); refreshTools() }
        r1.addView(previewBtn)
        tools.addView(r1)
        val r2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        smoothBtn = btn("Ponto: reto") { canvasView.toggleSmooth() }
        moveBtn = btn("Mover: desligado") { canvasView.moveMode = !canvasView.moveMode; refreshTools() }
        r2.addView(smoothBtn)
        r2.addView(moveBtn)
        r2.addView(btn("Apagar ponto") { canvasView.deleteSelected() })
        tools.addView(r2)
        tools.addView(paletteRow("Preencher", canvasView.fillColor) { canvasView.fillColor = it; canvasView.invalidate() })
        tools.addView(paletteRow("Contorno", canvasView.strokeColor) { canvasView.strokeColor = it; canvasView.invalidate() })
        val widthRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), 0, dp(6), 0)
        }
        widthRow.addView(TextView(this).apply {
            text = "Espessura"
            setTextColor(Color.parseColor("#E9C6FF"))
            textSize = 12f
        }, LinearLayout.LayoutParams(dp(70), ViewGroup.LayoutParams.WRAP_CONTENT))
        val sb = SeekBar(this).apply {
            max = 100
            progress = 20
            progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#D63FF0"))
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#E9C6FF"))
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#3B1766"))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    canvasView.setStrokeProgress(p)
                }

                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        canvasView.setStrokeProgress(20)
        widthRow.addView(sb, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        tools.addView(widthRow)
        root.addView(tools, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        canvasView.onStateChanged = { refreshTools() }
        setContentView(root)
        refreshTools()
    }

    private fun refreshTools() {
        smoothBtn.text = if (canvasView.nextSmooth) "Ponto: suave" else "Ponto: reto"
        styleBtn(smoothBtn, selected = canvasView.nextSmooth)
        moveBtn.text = if (canvasView.moveMode) "Mover: ligado" else "Mover: desligado"
        styleBtn(moveBtn, selected = canvasView.moveMode)
        previewBtn.text = if (canvasView.fullPreview) "Voltar" else "Prévia"
        styleBtn(previewBtn, selected = canvasView.fullPreview)
        infoText.text = canvasView.statusText()
    }

    private fun confirmExit() {
        if (!canvasView.hasPoints()) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        AlertDialog.Builder(this)
            .setMessage("Descartar este desenho?")
            .setNegativeButton("Continuar desenhando", null)
            .setPositiveButton("Descartar") { _, _ ->
                setResult(RESULT_CANCELED)
                finish()
            }
            .show()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        confirmExit()
    }

    private fun finishWithShape() {
        if (canvasView.pointCount() < 2) {
            Toast.makeText(this, "Coloque pelo menos 2 pontos", Toast.LENGTH_SHORT).show()
            return
        }
        if (canvasView.fillColor == 0 && canvasView.strokeColor == 0) {
            Toast.makeText(this, "Escolha uma cor de preenchimento ou de contorno", Toast.LENGTH_SHORT).show()
            return
        }
        val dir = File(cacheDir, "vectors").apply { mkdirs() }
        val file = File(dir, UUID.randomUUID().toString() + ".png")
        val box = canvasView.bake(file)
        if (box == null) {
            Toast.makeText(this, "Não deu para criar o desenho", Toast.LENGTH_SHORT).show()
            return
        }
        setResult(RESULT_OK, Intent().putExtra("vec_path", file.absolutePath).putExtra("vec_box", box))
        finish()
    }
}

/** Um ponto do desenho. As alças ([ix],[iy] de entrada e [ox],[oy] de saída) são distâncias a partir do ponto. */
class VNode(var x: Float, var y: Float, var smooth: Boolean) {
    var manual = false
    var ix = 0f
    var iy = 0f
    var ox = 0f
    var oy = 0f

    fun copyNode(): VNode = VNode(x, y, smooth).also {
        it.manual = manual
        it.ix = ix
        it.iy = iy
        it.ox = ox
        it.oy = oy
    }
}

/**
 * A tela do desenho. O mundo é em pixels da composição; a câmera olha para ([camX], [camY]) e esse ponto fica
 * sempre embaixo da mira (centro da tela).
 */
class VectorCanvasView(context: Context, private val compW: Float, private val compH: Float) : View(context) {

    private val density = resources.displayMetrics.density
    val nodes = ArrayList<VNode>()
    var closed = false
    private var selected = -1

    var fillColor = 0xFFD63FF0.toInt()
    var strokeColor = Color.WHITE
    private var strokeW = 10f
    var nextSmooth = false
    var moveMode = false
    var onStateChanged: (() -> Unit)? = null

    /** Prévia em tela cheia: só o resultado final, sem pontos, grade nem mira. */
    var fullPreview = false
    private val miniRect = RectF()
    private var miniDown = false
    private val checkerPaint: Paint by lazy {
        val t = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        t.setPixel(0, 0, 0xFF2A2342.toInt()); t.setPixel(1, 1, 0xFF2A2342.toInt())
        t.setPixel(1, 0, 0xFF1C1631.toInt()); t.setPixel(0, 1, 0xFF1C1631.toInt())
        // cada quadradinho do tabuleiro tem 32 px da composição
        Paint().apply {
            shader = android.graphics.BitmapShader(
                Bitmap.createScaledBitmap(t, 64, 64, false),
                android.graphics.Shader.TileMode.REPEAT, android.graphics.Shader.TileMode.REPEAT
            )
        }
    }

    private var camX = compW / 2f
    private var camY = compH / 2f
    private var zoom = 1f
    private var fitted = false

    private class Snap(val nodes: List<VNode>, val closed: Boolean, val selected: Int)

    private val undoStack = ArrayList<Snap>()

    private val accent = 0xFFD63FF0.toInt()
    private val pagePaint = Paint().apply { color = 0xFF1B1330.toInt() }
    private val pageLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF6B5A8A.toInt()
        strokeWidth = 1.5f * density
    }
    private val gridPaint = Paint().apply { color = 0xFF2A1E47.toInt(); strokeWidth = 1f }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val uiPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE9C6FF.toInt()
        textSize = 11f * density
    }

    // ---------- câmera ----------

    private fun sx(x: Float) = (x - camX) * zoom + width / 2f
    private fun sy(y: Float) = (y - camY) * zoom + height / 2f
    private fun wx(sx: Float) = (sx - width / 2f) / zoom + camX
    private fun wy(sy: Float) = (sy - height / 2f) / zoom + camY

    fun fit() {
        if (width <= 0) return
        zoom = min(width / compW, height / compH) * 0.9f
        camX = compW / 2f
        camY = compH / 2f
        invalidate()
        onStateChanged?.invoke()
    }

    fun zoomBy(f: Float) {
        zoom = (zoom * f).coerceIn(0.03f, 80f)
        invalidate()
        onStateChanged?.invoke()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!fitted && w > 0 && h > 0) {
            fitted = true
            fit()
        }
    }

    fun setStrokeProgress(p: Int) {
        strokeW = p / 100f * 0.04f * max(compW, compH)
        invalidate()
    }

    // ---------- pontos ----------

    fun hasPoints() = nodes.isNotEmpty()
    fun pointCount() = nodes.size

    private fun pushUndo() {
        undoStack.add(Snap(nodes.map { it.copyNode() }, closed, selected))
        if (undoStack.size > 120) undoStack.removeAt(0)
    }

    fun undo() {
        val s = undoStack.removeLastOrNull() ?: return
        nodes.clear()
        nodes.addAll(s.nodes)
        closed = s.closed
        selected = s.selected
        invalidate()
        onStateChanged?.invoke()
    }

    private fun handles(i: Int): FloatArray {
        val n = nodes[i]
        if (!n.smooth) return floatArrayOf(0f, 0f, 0f, 0f)
        if (n.manual) return floatArrayOf(n.ix, n.iy, n.ox, n.oy)
        val cnt = nodes.size
        val prev = if (i > 0) nodes[i - 1] else if (closed && cnt > 1) nodes[cnt - 1] else null
        val next = if (i < cnt - 1) nodes[i + 1] else if (closed && cnt > 1) nodes[0] else null
        if (prev != null && next != null) {
            val tx = (next.x - prev.x) / 6f
            val ty = (next.y - prev.y) / 6f
            return floatArrayOf(-tx, -ty, tx, ty)
        }
        if (next != null) return floatArrayOf(0f, 0f, (next.x - n.x) / 3f, (next.y - n.y) / 3f)
        if (prev != null) return floatArrayOf((prev.x - n.x) / 3f, (prev.y - n.y) / 3f, 0f, 0f)
        return floatArrayOf(0f, 0f, 0f, 0f)
    }

    fun buildPath(): Path {
        val p = Path()
        if (nodes.isEmpty()) return p
        p.moveTo(nodes[0].x, nodes[0].y)
        val n = nodes.size
        val segs = if (closed) n else n - 1
        for (i in 0 until segs) {
            val j = (i + 1) % n
            val a = nodes[i]
            val b = nodes[j]
            val ha = handles(i)
            val hb = handles(j)
            p.cubicTo(a.x + ha[2], a.y + ha[3], b.x + hb[0], b.y + hb[1], b.x, b.y)
        }
        if (closed) p.close()
        return p
    }

    private fun nearestNode(wxp: Float, wyp: Float, radiusDp: Float): Int {
        var best = -1
        var bd = radiusDp * density / zoom
        for (i in nodes.indices) {
            val d = hypot(nodes[i].x - wxp, nodes[i].y - wyp)
            if (d <= bd) {
                bd = d
                best = i
            }
        }
        return best
    }

    /** Coloca um ponto na mira. Perto de um ponto: seleciona; perto do primeiro: fecha. Forma fechada: entra na linha. */
    fun addPointAtCross(): String? {
        val x = camX
        val y = camY
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        val near = nearestNode(x, y, 18f)
        if (near >= 0) {
            if (near == 0 && nodes.size >= 3 && !closed) {
                pushUndo()
                closed = true
                selected = 0
                changed()
                return "Forma fechada"
            }
            selected = near
            changed()
            return "Ponto selecionado"
        }
        if (closed) {
            val seg = nearestSegment(x, y)
            if (seg < 0) return "Aproxime a mira da linha para colocar um ponto nela"
            pushUndo()
            nodes.add(seg + 1, VNode(x, y, nextSmooth))
            selected = seg + 1
            changed()
            return null
        }
        pushUndo()
        nodes.add(VNode(x, y, nextSmooth))
        selected = nodes.size - 1
        changed()
        return null
    }

    /** Índice do trecho da linha mais perto de ([px],[py]) (até 24 dp), ou -1. */
    private fun nearestSegment(px: Float, py: Float): Int {
        val n = nodes.size
        var best = -1
        var bd = 24f * density / zoom
        for (i in 0 until n) {
            val j = (i + 1) % n
            val a = nodes[i]
            val b = nodes[j]
            val ha = handles(i)
            val hb = handles(j)
            for (k in 0..24) {
                val t = k / 24f
                val u = 1f - t
                val x = u * u * u * a.x + 3 * u * u * t * (a.x + ha[2]) + 3 * u * t * t * (b.x + hb[0]) + t * t * t * b.x
                val y = u * u * u * a.y + 3 * u * u * t * (a.y + ha[3]) + 3 * u * t * t * (b.y + hb[1]) + t * t * t * b.y
                val d = hypot(x - px, y - py)
                if (d < bd) {
                    bd = d
                    best = i
                }
            }
        }
        return best
    }

    /** Fecha a forma (liga o último ponto ao primeiro). Devolve uma mensagem se não deu. */
    fun closePath(): String? {
        if (nodes.size < 3) return "Precisa de pelo menos 3 pontos para fechar"
        if (closed) return "A forma já está fechada"
        pushUndo()
        closed = true
        changed()
        return null
    }

    fun toggleSmooth() {
        val i = selected
        if (i in nodes.indices) {
            pushUndo()
            val n = nodes[i]
            n.smooth = !n.smooth
            n.manual = false
            nextSmooth = n.smooth
        } else {
            nextSmooth = !nextSmooth
        }
        changed()
    }

    fun deleteSelected() {
        val i = selected
        if (i !in nodes.indices) return
        pushUndo()
        nodes.removeAt(i)
        if (nodes.size < 3) closed = false
        selected = min(i, nodes.size - 1)
        changed()
    }

    private fun changed() {
        invalidate()
        onStateChanged?.invoke()
    }

    fun statusText(): String {
        val sel = if (selected in nodes.indices) " · ponto ${selected + 1} selecionado" else ""
        return "${nodes.size} pontos" + (if (closed) " · fechada" else "") + sel +
            "  ·  x ${camX.toInt()}  y ${camY.toInt()}"
    }

    // ---------- desenho ----------

    /** A forma exatamente como vai ficar no objeto final (sem fio-guia). */
    private fun drawFinalShape(c: Canvas) {
        if (nodes.size < 2) return
        val p = buildPath()
        if (fillColor != 0) {
            fillPaint.color = fillColor
            c.drawPath(p, fillPaint)
        }
        if (strokeColor != 0 && strokeW > 0f) {
            strokePaint.color = strokeColor
            strokePaint.strokeWidth = strokeW
            c.drawPath(p, strokePaint)
        }
    }

    /** Prévia em tela cheia: a composição inteira com o desenho como ele vai ficar. */
    private fun drawFullPreview(c: Canvas) {
        val k = min(width / compW, height / compH) * 0.94f
        c.save()
        c.translate((width - compW * k) / 2f, (height - compH * k) / 2f)
        c.scale(k, k)
        c.drawRect(0f, 0f, compW, compH, checkerPaint)
        c.save()
        c.clipRect(0f, 0f, compW, compH)
        drawFinalShape(c)
        c.restore()
        pageLine.strokeWidth = 1.5f * density / k
        c.drawRect(0f, 0f, compW, compH, pageLine)
        c.restore()
        uiPaint.style = Paint.Style.FILL
        uiPaint.color = 0xFFE9C6FF.toInt()
        c.drawText("Prévia do resultado — toque em Voltar para continuar", 10f * density, 18f * density, textPaint)
    }

    /** Janelinha no canto: a composição inteira + o desenho final + o retângulo do que a câmera está vendo. */
    private fun drawMiniPreview(c: Canvas) {
        val k = 120f * density / max(compW, compH)
        val mw = compW * k
        val mh = compH * k
        val left = width - mw - 8f * density
        val top = 8f * density
        miniRect.set(left, top, left + mw, top + mh)
        c.save()
        c.translate(left, top)
        c.scale(k, k)
        c.clipRect(0f, 0f, compW, compH)
        c.drawRect(0f, 0f, compW, compH, checkerPaint)
        drawFinalShape(c)
        // o que a câmera está vendo agora
        uiPaint.style = Paint.Style.STROKE
        uiPaint.strokeWidth = 1.5f * density / k
        uiPaint.color = 0xFFFFD24D.toInt()
        c.drawRect(wx(0f), wy(0f), wx(width.toFloat()), wy(height.toFloat()), uiPaint)
        c.restore()
        uiPaint.style = Paint.Style.STROKE
        uiPaint.strokeWidth = 1.5f * density
        uiPaint.color = 0xFF6B5A8A.toInt()
        c.drawRect(miniRect, uiPaint)
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF0A0612.toInt())
        if (width <= 0) return
        if (fullPreview) {
            drawFullPreview(c)
            return
        }
        c.save()
        c.translate(width / 2f, height / 2f)
        c.scale(zoom, zoom)
        c.translate(-camX, -camY)
        c.drawRect(0f, 0f, compW, compH, pagePaint)
        // grade em 10 partes e linhas do centro
        gridPaint.strokeWidth = 1f / zoom
        for (i in 1..9) {
            c.drawLine(compW * i / 10f, 0f, compW * i / 10f, compH, gridPaint)
            c.drawLine(0f, compH * i / 10f, compW, compH * i / 10f, gridPaint)
        }
        pageLine.strokeWidth = 1.5f * density / zoom
        c.drawRect(0f, 0f, compW, compH, pageLine)
        if (nodes.size >= 2) {
            val p = buildPath()
            if (fillColor != 0) {
                fillPaint.color = fillColor
                c.drawPath(p, fillPaint)
            }
            if (strokeColor != 0 && strokeW > 0f) {
                strokePaint.color = strokeColor
                strokePaint.strokeWidth = strokeW
                c.drawPath(p, strokePaint)
            } else {
                // sem contorno: um fio fino só para ver a linha enquanto desenha
                strokePaint.color = 0x88FFFFFF.toInt()
                strokePaint.strokeWidth = 1.5f * density / zoom
                c.drawPath(p, strokePaint)
            }
        }
        c.restore()

        // linha-guia (fio) quando há só 1 ponto ou a forma ainda está aberta: ponto → mira
        if (nodes.isNotEmpty() && !closed) {
            val l = nodes[nodes.size - 1]
            uiPaint.style = Paint.Style.STROKE
            uiPaint.strokeWidth = 1.2f * density
            uiPaint.color = 0x88D63FF0.toInt()
            c.drawLine(sx(l.x), sy(l.y), width / 2f, height / 2f, uiPaint)
        }

        // pontos e alças
        for (i in nodes.indices) {
            val n = nodes[i]
            val px = sx(n.x)
            val py = sy(n.y)
            val sel = i == selected
            if (sel && n.smooth) {
                val h = handles(i)
                uiPaint.style = Paint.Style.STROKE
                uiPaint.strokeWidth = 1.5f * density
                uiPaint.color = 0xFFFFD24D.toInt()
                c.drawLine(px, py, sx(n.x + h[0]), sy(n.y + h[1]), uiPaint)
                c.drawLine(px, py, sx(n.x + h[2]), sy(n.y + h[3]), uiPaint)
                uiPaint.style = Paint.Style.FILL
                c.drawCircle(sx(n.x + h[0]), sy(n.y + h[1]), 5f * density, uiPaint)
                c.drawCircle(sx(n.x + h[2]), sy(n.y + h[3]), 5f * density, uiPaint)
            }
            uiPaint.style = Paint.Style.FILL
            uiPaint.color = if (sel) accent else Color.WHITE
            val r = (if (sel) 7f else 5.5f) * density
            if (n.smooth) c.drawCircle(px, py, r, uiPaint)
            else c.drawRect(px - r, py - r, px + r, py + r, uiPaint)
            if (i == 0 && !closed && nodes.size >= 3) {
                uiPaint.style = Paint.Style.STROKE
                uiPaint.strokeWidth = 1.5f * density
                uiPaint.color = 0xFF66FFAA.toInt()
                c.drawCircle(px, py, r + 4f * density, uiPaint)
            }
        }

        // MIRA
        val cx = width / 2f
        val cy = height / 2f
        val near = nearestNode(camX, camY, 18f)
        uiPaint.style = Paint.Style.STROKE
        uiPaint.strokeWidth = 1.8f * density
        uiPaint.color = if (near >= 0) 0xFF66FFAA.toInt() else accent
        val ring = 13f * density
        c.drawCircle(cx, cy, ring, uiPaint)
        val gap = 5f * density
        val ext = 30f * density
        c.drawLine(cx - ext, cy, cx - gap, cy, uiPaint)
        c.drawLine(cx + gap, cy, cx + ext, cy, uiPaint)
        c.drawLine(cx, cy - ext, cx, cy - gap, uiPaint)
        c.drawLine(cx, cy + gap, cx, cy + ext, uiPaint)
        uiPaint.style = Paint.Style.FILL
        c.drawCircle(cx, cy, 1.8f * density, uiPaint)
        if (near >= 0) {
            val label = if (near == 0 && nodes.size >= 3 && !closed) "fechar" else "ponto ${near + 1}"
            c.drawText(label, cx + ring + 4f * density, cy - ring, textPaint)
        }
        drawMiniPreview(c)
    }

    // ---------- toque ----------

    private var lastX = 0f
    private var lastY = 0f
    private var lastDist = 0f
    private var lastMidX = 0f
    private var lastMidY = 0f

    /** 0 = mover a câmera, 1 = dois dedos, 2 = arrastando um ponto, 3 = alça de entrada, 4 = alça de saída. */
    private var drag = 0

    private fun hitHandle(x: Float, y: Float): Int {
        val i = selected
        if (i !in nodes.indices || !nodes[i].smooth) return 0
        val n = nodes[i]
        val h = handles(i)
        val r = 22f * density
        if (hypot(sx(n.x + h[2]) - x, sy(n.y + h[3]) - y) <= r) return 4
        if (hypot(sx(n.x + h[0]) - x, sy(n.y + h[1]) - y) <= r) return 3
        return 0
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (fullPreview) return true
        if (e.actionMasked == MotionEvent.ACTION_DOWN && miniRect.contains(e.x, e.y)) {
            miniDown = true
            return true
        }
        if (miniDown) {
            if (e.actionMasked == MotionEvent.ACTION_UP) {
                miniDown = false
                if (miniRect.contains(e.x, e.y)) {
                    fullPreview = true
                    changed()
                }
            } else if (e.actionMasked == MotionEvent.ACTION_CANCEL) {
                miniDown = false
            }
            return true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                lastX = e.x
                lastY = e.y
                drag = 0
                if (moveMode) {
                    val hh = hitHandle(e.x, e.y)
                    if (hh != 0) {
                        pushUndo()
                        val n = nodes[selected]
                        if (!n.manual) {
                            val h = handles(selected)
                            n.ix = h[0]
                            n.iy = h[1]
                            n.ox = h[2]
                            n.oy = h[3]
                            n.manual = true
                        }
                        drag = hh
                    } else {
                        val k = nearestNode(wx(e.x), wy(e.y), 26f)
                        if (k >= 0) {
                            pushUndo()
                            selected = k
                            drag = 2
                            changed()
                        }
                    }
                }
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (e.pointerCount == 2) {
                    drag = 1
                    lastDist = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
                    lastMidX = (e.getX(0) + e.getX(1)) / 2f
                    lastMidY = (e.getY(0) + e.getY(1)) / 2f
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (drag == 1 && e.pointerCount >= 2) {
                    val d = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
                    val mx = (e.getX(0) + e.getX(1)) / 2f
                    val my = (e.getY(0) + e.getY(1)) / 2f
                    if (lastDist > 1f && d > 1f) zoom = (zoom * d / lastDist).coerceIn(0.03f, 80f)
                    camX -= (mx - lastMidX) / zoom
                    camY -= (my - lastMidY) / zoom
                    lastDist = d
                    lastMidX = mx
                    lastMidY = my
                    changed()
                } else if (e.pointerCount == 1) {
                    val dx = e.x - lastX
                    val dy = e.y - lastY
                    lastX = e.x
                    lastY = e.y
                    when (drag) {
                        2 -> {
                            val n = nodes[selected]
                            n.x += dx / zoom
                            n.y += dy / zoom
                            changed()
                        }
                        3, 4 -> {
                            val n = nodes[selected]
                            val ox = wx(e.x) - n.x
                            val oy = wy(e.y) - n.y
                            if (drag == 4) {
                                n.ox = ox; n.oy = oy; n.ix = -ox; n.iy = -oy
                            } else {
                                n.ix = ox; n.iy = oy; n.ox = -ox; n.oy = -oy
                            }
                            changed()
                        }
                        else -> {
                            camX -= dx / zoom
                            camY -= dy / zoom
                            changed()
                        }
                    }
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // sobrou um dedo: volta a mover a câmera sem pular
                drag = 0
                val k = if (e.actionIndex == 0) 1 else 0
                if (k < e.pointerCount) {
                    lastX = e.getX(k)
                    lastY = e.getY(k)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                drag = 0
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    // ---------- resultado ----------

    /** Desenha a forma num PNG recortado no tamanho dela. Devolve (esquerda, topo, largura, altura) em fração da composição. */
    fun bake(file: File): FloatArray? {
        if (nodes.size < 2) return null
        val path = buildPath()
        val b = RectF()
        path.computeBounds(b, true)
        val pad = (if (strokeColor != 0) strokeW / 2f else 0f) + 2f
        b.inset(-pad, -pad)
        val maxDim = max(b.width(), b.height()).coerceAtLeast(1f)
        val scale = (2048f / maxDim).coerceIn(1f, 3f)
        val w = max(2, (b.width() * scale).toInt())
        val h = max(2, (b.height() * scale).toInt())
        val bmp = try {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            return null
        }
        val c = Canvas(bmp)
        c.scale(w / b.width(), h / b.height())
        c.translate(-b.left, -b.top)
        if (fillColor != 0) {
            fillPaint.color = fillColor
            c.drawPath(path, fillPaint)
        }
        if (strokeColor != 0 && strokeW > 0f) {
            strokePaint.color = strokeColor
            strokePaint.strokeWidth = strokeW
            c.drawPath(path, strokePaint)
        }
        try {
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (_: java.io.IOException) {
            return null
        }
        return floatArrayOf(b.left / compW, b.top / compH, b.width() / compW, b.height() / compH)
    }
}
