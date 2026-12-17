package com.edition.mynative.movemotion

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Tela para desenhar ONDE o efeito de distorção acontece (ex.: só nas pontas do cabelo).
 * Mostra o objeto; tudo que for pintado (azul) é a área do efeito. Ferramentas: caneta Bézier, pincel,
 * balde (preenche/esvazia uma região fechada) e borracha. Dois dedos: zoom e mover.
 * Devolve [RESULT_OK] com "mask_path" (PNG, o alfa é a área) e "mask_soft", ou "mask_clear" (efeito no objeto todo).
 */
class MaskEditorActivity : AppCompatActivity() {

    private lateinit var canvasView: MaskCanvasView
    private lateinit var penRow: View
    private lateinit var sizeLabel: TextView
    private lateinit var softLabel: TextView
    private lateinit var tolLabel: TextView
    private lateinit var tolBar: SeekBar
    private lateinit var assistRow: View
    private val toolButtons = HashMap<Int, Button>()
    private var soft = 0.25f

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()

    /** Botão arredondado no estilo do app: roxo escuro; o selecionado ganha contorno neon. */
    private fun styleBtn(b: Button, selected: Boolean = false, primary: Boolean = false) {
        val d = android.graphics.drawable.GradientDrawable()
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
        b.setTextColor(if (selected || primary) Color.WHITE else Color.parseColor("#E9C6FF"))
    }

    private fun styleSeek(sb: SeekBar) {
        sb.progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#D63FF0"))
        sb.thumbTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#E9C6FF"))
        sb.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#3B1766"))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bgPath = intent.getStringExtra("bg_path")
        val bg = bgPath?.let { BitmapFactory.decodeFile(it) }
        if (bg == null) {
            Toast.makeText(this, "Não deu para abrir a imagem do objeto", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        soft = intent.getFloatExtra("mask_soft", 0.25f)

        // máscara na proporção do objeto, lado maior 512 px
        val k = 512f / max(bg.width, bg.height)
        val mw = max(8, (bg.width * k).toInt())
        val mh = max(8, (bg.height * k).toInt())
        val mask = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888)
        intent.getStringExtra("mask_path")?.let { p ->
            BitmapFactory.decodeFile(p)?.let { old ->
                Canvas(mask).drawBitmap(old, null, android.graphics.Rect(0, 0, mw, mh), Paint(Paint.FILTER_BITMAP_FLAG))
            }
        }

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
            text = intent.getStringExtra("title") ?: "Área do efeito"
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val undo = ImageButton(this).apply {
            setImageResource(R.drawable.ic_undo)
            setBackgroundResource(android.R.color.transparent)
            contentDescription = "Desfazer"
        }
        val redo = ImageButton(this).apply {
            setImageResource(R.drawable.ic_redo)
            setBackgroundResource(android.R.color.transparent)
            contentDescription = "Refazer"
        }
        bar.addView(undo, LinearLayout.LayoutParams(dp(44), dp(48)))
        bar.addView(redo, LinearLayout.LayoutParams(dp(44), dp(48)))
        bar.addView(Button(this).apply {
            text = "Pronto"
            isAllCaps = false
            typeface = Typeface.DEFAULT_BOLD
            styleBtn(this, primary = true)
            setOnClickListener { finishWithMask() }
        }, LinearLayout.LayoutParams(dp(84), dp(38)))
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))

