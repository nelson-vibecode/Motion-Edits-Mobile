package com.edition.mynative.movemotion

import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.edition.mynative.movemotion.databinding.PanelShapeEditBinding
import java.util.Locale

/**
 * Painel "Editar forma": uma linha por parâmetro da forma (Tamanho, Raio, Pontos, Ângulo...).
 * Cada linha tem régua de deslizar, valor (toque para digitar) e os PRÓPRIOS keyframes e curva.
 * A linha selecionada (verde) é a que o ◆ e o botão de curva da esquerda usam.
 */
class ShapeEditPanel(
    private val activity: AppCompatActivity,
    private val b: PanelShapeEditBinding,
    private val currentTime: () -> Float,
    private val onChange: () -> Unit,
    private val onCommit: () -> Unit,
    private val onOpenChanged: () -> Unit,
    /** Abre o editor de curva na sala [Track] da linha selecionada. */
    private val onOpenCurve: (Track) -> Unit,
    private val onRoom: (Track) -> Unit,
    /** "Trocar forma" no menu: abre a grade de formas. */
    private val onChangeType: () -> Unit
) {

    var isOpen = false
        private set

    private class Row(
        val param: ShapeParam,
        val label: TextView,
        val ruler: RulerView,
        val valueX: TextView,
        val valueY: TextView?
    )

    private var layer: ShapeLayer? = null
    private var rows = ArrayList<Row>()
    private var sel = 0

    /** Tamanho: qual eixo a régua controla (0 = X, 1 = Y). Independentes, a não ser em Proporcional. */
    private var axis = 0
    private var proportional = false

    private val density = activity.resources.displayMetrics.density
    private val accent = ContextCompat.getColor(activity, R.color.accent)
    private val white = ContextCompat.getColor(activity, R.color.white)
    private val ptBr = Locale("pt", "BR")

    init {
        b.btnSeBack.setOnClickListener { close() }
        b.btnSeKey.setOnClickListener { toggleKey() }
        b.btnSeEase.setOnClickListener { rows.getOrNull(sel)?.let { onOpenCurve(it.param.track) } }
        b.btnSeMore.setOnClickListener { showMore(it) }
    }

    fun open(l: ShapeLayer) {
        layer = l
        sel = 0
        build()
        if (!isOpen) {
            isOpen = true
            b.root.visibility = View.VISIBLE
            onOpenChanged()
        }
        onRoom(rows[sel].param.track)
        refresh()
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        b.root.visibility = View.GONE
        layer = null
        onOpenChanged()
    }

    private fun dp(v: Int) = (v * density).toInt()

    private fun build() {
        val l = layer ?: return
        b.seRows.removeAllViews()
        rows = ArrayList()
        // imagem/vídeo: só o Tamanho (X e Y), como nas formas; Raio, Pontos etc. são só das formas
        val media = l.kind == LayerKind.IMAGE || l.kind == LayerKind.VIDEO
        ShapeParams.forType(l.type).filter { !media || it.track == Track.SIZE }.forEachIndexed { i, p ->
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(58)
                ).apply { bottomMargin = dp(4) }
            }
            val label = TextView(activity).apply {
                text = activity.getString(p.labelRes)
                textSize = 14f
                gravity = Gravity.CENTER
                maxLines = 2
                setPadding(dp(6), 0, dp(6), 0)
                layoutParams = LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.MATCH_PARENT)
                setOnClickListener { select(i) }
            }
            val ruler = RulerView(activity).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                onStart = { select(i) }
                onDrag = { dx -> drag(p, dx) }
                onEnd = { endEdit(p) }
            }
            val vx = valueView()
            vx.setOnClickListener { onValueTap(i, p, second = false) }
            var vy: TextView? = null
            val valueBox: View = if (p.twin) {
                vy = valueView()
                vy.setOnClickListener { onValueTap(i, p, second = true) }
                LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(dp(78), ViewGroup.LayoutParams.MATCH_PARENT)
                    addView(vx, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
                    addView(vy, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
                }
            } else {
                vx.layoutParams = LinearLayout.LayoutParams(dp(78), ViewGroup.LayoutParams.MATCH_PARENT)
                vx
            }
            row.addView(label)
            row.addView(ruler)
            row.addView(valueBox)
            b.seRows.addView(row)
            rows.add(Row(p, label, ruler, vx, vy))
        }
    }

    private fun valueView() = TextView(activity).apply {
        textSize = 16f
        gravity = Gravity.CENTER_VERTICAL or Gravity.END
        setPadding(dp(4), 0, dp(10), 0)
        setTextColor(white)
    }

    /** Linha de um valor só: toque digita. Tamanho: 1º toque escolhe o eixo, toque no ativo digita. */
    private fun onValueTap(i: Int, p: ShapeParam, second: Boolean) {
        val wasSelected = i == sel
        select(i)
        if (!p.twin) {
            editValue(p, second = false)
            return
        }
        val want = if (second) 1 else 0
        if (wasSelected && axis == want) {
            editValue(p, second)
        } else {
            axis = want
            refresh()
        }
    }

    private fun select(i: Int) {
        if (i == sel || i !in rows.indices) return
        sel = i
        onRoom(rows[i].param.track)
        refresh()
    }

    /** Régua: dx px de arrasto viram uma fração da faixa da linha (a faixa toda em ~300 px). */
    private fun drag(p: ShapeParam, dx: Float) {
        val l = layer ?: return
        val d = dx * p.drag / (300f * density / 2f)
        if (!p.twin) {
            l.sp[p.slot] = (l.sp[p.slot] + d).coerceIn(p.min, p.max)
        } else {
            // só o eixo escolhido muda; em Proporcional os dois andam juntos
            if (axis == 0 || proportional) {
                l.sp[ShapeParams.SIZE_X] = (l.sp[ShapeParams.SIZE_X] + d).coerceIn(p.min, p.max)
            }
            if (axis == 1 || proportional) {
                l.sp[ShapeParams.SIZE_Y] = (l.sp[ShapeParams.SIZE_Y] + d).coerceIn(p.min, p.max)
            }
        }
        onChange()
        refreshValues()
    }

    /** Fim de uma edição: linha animada grava keyframe no instante atual; depois salva. */
    private fun endEdit(p: ShapeParam) {
        val l = layer ?: return
        if (l.keys(p.track).isNotEmpty()) l.captureParamKey(p.track, currentTime())
        onCommit()
        refresh()
    }

    private fun fmt(p: ShapeParam, v: Float): String {
        val text = when {
            p.integer -> v.toInt().toString()
            v == v.toInt().toFloat() -> v.toInt().toString()
            else -> String.format(ptBr, "%.1f", v)
        }
        return text + p.unit
    }

    private fun isAnimated(l: ShapeLayer, p: ShapeParam, second: Boolean): Boolean {
        val keys = l.keys(p.track)
        if (keys.size < 2) return false
        var lo = Float.MAX_VALUE
        var hi = -Float.MAX_VALUE
        for (k in keys) {
            val v = if (second) k.y else k.x
            if (v < lo) lo = v
            if (v > hi) hi = v
        }
        return hi - lo > 0.0001f
    }

    private fun refreshValues() {
        val l = layer ?: return
        rows.forEach { r ->
            val p = r.param
            r.valueX.text = fmt(p, l.sp[p.slot])
            r.valueX.setTextColor(if (isAnimated(l, p, false)) accent else white)
            r.valueY?.let { vy ->
                vy.text = fmt(p, l.sp[ShapeParams.SIZE_Y])
                vy.setTextColor(if (isAnimated(l, p, true)) accent else white)
                // o eixo que a régua controla fica com fundo escuro
                val onRow = rows.indexOf(r) == sel
                r.valueX.setBackgroundResource(if (onRow && axis == 0) R.drawable.bg_tool_tile_selected else 0)
                vy.setBackgroundResource(if (onRow && axis == 1) R.drawable.bg_tool_tile_selected else 0)
            }
        }
    }

    /** Valores, linha selecionada (verde) e cor dos botões ◆ e curva. */
    fun refresh() {
        val l = layer ?: return
        refreshValues()
        rows.forEachIndexed { i, r ->
            val on = i == sel
            r.label.setTextColor(if (on) accent else white)
            r.label.setBackgroundResource(if (on) R.drawable.bg_tool_tile_selected else R.drawable.bg_tool_tile)
            r.ruler.highlighted = on
        }
        val p = rows.getOrNull(sel)?.param ?: return
        val onKey = l.hasKeyframeAt(p.track, currentTime())
        b.btnSeKey.imageTintList = android.content.res.ColorStateList.valueOf(if (onKey) accent else white)
        b.btnSeEase.imageTintList = android.content.res.ColorStateList.valueOf(
            if (l.keys(p.track).any { !Curves.isLinear(it.curve) }) accent else white
        )
    }

    /** ◆: grava (ou tira) keyframe só da linha selecionada, no instante atual. */
    private fun toggleKey() {
        val l = layer ?: return
        val p = rows.getOrNull(sel)?.param ?: return
        val t = currentTime()
        val name = activity.getString(p.labelRes)
        if (l.hasKeyframeAt(p.track, t)) {
            l.removeKeyframeAt(p.track, t)
            Toast.makeText(activity, activity.getString(R.string.se_key_removed, name), Toast.LENGTH_SHORT).show()
        } else {
            l.captureParamKey(p.track, t)
            Toast.makeText(activity, activity.getString(R.string.se_key_added, name), Toast.LENGTH_SHORT).show()
        }
        onChange()
        onCommit()
        refresh()
    }

    private fun editValue(p: ShapeParam, second: Boolean) {
        val l = layer ?: return
        val slot = if (second) ShapeParams.SIZE_Y else p.slot
        val input = EditText(activity).apply {
            setText(String.format(Locale.US, "%.2f", l.sp[slot]))
            setSelection(text.length)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or
                InputType.TYPE_NUMBER_FLAG_SIGNED
        }
        val pad = dp(20)
        val box = FrameLayout(activity).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(activity)
            .setTitle(p.labelRes)
            .setView(box)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                val v = input.text.toString().trim().replace(',', '.').toFloatOrNull()
                if (v != null) {
                    l.sp[slot] = v.coerceIn(p.min, p.max)
                    onChange()
                    endEdit(p)
                }
            }
            .show()
    }

    private fun showMore(anchor: View) {
        val l = layer ?: return
        val pm = PopupMenu(activity, anchor)
        if (l.kind != LayerKind.IMAGE && l.kind != LayerKind.VIDEO) pm.menu.add(0, 1, 0, R.string.se_change_shape)
        pm.menu.add(0, 2, 1, R.string.se_clear_row)
        pm.menu.add(0, 3, 2, R.string.se_reset)
        pm.menu.add(0, 4, 3, if (proportional) R.string.se_prop_on else R.string.se_prop_off)
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> onChangeType()
                2 -> {
                    rows.getOrNull(sel)?.let { l.keys(it.param.track).clear() }
                    onCommit()
                    refresh()
                }
                4 -> proportional = !proportional
                3 -> {
                    val d = ShapeParams.defaults(l.type)
                    for (i in 0 until ShapeParams.N) l.sp[i] = d[i]
                    for (t in Track.ALL) if (t.shape) l.keys(t).clear()
                    onChange()
                    onCommit()
                    refresh()
                }
            }
            true
        }
        pm.show()
    }
}
