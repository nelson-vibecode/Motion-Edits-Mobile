package com.edition.mynative.movemotion

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.edition.mynative.movemotion.databinding.PanelFillBinding
import kotlin.math.roundToInt

/**
 * Painel "Cor e preenchimento". Abas: sem preenchimento, cor sólida, degradê e imagem.
 *
 *  - Sólida: cabeçalho com hex + opacidade da cor ("+" guarda em "Minhas cores"), grade de
 *    cores, Preset / Import / Export. À direita: conta-gotas (lupa no preview, ✓ confirma),
 *    modo quadrado (saturação/brilho + anel de matiz + opacidade) e paleta (tela cheia).
 *  - Degradê: duas cores (toque na metade do cabeçalho para escolher qual editar); o botão do
 *    meio mostra ângulo e linear/radial; a paleta edita a cor ativa.
 *  - Imagem: escolher da galeria e ajustar (cobrir / esticar).
 *  - ◆ e curva: a cor tem a própria sala de keyframes ("Cor").
 *
 * Degradê e imagem só valem para formas (texto continua só com cor sólida).
 */
class FillPanel(
    private val activity: AppCompatActivity,
    private val b: PanelFillBinding,
    private val currentTime: () -> Float,
    /** Pede um novo quadro ao player (preview ao vivo). */
    private val onChange: () -> Unit,
    /** Salva e registra o ponto de desfazer. */
    private val onCommit: () -> Unit,
    private val onOpenChanged: () -> Unit,
    /** Abre o seletor de imagens; o resultado volta por [setImage]. */
    private val onPickImage: () -> Unit,
    /** Abre o editor de curva da sala Cor. */
    private val onOpenCurve: (Track) -> Unit,
    /** A sala de keyframes atual passou a ser a Cor. */
    private val onRoom: (Track) -> Unit,
    /** Liga/desliga a lupa do conta-gotas no preview (a cor volta por [pickColor]). */
    private val onEyedropper: (Boolean) -> Unit
) {

    var isOpen = false
        private set

    private var layer: ShapeLayer? = null
    private val hsv = FloatArray(3)

    /** Sólida: modo quadrado. Degradê: ajustes (ângulo, linear/radial). */
    private var fineMode = false

    /** Degradê: qual das duas cores os controles editam (0 ou 1). */
    private var stop = 0

    /** Conta-gotas ligado: cores para voltar se for cancelado. */
    private var dropping = false
    private var saved: Triple<Int, Int, Float>? = null

    private val density = activity.resources.displayMetrics.density
    private val accent = ContextCompat.getColor(activity, R.color.accent)
    private val white = ContextCompat.getColor(activity, R.color.white)
    private val prefs = activity.getSharedPreferences("movemotion_colors", Context.MODE_PRIVATE)
    private var palette = prefs.getInt("palette", 0).coerceIn(0, PALETTES.size)

    private val wheel = ColorWheelView(activity)
    private val radialBtn = TextView(activity)

    private fun dp(v: Int) = (v * density).toInt()

    init {
        b.btnFlBack.setOnClickListener { close() }
        b.btnFlKey.setOnClickListener { toggleKey() }
        b.btnFlEase.setOnClickListener { openCurve() }

        b.btnFlNone.setOnClickListener { setFillMode(0) }
        b.btnFlSolid.setOnClickListener { setFillMode(1) }
        b.btnFlGradient.setOnClickListener { setFillMode(2) }
        b.btnFlTexture.setOnClickListener { setFillMode(3) }

        b.btnFlPicker.setOnClickListener { if (dropping) stopDropper(confirm = true) else startDropper() }
        b.btnFlLayer.setOnClickListener {
            val m = layer?.fillMode ?: return@setOnClickListener
            if (m == 1 || m == 2) {
                stopDropper(confirm = false)
                fineMode = !fineMode
                loadActive()
                updateUi()
            } else soon()
        }
        b.btnFlPalette.setOnClickListener { openFullPicker() }

        b.btnFlPreset.setOnClickListener { showPresets(it) }
        b.btnFlImport.setOnClickListener { importColors() }
        b.btnFlExport.setOnClickListener { exportColors() }

        b.flHeader.setOnClickListener {
            if (layer?.fillMode == 3) onPickImage() else promptHex()
        }
        b.flPlus.isClickable = true
        b.flPlus.setOnClickListener { layer?.let { addMine(activeColor(it)) } }
        b.flStopA.setOnClickListener { selectStop(0) }
        b.flStopB.setOnClickListener { selectStop(1) }

        b.btnFlPickImage.setOnClickListener { onPickImage() }
        b.btnFlFit.setOnClickListener {
            val l = layer ?: return@setOnClickListener
            l.fillFit = if (l.fillFit == 0) 1 else 0
            updateUi()
            onChange()
            onCommit()
        }

        // modo quadrado
        wheel.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        )
        wheel.onColor = { h, a ->
            hsv[0] = h[0]; hsv[1] = h[1]; hsv[2] = h[2]
            layer?.fillAlpha = a
            applyColor(Color.HSVToColor(hsv), commit = false, syncSliders = false)
        }
        wheel.onEnd = { commitColor() }
        b.flWheelHost.addView(wheel)

        // degradê: matiz/saturação/brilho agora ficam no quadrado e na paleta; aqui fica
        // só o ângulo + linear/radial
        listOf(b.flHue, b.flSat, b.flBri).forEach { (it.parent as? View)?.visibility = View.GONE }
        radialBtn.apply {
            background = ContextCompat.getDrawable(activity, R.drawable.bg_fl_button)
            setTextColor(white)
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(12), 0, dp(12), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)
            ).apply { marginStart = dp(8) }
            setOnClickListener { toggleRadial() }
        }
        b.flAngleRow.addView(radialBtn)

        buildSwatches()

        b.flAngle.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                if (!fromUser) return
                val l = layer ?: return
                l.gradAngle = p.toFloat()
                onChange()
            }

            override fun onStartTrackingTouch(s: SeekBar) = Unit
            override fun onStopTrackingTouch(s: SeekBar) {
                commitColor()
            }
        })
    }

    fun open(l: ShapeLayer) {
        layer = l
        // grupo: só cor e degradê (sem foto nem vídeo)
        b.btnFlTexture.visibility = if (l.kind == LayerKind.GROUP) View.GONE else View.VISIBLE
        if (l.kind == LayerKind.GROUP && l.fillMode == 3) l.fillMode = 1
        stop = 0
        fineMode = false
        loadActive()
        updateUi()
        if (!isOpen) {
            isOpen = true
            b.root.visibility = View.VISIBLE
            onOpenChanged()
        }
        onRoom(Track.COLOR)
    }

    fun close() {
        if (!isOpen) return
        stopDropper(confirm = false)
        isOpen = false
        b.root.visibility = View.GONE
        layer = null
        onOpenChanged()
    }

    /** A agulha andou (cor animada) ou desfazer: mostra a cor do instante atual. */
    fun refresh() {
        if (layer == null || dropping) return
        loadActive()
        updateUi()
    }

    /** O seletor devolveu uma imagem para preencher a forma. */
    fun setImage(uri: String, current: ShapeLayer? = null) {
        // o seletor pode devolver depois de a camada ter sido recriada (desfazer, colar): usa a camada de agora
        val l = current ?: layer ?: return
        layer = l
        l.fillUri = uri
        l.fillMode = 3
        updateUi()
        onChange()
        onCommit()
    }

    // ---- Keyframes da cor ----

    private fun toggleKey() {
        val l = layer ?: return
        val t = currentTime()
        val name = activity.getString(R.string.room_color)
        if (l.hasKeyframeAt(Track.COLOR, t)) {
            l.removeKeyframeAt(Track.COLOR, t)
            Toast.makeText(activity, activity.getString(R.string.room_key_removed, name), Toast.LENGTH_SHORT).show()
        } else {
            l.captureColorKey(t)
            Toast.makeText(activity, activity.getString(R.string.room_key_added, name), Toast.LENGTH_SHORT).show()
        }
        onChange()
        onCommit()
        updateLeft()
    }

    private fun openCurve() {
        val l = layer ?: return
        if (l.keys(Track.COLOR).size < 2) {
            Toast.makeText(
                activity,
                activity.getString(R.string.room_need_two, activity.getString(R.string.room_color)),
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        stopDropper(confirm = false)
        onOpenCurve(Track.COLOR)
    }

    /** Fim de uma edição de cor: com keyframes de cor, grava no instante atual; depois salva. */
    private fun commitColor() {
        val l = layer ?: return
        if (l.keys(Track.COLOR).isNotEmpty()) l.captureColorKey(currentTime())
        onCommit()
        updateLeft()
    }

    private fun updateLeft() {
        val l = layer ?: return
        val onKey = l.hasKeyframeAt(Track.COLOR, currentTime())
        b.btnFlKey.imageTintList = ColorStateList.valueOf(if (onKey) accent else white)
        b.btnFlEase.imageTintList = ColorStateList.valueOf(
            if (l.keys(Track.COLOR).any { !Curves.isLinear(it.curve) }) accent else white
        )
    }

    // ---- Conta-gotas ----

    private fun startDropper() {
        val l = layer ?: return
        if (l.fillMode != 1 && l.fillMode != 2) {
            soon()
            return
        }
        saved = Triple(l.color, l.gradColor, l.fillAlpha)
        dropping = true
        updateUi()
        onEyedropper(true)
    }

    /** A lupa leu uma cor do preview. */
    fun pickColor(c: Int) {
        if (!dropping) return
        applyColor(c, commit = false, syncSliders = true)
    }

    private fun stopDropper(confirm: Boolean) {
        if (!dropping) return
        dropping = false
        onEyedropper(false)
        val l = layer
        if (l != null) {
            if (confirm) commitColor()
            else saved?.let { (c1, c2, a) ->
                l.color = c1
                l.gradColor = c2
                l.fillAlpha = a
                onChange()
            }
        }
        saved = null
        loadActive()
        updateUi()
    }

    // ---- Seletor em tela cheia ----

    private fun openFullPicker() {
        val l = layer ?: return
        if (l.fillMode != 1 && l.fillMode != 2) {
            soon()
            return
        }
        stopDropper(confirm = false)
        val before = Triple(l.color, l.gradColor, l.fillAlpha)
        ColorPickerDialog(
            activity, activeColor(l), l.fillAlpha, swatches(),
            onLive = { c, a ->
                l.fillAlpha = a
                applyColor(c, commit = false, syncSliders = true)
            },
            onDone = { c, a ->
                l.fillAlpha = a
                applyColor(c, commit = false, syncSliders = true)
                commitColor()
            },
            onCancel = {
                l.color = before.first
                l.gradColor = before.second
                l.fillAlpha = before.third
                loadActive()
                updateUi()
                onChange()
            },
            onAddMine = { addMine(it) }
        ).show()
    }

    // ---- Modo de preenchimento ----

    private fun setFillMode(m: Int) {
        val l = layer ?: return
        // forma, imagem e vídeo aceitam todos os modos (nenhum, sólido, degradê, imagem); texto só cor sólida
        val allModes = l.kind == LayerKind.SHAPE || l.kind == LayerKind.IMAGE || l.kind == LayerKind.VIDEO
        if (m != 1 && !allModes) {
            Toast.makeText(activity, R.string.only_shapes, Toast.LENGTH_SHORT).show()
            return
        }
        stopDropper(confirm = false)
        if (l.fillMode == m) {
            if (m == 3) onPickImage()
            return
        }
        l.fillMode = m
        stop = 0
        fineMode = false
        loadActive()
        updateUi()
        onChange()
        onCommit()
        if (m == 3 && l.fillUri == null) onPickImage()
    }

    // ---- Cor ativa (sólida, ou uma das duas do degradê) ----

    private fun activeColor(l: ShapeLayer): Int =
        (if (l.fillMode == 2 && stop == 1) l.gradColor else l.color) or (0xFF shl 24)

    private fun loadActive() {
        val l = layer ?: return
        Color.colorToHSV(activeColor(l), hsv)
        wheel.set(hsv, l.fillAlpha)
        b.flAngle.progress = l.gradAngle.roundToInt().coerceIn(0, 360)
    }

    private fun selectStop(i: Int) {
        stop = i
        loadActive()
        updateUi()
    }

    private fun applyColor(c: Int, commit: Boolean, syncSliders: Boolean) {
        val l = layer ?: return
        val opaque = c or (0xFF shl 24)
        if (l.fillMode == 2 && stop == 1) l.gradColor = opaque else l.color = opaque
        if (syncSliders) loadActive()
        updateHeader()
        onChange()
        if (commit) commitColor()
    }

    private fun toggleRadial() {
        val l = layer ?: return
        if (l.fillMode != 2) return
        l.gradRadial = !l.gradRadial
        updateUi()
        onChange()
        onCommit()
    }

    // ---- Paletas: Preset / Minhas cores / Import / Export ----

    private fun mine(): MutableList<Int> =
        (prefs.getString("mine", "") ?: "").split(",").mapNotNull {
            try {
                if (it.isBlank()) null else Color.parseColor(it.trim())
            } catch (e: IllegalArgumentException) {
                null
            }
        }.toMutableList()

    private fun saveMine(list: List<Int>) {
        prefs.edit().putString(
            "mine", list.take(MAX_MINE).joinToString(",") { String.format("#%06X", it and 0xFFFFFF) }
        ).apply()
    }

    /** Cores da grade (a paleta escolhida, ou "Minhas cores"). */
    private fun swatches(): List<Int> =
        if (palette == PALETTES.size) mine() else PALETTES[palette].second.toList()

    private fun addMine(c: Int) {
        val list = mine()
        val opaque = c or (0xFF shl 24)
        list.remove(opaque)
        list.add(0, opaque)
        saveMine(list)
        setPalette(PALETTES.size)
        Toast.makeText(activity, R.string.fl_added_mine, Toast.LENGTH_SHORT).show()
    }

    private fun setPalette(i: Int) {
        palette = i
        prefs.edit().putInt("palette", i).apply()
        buildSwatches()
    }

    private fun showPresets(anchor: View) {
        val l = layer ?: return
        val pm = PopupMenu(activity, anchor)
        if (l.fillMode == 2) {
            GRADIENTS.forEachIndexed { i, p -> pm.menu.add(0, i, i, p.first) }
            pm.setOnMenuItemClickListener { item ->
                val p = GRADIENTS[item.itemId]
                l.color = p.second or (0xFF shl 24)
                l.gradColor = p.third or (0xFF shl 24)
                loadActive()
                updateUi()
                onChange()
                commitColor()
                true
            }
        } else {
            PALETTES.forEachIndexed { i, p -> pm.menu.add(0, i, i, p.first) }
            pm.menu.add(0, PALETTES.size, PALETTES.size, R.string.fl_my_colors)
            pm.setOnMenuItemClickListener { item ->
                setPalette(item.itemId)
                true
            }
        }
        pm.show()
    }

    /** Import: lê códigos #RRGGBB da área de transferência para "Minhas cores". */
    private fun importColors() {
        val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
            ?.coerceToText(activity)?.toString().orEmpty()
        val found = Regex("#?([0-9A-Fa-f]{6})\\b").findAll(text).map {
            Color.parseColor("#" + it.groupValues[1])
        }.toList()
        if (found.isEmpty()) {
            Toast.makeText(activity, R.string.fl_import_none, Toast.LENGTH_LONG).show()
            return
        }
        val list = mine()
        for (c in found.reversed()) {
            list.remove(c)
            list.add(0, c)
        }
        saveMine(list)
        setPalette(PALETTES.size)
        Toast.makeText(
            activity, activity.getString(R.string.fl_import_done, found.size), Toast.LENGTH_SHORT
        ).show()
    }

    /** Export: copia as cores da grade como texto (#RRGGBB ...). */
    private fun exportColors() {
        val list = swatches()
        val text = list.joinToString(" ") { String.format("#%06X", it and 0xFFFFFF) }
        val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("MoveMotion", text))
        Toast.makeText(
            activity, activity.getString(R.string.fl_export_done, list.size), Toast.LENGTH_SHORT
        ).show()
    }

    // ---- Interface ----

    private fun updateUi() {
        val l = layer ?: return
        val mode = l.fillMode.coerceIn(0, 3)

        val tabs = arrayOf(b.btnFlNone, b.btnFlSolid, b.btnFlGradient, b.btnFlTexture)
        for (i in tabs.indices) {
            tabs[i].imageTintList = ColorStateList.valueOf(if (i == mode) accent else white)
        }

        val showCard = mode != 0
        b.flCard.visibility = if (showCard) View.VISIBLE else View.GONE
        b.flNoneMsg.visibility = if (showCard) View.GONE else View.VISIBLE

        val colorMode = mode == 1 || mode == 2
        if (!colorMode) fineMode = false
        val wheelMode = mode == 1 && fineMode
        b.flWheelHost.visibility = if (wheelMode) View.VISIBLE else View.GONE
        b.flLeft.visibility = if (wheelMode) View.GONE else View.VISIBLE

        b.flSwatches.visibility = if (colorMode && !fineMode) View.VISIBLE else View.GONE
        b.flSliders.visibility = if (mode == 2 && fineMode) View.VISIBLE else View.GONE
        b.flImageBody.visibility = if (mode == 3) View.VISIBLE else View.GONE
        b.flAngleRow.visibility = if (mode == 2) View.VISIBLE else View.GONE
        b.flButtons.visibility = if (colorMode && !fineMode) View.VISIBLE else View.GONE

        b.flHex.visibility = if (mode == 2) View.GONE else View.VISIBLE
        b.flPlus.visibility = if (mode == 1) View.VISIBLE else View.GONE
        b.flGradHeader.visibility = if (mode == 2) View.VISIBLE else View.GONE

        // direita: conta-gotas (vira ✓), quadrado/ajustes, paleta
        b.btnFlPicker.setImageResource(if (dropping) R.drawable.ic_fl_check else R.drawable.ic_fl_eyedropper)
        b.btnFlPicker.setBackgroundColor(if (dropping) accent else Color.TRANSPARENT)
        b.btnFlPicker.imageTintList = ColorStateList.valueOf(if (dropping) Color.BLACK else white)
        b.btnFlPicker.alpha = if (colorMode) 1f else 0.35f
        b.btnFlLayer.alpha = if (colorMode) 1f else 0.35f
        b.btnFlLayer.imageTintList = ColorStateList.valueOf(if (fineMode && colorMode) accent else white)
        b.btnFlPalette.alpha = if (colorMode) 1f else 0.35f

        radialBtn.setText(if (l.gradRadial) R.string.fl_radial else R.string.fl_linear)
        b.btnFlFit.setText(if (l.fillFit == 0) R.string.fl_fit_cover else R.string.fl_fit_stretch)
        updateHeader()
        updateLeft()
    }

    private fun updateHeader() {
        val l = layer ?: return
        when (l.fillMode) {
            1 -> {
                val c = l.color or (0xFF shl 24)
                b.flHeader.setBackgroundColor(c)
                val text = textOn(c)
                b.flHex.setTextColor(text)
                b.flPlus.imageTintList = ColorStateList.valueOf(text)
                b.flHex.text = String.format(
                    "#%06X (%d%%)", c and 0xFFFFFF, (l.fillAlpha * 100f).roundToInt()
                )
            }
            2 -> {
                b.flHeader.setBackgroundColor(Color.TRANSPARENT)
                styleStop(b.flStopA, l.color or (0xFF shl 24), stop == 0)
                styleStop(b.flStopB, l.gradColor or (0xFF shl 24), stop == 1)
            }
            3 -> {
                b.flHeader.setBackgroundColor(0xFF35195C.toInt())
                b.flHex.setTextColor(white)
                b.flHex.setText(
                    if (l.fillUri != null) R.string.fl_pick_image else R.string.fl_image_none
                )
            }
        }
    }

    private fun styleStop(tv: TextView, color: Int, active: Boolean) {
        tv.background = GradientDrawable().apply {
            setColor(color)
            if (active) setStroke(dp(2), white)
        }
        tv.setTextColor(textOn(color))
        tv.text = String.format("#%06X", color and 0xFFFFFF)
    }

    private fun textOn(c: Int): Int {
        val lum = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f
        return if (lum > 0.55f) Color.BLACK else Color.WHITE
    }

    private fun buildSwatches() {
        b.flSwatches.removeAllViews()
        val colors = swatches()
        for (r in 0 until 2) {
            val line = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
                )
            }
            for (i in 0 until 7) {
                val c = colors.getOrNull(r * 7 + i)
                val v = View(activity).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                        .apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
                    if (c != null) {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = dp(8).toFloat()
                            setColor(c)
                        }
                        isClickable = true
                        setOnClickListener { applyColor(c, commit = true, syncSliders = true) }
                    } else {
                        // espaço livre em "Minhas cores"
                        background = GradientDrawable().apply {
                            cornerRadius = dp(8).toFloat()
                            setStroke(dp(1), 0xFF3A3A3A.toInt())
                        }
                    }
                }
                line.addView(v)
            }
            b.flSwatches.addView(line)
        }
    }

    private fun promptHex() {
        val l = layer ?: return
        val input = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            setText(String.format("#%06X", activeColor(l) and 0xFFFFFF))
            setSelectAllOnFocus(true)
            setSingleLine()
        }
        val pad = dp(20)
        val box = FrameLayout(activity).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.fl_hex_title)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val raw = input.text.toString().trim().let { if (it.startsWith("#")) it else "#$it" }
                val parsed = try {
                    Color.parseColor(raw)
                } catch (e: IllegalArgumentException) {
                    null
                }
                if (parsed != null) applyColor(parsed, commit = true, syncSliders = true)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
    }

    private fun soon() {
        Toast.makeText(activity, R.string.coming_soon, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val MAX_MINE = 14

        /** Paletas da grade (7 x 2). A primeira é a do modelo. */
        val PALETTES = listOf(
            "Padrão" to intArrayOf(
                0xFFFF4040.toInt(), 0xFFF5B342.toInt(), 0xFFFAE86A.toInt(), 0xFF22DD22.toInt(),
                0xFF18E0E0.toInt(), 0xFF4048F0.toInt(), 0xFFDD44DD.toInt(),
                0xFFFFFFFF.toInt(), 0xFFBDBDBD.toInt(), 0xFF888888.toInt(), 0xFF444444.toInt(),
                0xFF000000.toInt(), 0xFF5BB5DB.toInt(), 0xFF99C99F.toInt()
            ),
            "Pastel" to intArrayOf(
                0xFFFFB3BA.toInt(), 0xFFFFDFBA.toInt(), 0xFFFFFFBA.toInt(), 0xFFBAFFC9.toInt(),
                0xFFBAE1FF.toInt(), 0xFFD5BAFF.toInt(), 0xFFFFBAF2.toInt(),
                0xFFF8F4EC.toInt(), 0xFFE8DFF5.toInt(), 0xFFFCE1E4.toInt(), 0xFFFCF4DD.toInt(),
                0xFFDDEDEA.toInt(), 0xFFDAEAF6.toInt(), 0xFFE4E4E4.toInt()
            ),
            "Neon" to intArrayOf(
                0xFFFF073A.toInt(), 0xFFFF6E00.toInt(), 0xFFFFF000.toInt(), 0xFF39FF14.toInt(),
                0xFF00FFFF.toInt(), 0xFF1F51FF.toInt(), 0xFFBC13FE.toInt(),
                0xFFFF10F0.toInt(), 0xFFCCFF00.toInt(), 0xFF00FF9F.toInt(), 0xFF00B8FF.toInt(),
                0xFF7A00FF.toInt(), 0xFFFFFFFF.toInt(), 0xFF000000.toInt()
            ),
            "Terra" to intArrayOf(
                0xFF8B4513.toInt(), 0xFFA0522D.toInt(), 0xFFCD853F.toInt(), 0xFFDEB887.toInt(),
                0xFFF5DEB3.toInt(), 0xFF556B2F.toInt(), 0xFF6B8E23.toInt(),
                0xFF2F4F4F.toInt(), 0xFF708090.toInt(), 0xFFBC8F8F.toInt(), 0xFFD2B48C.toInt(),
                0xFF800000.toInt(), 0xFF3E2723.toInt(), 0xFFFFF8E1.toInt()
            )
        )

        /** Degradês prontos: nome, cor inicial, cor final. */
        val GRADIENTS = listOf(
            Triple("Pôr do sol", 0xFFFF7E5F.toInt(), 0xFFFEB47B.toInt()),
            Triple("Oceano", 0xFF2193B0.toInt(), 0xFF6DD5ED.toInt()),
            Triple("Neon", 0xFFDD44DD.toInt(), 0xFF18E0E0.toInt()),
            Triple("Fogo", 0xFFFF4040.toInt(), 0xFFFAE86A.toInt()),
            Triple("Cinza", 0xFFFFFFFF.toInt(), 0xFF444444.toInt())
        )
    }
}
