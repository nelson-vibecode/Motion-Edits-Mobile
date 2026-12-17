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
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max

/**
 * Editor do Rig de boneco, em 3 passos: 1) JUNTAS: arraste cada bolinha para a articulação; 2) PARTES: o programa divide
 * o objeto em partes (ou você desenha cada uma com o editor de área); 3) POSE: arraste as mãos, pés, cabeça... e grave a
 * pose neste instante (vira keyframes). Devolve "rig_path" (partes e juntas) e, se gravou, "pose" (valores das propriedades).
 */
class RigEditorActivity : AppCompatActivity() {

    private lateinit var bg: Bitmap
    private lateinit var rig: RigData
    private lateinit var pose: FloatArray
    private lateinit var alpha: ByteArray
    private lateinit var small: Bitmap
    private lateinit var canvasView: RigCanvasView
    private lateinit var hint: TextView
    private lateinit var content: LinearLayout
    private val tabButtons = ArrayList<Button>()
    private var mode = RigCanvasView.JOINTS
    private var sel = 0
    private var changed = false
    private var bgPath = ""
    private var partChips = ArrayList<Button>()
    private var firstPartsOpen = true
    /** Pontos que a IA tirou (fundo): ficam fora do boneco (rótulo 255) mesmo quando divide de novo. */
    private var discard: BooleanArray? = null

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

    private fun btn(label: String, size: Float = 12f, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = label
        b.isAllCaps = false
        b.textSize = size
        b.minWidth = 0
        b.minimumWidth = 0
        b.setPadding(dp(8), 0, dp(8), 0)
        b.setOnClickListener { onClick() }
        styleBtn(b)
        return b
    }