        canvasView = MaskCanvasView(this, bg, mask)
        undo.setOnClickListener { canvasView.undo() }
        redo.setOnClickListener { canvasView.redo() }
        root.addView(canvasView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // painel das ferramentas: cartão roxo arredondado em cima, como os painéis do editor
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.parseColor("#0F0919"))
                cornerRadii = floatArrayOf(dp(18).toFloat(), dp(18).toFloat(), dp(18).toFloat(), dp(18).toFloat(), 0f, 0f, 0f, 0f)
                setStroke(dp(1), Color.parseColor("#3B1766"))
            }
            setPadding(0, dp(8), 0, dp(4))
        }
        root.addView(panel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // dica
        panel.addView(TextView(this).apply {
            text = "Laço: contorne e solte. Ímã gruda no contorno do desenho. Varinha: toque numa cor e ela pega a região toda. Dois dedos: zoom."
            setTextColor(Color.parseColor("#A58BC7"))
            textSize = 11f
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(2), dp(8), dp(2))
        })

        // ferramentas
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(6), 0, dp(6), 0) }
        fun toolBtn(label: String, tool: Int) {
            val b = Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 11f
                minWidth = 0
                minimumWidth = 0
                setPadding(dp(2), 0, dp(2), 0)
                setOnClickListener { selectTool(tool) }
            }
            toolButtons[tool] = b
            styleBtn(b)
            tools.addView(b, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        toolBtn("Laço", MaskCanvasView.LASSO)
        toolBtn("Caneta", MaskCanvasView.PEN)
        toolBtn("Pincel", MaskCanvasView.BRUSH)
        toolBtn("Varinha", MaskCanvasView.WAND)
        toolBtn("Balde", MaskCanvasView.FILL)
        toolBtn("Borracha", MaskCanvasView.ERASER)
        panel.addView(tools, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)))

        // ações da caneta
        val pen = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(6), 0, dp(6), 0) }
        fun penBtn(label: String, onClick: () -> Unit): Button {
            val b = Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 12f
                minWidth = 0
                minimumWidth = 0
                setPadding(dp(6), 0, dp(6), 0)
                setOnClickListener { onClick() }
            }
            styleBtn(b)
            pen.addView(b, LinearLayout.LayoutParams(0, dp(38), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
            return b
        }
        penBtn("Desfazer ponto") { canvasView.penUndoPoint() }
        penBtn("Concluir") { canvasView.penCommit(false) }
        penBtn("Fechar") { canvasView.penCommit(true) }
        val fillBtn = penBtn("Preencher: sim") {}
        fillBtn.setOnClickListener {
            canvasView.fillOnClose = !canvasView.fillOnClose
            fillBtn.text = if (canvasView.fillOnClose) "Preencher: sim" else "Preencher: não"
        }
        penBtn("Cancelar") { canvasView.penCancel() }
        val penScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(pen) }
        penRow = penScroll
        panel.addView(penScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)))

        // assistência: ímã (gruda no contorno do desenho) e tolerância da varinha
        val assist = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(10), 0)
        }
        val magnetBtn = Button(this).apply {
            text = "Ímã: sim"
            isAllCaps = false
            textSize = 12f
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(8), 0, dp(8), 0)
            setOnClickListener {
                canvasView.magnet = !canvasView.magnet
                text = if (canvasView.magnet) "Ímã: sim" else "Ímã: não"
                styleBtn(this, canvasView.magnet)
            }
            styleBtn(this, true)
        }
        assist.addView(magnetBtn, LinearLayout.LayoutParams(dp(96), dp(38)))
        tolLabel = TextView(this).apply { setTextColor(Color.WHITE); textSize = 12f; setPadding(dp(10), 0, dp(6), 0) }
        tolBar = SeekBar(this).apply {
            styleSeek(this)
            max = 100
            progress = 30
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    canvasView.tolerance = p
                    tolLabel.text = "Tolerância $p"
                }

                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        canvasView.tolerance = 30
        tolLabel.text = "Tolerância 30"
        assist.addView(tolLabel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        assist.addView(tolBar, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        assistRow = assist
        panel.addView(assist, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)))

        // espessura
        sizeLabel = TextView(this).apply { setTextColor(Color.WHITE); textSize = 12f }
        val sizeBar = SeekBar(this).apply {
            styleSeek(this)
            max = 100
            progress = 20
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    canvasView.brushSize = 2f + p * 0.6f
                    sizeLabel.text = "Espessura ${canvasView.brushSize.toInt()}"
                }

                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        canvasView.brushSize = 2f + 20 * 0.6f
        sizeLabel.text = "Espessura ${canvasView.brushSize.toInt()}"
        panel.addView(row(sizeLabel, sizeBar), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))

        // suavidade da borda
        softLabel = TextView(this).apply { setTextColor(Color.WHITE); textSize = 12f }
        val softBar = SeekBar(this).apply {
            styleSeek(this)
            max = 100
            progress = (soft * 100f).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    soft = p / 100f
                    softLabel.text = "Suavidade da borda $p%"
                }

                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        softLabel.text = "Suavidade da borda ${(soft * 100f).toInt()}%"
        panel.addView(row(softLabel, softBar), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))

        // limpar / efeito no objeto todo
        val misc = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(6), 0, dp(6), dp(6)) }
        misc.addView(Button(this).apply {
            text = "Limpar tudo"
            isAllCaps = false
            textSize = 12f
            styleBtn(this)
            setOnClickListener { canvasView.clearAll() }
        }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        misc.addView(Button(this).apply {
            text = "Efeito no objeto todo"
            isAllCaps = false
            textSize = 12f
            styleBtn(this)
            setOnClickListener {
                setResult(RESULT_OK, Intent().putExtra("mask_clear", true))
                finish()
            }
        }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        panel.addView(misc, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        setContentView(root)
        selectTool(MaskCanvasView.LASSO)
        canvasView.magnet = true
    }

    private fun row(label: TextView, bar: SeekBar): View {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(10), 0)
        }
        r.addView(label, LinearLayout.LayoutParams(dp(130), ViewGroup.LayoutParams.WRAP_CONTENT))
        r.addView(bar, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return r
    }

    private fun selectTool(t: Int) {
        canvasView.setTool(t)
        for ((id, b) in toolButtons) styleBtn(b, id == t)
        penRow.visibility = if (t == MaskCanvasView.PEN) View.VISIBLE else View.GONE
        assistRow.visibility = if (t == MaskCanvasView.ERASER || t == MaskCanvasView.FILL) View.GONE else View.VISIBLE
        canvasView.showTolerance = t == MaskCanvasView.WAND
        val tv = if (t == MaskCanvasView.WAND) View.VISIBLE else View.GONE
        tolLabel.visibility = tv
        tolBar.visibility = tv
    }

    private fun confirmExit() {
        if (!canvasView.changed) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Sair sem guardar?")
            .setMessage("O que você desenhou será perdido.")
            .setPositiveButton("Sair") { _, _ -> setResult(RESULT_CANCELED); finish() }
            .setNegativeButton("Continuar desenhando", null)
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        confirmExit()
    }

    private fun finishWithMask() {
        canvasView.penCommit(false)
        val m = canvasView.mask
        if (!canvasView.hasAnyPaint()) {
            Toast.makeText(this, "Nada desenhado: o efeito age no objeto todo", Toast.LENGTH_SHORT).show()
            setResult(RESULT_OK, Intent().putExtra("mask_clear", true))
            finish()
            return
        }
        try {
            val f = File(cacheDir, "mask_out.png")
            FileOutputStream(f).use { m.compress(Bitmap.CompressFormat.PNG, 100, it) }
            setResult(RESULT_OK, Intent().putExtra("mask_path", f.absolutePath).putExtra("mask_soft", soft))
            finish()
        } catch (e: Exception) {
            Toast.makeText(this, "Não deu para guardar a área", Toast.LENGTH_SHORT).show()
        }
    }
}

