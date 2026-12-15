package com.edition.mynative.movemotion

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Tela do Dissolver: mostra o objeto e você deforma com o dedo, como a Caneta de Dissolver do ibisPaint.
 * Modos: Empurrar, Encolher, Inchar, Girar e Restaurar. Devolve "field_path" (campo de deformação) ou "field_clear".
 */
class LiquifyEditorActivity : AppCompatActivity() {

    private lateinit var view: LiquifyView
    private val toolButtons = HashMap<Int, Button>()
    private lateinit var sizeLabel: TextView
    private lateinit var forceLabel: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()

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
        val bg = intent.getStringExtra("bg_path")?.let { BitmapFactory.decodeFile(it) }
        if (bg == null) {
            Toast.makeText(this, "Não deu para abrir a imagem do objeto", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val old = intent.getStringExtra("field_path")?.let { DispField.readFrom(File(it)) }
        view = LiquifyView(this, bg, old)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0612"))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            insets
        }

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
            text = "Dissolver"
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val undo = ImageButton(this).apply {
            setImageResource(R.drawable.ic_undo)
            setBackgroundResource(android.R.color.transparent)
            contentDescription = "Desfazer"
            setOnClickListener { view.undo() }
        }
        val redo = ImageButton(this).apply {
            setImageResource(R.drawable.ic_redo)
            setBackgroundResource(android.R.color.transparent)
            contentDescription = "Refazer"
            setOnClickListener { view.redo() }
        }
        bar.addView(undo, LinearLayout.LayoutParams(dp(44), dp(48)))
        bar.addView(redo, LinearLayout.LayoutParams(dp(44), dp(48)))
        bar.addView(Button(this).apply {
            text = "Pronto"
            isAllCaps = false
            typeface = Typeface.DEFAULT_BOLD
            styleBtn(this, primary = true)
            setOnClickListener { finishWithField() }
        }, LinearLayout.LayoutParams(dp(84), dp(38)))
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))

        root.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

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

        panel.addView(TextView(this).apply {
            text = "Passe o dedo na imagem para deformar. Dois dedos: zoom e mover."
            setTextColor(Color.parseColor("#A58BC7"))
            textSize = 11f
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(2), dp(8), dp(4))
        })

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
            styleBtn(b)
            toolButtons[tool] = b
            tools.addView(b, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        toolBtn("Empurrar", LiquifyView.PUSH)
        toolBtn("Encolher", LiquifyView.PINCH)
        toolBtn("Inchar", LiquifyView.BLOAT)
        toolBtn("Girar", LiquifyView.TWIRL)
        toolBtn("Restaurar", LiquifyView.RESTORE)
        panel.addView(tools, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)))

        sizeLabel = TextView(this).apply { setTextColor(Color.WHITE); textSize = 12f }
        val sizeBar = SeekBar(this).apply {
            styleSeek(this)
            max = 100
            progress = 40
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    view.brushFrac = 0.03f + p / 100f * 0.5f
                    sizeLabel.text = "Espessura ${p}"
                    view.invalidate()
                }

                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        view.brushFrac = 0.03f + 0.4f * 0.5f
        sizeLabel.text = "Espessura 40"
        panel.addView(row(sizeLabel, sizeBar), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))

        forceLabel = TextView(this).apply { setTextColor(Color.WHITE); textSize = 12f }
        val forceBar = SeekBar(this).apply {
            styleSeek(this)
            max = 100
            progress = 70
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    view.force = max(0.05f, p / 100f)
                    forceLabel.text = "Força ${p}%"
                }

                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        view.force = 0.7f
        forceLabel.text = "Força 70%"
        panel.addView(row(forceLabel, forceBar), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))

        val misc = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(6), 0, dp(6), dp(6)) }
        misc.addView(Button(this).apply {
            text = "Zerar tudo"
            isAllCaps = false
            textSize = 12f
            styleBtn(this)
            setOnClickListener { view.clearAll() }
        }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        panel.addView(misc, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        setContentView(root)
        selectTool(LiquifyView.PUSH)
    }

    private fun row(label: TextView, bar: SeekBar): View {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(10), 0)
        }
        r.addView(label, LinearLayout.LayoutParams(dp(110), ViewGroup.LayoutParams.WRAP_CONTENT))
        r.addView(bar, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return r
    }

    private fun selectTool(t: Int) {
        view.tool = t
        for ((id, b) in toolButtons) styleBtn(b, id == t)
    }

    private fun confirmExit() {
        if (!view.changed) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Sair sem guardar?")
            .setMessage("A deformação que você fez será perdida.")
            .setPositiveButton("Sair") { _, _ -> setResult(RESULT_CANCELED); finish() }
            .setNegativeButton("Continuar", null)
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        confirmExit()
    }

    private fun finishWithField() {
        if (!view.hasAnyDeform()) {
            setResult(RESULT_OK, Intent().putExtra("field_clear", true))
            finish()
            return
        }
        try {
            val f = File(cacheDir, "field_out.bin")
            view.buildField().writeTo(f)
            setResult(RESULT_OK, Intent().putExtra("field_path", f.absolutePath))
            finish()
        } catch (e: Exception) {
            Toast.makeText(this, "Não deu para guardar a deformação", Toast.LENGTH_SHORT).show()
        }
    }
}

