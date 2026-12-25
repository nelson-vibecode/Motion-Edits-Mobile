package com.edition.mynative.movemotion

import android.app.Activity
import android.graphics.Color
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
    private val onAdd: () -> Unit,
    /** Abre o editor de curvas (o mesmo das ferramentas) para os keyframes de uma propriedade. */
    private val onOpenCurve: (ShapeLayer, LayerEffect, Int, String) -> Unit = { _, _, _, _ -> },
    /** Abre o editor da área desenhada de um efeito de distorção. */
    private val onEditArea: (ShapeLayer, LayerEffect) -> Unit = { _, _ -> },
    /** Abre o editor do Rig direto na pose (arrastar o boneco e gravar keyframes). */
    private val onPoseRig: (ShapeLayer, LayerEffect) -> Unit = { _, _ -> },
    /** A edição do boneco no preview mudou (ligou/desligou, trocou de efeito): o preview refaz as alças. */
    private val onRigUi: () -> Unit = {}
) {
    var isOpen = false
        private set

    private var layer: ShapeLayer? = null
    private var selEffect: LayerEffect? = null
    private var selParam = -1
    private val expanded = HashSet<LayerEffect>()
    private val sliders = ArrayList<Triple<LayerEffect, Int, PropSliderView>>()
    private val refreshers = ArrayList<(Float) -> Unit>()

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
        onRigUi()
    }

    /** Abre (expande) todos os efeitos da camada. */
    fun expandAll(l: ShapeLayer) {
        expanded.addAll(l.effects)
        render()
    }

    /** Efeito de Rig a editar no preview agora (painel aberto, "Editar na tela" ligado, boneco montado), senão null. */
    fun rigTarget(): LayerEffect? {
        val l = layer ?: return null
        if (!isOpen || !RigEdit.on) return null
        return l.effects.firstOrNull { it.enabled && EffectRegistry.isRig(it.id) && it.rig?.hasParts() == true }
    }



    private var curvePt: TextView? = null
    private var partPivotWin: PivotWindow? = null

    private fun stylePt(on: Boolean) {
        curvePt?.setTextColor(Color.WHITE)
        curvePt?.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(10f).toFloat(); setColor(if (on) 0xFFB93CF2.toInt() else 0xFF3A2A5A.toInt())
        }
    }

    /** Liga/desliga o Pivot Tail da parte escolhida: o anel/controle de girar passa a dobrar a parte a partir do ponto Início. */
    private fun togglePartPivot() {
        val e = rigTarget() ?: return
        val rig = e.rig ?: return
        val k = RigEdit.sel
        if (k < 1) { android.widget.Toast.makeText(activity, "O quadril não curva; escolha outra parte", android.widget.Toast.LENGTH_SHORT).show(); return }
        rig.ensureBend()
        val on = !rig.bendOn(k)
        rig.bend[k * 5] = if (on) 1f else 0f
        if (on && rig.bend[k * 5 + 1] == 0f && rig.bend[k * 5 + 2] == 0f && rig.bend[k * 5 + 3] == 0f && rig.bend[k * 5 + 4] == 0f) {
            val en = FloatArray(2)
            RigMath.endOf(rig, k, en)
            rig.bend[k * 5 + 1] = rig.joints[k * 2]; rig.bend[k * 5 + 2] = rig.joints[k * 2 + 1]
            rig.bend[k * 5 + 3] = en[0]; rig.bend[k * 5 + 4] = en[1]
        }
        stylePt(on)
        if (on) openPartPivotWin(rig, k) else partPivotWin?.hide()
        onChange(); onCommit()
    }

    private fun openPartPivotWin(rig: RigData, k: Int) {
        val w = partPivotWin ?: PivotWindow(
            activity as androidx.appcompat.app.AppCompatActivity,
            onMove = { which, fx, fy ->
                val r = rigTarget()?.rig
                if (r != null && RigEdit.sel >= 1 && r.bendOn(RigEdit.sel)) {
                    val o = RigEdit.sel * 5 + 1 + which * 2
                    r.bend[o] = fx.coerceIn(-0.5f, 1.5f); r.bend[o + 1] = fy.coerceIn(-0.5f, 1.5f)
                    onChange()
                }
            },
            onEnd = { onCommit() },
            onClosed = {}
        ).also { partPivotWin = it }
        w.setState(rig.w.toFloat(), rig.h.toFloat(), rig.bend[k * 5 + 1], rig.bend[k * 5 + 2], rig.bend[k * 5 + 3], rig.bend[k * 5 + 4])
        if (!w.isShown) w.show()
    }

    private var curveCard: android.widget.LinearLayout? = null
    private var curveBar: android.widget.SeekBar? = null
    private var curveTitle: TextView? = null
    private var curveBusy = false

    /** Tocou numa parte do boneco na preview: mostra um cartão no canto de baixo para curvar (girar) só essa parte. */
    fun showPartCurve() {
        val e = rigTarget() ?: return
        val l = layer ?: return
        val k = RigEdit.sel
        val pi = RigEdit.paramsOf(k)[0]
        val rel = { currentTime() - l.start }
        if (curveCard == null) {
            val host = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
            val card = android.widget.LinearLayout(activity)
            card.orientation = android.widget.LinearLayout.VERTICAL
            card.setPadding(dp(12f), dp(6f), dp(12f), dp(8f))
            card.elevation = dp(20f).toFloat()
            card.background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(14f).toFloat(); setColor(0xF01E1238.toInt()); setStroke(dp(1f), 0xFF5A4A80.toInt())
            }
            val head = android.widget.LinearLayout(activity)
            head.gravity = android.view.Gravity.CENTER_VERTICAL
            val t = TextView(activity); t.setTextColor(Color.WHITE); t.textSize = 13f
            head.addView(t, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
            val pt = TextView(activity); pt.textSize = 12f; pt.gravity = android.view.Gravity.CENTER
            pt.setPadding(dp(10f), dp(4f), dp(10f), dp(4f)); pt.text = "Pivot Tail"
            pt.setOnClickListener { togglePartPivot() }
            head.addView(pt)
            curvePt = pt
            val x = TextView(activity); x.text = "✕"; x.setTextColor(Color.WHITE); x.textSize = 18f
            x.setPadding(dp(10f), 0, 0, 0)
            x.setOnClickListener { host.removeView(card); curveCard = null; partPivotWin?.hide() }
            head.addView(x)
            card.addView(head)
            val sb = android.widget.SeekBar(activity)
            sb.max = 720
            sb.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: android.widget.SeekBar?, v: Int, user: Boolean) {
                    if (!user || curveBusy) return
                    val ee = rigTarget() ?: return
                    val ll = layer ?: return
                    RigEdit.write(ee, RigEdit.paramsOf(RigEdit.sel)[0], (v - 360) / 2f, currentTime() - ll.start)
                    onChange()
                }
                override fun onStartTrackingTouch(s: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(s: android.widget.SeekBar?) { onCommit() }
            })
            card.addView(sb, android.widget.LinearLayout.LayoutParams(-1, -2))
            val lp = android.widget.FrameLayout.LayoutParams(dp(230f), -2, android.view.Gravity.BOTTOM or android.view.Gravity.START)
            lp.setMargins(dp(10f), 0, 0, dp(150f))
            host.addView(card, lp)
            curveCard = card; curveBar = sb; curveTitle = t
        }
        val rg0 = e.rig
        val on0 = rg0?.bendOn(k) == true
        stylePt(on0)
        if (on0 && rg0 != null) { if (partPivotWin?.isShown == true) openPartPivotWin(rg0, k) } else partPivotWin?.hide()
        curveTitle?.text = (if (on0) "Pivot Tail · " else "Girar · ") + RigTemplates.parts(e.rig!!.template).getOrNull(k)?.name
        curveBusy = true
        curveBar?.progress = (e.valueAt(pi, rel()).coerceIn(-180f, 180f) * 2f + 360f).toInt()
        curveBusy = false
    }

    private val rigPartChips = ArrayList<TextView>()
    private var rigPartScroll: android.widget.HorizontalScrollView? = null

    /** Parte escolhida (no preview ou na fileira): destaca o botão dela e leva o ◆/curva do trilho para ela. */
    fun syncRigPart() {
        val e = rigTarget() ?: return
        for ((k, c) in rigPartChips.withIndex()) setChipOn(c, k == RigEdit.sel)
        rigPartChips.getOrNull(RigEdit.sel)?.let { c -> rigPartScroll?.post { rigPartScroll?.smoothScrollTo(maxOf(0, c.left - dp(40f)), 0) } }
        select(e, RigEdit.paramsOf(RigEdit.sel)[0])
    }

    private fun dp(v: Float) = (v * activity.resources.displayMetrics.density).toInt()

    private fun chip(text: String, on: Boolean = false, click: (TextView) -> Unit): TextView {
        val t = TextView(activity)
        t.text = text
        t.setTextColor(Color.WHITE)
        t.textSize = 13f
        t.gravity = android.view.Gravity.CENTER
        t.setPadding(dp(8f), dp(10f), dp(8f), dp(10f))
        val bg = android.graphics.drawable.GradientDrawable()
        bg.cornerRadius = dp(10f).toFloat()
        bg.setColor(if (on) Color.parseColor("#B02FD0") else Color.parseColor("#2A1F3D"))
        t.background = bg
        t.setOnClickListener { click(t) }
        return t
    }

    private fun chipRow(vararg cs: TextView): android.widget.LinearLayout {
        val r = android.widget.LinearLayout(activity)
        r.orientation = android.widget.LinearLayout.HORIZONTAL
        val lp = android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.setMargins(dp(8f), dp(4f), dp(8f), dp(4f))
        r.layoutParams = lp
        for (c in cs) {
            val cl = android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            cl.setMargins(dp(3f), 0, dp(3f), 0)
            c.layoutParams = cl
            r.addView(c)
        }
        return r
    }

    private fun setChipOn(t: TextView, on: Boolean) {
        (t.background as? android.graphics.drawable.GradientDrawable)?.setColor(if (on) Color.parseColor("#B02FD0") else Color.parseColor("#2A1F3D"))
    }

    /** Barra do boneco (mínima): gravar/editar/juntas, fileira de partes, zerar e pose. Os keyframes usam o ◆ e a curva do trilho. */
    private fun rigBar(l: ShapeLayer, e: LayerEffect): View {
        val box = android.widget.LinearLayout(activity)
        box.orientation = android.widget.LinearLayout.VERTICAL
        rigPartChips.clear()
        if (e.rig?.hasParts() != true) {
            val hint = TextView(activity)
            hint.text = "Primeiro monte o boneco: posicione as juntas e recorte as partes."
            hint.setTextColor(Color.parseColor("#C9C0DA"))
            hint.textSize = 13f
            hint.setPadding(dp(14f), dp(8f), dp(14f), dp(4f))
            box.addView(hint)
            box.addView(chipRow(chip("Montar o boneco…", true) { onEditArea(l, e) }))
            return box
        }
        val parts = RigTemplates.parts(e.rig!!.template)
        if (RigEdit.sel !in parts.indices) RigEdit.sel = 1
        val rel = { currentTime() - l.start }

        // linha 1: gravar (keyframe automático), editar no preview, juntas
        val rec = chip(if (RigEdit.animate) "● Gravando" else "○ Gravar", RigEdit.animate) { t ->
            RigEdit.animate = !RigEdit.animate
            t.text = if (RigEdit.animate) "● Gravando" else "○ Gravar"
            setChipOn(t, RigEdit.animate)
            if (RigEdit.animate) Toast.makeText(activity, "Leve o tempo para a frente e mexa o boneco: vira keyframe sozinho", Toast.LENGTH_LONG).show()
        }
        val tgl = chip(if (RigEdit.on) "✎ Na tela" else "✎ Desligado", RigEdit.on) { t ->
            RigEdit.on = !RigEdit.on
            t.text = if (RigEdit.on) "✎ Na tela" else "✎ Desligado"
            setChipOn(t, RigEdit.on)
            onRigUi()
        }
        box.addView(chipRow(rec, tgl, chip("Juntas…") { onEditArea(l, e) }))

        // linha 2: todas as partes numa fileira que rola (escolha rápida, sem menu)
        val strip = android.widget.LinearLayout(activity)
        strip.orientation = android.widget.LinearLayout.HORIZONTAL
        strip.setPadding(dp(8f), dp(4f), dp(8f), dp(4f))
        for (k in parts.indices) {
            val c = chip(parts[k].name, k == RigEdit.sel) { _ ->
                RigEdit.sel = k
                syncRigPart()
                onRigUi()
            }
            c.setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
            val lp = android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.setMargins(dp(3f), 0, dp(3f), 0)
            strip.addView(c, lp)
            rigPartChips.add(c)
        }
        val hs = android.widget.HorizontalScrollView(activity)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(strip)
        rigPartScroll = hs
        box.addView(hs)

        // linha 3: zerar e pose
        val zp = chip("Zerar parte") {
            for (i in RigEdit.paramsOf(RigEdit.sel)) RigEdit.write(e, i, RigEdit.restValue(e.rig!!.template, i), rel())
            onChange(); onCommit()
        }
        val za = chip("Zerar tudo") {
            for (i in e.values.indices) RigEdit.write(e, i, RigEdit.restValue(e.rig!!.template, i), rel())
            onChange(); onCommit()
        }
        val ka = chip("◆ Pose") {
            RigEdit.keyAll(e, rel())
            onChange(); onCommit()
            Toast.makeText(activity, "Pose gravada neste instante", Toast.LENGTH_SHORT).show()
        }
        val gr = chip("Grudar " + Math.round((e.rig?.soft ?: 0f) * 100f) + "%") { t ->
            val r = e.rig ?: return@chip
            val steps = floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f)
            val next = steps.firstOrNull { it > r.soft + 0.01f } ?: 0f
            r.soft = next
            t.text = "Grudar " + Math.round(next * 100f) + "%"
            onChange(); onCommit()
        }
        box.addView(chipRow(zp, za, ka, gr))
        val tip = TextView(activity)
        tip.text = "◆ e curva do trilho valem para a parte escolhida · no preview: ● girar · ■ mover · ◆ tamanho"
        tip.setTextColor(Color.parseColor("#9D93B3"))
        tip.textSize = 11f
        tip.setPadding(dp(14f), dp(2f), dp(14f), dp(6f))
        box.addView(tip)
        // a parte escolhida já é a do ◆/curva do trilho
        if (selEffect !== e) { selEffect = e; selParam = RigEdit.paramsOf(RigEdit.sel)[0] }
        return box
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
        for (r in refreshers) r(rel)
        updateRail()
    }

    fun add(l: ShapeLayer, effectId: String, presetId: String): LayerEffect? {
        val e = EffectRegistry.create(effectId, presetId)
        if (e == null) {
            Toast.makeText(activity, "Este efeito ainda não está pronto", Toast.LENGTH_SHORT).show()
            return null
        }
        l.effects.add(e)
        expanded.add(e)
        layer = l
        selEffect = e
        selParam = 0
        render()
        onChange()
        onCommit()
        return e
    }

    /** Redesenha a lista (depois de mudar algo de fora, como a área do efeito). */
    fun refresh() = render()

    private fun keyState(e: LayerEffect, i: Int, rel: Float): Int = when {
        e.keyAt(i, rel) != null -> 2
        e.keys[i].isNotEmpty() -> 1
        else -> 0
    }

    private fun render() {
        sliders.clear()
        refreshers.clear()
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
            if (EffectRegistry.isRig(e.id)) body.addView(rigBar(l, e))
            var skip = -1
            for (i in (if (EffectRegistry.isRig(e.id)) IntRange.EMPTY else def.params.indices)) {
                if (i == skip) continue
                if (def.params[i].hidden) continue
                val cond = def.params[i].showIf
                if (cond != null && e.values[cond.first].toInt() != cond.second) continue
                if (def.params[i].toggle) {
                    val tr = ToggleRowView(activity, def.params[i].label, e.values[i] > 0.5f)
                    tr.onToggle = { on ->
                        e.values[i] = if (on) 1f else 0f
                        onChange()
                        onCommit()
                    }
                    body.addView(tr)
                    continue
                }
                if (def.params[i].pairedWithNext && i + 1 < def.params.size) {
                    skip = i + 1
                    val j = i + 1
                    val pv = PairSliderView(activity, "Deslocamento", def.params[i], def.params[j])
                    fun idx(a: Int) = if (a == 0) i else j
                    fun refresh(r: Float) {
                        pv.setValues(e.valueAt(i, r), e.valueAt(j, r))
                        val st = maxOf(keyState(e, i, r), keyState(e, j, r))
                        pv.setKeyState(st, e === selEffect && (selParam == i || selParam == j))
                    }
                    pv.onSelect = { a -> select(e, idx(a)) }
                    pv.onLive = { a, v -> setValue(e, idx(a), v) }
                    pv.onDone = { onCommit() }
                    pv.onType = { a ->
                        select(e, idx(a))
                        val sp = def.params[idx(a)]
                        val cur = e.valueAt(idx(a), currentTime() - l.start)
                        askNumber(sp, cur) { nv ->
                            setValue(e, idx(a), nv)
                            refreshTime()
                            onCommit()
                        }
                    }
                    refresh(rel)
                    refreshers.add(::refresh)
                    body.addView(pv)
                    continue
                }
                val opts = def.params[i].options
                if (opts != null) {
                    val cr = ChoiceRowView(activity, def.params[i].label, opts, e.values[i].toInt())
                    cr.onPick = { idx ->
                        e.values[i] = idx.toFloat()
                        // outras propriedades podem aparecer ou sumir conforme a escolha
                        render()
                        onChange()
                        onCommit()
                    }
                    body.addView(cr)
                    continue
                }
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
        onRigUi()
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
        for (r in refreshers) r(rel)
        updateRail()
        onChange()
    }

    private fun insertKey(e: LayerEffect, i: Int, rel: Float, v: Float) {
        e.keys[i].add(EffKey(rel, v))
        e.keys[i].sortBy { it.t }
    }

    private fun askNumber(spec: ParamSpec, cur: Float, done: (Float) -> Unit) {
        val et = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            setText(String.format(Locale.US, "%.${spec.decimals}f", cur))
            setSelection(text.length)
        }
        AlertDialog.Builder(activity)
            .setTitle(spec.label)
            .setView(et)
            .setPositiveButton("OK") { _, _ ->
                val v = et.text.toString().replace(',', '.').toFloatOrNull() ?: return@setPositiveButton
                done(v.coerceIn(spec.min, spec.max))
            }
            .setNegativeButton("Cancelar", null)
            .show()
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
        val animated = ok && selEffect!!.keys[selParam].size >= 2
        b.btnFxEase.alpha = if (animated) 1f else 0.35f
    }

    private fun toggleKey() {
        val l = layer ?: return
        val e = selEffect
        if (e == null || selParam < 0) {
            Toast.makeText(activity, "Toque no nome de uma propriedade", Toast.LENGTH_SHORT).show()
            return
        }
        val rel = currentTime() - l.start
        if (EffectRegistry.isRig(e.id) && e.rig?.hasParts() == true) {
            // boneco: o ◆ liga/desliga o keyframe da parte inteira (girar, mover X/Y e tamanho) neste instante
            val ps = RigEdit.paramsOf(RigEdit.sel)
            if (ps.any { e.keyAt(it, rel) != null }) {
                for (p in ps) e.keyAt(p, rel)?.let { k ->
                    e.keys[p].remove(k)
                    if (e.keys[p].size == 1) { e.values[p] = e.keys[p][0].v; e.keys[p].clear() }
                }
            } else {
                for (p in ps) insertKey(e, p, rel, if (e.keys[p].isEmpty()) e.values[p] else e.valueAt(p, rel))
            }
            refreshTime(); onChange(); onCommit()
            return
        }
        val i = selParam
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
        if (e == null || selParam < 0 || e.keys[selParam].size < 2) {
            Toast.makeText(activity, "Crie 2 keyframes na propriedade para editar a curva", Toast.LENGTH_SHORT).show()
            return
        }
        val def = EffectRegistry.get(e.id)
        val spec = def?.params?.getOrNull(selParam)
        val name = if (spec != null && spec.pairedWithNext) "Deslocamento X" else
            if (def != null && selParam > 0 && def.params[selParam - 1].pairedWithNext) "Deslocamento Y" else (spec?.label ?: "")
        onOpenCurve(l, e, selParam, name)
    }

    private fun moreMenu(anchor: View) {
        val l = layer ?: return
        val pm = PopupMenu(activity, anchor)
        pm.menu.add(0, 1, 0, "Remover todos os efeitos")
        pm.menu.add(0, 2, 1, "Colar efeito").isEnabled = EffectClipboard.effect != null
        pm.setOnMenuItemClickListener {
            if (it.itemId == 2) {
                val c = EffectClipboard.pasteEffect() ?: return@setOnMenuItemClickListener true
                l.effects.add(c)
                expanded.add(c)
                selEffect = c
                selParam = -1
                render()
                onChange()
                onCommit()
            }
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
        pm.menu.add(0, 4, 3, "Copiar efeito")
        pm.menu.add(0, 5, 4, "Copiar curva do trecho")
        pm.menu.add(0, 6, 5, "Colar curva nos trechos")
        if (EffectRegistry.isLiquify(e.id)) {
            pm.menu.add(0, 7, 6, if (e.field == null) "Deformar com o dedo…" else "Editar a deformação…")
            if (e.field != null) pm.menu.add(0, 9, 7, "Apagar a deformação")
        }
        if (EffectRegistry.isRig(e.id)) {
            pm.menu.add(0, 10, 6, "Editar na tela: ligar/desligar")
            pm.menu.add(0, 7, 7, if (e.rig == null) "Montar o boneco (juntas e partes)…" else "Editar juntas e partes…")
            if (e.rig != null) pm.menu.add(0, 11, 8, "Apagar o recorte do boneco")
        }
        if (EffectRegistry.hasArea(e.id)) {
            pm.menu.add(0, 7, 6, if (e.id == CutoutEffect.id) "Editar o recorte…" else if (e.id == GlowTotalEffect.id) (if (e.mask == null) "Desenhar onde brilha…" else "Editar o desenho do brilho…") else if (EffectRegistry.isFxArea(e.id)) (if (e.mask == null) "Desenhar o formato da aura…" else "Editar o formato da aura…") else if (e.mask == null) "Desenhar onde o efeito age…" else "Editar a área do efeito…")
            if (e.mask != null) pm.menu.add(0, 8, 7, "Remover a área (efeito na camada toda)")
        }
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
                7 -> {
                    onEditArea(l, e)
                    return@setOnMenuItemClickListener true
                }
                8 -> e.mask = null
                10 -> {
                    if (e.rig == null) onEditArea(l, e) else {
                        RigEdit.on = !RigEdit.on
                        Toast.makeText(activity, if (RigEdit.on) "Editar na tela: ligado" else "Editar na tela: desligado", Toast.LENGTH_SHORT).show()
                        render()
                    }
                    return@setOnMenuItemClickListener true
                }
                11 -> e.rig = null
                9 -> e.field = null
                4 -> {
                    EffectClipboard.copyEffect(e)
                    Toast.makeText(activity, "Efeito copiado", Toast.LENGTH_SHORT).show()
                    return@setOnMenuItemClickListener true
                }
                5, 6 -> {
                    val p = if (selEffect === e) selParam else -1
                    if (p < 0 || e.keys[p].size < 2) {
                        Toast.makeText(activity, "Escolha uma propriedade com 2 ou mais keyframes", Toast.LENGTH_SHORT).show()
                        return@setOnMenuItemClickListener true
                    }
                    val ks = e.keys[p]
                    if (it.itemId == 5) {
                        val rel = currentTime() - l.start
                        val k = ks.dropLast(1).lastOrNull { k -> k.t <= rel + 0.02f } ?: ks.first()
                        EffectClipboard.curve = k.curve.copyOf()
                        Toast.makeText(activity, "Curva copiada", Toast.LENGTH_SHORT).show()
                        return@setOnMenuItemClickListener true
                    }
                    val c = EffectClipboard.curve
                    if (c == null) {
                        Toast.makeText(activity, "Nenhuma curva copiada", Toast.LENGTH_SHORT).show()
                        return@setOnMenuItemClickListener true
                    }
                    for (i in 0 until ks.size - 1) ks[i].curve = c.copyOf()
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
        "rim_light" -> "Brilho de borda"
        "shade_gradient" -> "Sombra em degradê"
        "perspective_3d" -> "Perspectiva 3D"
        "depth_layer" -> "Camada em profundidade"
        "parallax_25d" -> "Paralaxe 2.5D"
        "dust_fragments" -> "Poeira e fragmentos"
        "action_background" -> "Fundo de ação"
        "emotion_marks" -> "Marcas de emoção"
        "kira_sparkle" -> "Brilho Kira"
        "focus_lines" -> "Linhas de foco"
        "speed_lines" -> "Linhas de velocidade"
        "ink_line" -> "Contorno de tinta"
        "manga_bw" -> "Preto e branco de mangá"
        "hatching" -> "Hachura"
        "halftone" -> "Retícula (screentone)"
        "chromatic_aberration" -> "Aberração cromática"
        "glow_total" -> "Brilho total"
        "cutout" -> "Recorte"
        "chroma_key" -> "Chroma key"
        "shockwave" -> "Onda de choque"
        "line_boil" -> "Traço tremido"
        "frame_step" -> "Movimento em quadros"
        "camera_shake" -> "Tremida de câmera"
        "punch_zoom" -> "Zoom de impacto"
        "border_neon" -> "Contorno neon"
        "border_runner" -> "Luz percorrendo a borda"
        "border_electric" -> "Borda elétrica"
        "border_holo" -> "Borda arco-íris"
        "blur_gaussian" -> "Desfoque gaussiano"
        "blur_radial" -> "Desfoque radial (zoom)"
        "blur_rotational" -> "Desfoque rotacional"
        "blur_directional" -> "Desfoque direcional"
        "color_bright_contrast" -> "Brilho e contraste"
        "color_hue_saturation" -> "Matiz e saturação"
        "color_invert" -> "Inverter cores"
        "color_black_white" -> "Preto e branco"
        "color_tint" -> "Tom (tint)"
        "opacity_blink" -> "Piscar"
        "opacity_pulse" -> "Pulsar opacidade"
        "random_offset" -> "Deslocamento aleatório"
        "scale_assist" -> "Assistência de Escala"
        "raster_transform" -> "Transformação Raster"
        "oscillate" -> "Oscilar"
        "motion_blur" -> "Desfoque de movimento"
        "tile_shift" -> "Mudar a peça"
        "circular_ripple" -> "Ondulação circular"
        "pinch_bulge" -> "Pinçar/saliências"
        "inner_pinch_bulge" -> "Pitada/Dilatação interna"
        "pixelate" -> "Pixelate"
        "swirl" -> "Redemoinho"
        "stretch_point" -> "Esticar ponto"
        "liquify" -> "Dissolver"
        "rig_human" -> "Rig humano (R15)"
        "rig_stick" -> "Rig stickman"
        "black_flash" -> "Black Flash (Kokusen)"
        "impact_hit" -> "Impacto (Hit)"
        "smoke" -> "Fumaça"
        "cursed_aura" -> "Aura amaldiçoada"
        "slash" -> "Cortes (Desmantelar)"
        "squeeze" -> "Apertar"
        "tiles" -> "Azulejos"
        "kaleidoscope" -> "Caleidoscópio"
        "polar_coordinates" -> "Coordenadas polares"
        "wave_warp" -> "Curvatura da onda"
        "turbulent_displace" -> "Deslocamento turbulento"
        "mirror" -> "Espelhar"
        "tile_rotate" -> "Girar a peça"
        "fractal_warp" -> "Curvatura do Fractal"
        else -> id
    }
}