    private val maskLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val d = r.data
        if (r.resultCode == RESULT_OK && d != null && !d.getBooleanExtra("mask_clear", false)) {
            val p = d.getStringExtra("mask_path") ?: return@registerForActivityResult
            val m = BitmapFactory.decodeFile(p) ?: return@registerForActivityResult
            applyPartMask(m)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        bgPath = intent.getStringExtra("bg_path") ?: ""
        val b = BitmapFactory.decodeFile(bgPath)
        if (b == null) {
            Toast.makeText(this, "Não deu para abrir a imagem do objeto", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        bg = b
        val template = intent.getIntExtra("template", 0)
        val parts = RigTemplates.parts(template)

        // grade das partes: lado maior 768, na proporção do objeto
        val k = 768f / max(bg.width, bg.height)
        val gw = max(8, (bg.width * k).toInt())
        val gh = max(8, (bg.height * k).toInt())
        small = Bitmap.createScaledBitmap(bg, gw, gh, true)
        val px = IntArray(gw * gh)
        small.getPixels(px, 0, gw, 0, 0, gw, gh)
        alpha = ByteArray(gw * gh) { i -> (px[i] ushr 24).toByte() }

        var loaded: RigData? = null
        intent.getStringExtra("rig_path")?.let { p ->
            loaded = RigData.readFrom(File(p))?.takeIf { it.template == template && it.w == gw && it.h == gh && it.joints.size == parts.size * 2 }
        }
        rig = loaded ?: run {
            val bx = RigMath.alphaBox(alpha, gw, gh)
            RigData(template, gw, gh, ByteArray(gw * gh), RigTemplates.defaultJoints(template, bx[0], bx[1], bx[2], bx[3]))
        }
        if (rig.labels.any { (it.toInt() and 255) == 255 }) discard = BooleanArray(rig.labels.size) { (rig.labels[it].toInt() and 255) == 255 }
        pose = intent.getFloatArrayExtra("pose")?.takeIf { it.size == RigTemplates.paramCount(template) }
            ?: RigTemplates.restPose(template)
        mode = if (loaded != null && rig.hasParts()) RigCanvasView.PARTS else RigCanvasView.JOINTS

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
            text = if (template == 1) "Rig stickman" else "Rig humano"
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(Button(this).apply {
            text = "Pronto"
            isAllCaps = false
            typeface = Typeface.DEFAULT_BOLD
            styleBtn(this, primary = true)
            setOnClickListener { finishWith(false) }
        }, LinearLayout.LayoutParams(dp(84), dp(38)))
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))

        canvasView = RigCanvasView(this, bg, small, rig, alpha, pose)
        canvasView.onChanged = { changed = true }
        canvasView.onPick = { part -> if (mode == RigCanvasView.PARTS) { sel = part; refreshChips(); canvasView.selected = part; canvasView.invalidateOverlay() } }
        root.addView(canvasView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.parseColor("#0F0919"))
                cornerRadii = floatArrayOf(dp(18).toFloat(), dp(18).toFloat(), dp(18).toFloat(), dp(18).toFloat(), 0f, 0f, 0f, 0f)
                setStroke(dp(1), Color.parseColor("#3B1766"))
            }
            setPadding(0, dp(8), 0, dp(6))
        }
        root.addView(panel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(6), 0, dp(6), 0) }
        val names = listOf("1  Juntas", "2  Partes")
        for ((i, n) in names.withIndex()) {
            val tb = btn(n, 13f) { setMode(i) }
            tabButtons.add(tb)
            tabs.addView(tb, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        panel.addView(tabs, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)))

        hint = TextView(this).apply {
            setTextColor(Color.parseColor("#A58BC7"))
            textSize = 11f
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(4), dp(10), dp(2))
        }
        panel.addView(hint)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        setContentView(root)
        setMode(mode)
    }

    private fun setMode(m: Int) {
        if (m == RigCanvasView.POSE && !rig.hasParts()) {
            Toast.makeText(this, "Primeiro divida o objeto em partes (passo 2)", Toast.LENGTH_SHORT).show()
            setMode(RigCanvasView.PARTS)
            return
        }
        if (m == RigCanvasView.PARTS && !rig.hasParts() && firstPartsOpen) {
            firstPartsOpen = false
            autoSplit(false)
        }
        mode = m
        canvasView.mode = m
        canvasView.selected = sel
        canvasView.invalidateOverlay()
        for ((i, b) in tabButtons.withIndex()) styleBtn(b, i == m)
        content.removeAllViews()
        partChips.clear()
        when (m) {
            RigCanvasView.JOINTS -> {
                hint.text = "Arraste cada bolinha para a articulação do boneco (ombro, cotovelo, joelho...). Dois dedos: zoom e mover."
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(6), dp(4), dp(6), 0) }
                row.addView(btn("Posição padrão") { resetJoints() }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
                row.addView(btn("Dividir em partes") { setMode(RigCanvasView.PARTS); autoSplit(true) }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
                content.addView(row)
            }
            RigCanvasView.PARTS -> {
                hint.text = "Toque numa parte (na lista ou na imagem). \"Desenhar parte\" abre o editor de área para você pintar só ela. Pontos sem parte ficam parados."
                val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(6), dp(2), dp(6), 0) }
                val parts = RigTemplates.parts(rig.template)
                for (i in parts.indices) {
                    val c = btn(parts[i].name, 12f) { sel = i; canvasView.selected = i; canvasView.invalidateOverlay(); refreshChips() }
                    partChips.add(c)
                    chips.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)).apply { setMargins(dp(2), 0, dp(2), 0) })
                }
                content.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)))
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(6), dp(2), dp(6), 0) }
                row.addView(btn("Desenhar parte") { drawPart() }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
                row.addView(btn("Apagar parte") { clearPart() }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
                row.addView(btn("Dividir de novo") { confirmAuto() }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
                content.addView(row)
                refreshChips()
            }
            else -> {
                hint.text = "Arraste as bolinhas coloridas: mão, pé, cabeça... A bolinha branca (quadril) move o boneco todo. Depois toque em \"Gravar pose\"."
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(6), dp(4), dp(6), 0) }
                row.addView(btn("Zerar pose") { resetPose() }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
                val rec = Button(this).apply {
                    text = "Gravar pose agora"
                    isAllCaps = false
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    styleBtn(this, primary = true)
                    setOnClickListener { finishWith(true) }
                }
                row.addView(rec, LinearLayout.LayoutParams(0, dp(40), 2f).apply { setMargins(dp(2), 0, dp(2), 0) })
                content.addView(row)
            }
        }
    }

    private fun refreshChips() {
        val parts = RigTemplates.parts(rig.template)
        for ((i, c) in partChips.withIndex()) {
            val has = rig.partPixels(i) > 0
            c.text = (if (has) "✓ " else "") + parts[i].name
            styleBtn(c, i == sel)
        }
    }

    private fun resetJoints() {
        val bx = RigMath.alphaBox(alpha, rig.w, rig.h)
        val j = RigTemplates.defaultJoints(rig.template, bx[0], bx[1], bx[2], bx[3])
        System.arraycopy(j, 0, rig.joints, 0, j.size)
        changed = true
        canvasView.invalidate()
    }

    private fun resetPose() {
        System.arraycopy(RigTemplates.restPose(rig.template), 0, pose, 0, pose.size)
        canvasView.invalidate()
    }

    private fun confirmAuto() {
        if (!rig.hasParts()) {
            autoSplit(true)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Dividir de novo?")
            .setMessage("As partes que você desenhou serão trocadas pela divisão automática, que segue as juntas.")
            .setPositiveButton("Dividir") { _, _ -> autoSplit(true) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    /** Divide o objeto pelas juntas (cada ponto vai para o osso mais perto). */
    private fun autoSplit(say: Boolean) {
        val ar = bg.width.toFloat() / bg.height
        val lab = RigMath.autoLabels(rig.template, rig.joints, alpha, rig.w, rig.h, ar)
        discard?.let { d -> for (i in lab.indices) if (d[i]) lab[i] = 255.toByte() }
        System.arraycopy(lab, 0, rig.labels, 0, lab.size)
        changed = true
        canvasView.invalidateOverlay()
        if (partChips.isNotEmpty()) refreshChips()
        if (say) Toast.makeText(this, "Dividido pelas juntas. Ajuste cada parte se precisar.", Toast.LENGTH_SHORT).show()
    }

    private var paintedByHand = false

    private fun drawPart() {
        val w = rig.w
        val h = rig.h
        val id = (sel + 1).toByte()
        val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val px = IntArray(w * h)
        for (i in px.indices) if (rig.labels[i] == id) px[i] = Color.argb(255, 80, 120, 255)
        bm.setPixels(px, 0, w, 0, 0, w, h)
        try {
            val f = File(cacheDir, "rig_part_in.png")
            java.io.FileOutputStream(f).use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
            maskLauncher.launch(
                Intent(this, MaskEditorActivity::class.java)
                    .putExtra("bg_path", bgPath)
                    .putExtra("mask_path", f.absolutePath)
                    .putExtra("title", "Parte: " + RigTemplates.parts(rig.template)[sel].name)
            )
        } catch (e: Exception) {
            Toast.makeText(this, "Não deu para abrir o editor", Toast.LENGTH_SHORT).show()
        }
    }

    /** O que foi pintado no editor de área vira a parte escolhida (tira esses pontos das outras partes). */
    private fun applyPartMask(m: Bitmap) {
        val w = rig.w
        val h = rig.h
        val sm = if (m.width == w && m.height == h) m else Bitmap.createScaledBitmap(m, w, h, true)
        val px = IntArray(w * h)
        sm.getPixels(px, 0, w, 0, 0, w, h)
        val id = (sel + 1).toByte()
        for (i in px.indices) {
            val inMask = (px[i] ushr 24) >= 128
            val visible = (alpha[i].toInt() and 255) >= 3
            if (inMask && visible) rig.labels[i] = id
            else if (!inMask && rig.labels[i] == id) rig.labels[i] = 0
        }
        paintedByHand = true
        changed = true
        canvasView.invalidateOverlay()
        refreshChips()
    }

    private fun clearPart() {
        val id = (sel + 1).toByte()
        for (i in rig.labels.indices) if (rig.labels[i] == id) rig.labels[i] = 0
        changed = true
        canvasView.invalidateOverlay()
        refreshChips()
    }

    private fun confirmExit() {
        if (!changed) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Sair sem guardar?")
            .setMessage("O que você ajustou no boneco será perdido.")
            .setPositiveButton("Sair") { _, _ -> setResult(RESULT_CANCELED); finish() }
            .setNegativeButton("Continuar", null)
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        confirmExit()
    }

    private fun finishWith(recordPose: Boolean) {
        val out = Intent()
        // sem partes o boneco não faz nada: divide pelas juntas automaticamente ao tocar em Pronto
        if (!rig.hasParts()) {
            autoSplit(false)
            Toast.makeText(this, "Dividi o boneco pelas juntas. Para ajustar, abra \"Editar juntas e partes\".", Toast.LENGTH_LONG).show()
        }
        if (rig.hasParts()) {
            // contorno parado das bordas macias: estende cada parte um pouco
            RigMath.dilateLabels(rig.labels, alpha, rig.w, rig.h, 1)
            // pintou partes à mão: o que ficou sem pintar (fundo) é removido
            if (paintedByHand) for (i in rig.labels.indices) if (rig.labels[i].toInt() == 0) rig.labels[i] = 255.toByte()
            try {
                val f = File(cacheDir, "rig_out.bin")
                rig.writeTo(f)
                out.putExtra("rig_path", f.absolutePath)
            } catch (e: Exception) {
                Toast.makeText(this, "Não deu para guardar o boneco", Toast.LENGTH_SHORT).show()
                return
            }
        } else if (recordPose) {
            Toast.makeText(this, "Divida o objeto em partes primeiro", Toast.LENGTH_SHORT).show()
            return
        } else {
            Toast.makeText(this, "Sem partes o Rig não faz nada. Divida o objeto no passo 2.", Toast.LENGTH_SHORT).show()
        }
        if (recordPose) out.putExtra("pose", pose)
        setResult(RESULT_OK, out)
        finish()
    }
}

/** Área do editor do Rig: objeto, juntas, partes coloridas e boneco posado; zoom e mover com dois dedos. */
class RigCanvasView(
    context: Context,
    private val bg: Bitmap,
    private val small: Bitmap,
    private val rig: RigData,
    private val alphaPx: ByteArray,
    private val pose: FloatArray
) : View(context) {

    companion object {
        const val JOINTS = 0
        const val PARTS = 1
        const val POSE = 2
    }

    var mode = JOINTS
    var selected = 0
    var onChanged: () -> Unit = {}
    var onPick: (Int) -> Unit = {}

    private val gw = rig.w
    private val gh = rig.h
    private val ar = bg.width.toFloat() / bg.height
    private val vm = Matrix()
    private val inv = Matrix()
    private var fitted = false
    private var overlay: Bitmap? = null
    private var overlayDirty = true
    private var partBmps: Array<Bitmap?> = emptyArray()
    private var partOff: Array<IntArray> = emptyArray()
    private var partsDirty = true
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f * resources.displayMetrics.density }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 11f * resources.displayMetrics.density }
    private val d = resources.displayMetrics.density
    private val checker = Paint().apply { color = Color.parseColor("#17102A") }

    // arrastar
    private var dragJoint = -1
    private var dragPart = -1
    private var dragRoot = false
    private var rootStart = FloatArray(4)
    private var lastX = 0f
    private var lastY = 0f
    private var twoFinger = false
    private var lastDist = 0f
    private var lastCx = 0f
    private var lastCy = 0f
    private var downX = 0f
    private var downY = 0f
    private var moved = false

    private val pm = FloatArray(16 * 6)
    private val tmp = FloatArray(2)

    fun invalidateOverlay() {
        overlayDirty = true
        partsDirty = true
        invalidate()
    }

    private fun color(k: Int, a: Int): Int {
        val hsv = floatArrayOf((k * 360f / RigTemplates.parts(rig.template).size) % 360f, 0.75f, 1f)
        return Color.HSVToColor(a, hsv)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        fit()
    }

    private fun fit() {
        if (width == 0 || height == 0) return
        val s = minOf((width - 16 * d) / gw, (height - 16 * d) / gh)
        vm.reset()
        vm.postScale(s, s)
        vm.postTranslate((width - gw * s) / 2f, (height - gh * s) / 2f)
        fitted = true
    }

    private fun toGrid(x: Float, y: Float, out: FloatArray) {
        vm.invert(inv)
        out[0] = x
        out[1] = y
        inv.mapPoints(out)
    }

    private fun jointView(k: Int, out: FloatArray) {
        out[0] = rig.joints[k * 2] * gw
        out[1] = rig.joints[k * 2 + 1] * gh
        vm.mapPoints(out)
    }

    /** Matriz (em px da grade) da transformação uv [g] da parte. */
    private fun toPx(g: FloatArray, off: Int, out: Matrix) {
        val a = g[off]
        val b = g[off + 1]
        val c = g[off + 2]
        val dd = g[off + 3]
        val tx = g[off + 4]
        val ty = g[off + 5]
        out.setValues(floatArrayOf(a, b * gw / gh, tx * gw, c * gh / gw, dd, ty * gh, 0f, 0f, 1f))
    }

    private fun buildOverlay() {
        val px = IntArray(gw * gh)
        val cols = IntArray(RigTemplates.parts(rig.template).size)
        val colsSel = IntArray(cols.size)
        for (k in cols.indices) {
            cols[k] = color(k, 110)
            colsSel[k] = color(k, 210)
        }
        for (i in px.indices) {
            val l = rig.labels[i].toInt() and 255
            if (l in 1..cols.size) px[i] = if (l - 1 == selected) colsSel[l - 1] else cols[l - 1]
            else if ((alphaPx[i].toInt() and 255) > 20) px[i] = Color.argb(70, 255, 255, 255)
        }
        val b = overlay ?: Bitmap.createBitmap(gw, gh, Bitmap.Config.ARGB_8888).also { overlay = it }
        b.setPixels(px, 0, gw, 0, 0, gw, gh)
        overlayDirty = false
    }

    private fun buildParts() {
        val n = RigTemplates.parts(rig.template).size
        partBmps = arrayOfNulls(n)
        partOff = Array(n) { IntArray(2) }
        val src = IntArray(gw * gh)
        small.getPixels(src, 0, gw, 0, 0, gw, gh)
        for (k in 0 until n) {
            val id = (k + 1).toByte()
            var x0 = gw
            var y0 = gh
            var x1 = -1
            var y1 = -1
            for (y in 0 until gh) for (x in 0 until gw) {
                if (rig.labels[y * gw + x] == id) {
                    if (x < x0) x0 = x
                    if (x > x1) x1 = x
                    if (y < y0) y0 = y
                    if (y > y1) y1 = y
                }
            }
            if (x1 < 0) continue
            val w = x1 - x0 + 1
            val h = y1 - y0 + 1
            val px = IntArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                if (rig.labels[(y + y0) * gw + (x + x0)] == id) px[y * w + x] = src[(y + y0) * gw + (x + x0)]
            }
            val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bm.setPixels(px, 0, w, 0, 0, w, h)
            partBmps[k] = bm
            partOff[k][0] = x0
            partOff[k][1] = y0
        }
        partsDirty = false
    }

    override fun onDraw(c: Canvas) {
        if (!fitted) fit()
        c.drawColor(Color.parseColor("#0A0612"))
        val parts = RigTemplates.parts(rig.template)
        c.save()
        c.concat(vm)
        // fundo xadrez simples para ver a transparência
        c.drawRect(0f, 0f, gw.toFloat(), gh.toFloat(), checker)
        if (mode == POSE) {
            if (partsDirty) buildParts()
            RigMath.poseMatrices(rig, pose, ar, pm)
            val order = parts.indices.sortedBy { parts[it].z }
            val m = Matrix()
            for (k in order) {
                val bm = partBmps.getOrNull(k) ?: continue
                c.save()
                toPx(pm, k * 6, m)
                c.concat(m)
                c.drawBitmap(bm, partOff[k][0].toFloat(), partOff[k][1].toFloat(), paint)
                c.restore()
            }
        } else {
            c.drawBitmap(bg, null, android.graphics.RectF(0f, 0f, gw.toFloat(), gh.toFloat()), paint)
            if (mode == PARTS) {
                if (overlayDirty) buildOverlay()
                overlay?.let { c.drawBitmap(it, 0f, 0f, null) }
            }
        }
        c.restore()
        drawSkeleton(c)
    }

    private fun drawSkeleton(c: Canvas) {
        val parts = RigTemplates.parts(rig.template)
        val a = FloatArray(2)
        val b = FloatArray(2)
        if (mode == POSE) {
            RigMath.poseMatrices(rig, pose, ar, pm)
            val m = Matrix()
            for (k in parts.indices) {
                val e = FloatArray(2)
                RigMath.endOf(rig, k, e)
                toPx(pm, k * 6, m)
                // junta e ponta já na pose
                a[0] = rig.joints[k * 2] * gw; a[1] = rig.joints[k * 2 + 1] * gh
                b[0] = e[0] * gw; b[1] = e[1] * gh
                m.mapPoints(a); vm.mapPoints(a)
                m.mapPoints(b); vm.mapPoints(b)
                line.color = color(k, 200)
                c.drawLine(a[0], a[1], b[0], b[1], line)
                dot.color = if (k == 0) Color.WHITE else color(k, 255)
                // k = 0 (quadril): o ponto que move tudo fica na junta; os outros ficam na ponta do osso
                val px = if (k == 0) a[0] else b[0]
                val py = if (k == 0) a[1] else b[1]
                c.drawCircle(px, py, 11f * d, dot)
                dot.color = Color.parseColor("#0A0612")
                c.drawCircle(px, py, 4f * d, dot)
            }
            return
        }
        for (k in 1 until parts.size) {
            jointView(k, a)
            val p = parts[k].parent
            b[0] = rig.joints[p * 2] * gw; b[1] = rig.joints[p * 2 + 1] * gh
            vm.mapPoints(b)
            line.color = color(k, 170)
            c.drawLine(a[0], a[1], b[0], b[1], line)
        }
        for (k in parts.indices) {
            jointView(k, a)
            val big = mode == JOINTS
            dot.color = if (k == 0) Color.WHITE else color(k, 255)
            c.drawCircle(a[0], a[1], (if (big) 12f else 6f) * d, dot)
            if (big) {
                dot.color = Color.parseColor("#0A0612")
                c.drawCircle(a[0], a[1], 4f * d, dot)
                c.drawText(parts[k].name, a[0] + 14f * d, a[1] - 8f * d, txt)
            }
        }
    }

    private fun nearestJoint(x: Float, y: Float): Int {
        val a = FloatArray(2)
        var best = -1
        var bd = 30f * d
        for (k in 0 until RigTemplates.parts(rig.template).size) {
            jointView(k, a)
            val dd = hypot(a[0] - x, a[1] - y)
            if (dd < bd) {
                bd = dd
                best = k
            }
        }
        return best
    }

    /** Alça da pose perto do toque: -2 = quadril (move tudo), k >= 1 = ponta do osso da parte k. */
    private fun nearestHandle(x: Float, y: Float): Int {
        val parts = RigTemplates.parts(rig.template)
        RigMath.poseMatrices(rig, pose, ar, pm)
        val m = Matrix()
        val a = FloatArray(2)
        var best = -1
        var bd = 34f * d
        for (k in parts.indices) {
            val e = FloatArray(2)
            RigMath.endOf(rig, k, e)
            toPx(pm, k * 6, m)
            if (k == 0) {
                a[0] = rig.joints[0] * gw; a[1] = rig.joints[1] * gh
            } else {
                a[0] = e[0] * gw; a[1] = e[1] * gh
            }
            m.mapPoints(a)
            vm.mapPoints(a)
            val dd = hypot(a[0] - x, a[1] - y)
            if (dd < bd) {
                bd = dd
                best = if (k == 0) -2 else k
            }
        }
        return best
    }

    private fun dragPose(x: Float, y: Float) {
        val g = FloatArray(2)
        toGrid(x, y, g)
        if (dragRoot) {
            pose[0] = rootStart[2] + (g[0] - rootStart[0]) / gw * 100f
            pose[1] = rootStart[3] + (g[1] - rootStart[1]) / gh * 100f
            return
        }
        val k = dragPart
        val parts = RigTemplates.parts(rig.template)
        RigMath.poseMatrices(rig, pose, ar, pm)
        val m = Matrix()
        toPx(pm, parts[k].parent * 6, m)
        val j = floatArrayOf(rig.joints[k * 2] * gw, rig.joints[k * 2 + 1] * gh)
        val e = FloatArray(2)
        RigMath.endOf(rig, k, e)
        val r = floatArrayOf(e[0] * gw - j[0], e[1] * gh - j[1])
        val jw = floatArrayOf(j[0], j[1])
        m.mapPoints(jw)
        val v0 = floatArrayOf(r[0], r[1])
        m.mapVectors(v0)
        val ang = atan2(g[1] - jw[1], g[0] - jw[0]) - atan2(v0[1], v0[0])
        var deg = Math.toDegrees(ang.toDouble()).toFloat()
        while (deg > 180f) deg -= 360f
        while (deg < -180f) deg += 360f
        pose[RigTemplates.angleParam(k)] = deg
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                twoFinger = false
                moved = false
                dragJoint = -1
                dragPart = -1
                dragRoot = false
                downX = ev.x
                downY = ev.y
                lastX = ev.x
                lastY = ev.y
                if (mode == JOINTS) dragJoint = nearestJoint(ev.x, ev.y)
                if (mode == POSE) {
                    val h = nearestHandle(ev.x, ev.y)
                    if (h == -2) {
                        dragRoot = true
                        val g = FloatArray(2)
                        toGrid(ev.x, ev.y, g)
                        rootStart = floatArrayOf(g[0], g[1], pose[0], pose[1])
                    } else if (h >= 1) dragPart = h
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                twoFinger = true
                dragJoint = -1
                dragPart = -1
                dragRoot = false
                lastDist = hypot(ev.getX(0) - ev.getX(1), ev.getY(0) - ev.getY(1))
                lastCx = (ev.getX(0) + ev.getX(1)) / 2f
                lastCy = (ev.getY(0) + ev.getY(1)) / 2f
            }
            MotionEvent.ACTION_MOVE -> {
                if (twoFinger && ev.pointerCount >= 2) {
                    val dist = hypot(ev.getX(0) - ev.getX(1), ev.getY(0) - ev.getY(1))
                    val cx = (ev.getX(0) + ev.getX(1)) / 2f
                    val cy = (ev.getY(0) + ev.getY(1)) / 2f
                    if (lastDist > 0f) {
                        val s = (dist / lastDist).coerceIn(0.5f, 2f)
                        vm.postScale(s, s, cx, cy)
                    }
                    vm.postTranslate(cx - lastCx, cy - lastCy)
                    lastDist = dist
                    lastCx = cx
                    lastCy = cy
                    invalidate()
                } else if (!twoFinger) {
                    if (hypot(ev.x - downX, ev.y - downY) > 6f * d) moved = true
                    if (dragJoint >= 0) {
                        val g = FloatArray(2)
                        toGrid(ev.x, ev.y, g)
                        rig.joints[dragJoint * 2] = (g[0] / gw).coerceIn(-0.5f, 1.5f)
                        rig.joints[dragJoint * 2 + 1] = (g[1] / gh).coerceIn(-0.5f, 1.5f)
                        onChanged()
                        invalidate()
                    } else if (dragPart >= 1 || dragRoot) {
                        dragPose(ev.x, ev.y)
                        invalidate()
                    } else {
                        // um dedo em lugar vazio: move a imagem
                        vm.postTranslate(ev.x - lastX, ev.y - lastY)
                        invalidate()
                    }
                    lastX = ev.x
                    lastY = ev.y
                }
            }
            MotionEvent.ACTION_UP -> {
                if (mode == PARTS && !moved && !twoFinger) {
                    val g = FloatArray(2)
                    toGrid(ev.x, ev.y, g)
                    val xi = g[0].toInt()
                    val yi = g[1].toInt()
                    if (xi in 0 until gw && yi in 0 until gh) {
                        val l = rig.labels[yi * gw + xi].toInt() and 255
                        if (l > 0) onPick(l - 1)
                    }
                }
                twoFinger = false
            }
            MotionEvent.ACTION_CANCEL -> twoFinger = false
            MotionEvent.ACTION_POINTER_UP -> {
                // volta para um dedo sem pular
                val i = if (ev.actionIndex == 0) 1 else 0
                lastX = ev.getX(i)
                lastY = ev.getY(i)
                twoFinger = false
                dragJoint = -1
                dragPart = -1
                dragRoot = false
            }
        }
        return true
    }
}
