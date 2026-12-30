package com.edition.mynative.movemotion

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/**
 * "Partes do personagem": o usuário escolhe uma parte da lista (Cabeça, Rosto, Olhos, Cabelo ou uma criada no +)
 * e toca no objeto com pontos de controle, no estilo do Ibis Paint: "+" inclui a área da cor tocada, "−" tira.
 * A barra "Limite" regula o quanto de variação de cor ainda conta como a mesma área.
 * Devolve "names", "types" e "paths" (um PNG de máscara por parte guardada, na ordem da lista).
 */
class PartesActivity : AppCompatActivity() {

    private class Part(val name: String, val type: String) {
        val pts = mutableListOf<FloatArray>()
        var limit = 0.5f
        var mask: Bitmap? = null
        var saved = false
        var savedMask: Bitmap? = null
    }

    private val palette = intArrayOf(
        0xFFD63FF0.toInt(), 0xFF22CCFF.toInt(), 0xFFFFC21A.toInt(), 0xFF3DDC84.toInt(),
        0xFFFF6B6B.toInt(), 0xFF9C7BFF.toInt(), 0xFFFF9F1C.toInt(), 0xFF00E5CC.toInt()
    )

    private val parts = mutableListOf(
        Part("Cabeça", "Parte"), Part("Rosto", "Parte"), Part("Olhos", "Parte"), Part("Cabelo", "Parte")
    )
    private var cur = 0
    private var include = true

    private lateinit var bg: Bitmap
    private lateinit var canvasView: SamCanvasView
    private lateinit var status: TextView
    private lateinit var chips: LinearLayout
    private lateinit var busyBox: View
    private lateinit var busyText: TextView
    private lateinit var btnInc: Button
    private lateinit var btnExc: Button

    private var magic: MagicSelect? = null
    private var bgPath: String? = null

    // pintar a parte arrancada (depois de Concluir)
    private var pendNames: Array<String> = emptyArray()
    private var pendTypes: Array<String> = emptyArray()
    private var pendPaths: Array<String> = emptyArray()
    private var paints: Array<String> = emptyArray()
    private var paintIdx = -1