/** Área de deformar: imagem com o campo aplicado ao vivo, pincel de dissolver e zoom. */
class LiquifyView(context: Context, bg: Bitmap, initial: DispField?) : View(context) {

    companion object {
        const val PUSH = 0
        const val PINCH = 1
        const val BLOAT = 2
        const val TWIRL = 3
        const val RESTORE = 4
        private const val GRID_LONG = 192
        private const val PREV_LONG = 384
    }

    var tool = PUSH
    var force = 0.7f

    /** Raio do pincel como fração do lado maior da imagem. */
    var brushFrac = 0.2f
    var changed = false
        private set

    // grade do campo (em pixels da grade) e prévia
    private val gw: Int
    private val gh: Int
    private val pw: Int
    private val ph: Int
    private val fx: FloatArray
    private val fy: FloatArray
    private val tx: FloatArray
    private val ty: FloatArray
    private val src: IntArray
    private val preview: Bitmap
    private val previewPx: IntArray

    private val undoStack = ArrayList<Array<FloatArray>>()
    private val redoStack = ArrayList<Array<FloatArray>>()

    init {
        val aspect = bg.width.toFloat() / bg.height
        if (aspect >= 1f) {
            gw = GRID_LONG
            gh = max(8, (GRID_LONG / aspect).toInt())
            pw = PREV_LONG
            ph = max(8, (PREV_LONG / aspect).toInt())
        } else {
            gh = GRID_LONG
            gw = max(8, (GRID_LONG * aspect).toInt())
            ph = PREV_LONG
            pw = max(8, (PREV_LONG * aspect).toInt())
        }
        fx = FloatArray(gw * gh)
        fy = FloatArray(gw * gh)
        tx = FloatArray(gw * gh)
        ty = FloatArray(gw * gh)
        val sb = Bitmap.createScaledBitmap(bg, pw, ph, true)
        src = IntArray(pw * ph)
        sb.getPixels(src, 0, pw, 0, 0, pw, ph)
        if (sb !== bg) sb.recycle()
        preview = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
        previewPx = IntArray(pw * ph)
        if (initial != null && initial.w == gw && initial.h == gh) initial.toFloats(fx, fy)
        else if (initial != null) {
            // grade de outro tamanho: reamostra
            val ox = FloatArray(initial.w * initial.h)
            val oy = FloatArray(initial.w * initial.h)
            initial.toFloats(ox, oy)
            for (y in 0 until gh) for (x in 0 until gw) {
                val sx = ((x + 0.5f) / gw * initial.w - 0.5f).coerceIn(0f, initial.w - 1f)
                val sy = ((y + 0.5f) / gh * initial.h - 0.5f).coerceIn(0f, initial.h - 1f)
                fx[y * gw + x] = sample(ox, initial.w, initial.h, sx, sy) / initial.w * gw
                fy[y * gw + x] = sample(oy, initial.w, initial.h, sx, sy) / initial.h * gh
            }
        }
        rebuildPreview()
    }

