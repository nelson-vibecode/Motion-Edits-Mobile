package com.edition.mynative.movemotion

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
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

/**
 * Pintar a parte arrancada: depois de recortar, a peça fica com buraco onde outra coisa cobria (a testa atrás do
 * cabelo, por exemplo). Aqui o usuário completa a peça. Recebe "bg_path" (o objeto), "mask_path" (a área da peça),
 * "title" e "index"; devolve "paint_path" (PNG só com a tinta, no tamanho do objeto) se pintou algo.
 */
class PinturaActivity : AppCompatActivity() {

    private lateinit var view: PinturaView
    private lateinit var colorBtn: Button
    private lateinit var undoBtn: Button
    private lateinit var redoBtn: Button
    private val toolBtns = ArrayList<Pair<Int, Button>>()
    private lateinit var aimBtn: Button
    private var index = 0

    private val hsv = floatArrayOf(0f, 0f, 1f)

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
        b.setPadding(dp(8), 0, dp(8), 0)
    }

    private fun button(text: String, click: () -> Unit): Button {
        val b = Button(this)
        b.text = text
        b.textSize = 12.5f
        b.minHeight = 0
        b.minimumHeight = 0
        b.minWidth = 0
        b.minimumWidth = 0
        b.setOnClickListener { click() }
        return b
    }

    private fun label(t: String): TextView {
        val v = TextView(this)
        v.text = t
        v.setTextColor(Color.parseColor("#E9C6FF"))
        v.textSize = 12f
        return v
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        index = intent.getIntExtra("index", 0)
        val bgPath = intent.getStringExtra("bg_path")
        val maskPath = intent.getStringExtra("mask_path")
        val raw = bgPath?.let { BitmapFactory.decodeFile(it) }
        val maskRaw = maskPath?.let { BitmapFactory.decodeFile(it) }
        if (raw == null || maskRaw == null) {
            Toast.makeText(this, "Não deu para abrir a peça", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        // o mesmo limite da tela Partes (1536 px), para a pintura ter o tamanho das máscaras
        val big = maxOf(raw.width, raw.height)
        val bg = if (big > 1536) {
            val s = 1536f / big
            Bitmap.createScaledBitmap(raw, (raw.width * s).toInt().coerceAtLeast(1), (raw.height * s).toInt().coerceAtLeast(1), true)
        } else raw
        // a peça: o objeto só dentro da área recortada
        val part = Bitmap.createBitmap(bg.width, bg.height, Bitmap.Config.ARGB_8888)
        val pc = Canvas(part)
        pc.drawBitmap(bg, 0f, 0f, null)
        val dstIn = Paint(Paint.FILTER_BITMAP_FLAG)
        dstIn.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        pc.drawBitmap(maskRaw, null, Rect(0, 0, bg.width, bg.height), dstIn)

        view = PinturaView(this, bg, part)
        view.onPick = { c ->
            setColor(c)
            // depois de pegar a cor, volta ao pincel
            selectTool(PinturaView.BRUSH)
        }
        view.onMessage = { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() }
        view.onHistory = { refreshHistory() }

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#0E0818"))
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            insets
        }

        // topo
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(dp(12), dp(8), dp(12), dp(8))
        val title = TextView(this)
        title.text = intent.getStringExtra("title") ?: "Pintar a parte"
        title.setTextColor(Color.WHITE)
        title.textSize = 16f
        title.setTypeface(title.typeface, android.graphics.Typeface.BOLD)
        top.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val done = button("Concluir") { finishWithPaint() }
        style(done, primary = true)
        top.addView(done, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)))
        root.addView(top)

        root.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val tools = LinearLayout(this)
        tools.orientation = LinearLayout.VERTICAL
        tools.setPadding(dp(8), dp(4), dp(8), dp(8))

        // linha 1: ferramentas
        val row1 = LinearLayout(this)
        row1.orientation = LinearLayout.HORIZONTAL
        for ((name, t) in listOf(
            "Pincel" to PinturaView.BRUSH, "Borracha" to PinturaView.ERASER,
            "Conta-gotas" to PinturaView.PICK, "Auto" to PinturaView.AUTO
        )) {
            val b = button(name) { selectTool(t) }
            toolBtns.add(t to b)
            row1.addView(b, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
        }
        tools.addView(row1)

        // linha 2: tamanho
        val sizeText = label("Tamanho 24")
        val sizeBar = SeekBar(this)
        sizeBar.max = 100
        sizeBar.progress = 20
        sizeBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, v: Int, fromUser: Boolean) {
                view.size = 2f + v * v * 0.04f + v * 0.5f
                sizeText.text = "Tamanho " + view.size.toInt()
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        view.size = 2f + 20 * 20 * 0.04f + 20 * 0.5f
        sizeText.text = "Tamanho " + view.size.toInt()
        tools.addView(seekRow(sizeText, sizeBar))

        // linha 3: suavizar
        val stabText = label("Suavizar 40%")
        val stabBar = SeekBar(this)
        stabBar.max = 92
        stabBar.progress = 40
        stabBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, v: Int, fromUser: Boolean) {
                view.stabilizer = v / 100f
                stabText.text = "Suavizar $v%"
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        view.stabilizer = 0.4f
        tools.addView(seekRow(stabText, stabBar))

        // linha 4: cor, mira, desfazer, refazer, limpar
        val row4 = LinearLayout(this)
        row4.orientation = LinearLayout.HORIZONTAL
        colorBtn = button("Cor") { openColorDialog() }
        aimBtn = button("Mira") {
            view.aimOffset = !view.aimOffset
            style(aimBtn, selected = view.aimOffset)
            Toast.makeText(this, if (view.aimOffset) "Mira acima do dedo: o pincel pinta mais acima de onde você toca" else "Mira desligada", Toast.LENGTH_SHORT).show()
        }
        undoBtn = button("Desfazer") { view.undo() }
        redoBtn = button("Refazer") { view.redo() }
        val clear = button("Limpar") { view.clearAll() }
        for (b in listOf(colorBtn, aimBtn, undoBtn, redoBtn, clear)) {
            style(b)
            row4.addView(b, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
        }
        tools.addView(row4)
        root.addView(tools)

        setContentView(root)
        setColor(Color.WHITE)
        selectTool(PinturaView.BRUSH)
        refreshHistory()
    }

    private fun seekRow(t: TextView, bar: SeekBar): View {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(dp(6), dp(1), dp(6), dp(1))
        r.addView(t, LinearLayout.LayoutParams(dp(104), ViewGroup.LayoutParams.WRAP_CONTENT))
        r.addView(bar, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return r
    }

    private fun selectTool(t: Int) {
        view.tool = t
        for ((id, b) in toolBtns) style(b, selected = id == t)
    }

    private fun refreshHistory() {
        undoBtn.alpha = if (view.canUndo) 1f else 0.4f
        redoBtn.alpha = if (view.canRedo) 1f else 0.4f
    }

    private fun setColor(c: Int) {
        view.color = c
        Color.colorToHSV(c, hsv)
        val d = GradientDrawable()
        d.cornerRadius = dp(12).toFloat()
        d.setColor(c)
        d.setStroke(dp(2), Color.WHITE)
        colorBtn.background = d
        colorBtn.stateListAnimator = null
        colorBtn.isAllCaps = false
        colorBtn.setTextColor(if (hsv[2] > 0.6f && hsv[1] < 0.5f) Color.BLACK else Color.WHITE)
    }

    private fun openColorDialog() {
        val h = hsv.copyOf()
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(16), dp(20), dp(8))
        val sample = View(this)
        fun upd() {
            sample.setBackgroundColor(Color.HSVToColor(h))
        }
        upd()
        box.addView(sample, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        fun bar(name: String, max: Int, start: Int, setter: (Int) -> Unit) {
            box.addView(label(name).apply { setTextColor(Color.DKGRAY) })
            val sb = SeekBar(this)
            sb.max = max
            sb.progress = start
            sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, v: Int, fromUser: Boolean) {
                    setter(v)
                    upd()
                }

                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
            box.addView(sb)
        }
        bar("Matiz", 359, h[0].toInt()) { h[0] = it.toFloat() }
        bar("Saturação", 100, (h[1] * 100).toInt()) { h[1] = it / 100f }
        bar("Brilho", 100, (h[2] * 100).toInt()) { h[2] = it / 100f }
        AlertDialog.Builder(this)
            .setTitle("Cor")
            .setView(box)
            .setPositiveButton("Usar") { _, _ -> setColor(Color.HSVToColor(h)) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun finishWithPaint() {
        if (!view.hasPaint()) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        try {
            val out = view.exportPaint()
            val f = File(cacheDir, "pintura_$index.png")
            FileOutputStream(f).use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
            setResult(RESULT_OK, Intent().putExtra("paint_path", f.absolutePath).putExtra("index", index))
            finish()
        } catch (e: Exception) {
            Toast.makeText(this, "Não deu para guardar a pintura", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onBackPressed() {
        if (!view.hasPaint()) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Sair sem guardar?")
            .setMessage("A pintura desta peça será descartada.")
            .setPositiveButton("Descartar") { _, _ ->
                setResult(RESULT_CANCELED)
                finish()
            }
            .setNegativeButton("Continuar pintando", null)
            .show()
    }
}