    private val painter = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val i = paintIdx
        paintIdx = -1
        if (r.resultCode == RESULT_OK && i in paints.indices) {
            r.data?.getStringExtra("paint_path")?.let { paints[i] = it }
        }
        showPaintChooser()
    }

    /** Pintura manual: abre o editor de área que já existe no Move; o que voltar vira a seleção da parte. */
    private val paintEditor = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode != RESULT_OK) return@registerForActivityResult
        val d = r.data ?: return@registerForActivityResult
        val part = parts[cur]
        if (d.getBooleanExtra("mask_clear", false)) {
            part.mask = null
            part.pts.clear()
            part.saved = false
            refreshCanvas()
            refreshStatus()
            return@registerForActivityResult
        }
        val mp = d.getStringExtra("mask_path") ?: return@registerForActivityResult
        setBusy(true, "")
        worker.execute {
            var big: Bitmap? = null
            try {
                BitmapFactory.decodeFile(mp)?.let { big = fullSizeMask(it) }
            } catch (t: Throwable) {
            }
            runOnUiThread {
                if (closing) return@runOnUiThread
                setBusy(false)
                val b = big
                if (b == null) {
                    Toast.makeText(this, "Não deu para ler a pintura", Toast.LENGTH_SHORT).show()
                } else {
                    part.mask = b
                    part.pts.clear()
                    part.saved = false
                    refreshCanvas()
                    refreshStatus("Pintura aplicada em ${part.name}. Um novo toque começa outra seleção.")
                }
            }
        }
    }

    private val worker = Executors.newSingleThreadExecutor()
    private var ready = false
    private var busy = false
    private var closing = false
    private var showMask = true
    private lateinit var btnMask: Button
    private lateinit var limitText: TextView
    private lateinit var limitBar: SeekBar

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun style(b: Button, selected: Boolean = false, primary: Boolean = false) {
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
        b.setTextColor(if (selected || primary) Color.WHITE else Color.parseColor("#E9C6FF"))
        b.setPadding(dp(12), 0, dp(12), 0)
    }

    private fun button(text: String, click: () -> Unit): Button {
        val b = Button(this)
        b.text = text
        b.textSize = 13f
        b.minHeight = 0
        b.minimumHeight = 0
        b.setOnClickListener { click() }
        return b
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val path = intent.getStringExtra("bg_path")
        bgPath = path
        val raw = path?.let { BitmapFactory.decodeFile(it) }
        if (raw == null) {
            Toast.makeText(this, "Não deu para abrir o objeto", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        // até 1536 px no lado maior: basta para recortar e poupa memória no celular
        val big = maxOf(raw.width, raw.height)
        bg = if (big > 1536) {
            val s = 1536f / big
            Bitmap.createScaledBitmap(raw, (raw.width * s).toInt().coerceAtLeast(1), (raw.height * s).toInt().coerceAtLeast(1), true)
                .also { if (it !== raw) raw.recycle() }
        } else raw

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#0E0818"))

        // topo
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(dp(12), dp(8), dp(12), dp(8))
        val title = TextView(this)
        title.text = "Partes do personagem"
        title.setTextColor(Color.WHITE)
        title.textSize = 16f
        title.setTypeface(title.typeface, android.graphics.Typeface.BOLD)
        top.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val paint = ImageButton(this)
        paint.setImageResource(R.drawable.ic_brush)
        paint.setColorFilter(Color.WHITE)
        paint.contentDescription = "Pintar à mão"
        paint.setPadding(dp(9), dp(9), dp(9), dp(9))
        paint.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        paint.background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(Color.parseColor("#000000"))
            setStroke(dp(2), Color.parseColor("#9C4DFF"))
        }
        paint.setOnClickListener { openPaint() }
        top.addView(paint, LinearLayout.LayoutParams(dp(40), dp(40)).apply { setMargins(0, 0, dp(8), 0) })
        val done = button("Concluir") { finishWithParts() }
        style(done, primary = true)
        top.addView(done, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)))
        root.addView(top)

        // imagem + aviso de "lendo"
        val frame = FrameLayout(this)
        canvasView = SamCanvasView(this, bg)
        canvasView.onTap = { x, y -> onTapImage(x, y) }
        frame.addView(canvasView, FrameLayout.LayoutParams(-1, -1))
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER
        box.setBackgroundColor(Color.parseColor("#CC0E0818"))
        box.addView(ProgressBar(this))
        busyText = TextView(this)
        busyText.setTextColor(Color.WHITE)
        busyText.gravity = Gravity.CENTER
        busyText.setPadding(dp(24), dp(12), dp(24), 0)
        box.addView(busyText)
        busyBox = box
        frame.addView(box, FrameLayout.LayoutParams(-1, -1))
        busyBox.visibility = View.GONE
        root.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))

        status = TextView(this)
        status.setTextColor(Color.parseColor("#E9C6FF"))
        status.textSize = 12f
        status.setPadding(dp(12), dp(6), dp(12), dp(2))
        root.addView(status)

        // partes
        val hs = HorizontalScrollView(this)
        hs.isHorizontalScrollBarEnabled = false
        chips = LinearLayout(this)
        chips.orientation = LinearLayout.HORIZONTAL
        chips.setPadding(dp(8), dp(4), dp(8), dp(4))
        hs.addView(chips)
        root.addView(hs)

        // ferramentas
        val tools = LinearLayout(this)
        tools.orientation = LinearLayout.VERTICAL
        tools.setPadding(dp(8), dp(2), dp(8), dp(8))

        val limitRow = LinearLayout(this)
        limitRow.orientation = LinearLayout.HORIZONTAL
        limitRow.gravity = Gravity.CENTER_VERTICAL
        limitRow.setPadding(dp(6), dp(2), dp(6), dp(2))
        limitText = TextView(this)
        limitText.setTextColor(Color.parseColor("#E9C6FF"))
        limitText.textSize = 13f
        limitText.text = "Limite 0.50"
        limitRow.addView(limitText, LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.WRAP_CONTENT))
        limitBar = SeekBar(this)
        limitBar.max = 100
        limitBar.progress = 50
        limitBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, value: Int, fromUser: Boolean) {
                limitText.text = "Limite " + String.format(java.util.Locale.US, "%.2f", value / 100f)
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}

            override fun onStopTrackingTouch(sb: SeekBar?) {
                if (busy || !ready) return
                val part = parts[cur]
                part.limit = (sb?.progress ?: 50) / 100f
                if (part.pts.isNotEmpty()) {
                    part.saved = false
                    runSelect(part)
                }
            }
        })
        limitRow.addView(limitBar, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        tools.addView(limitRow)

        btnInc = button("＋ Incluir") { include = true; refreshTools() }
        btnExc = button("− Excluir") { include = false; refreshTools() }
        btnMask = button("Máscara") { showMask = !showMask; refreshTools(); refreshCanvas() }
        val undo = button("Desfazer") { undoPoint() }
        val clear = button("Limpar") { clearPart() }
        val save = button("Guardar ✓") { savePart() }
        style(undo)
        style(clear)
        style(save, primary = true)
        for (row in listOf(listOf(btnInc, btnExc, btnMask), listOf(undo, clear, save))) {
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            for (b in row) {
                r.addView(b, LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(3), dp(2), dp(3), dp(2)) })
            }
            tools.addView(r)
        }
        root.addView(tools)

        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        refreshChips()
        refreshTools()
        refreshStatus()
        startMagic()
    }

    // ---- preparo da imagem ----

    private fun setBusy(on: Boolean, text: String = "") {
        busy = on
        busyText.text = text
        busyBox.visibility = if (on && text.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun startMagic() {
        setBusy(true, "Preparando a imagem…")
        worker.execute {
            var err: String? = null
            try {
                magic = MagicSelect(bg)
            } catch (t: Throwable) {
                err = t.message ?: t.javaClass.simpleName
            }
            runOnUiThread {
                if (closing) return@runOnUiThread
                setBusy(false)
                if (err != null) {
                    Toast.makeText(this, "Falhou: $err", Toast.LENGTH_LONG).show()
                    finish()
                } else {
                    ready = true
                    refreshStatus()
                }
            }
        }
    }

    // ---- toques ----

    private fun onTapImage(x: Float, y: Float) {
        if (!ready || busy) return
        val part = parts[cur]
        if (!include && part.pts.none { it[2] > 0.5f }) {
            Toast.makeText(this, "Primeiro inclua uma área", Toast.LENGTH_SHORT).show()
            return
        }
        part.pts.add(floatArrayOf(x, y, if (include) 1f else 0f))
        part.saved = false
        runSelect(part)
    }

    private fun openPaint() {
        if (busy || !ready) return
        val path = bgPath ?: return
        val part = parts[cur]
        val i = Intent(this, MaskEditorActivity::class.java)
            .putExtra("bg_path", path)
            .putExtra("title", "Pintar: ${part.name}")
        part.mask?.let { m ->
            try {
                val f = File(cacheDir, "parts_paint_in.png")
                FileOutputStream(f).use { m.compress(Bitmap.CompressFormat.PNG, 100, it) }
                i.putExtra("mask_path", f.absolutePath)
            } catch (e: Exception) {
            }
        }
        paintEditor.launch(i)
    }

    /** Máscara do editor (até 512 px) -> tamanho da imagem, com borda firme. */
    private fun fullSizeMask(m: Bitmap): Bitmap {
        val w = bg.width
        val h = bg.height
        val up = Bitmap.createScaledBitmap(m, w, h, true)
        val px = IntArray(w * h)
        up.getPixels(px, 0, w, 0, 0, w, h)
        if (up !== m) up.recycle()
        for (k in px.indices) {
            val a = (px[k] ushr 24) / 255f
            val v = ((a - 0.5f) * 3f + 0.5f).coerceIn(0f, 1f)
            px[k] = ((v * 255f + 0.5f).toInt() shl 24) or 0x00FFFFFF
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    private fun runSelect(part: Part) {
        val m = magic ?: return
        val pts = part.pts.map { it.copyOf() }
        val limit = part.limit
        setBusy(true, "")
        refreshStatus("Selecionando…")
        worker.execute {
            var res: Bitmap? = null
            var err: String? = null
            try {
                res = m.select(pts, limit)
            } catch (t: Throwable) {
                err = t.message ?: t.javaClass.simpleName
            }
            runOnUiThread {
                if (closing) return@runOnUiThread
                setBusy(false)
                if (err != null) {
                    Toast.makeText(this, "Falhou: $err", Toast.LENGTH_LONG).show()
                    if (part.pts.isNotEmpty()) part.pts.removeAt(part.pts.size - 1)
                } else {
                    part.mask = res
                }
                refreshCanvas()
                refreshStatus()
            }
        }
    }

    private fun undoPoint() {
        if (busy) return
        val part = parts[cur]
        if (part.pts.isEmpty()) return
        part.pts.removeAt(part.pts.size - 1)
        part.saved = false
        if (part.pts.none { it[2] > 0.5f }) {
            part.pts.clear()
            part.mask = null
            refreshCanvas()
            refreshStatus()
        } else {
            runSelect(part)
        }
    }

    private fun clearPart() {
        if (busy) return
        val p = parts[cur]
        p.pts.clear()
        p.mask = null
        p.saved = false
        p.savedMask = null
        refreshChips()
        refreshCanvas()
        refreshStatus()
    }

    private fun savePart() {
        if (busy) return
        val p = parts[cur]
        val m = p.mask
        if (m == null) {
            Toast.makeText(this, "Toque no objeto para selecionar esta parte", Toast.LENGTH_SHORT).show()
            return
        }
        p.savedMask = m
        p.saved = true
        refreshChips()
        refreshCanvas()
        refreshStatus()
        // vai para a próxima parte que ainda não foi guardada
        val next = parts.indices.firstOrNull { it != cur && !parts[it].saved }
        if (next != null) selectPart(next)
    }

    // ---- interface ----

    private fun selectPart(i: Int) {
        cur = i
        limitBar.progress = (parts[i].limit * 100).toInt()
        refreshChips()
        refreshCanvas()
        refreshStatus()
    }

    private fun refreshTools() {
        style(btnInc, selected = include)
        style(btnExc, selected = !include)
        style(btnMask, selected = showMask)
    }

    private fun refreshStatus(msg: String? = null) {
        val p = parts[cur]
        status.text = msg ?: when {
            !ready -> "Preparando a imagem…"
            p.pts.isEmpty() -> "${p.name}: toque nessa parte do objeto."
            else -> "${p.name}: + inclui mais, − tira um pedaço, e a barra Limite ajusta a cor."
        }
    }

    private fun refreshChips() {
        chips.removeAllViews()
        for ((i, p) in parts.withIndex()) {
            val b = button((if (p.saved) "✓ " else "") + p.name) { selectPart(i) }
            style(b, selected = i == cur)
            chips.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        val plus = button("+") { addPartDialog() }
        style(plus, primary = true)
        chips.addView(plus, LinearLayout.LayoutParams(dp(48), dp(40)).apply { setMargins(dp(3), 0, dp(3), 0) })
    }

    private fun refreshCanvas() {
        val list = ArrayList<SamCanvasView.Overlay>()
        for ((i, p) in parts.withIndex()) {
            if (i == cur) continue
            val m = if (p.saved) p.savedMask else null
            if (m != null) list.add(SamCanvasView.Overlay(m, palette[i % palette.size], 70))
        }
        val p = parts[cur]
        val live = p.mask
        if (live != null && showMask) list.add(SamCanvasView.Overlay(live, palette[cur % palette.size], 140))
        canvasView.overlays = list
        canvasView.points = p.pts
    }

    private fun addPartDialog() {
        val name = EditText(this)
        name.hint = "Nome da parte (ex.: Boca, Orelha, Jaqueta)"
        name.setSingleLine()
        val types = arrayOf("Parte", "Rig", "Roupa")
        var chosen = 0
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(20), dp(8), dp(20), 0)
        col.addView(name)
        val rg = android.widget.RadioGroup(this)
        rg.orientation = LinearLayout.HORIZONTAL
        for ((i, t) in types.withIndex()) {
            val rb = android.widget.RadioButton(this)
            rb.text = t
            rb.id = 1000 + i
            rg.addView(rb)
        }
        rg.check(1000)
        rg.setOnCheckedChangeListener { _, id -> chosen = id - 1000 }
        col.addView(rg)
        AlertDialog.Builder(this)
            .setTitle("Nova parte")
            .setView(col)
            .setPositiveButton("Criar") { _, _ ->
                val n = name.text.toString().trim()
                if (n.isEmpty()) {
                    Toast.makeText(this, "Escreva um nome", Toast.LENGTH_SHORT).show()
                } else if (parts.any { it.name.equals(n, ignoreCase = true) }) {
                    Toast.makeText(this, "Já existe uma parte com esse nome", Toast.LENGTH_SHORT).show()
                } else {
                    parts.add(Part(n, types[chosen]))
                    selectPart(parts.size - 1)
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---- resultado ----

    private fun finishWithParts() {
        if (busy) return
        // a parte aberta com área recortada entra mesmo sem apertar "Guardar"
        val p = parts[cur]
        if (!p.saved) p.mask?.let {
            p.savedMask = it
            p.saved = true
        }
        val done = parts.filter { it.saved && it.savedMask != null }
        if (done.isEmpty()) {
            Toast.makeText(this, "Guarde pelo menos uma parte", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val names = ArrayList<String>()
            val types = ArrayList<String>()
            val paths = ArrayList<String>()
            for ((i, part) in done.withIndex()) {
                val f = File(cacheDir, "parte_$i.png")
                FileOutputStream(f).use { part.savedMask!!.compress(Bitmap.CompressFormat.PNG, 100, it) }
                names.add(part.name)
                types.add(part.type)
                paths.add(f.absolutePath)
            }
            pendNames = names.toTypedArray()
            pendTypes = types.toTypedArray()
            pendPaths = paths.toTypedArray()
            paints = Array(names.size) { "" }
            askPaint()
        } catch (e: Exception) {
            Toast.makeText(this, "Não deu para guardar as partes", Toast.LENGTH_SHORT).show()
        }
    }

    /** Ao recortar, o que estava atrás de outra peça fica vazio (a testa atrás do cabelo). Pergunta se quer pintar. */
    private fun askPaint() {
        AlertDialog.Builder(this)
            .setTitle("Pintar a parte arrancada?")
            .setMessage("Quando uma peça é recortada, o que estava atrás de outra fica vazio (por exemplo, a testa atrás do cabelo). Quer pintar para completar?")
            .setPositiveButton("Pintar agora") { _, _ -> showPaintChooser() }
            .setNegativeButton("Agora não") { _, _ -> deliver() }
            .setCancelable(false)
            .show()
    }

    private fun showPaintChooser() {
        val items = ArrayList<String>()
        for (i in pendNames.indices) items.add((if (paints[i].isNotEmpty()) "✓ " else "") + pendNames[i])
        items.add("Terminar")
        AlertDialog.Builder(this)
            .setTitle("Qual parte pintar?")
            .setItems(items.toTypedArray()) { _, which ->
                if (which >= pendNames.size) deliver() else startPaint(which)
            }
            .setCancelable(false)
            .show()
    }

    private fun startPaint(i: Int) {
        val path = bgPath
        if (path == null) {
            deliver()
            return
        }
        paintIdx = i
        painter.launch(
            Intent(this, PinturaActivity::class.java)
                .putExtra("bg_path", path)
                .putExtra("mask_path", pendPaths[i])
                .putExtra("title", "Pintar: " + pendNames[i])
                .putExtra("index", i)
        )
    }

    private fun deliver() {
        setResult(
            RESULT_OK,
            Intent().putExtra("names", pendNames).putExtra("types", pendTypes)
                .putExtra("paths", pendPaths).putExtra("paints", paints)
        )
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (parts.any { it.saved || it.pts.isNotEmpty() }) {
            AlertDialog.Builder(this)
                .setMessage("Sair sem criar as partes?")
                .setPositiveButton("Sair") { _, _ -> finish() }
                .setNegativeButton("Continuar", null)
                .show()
        } else finish()
    }

    override fun onDestroy() {
        closing = true
        worker.shutdown()
        super.onDestroy()
    }
}