    private val vm = Matrix()
    private val inv = Matrix()
    private var laidOut = false
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val checkA = Paint().apply { color = Color.parseColor("#24133A") }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#E9C6FF")
        strokeWidth = 3f
    }

    // toque
    private var down = false
    private var lx = 0f
    private var ly = 0f
    private var cursorX = 0f
    private var cursorY = 0f
    private var twoFinger = false
    private var cancelled = false
    private var pinchDist = 0f
    private var pinchCx = 0f
    private var pinchCy = 0f
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (down && !twoFinger && (tool == PINCH || tool == BLOAT || tool == TWIRL || tool == RESTORE)) {
                applyHold(lx, ly)
                rebuildPreview()
                invalidate()
            }
            if (down) handler.postDelayed(this, 30)
        }
    }

    private fun sample(a: FloatArray, w: Int, h: Int, x: Float, y: Float): Float {
        val x0 = floor(x).toInt().coerceIn(0, w - 1)
        val y0 = floor(y).toInt().coerceIn(0, h - 1)
        val x1 = min(w - 1, x0 + 1)
        val y1 = min(h - 1, y0 + 1)
        val ax = (x - x0).coerceIn(0f, 1f)
        val ay = (y - y0).coerceIn(0f, 1f)
        val t = a[y0 * w + x0] * (1 - ax) + a[y0 * w + x1] * ax
        val b = a[y1 * w + x0] * (1 - ax) + a[y1 * w + x1] * ax
        return t * (1 - ay) + b * ay
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (w <= 0 || h <= 0) return
        val s = min(w / pw.toFloat(), h / ph.toFloat()) * 0.96f
        vm.reset()
        vm.postScale(s, s)
        vm.postTranslate((w - pw * s) / 2f, (h - ph * s) / 2f)
        vm.invert(inv)
        laidOut = true
    }

    private fun scaleNow(): Float {
        val v = FloatArray(9)
        vm.getValues(v)
        return hypot(v[Matrix.MSCALE_X], v[Matrix.MSKEW_Y])
    }

    /** Ponto da tela -> pixel da prévia. */
    private fun toPrev(x: Float, y: Float): FloatArray {
        val p = floatArrayOf(x, y)
        inv.mapPoints(p)
        return p
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.parseColor("#150B24"))
        c.save()
        c.concat(vm)
        val cs = 16f
        var yy = 0
        while (yy * cs < ph) {
            var xx = 0
            while (xx * cs < pw) {
                if ((xx + yy) % 2 == 1) c.drawRect(xx * cs, yy * cs, min((xx + 1) * cs, pw.toFloat()), min((yy + 1) * cs, ph.toFloat()), checkA)
                xx++
            }
            yy++
        }
        c.drawBitmap(preview, 0f, 0f, bmpPaint)
        if (down && !twoFinger) {
            ring.strokeWidth = 2.5f / scaleNow()
            c.drawCircle(cursorX, cursorY, brushFrac * max(pw, ph), ring)
        }
        c.restore()
    }

    // ---------- deformar ----------

    private fun snapshot(): Array<FloatArray> = arrayOf(fx.copyOf(), fy.copyOf())

    private fun pushUndo() {
        undoStack.add(snapshot())
        if (undoStack.size > 20) undoStack.removeAt(0)
        redoStack.clear()
        changed = true
    }

    fun undo() {
        val s = undoStack.removeLastOrNull() ?: return
        redoStack.add(snapshot())
        System.arraycopy(s[0], 0, fx, 0, fx.size)
        System.arraycopy(s[1], 0, fy, 0, fy.size)
        rebuildPreview()
        invalidate()
    }

    fun redo() {
        val s = redoStack.removeLastOrNull() ?: return
        undoStack.add(snapshot())
        System.arraycopy(s[0], 0, fx, 0, fx.size)
        System.arraycopy(s[1], 0, fy, 0, fy.size)
        rebuildPreview()
        invalidate()
    }

    fun clearAll() {
        pushUndo()
        fx.fill(0f)
        fy.fill(0f)
        rebuildPreview()
        invalidate()
    }

    fun hasAnyDeform(): Boolean {
        for (i in fx.indices) if (kotlin.math.abs(fx[i]) > 0.05f || kotlin.math.abs(fy[i]) > 0.05f) return true
        return false
    }

    fun buildField(): DispField = DispField.fromFloats(gw, gh, fx, fy)

    /** Aplica o pincel em (x, y) da prévia. dx, dy = quanto o dedo andou (em px da prévia); só o Empurrar usa. */
    private fun applyBrush(px: Float, py: Float, dxP: Float, dyP: Float, mode: Int) {
        val k = gw / pw.toFloat() // prévia -> grade
        val cx = px * k
        val cy = py * k
        val r = max(2f, brushFrac * max(pw, ph) * k)
        val x0 = max(0, floor(cx - r).toInt())
        val x1 = min(gw - 1, kotlin.math.ceil(cx + r).toInt())
        val y0 = max(0, floor(cy - r).toInt())
        val y1 = min(gh - 1, kotlin.math.ceil(cy + r).toInt())
        if (x0 > x1 || y0 > y1) return
        System.arraycopy(fx, 0, tx, 0, fx.size)
        System.arraycopy(fy, 0, ty, 0, fy.size)
        val dx = dxP * k * force
        val dy = dyP * k * force
        val maxF = 0.45f
        for (y in y0..y1) for (x in x0..x1) {
            val ddx = x - cx
            val ddy = y - cy
            val d = hypot(ddx, ddy)
            if (d >= r) continue
            val t = 1f - d / r
            val w = t * t * (3f - 2f * t)
            val i = y * gw + x
            if (mode == RESTORE) {
                val f = 1f - min(1f, 0.25f * force * w * 2f)
                fx[i] = tx[i] * f
                fy[i] = ty[i] * f
                continue
            }
            var sx = x.toFloat()
            var sy = y.toFloat()
            when (mode) {
                PUSH -> { sx = x - dx * w; sy = y - dy * w }
                PINCH -> { val kk = 0.07f * force * w; sx = x + ddx * kk; sy = y + ddy * kk }
                BLOAT -> { val kk = 0.07f * force * w; sx = x - ddx * kk; sy = y - ddy * kk }
                TWIRL -> {
                    val a = 0.14f * force * w
                    val ca = cos(a)
                    val sa = sin(a)
                    sx = cx + ddx * ca - ddy * sa
                    sy = cy + ddx * sa + ddy * ca
                }
            }
            val gx = sx.coerceIn(0f, gw - 1f)
            val gy = sy.coerceIn(0f, gh - 1f)
            fx[i] = (sample(tx, gw, gh, gx, gy) + (sx - x)).coerceIn(-maxF * gw, maxF * gw)
            fy[i] = (sample(ty, gw, gh, gx, gy) + (sy - y)).coerceIn(-maxF * gh, maxF * gh)
        }
    }

    private fun applyHold(px: Float, py: Float) {
        applyBrush(px, py, 0f, 0f, tool)
    }

    /** Refaz a imagem de prévia com o campo atual. */
    private fun rebuildPreview() {
        val sxk = gw / pw.toFloat()
        val syk = gh / ph.toFloat()
        for (y in 0 until ph) {
            val gy = ((y + 0.5f) * syk - 0.5f).coerceIn(0f, gh - 1f)
            for (x in 0 until pw) {
                val gx = ((x + 0.5f) * sxk - 0.5f).coerceIn(0f, gw - 1f)
                val ox = sample(fx, gw, gh, gx, gy) / sxk
                val oy = sample(fy, gw, gh, gx, gy) / syk
                previewPx[y * pw + x] = bilinear(x + 0.5f + ox, y + 0.5f + oy)
            }
        }
        preview.setPixels(previewPx, 0, pw, 0, 0, pw, ph)
    }

    private fun bilinear(x: Float, y: Float): Int {
        val xf = x - 0.5f
        val yf = y - 0.5f
        if (xf < -1f || yf < -1f || xf > pw || yf > ph) return 0
        val x0 = floor(xf).toInt()
        val y0 = floor(yf).toInt()
        val ax = xf - x0
        val ay = yf - y0
        fun px(xx: Int, yy: Int): Int = if (xx < 0 || yy < 0 || xx >= pw || yy >= ph) 0 else src[yy * pw + xx]
        val p00 = px(x0, y0)
        val p10 = px(x0 + 1, y0)
        val p01 = px(x0, y0 + 1)
        val p11 = px(x0 + 1, y0 + 1)
        var out = 0
        for (sh in intArrayOf(24, 16, 8, 0)) {
            val a = (p00 ushr sh) and 255
            val b = (p10 ushr sh) and 255
            val c = (p01 ushr sh) and 255
            val d = (p11 ushr sh) and 255
            val v = (a * (1 - ax) + b * ax) * (1 - ay) + (c * (1 - ax) + d * ax) * ay
            out = out or (v.toInt().coerceIn(0, 255) shl sh)
        }
        return out
    }

    // ---------- toque ----------

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!laidOut) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (e.pointerCount == 2) {
                    twoFinger = true
                    down = false
                    pinchDist = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
                    pinchCx = (e.getX(0) + e.getX(1)) / 2f
                    pinchCy = (e.getY(0) + e.getY(1)) / 2f
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (e.pointerCount <= 2) {
                    twoFinger = false
                    cancelled = true
                }
                return true
            }
        }
        if (twoFinger || e.pointerCount >= 2) {
            if (e.actionMasked == MotionEvent.ACTION_MOVE && e.pointerCount >= 2) {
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
            return true
        }
        if (cancelled) {
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) cancelled = false
            return true
        }
        val p = toPrev(e.x, e.y)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pushUndo()
                down = true
                lx = p[0]
                ly = p[1]
                cursorX = p[0]
                cursorY = p[1]
                handler.postDelayed(tick, 30)
            }
            MotionEvent.ACTION_MOVE -> {
                if (down) {
                    if (tool == PUSH) {
                        // empurra em passos curtos para a deformação seguir o dedo sem pular
                        val dx = p[0] - lx
                        val dy = p[1] - ly
                        val dist = hypot(dx, dy)
                        val step = max(2f, brushFrac * max(pw, ph) * 0.25f)
                        val n = max(1, (dist / step).toInt())
                        for (i in 1..n) {
                            applyBrush(lx + dx * i / n, ly + dy * i / n, dx / n, dy / n, PUSH)
                        }
                        rebuildPreview()
                    }
                    lx = p[0]
                    ly = p[1]
                    cursorX = p[0]
                    cursorY = p[1]
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                down = false
                handler.removeCallbacks(tick)
                invalidate()
            }
        }
        return true
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(tick)
        super.onDetachedFromWindow()
    }
}