/** Área de desenho: objeto ao fundo, a máscara em azul por cima, ferramentas e zoom. */
class MaskCanvasView(context: Context, private val bg: Bitmap, val mask: Bitmap) : View(context) {

    companion object {
        const val PEN = 0
        const val BRUSH = 1
        const val FILL = 2
        const val ERASER = 3
        const val LASSO = 4
        const val WAND = 5
    }

    var brushSize = 14f // em px da máscara
    var fillOnClose = true

    /** Ímã: pontos do laço/caneta grudam no contorno mais forte do desenho por perto. */
    var magnet = true

    /** Varinha: quão diferente uma cor pode ser (0..100). */
    var tolerance = 30
    var showTolerance = false
    var changed = false
        private set

    private var tool = PEN
    private val mw = mask.width
    private val mh = mask.height
    private val maskCanvas = Canvas(mask)

    // imagem do objeto na resolução da máscara (para ímã e varinha)
    private val img = IntArray(mw * mh)
    private val edge = FloatArray(mw * mh)

    init {
        val sm = Bitmap.createScaledBitmap(bg, mw, mh, true)
        sm.getPixels(img, 0, mw, 0, 0, mw, mh)
        if (sm !== bg) sm.recycle()
        // força de contorno em cada ponto: mudança de luminosidade/cor e de transparência (Sobel simples)
        fun lum(i: Int): Float {
            val a = (img[i] ushr 24) / 255f
            val r = (img[i] shr 16) and 255
            val g = (img[i] shr 8) and 255
            val b = img[i] and 255
            return (0.3f * r + 0.59f * g + 0.11f * b) * a
        }
        for (y in 1 until mh - 1) for (x in 1 until mw - 1) {
            val i = y * mw + x
            val gx = lum(i + 1) - lum(i - 1) + 100f * (((img[i + 1] ushr 24) - (img[i - 1] ushr 24)) / 255f)
            val gy = lum(i + mw) - lum(i - mw) + 100f * (((img[i + mw] ushr 24) - (img[i - mw] ushr 24)) / 255f)
            edge[i] = min(1f, hypot(gx, gy) / 120f)
        }
    }

    // matriz: px da máscara -> px da tela
    private val vm = Matrix()
    private val inv = Matrix()
    private var laidOut = false

