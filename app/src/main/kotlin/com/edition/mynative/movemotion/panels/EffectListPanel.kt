package com.edition.mynative.movemotion

import android.app.Activity
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.edition.mynative.movemotion.databinding.PanelEffectsBinding
import java.util.Locale
import kotlin.math.abs

/**
 * Painel de efeitos da camada selecionada (botão Efeitos). Aparece no lugar das ferramentas, com o
 * preview, o timeline e o transporte normais. Cada efeito é uma linha que abre as propriedades
 * (sliders). À esquerda: ◆ keyframe da propriedade escolhida, suavização, mais opções.
 */
class EffectListPanel(
    private val activity: Activity,
    private val b: PanelEffectsBinding,
    private val currentTime: () -> Float,
    /** Valor mudou (ao vivo): redesenha o quadro. */
    private val onChange: () -> Unit,
    /** Mudança concluída: salva e guarda ponto de desfazer. */
    private val onCommit: () -> Unit,
    private val onOpenChanged: () -> Unit,
    /** Abre a tela de escolha de efeitos. */
    private val onAdd: () -> Unit
) {
    var isOpen = false
        private set

    private var layer: ShapeLayer? = null
    private var selEffect: LayerEffect? = null
    private var selParam = -1
    private val expanded = HashSet<LayerEffect>()
    private val sliders = ArrayList<Triple<LayerEffect, Int, PropSliderView>>()

    init {
        b.btnFxBack.setOnClickListener { close() }
        b.btnFxAdd.setOnClickListener { onAdd() }
        b.btnFxKey.setOnClickListener { toggleKey() }
        b.btnFxEase.setOnClickListener { cycleEase() }
        b.btnFxMore.setOnClickListener { moreMenu(it) }
        updateRail()
    }

    fun open(l: ShapeLayer) {
        layer = l
        selEffect = null
        selParam = -1
        isOpen = true
        b.root.visibility = View.VISIBLE
        render()
        onOpenChanged()
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        b.root.visibility = View.GONE
        onOpenChanged()
    }

    /** A seleção mudou (ou o desfazer recriou as camadas) com o painel aberto. */
    fun retarget(l: ShapeLayer?) {
        if (!isOpen) return
        if (l == null) { close(); return }
        if (layer?.id != l.id) { selEffect = null; selParam = -1; expanded.clear() }
        layer = l
        selEffect = selEffect?.let { s -> l.effects.firstOrNull { it === s } }
        if (selEffect == null) selParam = -1
        render()
    }

    /** O tempo mudou: atualiza as marcas de keyframe e os valores animados. */
    fun refreshTime() {
        if (!isOpen) return
        val l = layer ?: return
        val rel = currentTime() - l.start
        for ((e, i, s) in sliders) {
            s.value = e.valueAt(i, rel)
            s.setKeyState(keyState(e, i, rel), e === selEffect && i == selParam)
        }
        updateRail()
    }

    fun add(l: ShapeLayer, effectId: String, presetId: String) {
        val e = EffectRegistry.create(effectId, presetId)
        if (e == null) {
            Toast.makeText(activity, "Este efeito ainda não está pronto", Toast.LENGTH_SHORT).show()
            return
        }
        l.effects.add(e)
        expanded.add(e)
        layer = l
        selEffect = e
        selParam = 0
        render()
        onChange()
        onCommit()
    }

    private fun keyState(e: LayerEffect, i: Int, rel: Float): Int = when {
        e.keyAt(i, rel) != null -> 2
        e.keys[i].isNotEmpty() -> 1
        else -> 0
    }

    private fun render() {
        sliders.clear()
        b.fxList.removeAllViews()
        val l = layer ?: return
        val inf = LayoutInflater.from(activity)
        val rel = currentTime() - l.start
        for (e in l.effects.toList()) {
            val def = EffectRegistry.get(e.id) ?: continue
            val row = inf.inflate(R.layout.item_fx_row, b.fxList, false)
            val title = EffectCatalogTitles.of(e.id)
            row.findViewById<TextView>(R.id.fxRowName).text = title
            val body = row.findViewById<android.widget.LinearLayout>(R.id.fxRowBody)
            val arrow = row.findViewById<ImageView>(R.id.fxRowArrow)
            val eye = row.findViewById<ImageButton>(R.id.fxRowEye)
            fun paintEye() {
                eye.setImageResource(if (e.enabled) R.drawable.ic_eye else R.drawable.ic_eye_off)
                body.alpha = if (e.enabled) 1f else 0.5f
            }
            paintEye()
            eye.setOnClickListener {
                e.enabled = !e.enabled
                paintEye()
                onChange()
                onCommit()
            }
            fun setOpen(open: Boolean) {
                if (open) expanded.add(e) else expanded.remove(e)
                body.visibility = if (open) View.VISIBLE else View.GONE
                arrow.rotation = if (open) 0f else -90f
            }
            row.findViewById<View>(R.id.fxRowHeader).setOnClickListener { setOpen(e !in expanded) }
            row.findViewById<View>(R.id.fxRowTrash).setOnClickListener {
                l.effects.remove(e)
                expanded.remove(e)
                if (selEffect === e) { selEffect = null; selParam = -1 }
                render()
                onChange()
                onCommit()
            }
            row.findViewById<View>(R.id.fxRowMore).setOnClickListener { v -> effectMenu(v, e, def) }
            for (i in def.params.indices) {
                val sv = PropSliderView(activity, def.params[i])
                sv.value = e.valueAt(i, rel)
                sv.setKeyState(keyState(e, i, rel), e === selEffect && i == selParam)
                sv.onSelect = { select(e, i) }
                sv.onLive = { v -> setValue(e, i, v) }
                sv.onDone = { onCommit() }
                sv.onTypeValue = { select(e, i); askValue(e, i, def.params[i], sv) }
                body.addView(sv)
                sliders.add(Triple(e, i, sv))
            }
            setOpen(e in expanded)
            b.fxList.addView(row)
        }
        updateRail()
    }

    private fun select(e: LayerEffect, i: Int) {
        if (selEffect === e && selParam == i) return
        selEffect = e
        selParam = i
        refreshTime()
    }

    /** Valor novo vindo do slider: se a propriedade é animada, grava/atualiza o keyframe deste instante. */
    private fun setValue(e: LayerEffect, i: Int, v: Float) {
        val l = layer ?: return
        val rel = currentTime() - l.start
        if (e.keys[i].isNotEmpty()) {
            val k = e.keyAt(i, rel)
            if (k != null) k.v = v else insertKey(e, i, rel, v)
        } else {
            e.values[i] = v
        }
        sliders.firstOrNull { it.first === e && it.second == i }?.third
            ?.setKeyState(keyState(e, i, rel), true)
        updateRail()
        onChange()
    }

    private fun insertKey(e: LayerEffect, i: Int, rel: Float, v: Float) {
        e.keys[i].add(EffKey(rel, v))
        e.keys[i].sortBy { it.t }
    }

    private fun askValue(e: LayerEffect, i: Int, spec: ParamSpec, sv: PropSliderView) {
        val et = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            setText(String.format(Locale.US, "%.${spec.decimals}f", sv.value))
            setSelection(text.length)
        }
        AlertDialog.Builder(activity)
            .setTitle(spec.label)
            .setView(et)
            .setPositiveButton("OK") { _, _ ->
                val v = et.text.toString().replace(',', '.').toFloatOrNull() ?: return@setPositiveButton
                val nv = v.coerceIn(spec.min, spec.max)
                sv.value = nv
                setValue(e, i, nv)
                onCommit()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---- coluna da esquerda ----

    private fun updateRail() {
        val ok = selEffect != null && selParam >= 0
        b.btnFxKey.alpha = if (ok) 1f else 0.35f
        val animated = ok && selEffect!!.keys[selParam].isNotEmpty()
        b.btnFxEase.alpha = if (animated) 1f else 0.35f
    }

    private fun toggleKey() {
        val l = layer ?: return
        val e = selEffect
        if (e == null || selParam < 0) {
            Toast.makeText(activity, "Toque no nome de uma propriedade", Toast.LENGTH_SHORT).show()
            return
        }
        val i = selParam
        val rel = currentTime() - l.start
        val k = e.keyAt(i, rel)
        if (k != null) {
            e.keys[i].remove(k)
            // sobrou um só: o valor fixo passa a ser ele
            if (e.keys[i].size == 1) { e.values[i] = e.keys[i][0].v; e.keys[i].clear() }
        } else {
            if (e.keys[i].isEmpty()) {
                // o primeiro keyframe guarda o valor atual
                insertKey(e, i, rel, e.values[i])
            } else {
                insertKey(e, i, rel, e.valueAt(i, rel))
            }
        }
        refreshTime()
        onChange()
        onCommit()
    }

    private fun cycleEase() {
        val l = layer ?: return
        val e = selEffect
        if (e == null || selParam < 0 || e.keys[selParam].isEmpty()) {
            Toast.makeText(activity, "Crie keyframes na propriedade primeiro", Toast.LENGTH_SHORT).show()
            return
        }
        val rel = currentTime() - l.start
        val ks = e.keys[selParam]
        // o trecho que começa no keyframe mais próximo antes (ou igual) ao instante atual
        val k = ks.lastOrNull { it.t <= rel + 0.02f } ?: ks.first()
        val names = listOf("Linear", "Suave", "Entrada", "Saída")
        var cur = 0
        for (n in 0..3) if (Curves.typeOf(k.curve) == Curves.typeOf(Curves.fromLegacy(n)) &&
            k.curve.take(4).zip(Curves.fromLegacy(n).take(4)).all { abs(it.first - it.second) < 0.001f }) cur = n
        val next = (cur + 1) % 4
        k.curve = Curves.fromLegacy(next)
        Toast.makeText(activity, "Suavização: ${names[next]}", Toast.LENGTH_SHORT).show()
        onChange()
        onCommit()
    }

    private fun moreMenu(anchor: View) {
        val l = layer ?: return
        val pm = PopupMenu(activity, anchor)
        pm.menu.add(0, 1, 0, "Remover todos os efeitos")
        pm.setOnMenuItemClickListener {
            if (it.itemId == 1) {
                l.effects.clear()
                expanded.clear()
                selEffect = null
                selParam = -1
                render()
                onChange()
                onCommit()
            }
            true
        }
        pm.show()
    }

    private fun effectMenu(anchor: View, e: LayerEffect, def: EffectDef) {
        val l = layer ?: return
        val pm = PopupMenu(activity, anchor)
        pm.menu.add(0, 1, 0, "Redefinir propriedades")
        pm.menu.add(0, 2, 1, "Duplicar efeito")
        pm.menu.add(0, 3, 2, "Remover keyframes")
        pm.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> {
                    val d = def.preset("default")
                    for (i in d.indices) { e.values[i] = d[i]; e.keys[i].clear() }
                }
                2 -> {
                    val c = e.copy()
                    l.effects.add(l.effects.indexOf(e) + 1, c)
                    expanded.add(c)
                }
                3 -> for (i in e.keys.indices) {
                    if (e.keys[i].isNotEmpty()) e.values[i] = e.valueAt(i, currentTime() - l.start)
                    e.keys[i].clear()
                }
            }
            render()
            onChange()
            onCommit()
            true
        }
        pm.show()
    }
}

/** Nomes (em português) dos efeitos pelo id, para o título da linha. */
object EffectCatalogTitles {
    fun of(id: String): String = when (id) {
        "random_offset" -> "Deslocamento aleatório"
        else -> id
    }
}