    private val bgPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val maskPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = PorterDuffColorFilter(Color.parseColor("#00E5FF"), PorterDuff.Mode.SRC_IN)
        alpha = 150
    }
    private val checkA = Paint().apply { color = Color.parseColor("#150B24") }
    private val checkB = Paint().apply { color = Color.parseColor("#24133A") }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.WHITE
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }
    private val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#FFEB3B")
        strokeWidth = 3f
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }
    private val dotPaint2 = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.parseColor("#FF4081") }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#B0FFFFFF")
        strokeWidth = 2f
    }

    // desfazer / refazer: cópias da máscara
    private val undoStack = ArrayList<Bitmap>()
    private val redoStack = ArrayList<Bitmap>()

    // pincel / borracha
    private var strokePath: Path? = null
    private val lassoPts = ArrayList<FloatArray>()
    private var lastX = 0f
    private var lastY = 0f

    // caneta Bézier: pontos com alça de saída (a de entrada é o espelho)
    private class Pt(var x: Float, var y: Float, var hx: Float = 0f, var hy: Float = 0f, var smooth: Boolean = false)

    private val pts = ArrayList<Pt>()
    private var dragging: Pt? = null
    private var dragMoved = false
    private var moving = false

    // gestos de dois dedos
    private var twoFinger = false
    private var pinchDist = 0f
    private var pinchCx = 0f
    private var pinchCy = 0f
    private var cancelledByPinch = false

    fun setTool(t: Int) {
        if (t != PEN) penCancel()
        tool = t
        invalidate()
    }

    fun hasAnyPaint(): Boolean {
        val px = IntArray(mw * mh)
        mask.getPixels(px, 0, mw, 0, 0, mw, mh)
        for (p in px) if ((p ushr 24) > 8) return true
        return false
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (w <= 0 || h <= 0) return
        val s = min(w / mw.toFloat(), h / mh.toFloat()) * 0.96f
        vm.reset()
        vm.postScale(s, s)
        vm.postTranslate((w - mw * s) / 2f, (h - mh * s) / 2f)
        vm.invert(inv)
        laidOut = true
    }

    private fun toMask(x: Float, y: Float): FloatArray {
        val p = floatArrayOf(x, y)
        inv.mapPoints(p)
        return p
    }

    private fun scaleNow(): Float {
        val v = FloatArray(9)
        vm.getValues(v)
        return hypot(v[Matrix.MSCALE_X], v[Matrix.MSKEW_Y])
    }

    override fun onDraw(c: Canvas) {
        // fundo xadrez simples (mostra o que é transparente)
        c.drawColor(Color.parseColor("#150B24"))
        c.save()
        c.concat(vm)
        val cs = 16f
        var yy = 0
        while (yy * cs < mh) {
            var xx = 0
            while (xx * cs < mw) {
                if ((xx + yy) % 2 == 1) c.drawRect(xx * cs, yy * cs, min((xx + 1) * cs, mw.toFloat()), min((yy + 1) * cs, mh.toFloat()), checkB)
                xx++
            }
            yy++
        }
        c.save()
        c.scale(mw / bg.width.toFloat(), mh / bg.height.toFloat())
        c.drawBitmap(bg, 0f, 0f, bgPaint)
        c.restore()
        c.drawBitmap(mask, 0f, 0f, maskPaint)
        // traço do pincel em andamento
        strokePath?.let { sp ->
            val p = Paint(strokePaint)
            p.strokeWidth = brushSize
            p.color = if (tool == ERASER) Color.parseColor("#FF5252") else Color.parseColor("#00E5FF")
            p.alpha = 150
            c.drawPath(sp, p)
        }
        // laço em andamento
        if (lassoPts.size > 1) {
            val lp = Path()
            lp.moveTo(lassoPts[0][0], lassoPts[0][1])
            for (i in 1 until lassoPts.size) lp.lineTo(lassoPts[i][0], lassoPts[i][1])
            lp.close()
            val f = Paint(fillPaint)
            f.color = Color.parseColor("#00E5FF")
            f.alpha = 90
            c.drawPath(lp, f)
            overlayPaint.strokeWidth = 3f / scaleNow()
            c.drawPath(lp, overlayPaint)
        }
        // caneta: curva em andamento
        if (pts.isNotEmpty()) {
            val path = buildPath(false)
            overlayPaint.strokeWidth = 3f / scaleNow()
            c.drawPath(path, overlayPaint)
            val r = 7f / scaleNow()
            for ((i, p) in pts.withIndex()) {
                if (p.smooth) {
                    handlePaint.strokeWidth = 2f / scaleNow()
                    c.drawLine(p.x - (p.hx - p.x), p.y - (p.hy - p.y), p.hx, p.hy, handlePaint)
                    c.drawCircle(p.hx, p.hy, r * 0.6f, dotPaint)
                    c.drawCircle(p.x - (p.hx - p.x), p.y - (p.hy - p.y), r * 0.6f, dotPaint)
                }
                c.drawCircle(p.x, p.y, r, if (i == 0) dotPaint2 else dotPaint)
            }
        }
        c.restore()
    }

    private fun buildPath(close: Boolean): Path {
        val path = Path()
        if (pts.isEmpty()) return path
        path.moveTo(pts[0].x, pts[0].y)
        val n = pts.size
        val last = if (close) n else n - 1
        for (i in 0 until last) {
            val a = pts[i]
            val b = pts[(i + 1) % n]
            // alça de saída de A e de entrada de B (espelho da saída dele)
            val c1x = if (a.smooth) a.hx else a.x
            val c1y = if (a.smooth) a.hy else a.y
            val c2x = if (b.smooth) b.x - (b.hx - b.x) else b.x
            val c2y = if (b.smooth) b.y - (b.hy - b.y) else b.y
            path.cubicTo(c1x, c1y, c2x, c2y, b.x, b.y)
        }
        if (close) path.close()
        return path
    }

    private fun pushUndo() {
        undoStack.add(mask.copy(Bitmap.Config.ARGB_8888, false))
        if (undoStack.size > 25) undoStack.removeAt(0).recycle()
        for (b in redoStack) b.recycle()
        redoStack.clear()
        changed = true
    }

    fun undo() {
        if (pts.isNotEmpty()) {
            penUndoPoint()
            return
        }
        val b = undoStack.removeLastOrNull() ?: return
        redoStack.add(mask.copy(Bitmap.Config.ARGB_8888, false))
        replaceMask(b)
    }

    fun redo() {
        val b = redoStack.removeLastOrNull() ?: return
        undoStack.add(mask.copy(Bitmap.Config.ARGB_8888, false))
        replaceMask(b)
    }

    private fun replaceMask(b: Bitmap) {
        maskCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        maskCanvas.drawBitmap(b, 0f, 0f, null)
        b.recycle()
        invalidate()
    }

    fun clearAll() {
        penCancel()
        pushUndo()
        maskCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        invalidate()
    }

    // ---------- caneta ----------

    fun penUndoPoint() {
        if (pts.isNotEmpty()) pts.removeAt(pts.size - 1)
        invalidate()
    }

    fun penCancel() {
        pts.clear()
        dragging = null
        invalidate()
    }

    /** Aplica a curva na máscara: traço com a espessura do pincel; fechada pode preencher por dentro. */
    fun penCommit(close: Boolean) {
        if (pts.isEmpty()) return
        pushUndo()
        val closed = close && pts.size >= 3
        val path = buildPath(closed)
        strokePaint.strokeWidth = brushSize
        strokePaint.xfermode = null
        if (closed && fillOnClose) {
            // forma fechada com "Preencher": só o miolo, sem engrossar a borda
            maskCanvas.drawPath(path, fillPaint)
        } else if (pts.size == 1) {
            maskCanvas.drawCircle(pts[0].x, pts[0].y, brushSize / 2f, fillPaint)
        } else {
            maskCanvas.drawPath(path, strokePaint)
        }
        pts.clear()
        dragging = null
        invalidate()
    }

    // ---------- ímã ----------

    /** Leva o ponto até o contorno mais forte num raio curto (em px da tela), se houver um. */
    private fun snap(x: Float, y: Float): FloatArray {
        if (!magnet) return floatArrayOf(x, y)
        val r = (24f / scaleNow()).coerceIn(2f, 16f).toInt()
        val cx = x.toInt()
        val cy = y.toInt()
        var best = 0.18f
        var bx = x
        var by = y
        for (dy in -r..r) for (dx in -r..r) {
            val px = cx + dx
            val py = cy + dy
            if (px < 1 || py < 1 || px >= mw - 1 || py >= mh - 1) continue
            val d = hypot(dx.toFloat(), dy.toFloat())
            if (d > r) continue
            val v = edge[py * mw + px] * (1f - 0.45f * d / r)
            if (v > best) {
                best = v
                bx = px + 0.5f
                by = py + 0.5f
            }
        }
        return floatArrayOf(bx, by)
    }

    // ---------- varinha ----------

    /** Pega a região da imagem com cor parecida com a do toque; tocar numa região já pintada tira ela. */
    private fun wand(mx: Int, my: Int) {
        if (mx < 0 || my < 0 || mx >= mw || my >= mh) return
        val n = mw * mh
        // cor de referência: média 3x3 em volta do toque (menos sensível a ruído)
        var sa = 0f
        var sr = 0f
        var sg = 0f
        var sb = 0f
        var cnt = 0
        for (dy in -1..1) for (dx in -1..1) {
            val x = mx + dx
            val y = my + dy
            if (x < 0 || y < 0 || x >= mw || y >= mh) continue
            val c = img[y * mw + x]
            sa += (c ushr 24)
            sr += (c shr 16) and 255
            sg += (c shr 8) and 255
            sb += c and 255
            cnt++
        }
        sa /= cnt; sr /= cnt; sg /= cnt; sb /= cnt
        val tol = 6f + tolerance * 1.6f
        fun similar(i: Int): Boolean {
            val c = img[i]
            val da = (c ushr 24) - sa
            val dr = ((c shr 16) and 255) - sr
            val dg = ((c shr 8) and 255) - sg
            val db = (c and 255) - sb
            return kotlin.math.sqrt(dr * dr + dg * dg + db * db + da * da * 0.8f) <= tol
        }
        val px = IntArray(n)
        mask.getPixels(px, 0, mw, 0, 0, mw, mh)
        val removing = (px[my * mw + mx] ushr 24) >= 128
        pushUndo()
        val region = BooleanArray(n)
        val q = java.util.ArrayDeque<Int>()
        val s0 = my * mw + mx
        region[s0] = true
        q.add(s0)
        while (q.isNotEmpty()) {
            val i = q.removeFirst()
            val x = i % mw
            val y = i / mw
            if (x > 0 && !region[i - 1] && similar(i - 1)) { region[i - 1] = true; q.add(i - 1) }
            if (x < mw - 1 && !region[i + 1] && similar(i + 1)) { region[i + 1] = true; q.add(i + 1) }
            if (y > 0 && !region[i - mw] && similar(i - mw)) { region[i - mw] = true; q.add(i - mw) }
            if (y < mh - 1 && !region[i + mw] && similar(i + mw)) { region[i + mw] = true; q.add(i + mw) }
        }
        // 1 px a mais em volta: cobre o contorno entre as regiões
        var grown = region
        val ng = region.copyOf()
        for (i in 0 until n) if (region[i]) {
            val x = i % mw
            val y = i / mw
            if (x > 0) ng[i - 1] = true
            if (x < mw - 1) ng[i + 1] = true
            if (y > 0) ng[i - mw] = true
            if (y < mh - 1) ng[i + mw] = true
        }
        grown = ng
        for (i in 0 until n) if (grown[i]) px[i] = if (removing) 0 else 0xFFFFFFFF.toInt()
        mask.setPixels(px, 0, mw, 0, 0, mw, mh)
        invalidate()
    }

    // ---------- balde ----------

    /**
     * Balde. Toque numa região VAZIA fechada por traços: preenche o miolo (frestas pequenas nos traços são ignoradas).
     * Toque numa região já pintada: esvazia ela.
     */
    private fun bucket(mx: Int, my: Int) {
        if (mx < 0 || my < 0 || mx >= mw || my >= mh) return
        val n = mw * mh
        val px = IntArray(n)
        mask.getPixels(px, 0, mw, 0, 0, mw, mh)
        val thr = 40
        val solid = BooleanArray(n) { (px[it] ushr 24) >= thr }
        val startOn = solid[my * mw + mx]
        pushUndo()
        val region = BooleanArray(n)
        val q = java.util.ArrayDeque<Int>()
        if (startOn) {
            // esvazia a mancha pintada conectada
            q.add(my * mw + mx)
            region[my * mw + mx] = true
            while (q.isNotEmpty()) {
                val i = q.removeFirst()
                val x = i % mw
                val y = i / mw
                if (x > 0 && solid[i - 1] && !region[i - 1]) { region[i - 1] = true; q.add(i - 1) }
                if (x < mw - 1 && solid[i + 1] && !region[i + 1]) { region[i + 1] = true; q.add(i + 1) }
                if (y > 0 && solid[i - mw] && !region[i - mw]) { region[i - mw] = true; q.add(i - mw) }
                if (y < mh - 1 && solid[i + mw] && !region[i + mw]) { region[i + mw] = true; q.add(i + mw) }
            }
            for (i in 0 until n) if (region[i]) px[i] = 0
            // limpa também a borda suave em volta
            for (i in 0 until n) {
                if (!region[i] && (px[i] ushr 24) in 1 until 255) {
                    val x = i % mw
                    val y = i / mw
                    if ((x > 0 && region[i - 1]) || (x < mw - 1 && region[i + 1]) || (y > 0 && region[i - mw]) || (y < mh - 1 && region[i + mw])) px[i] = 0
                }
            }
        } else {
            // paredes engrossadas em GAP px: fecha frestas pequenas entre os traços
            val gap = 3
            // fora do objeto (transparente) também é parede: o balde enche só dentro da figura, não a tela toda
            if ((img[my * mw + mx] ushr 24) < 10) { undoStack.removeLastOrNull()?.recycle(); return }
            // o contorno do desenho (linhas fortes da imagem) também segura o balde
            var wall = BooleanArray(n) { (px[it] ushr 24) > 8 || (img[it] ushr 24) < 10 || edge[it] > 0.4f }
            for (pass in 0 until gap) {
                val nw = wall.copyOf()
                for (i in 0 until n) {
                    if (wall[i]) {
                        val x = i % mw
                        val y = i / mw
                        if (x > 0) nw[i - 1] = true
                        if (x < mw - 1) nw[i + 1] = true
                        if (y > 0) nw[i - mw] = true
                        if (y < mh - 1) nw[i + mw] = true
                    }
                }
                wall = nw
            }
            val s0 = my * mw + mx
            if (wall[s0]) {
                // tocou colado num traço: procura um ponto livre perto
                var found = -1
                loop@ for (r in 1..6) for (dy in -r..r) for (dx in -r..r) {
                    val x = mx + dx
                    val y = my + dy
                    if (x in 0 until mw && y in 0 until mh && !wall[y * mw + x]) { found = y * mw + x; break@loop }
                }
                if (found < 0) { undoStack.removeLastOrNull()?.recycle(); return }
                q.add(found)
                region[found] = true
            } else {
                q.add(s0)
                region[s0] = true
            }
            while (q.isNotEmpty()) {
                val i = q.removeFirst()
                val x = i % mw
                val y = i / mw
                if (x > 0 && !wall[i - 1] && !region[i - 1]) { region[i - 1] = true; q.add(i - 1) }
                if (x < mw - 1 && !wall[i + 1] && !region[i + 1]) { region[i + 1] = true; q.add(i + 1) }
                if (y > 0 && !wall[i - mw] && !region[i - mw]) { region[i - mw] = true; q.add(i - mw) }
                if (y < mh - 1 && !wall[i + mw] && !region[i + mw]) { region[i + mw] = true; q.add(i + mw) }
            }
            // região aberta (vazou pela figura toda): não preenche tudo, pede para fechar o contorno
            var cntR = 0
            var cntV = 0
            for (i in 0 until n) { if ((img[i] ushr 24) >= 10) cntV++; if (region[i]) cntR++ }
            if (cntV > 0 && cntR > cntV * 0.8f) {
                undoStack.removeLastOrNull()?.recycle()
                android.widget.Toast.makeText(context, "Região aberta: feche o contorno com um traço e use o balde dentro", android.widget.Toast.LENGTH_LONG).show()
                return
            }
            // devolve a espessura que as paredes ganharam (o miolo chega até o traço)
            var grown = region
            for (pass in 0 until gap + 1) {
                val ng = grown.copyOf()
                for (i in 0 until n) {
                    if (grown[i]) {
                        val x = i % mw
                        val y = i / mw
                        if (x > 0) ng[i - 1] = true
                        if (x < mw - 1) ng[i + 1] = true
                        if (y > 0) ng[i - mw] = true
                        if (y < mh - 1) ng[i + mw] = true
                    }
                }
                grown = ng
            }
            for (i in 0 until n) if (grown[i] && (img[i] ushr 24) >= 10) px[i] = 0xFFFFFFFF.toInt()
        }
        mask.setPixels(px, 0, mw, 0, 0, mw, mh)
        invalidate()
    }

    // ---------- toque ----------

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!laidOut) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (e.pointerCount == 2) startTwoFinger(e)
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (e.pointerCount <= 2) {
                    twoFinger = false
                    // o dedo que sobra não vira traço
                    cancelledByPinch = true
                }
                return true
            }
        }
        if (twoFinger || e.pointerCount >= 2) {
            if (e.actionMasked == MotionEvent.ACTION_MOVE && e.pointerCount >= 2) moveTwoFinger(e)
            return true
        }
        if (cancelledByPinch) {
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) cancelledByPinch = false
            return true
        }
        val m = toMask(e.x, e.y)
        when (tool) {
            PEN -> penTouch(e, m[0], m[1])
            LASSO -> lassoTouch(e, m[0], m[1])
            WAND -> if (e.actionMasked == MotionEvent.ACTION_UP) wand(m[0].toInt(), m[1].toInt())
            BRUSH, ERASER -> brushTouch(e, m[0], m[1])
            FILL -> if (e.actionMasked == MotionEvent.ACTION_UP) bucket(m[0].toInt(), m[1].toInt())
        }
        return true
    }

    private fun startTwoFinger(e: MotionEvent) {
        // um traço que já começou é descartado
        strokePath = null
        if (dragging != null && !moving && !dragMoved && pts.isNotEmpty() && pts.last() === dragging) pts.removeAt(pts.size - 1)
        dragging = null
        twoFinger = true
        pinchDist = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
        pinchCx = (e.getX(0) + e.getX(1)) / 2f
        pinchCy = (e.getY(0) + e.getY(1)) / 2f
        invalidate()
    }

    private fun moveTwoFinger(e: MotionEvent) {
        if (!twoFinger) startTwoFinger(e)
        val d = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
        val cx = (e.getX(0) + e.getX(1)) / 2f
        val cy = (e.getY(0) + e.getY(1)) / 2f
        if (pinchDist > 8f && d > 8f) {
            val cur = scaleNow()
            val target = (cur * d / pinchDist).coerceIn(0.2f, 40f)
            val f = target / cur
            vm.postScale(f, f, cx, cy)
        }
        vm.postTranslate(cx - pinchCx, cy - pinchCy)
        vm.invert(inv)
        pinchDist = d
        pinchCx = cx
        pinchCy = cy
        invalidate()
    }

    private fun brushTouch(e: MotionEvent, x: Float, y: Float) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                strokePath = Path().apply { moveTo(x, y); lineTo(x + 0.01f, y) }
                lastX = x
                lastY = y
            }
            MotionEvent.ACTION_MOVE -> {
                val sp = strokePath ?: return
                sp.quadTo(lastX, lastY, (x + lastX) / 2f, (y + lastY) / 2f)
                lastX = x
                lastY = y
            }
            MotionEvent.ACTION_UP -> {
                val sp = strokePath ?: return
                sp.lineTo(x, y)
                pushUndo()
                val p = Paint(strokePaint)
                p.strokeWidth = brushSize
                if (tool == ERASER) p.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
                maskCanvas.drawPath(sp, p)
                strokePath = null
            }
            MotionEvent.ACTION_CANCEL -> strokePath = null
        }
        invalidate()
    }

    private fun lassoTouch(e: MotionEvent, x: Float, y: Float) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lassoPts.clear()
                lassoPts.add(floatArrayOf(x, y))
            }
            MotionEvent.ACTION_MOVE -> {
                val l = lassoPts.lastOrNull() ?: return
                // ignora tremida: só guarda pontos a pelo menos ~2 px da máscara de distância
                if (hypot(x - l[0], y - l[1]) >= 1.5f) lassoPts.add(floatArrayOf(x, y))
            }
            MotionEvent.ACTION_UP -> {
                if (lassoPts.size >= 3) {
                    pushUndo()
                    val pts2 = if (magnet) {
                        // gruda cada ponto no contorno e suaviza um pouco para não ficar serrilhado
                        val sn = lassoPts.map { snap(it[0], it[1]) }
                        sn.indices.map { i ->
                            val a = sn[(i - 1 + sn.size) % sn.size]
                            val b = sn[i]
                            val c2 = sn[(i + 1) % sn.size]
                            floatArrayOf((a[0] + 2f * b[0] + c2[0]) / 4f, (a[1] + 2f * b[1] + c2[1]) / 4f)
                        }
                    } else lassoPts
                    val lp = Path()
                    lp.moveTo(pts2[0][0], pts2[0][1])
                    for (i in 1 until pts2.size) lp.lineTo(pts2[i][0], pts2[i][1])
                    lp.close()
                    maskCanvas.drawPath(lp, fillPaint)
                }
                lassoPts.clear()
            }
            MotionEvent.ACTION_CANCEL -> lassoPts.clear()
        }
        invalidate()
    }

    private fun penTouch(e: MotionEvent, x: Float, y: Float) {
        val tol = 18f / scaleNow() // 18 px da tela
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragMoved = false
                // tocar no primeiro ponto fecha a curva
                if (pts.size >= 3 && hypot(x - pts[0].x, y - pts[0].y) < tol) {
                    penCommit(true)
                    dragging = null
                    return
                }
                // tocar perto de um ponto já posto: pega ele para mover
                val near = pts.firstOrNull { hypot(x - it.x, y - it.y) < tol }
                if (near != null) {
                    moving = true
                    dragging = near
                    return
                }
                moving = false
                val sp0 = snap(x, y)
                val p = Pt(sp0[0], sp0[1])
                pts.add(p)
                dragging = p
            }
            MotionEvent.ACTION_MOVE -> {
                val p = dragging ?: return
                if (moving) {
                    val dx = x - p.x
                    val dy = y - p.y
                    p.x = x
                    p.y = y
                    p.hx += dx
                    p.hy += dy
                    dragMoved = true
                    invalidate()
                    return
                }
                if (!dragMoved && hypot(x - p.x, y - p.y) < tol * 0.5f) return
                dragMoved = true
                // arrastar puxa a alça: ponto suave (curva)
                p.smooth = true
                p.hx = x
                p.hy = y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = null
        }
        invalidate()
    }
}
