package com.edition.mynative.movemotion

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.edition.mynative.movemotion.databinding.PanelCurveBinding
import java.util.Locale

/**
 * Editor de curva do trecho entre dois keyframes de UMA sala (Movimento, Escala, Rotação,
 * Inclinação ou Opacidade). Cada sala tem os próprios keyframes e curvas; as abas em cima
 * trocam de sala. O trecho segue a agulha sozinho; as setas ainda escolhem na mão.
 */
class CurvePanel(
    private val activity: AppCompatActivity,
    private val b: PanelCurveBinding,
    private val currentTime: () -> Float,
    private val onChange: () -> Unit,
    private val onCommit: () -> Unit,
    private val onOpenChanged: () -> Unit,
    /** A sala mudou pelas abas (a timeline destaca os losangos dela). */
    private val onRoom: (Track) -> Unit = {}
) {

    var isOpen = false
        private set

    private var layer: ShapeLayer? = null
    var track = Track.MOVE
        private set
    private var seg = 0

    /** Instante da agulha na última vez que o trecho foi escolhido (manual ou automático). */
    private var lastTime = Float.NaN
    private val thumbs = ArrayList<CurveThumbView>()
    private val cats = ArrayList<CurveThumbView>()

    /** Grupo da coluna da direita: 0 Bézier, 1 dinâmicas, 2 degraus. */
    private var group = 0
    private val roomTabs = ArrayList<TextView>()
    private val density = activity.resources.displayMetrics.density
    private val ptBr = Locale("pt", "BR")
    private val accent = ContextCompat.getColor(activity, R.color.accent)

    private companion object {
        /** Curva copiada pelo menu dos 3 pontinhos; fica na memória enquanto o app está aberto. */
        var copiedCurve: FloatArray? = null
    }

    /** Tempo do fim do trecho quando o botão giratório começou a girar. */
    private var dialStartT = Float.NaN

    /** Modo efeito: edita as curvas dos keyframes de UMA propriedade de um efeito (em vez de uma sala). */
    private var fxE: LayerEffect? = null
    private var fxP = 0
    private var fxName = ""

    private val keys: List<CurveKey> get() = fxE?.keys?.get(fxP) ?: layer?.keys(track) ?: emptyList()

    private fun setCurveAt(i: Int, c: FloatArray) {
        val e = fxE
        if (e != null) { e.keys[fxP][i].curve = c; return }
        val list = layer?.keys(track) ?: return
        list[i] = list[i].withCurve(c)
    }

    /** Abre o editor de curvas para os keyframes da propriedade [param] do efeito [e]. */
    fun openEffect(l: ShapeLayer, e: LayerEffect, param: Int, name: String) {
        if (e.keys[param].size < 2) {
            Toast.makeText(activity, R.string.curve_need_two, Toast.LENGTH_SHORT).show()
            return
        }
        fxE = e
        fxP = param
        fxName = name
        layer = l
        seg = segmentAt()
        lastTime = currentTime()
        if (!isOpen) {
            isOpen = true
            b.root.visibility = View.VISIBLE
            onOpenChanged()
        }
        show()
    }

    init {
        b.btnCvBack.setOnClickListener { close() }
        b.btnCvPrev.setOnClickListener { go(-1) }
        b.btnCvNext.setOnClickListener { go(1) }
        b.btnCvMore.setOnClickListener { showMore(it) }

        // coluna da direita: os três grupos (Bézier, dinâmicas, degraus)
        val catCurves = listOf(Curves.PRESETS[1].c, Curves.DYNAMIC[0].c, Curves.STEPS[1].c)
        val catNames = listOf(R.string.curve_group_bezier, R.string.curve_group_dynamic, R.string.curve_group_steps)
        catCurves.forEachIndexed { i, cc ->
            val cat = CurveThumbView(activity).apply {
                curve = cc
                contentDescription = activity.getString(catNames[i])
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, (56 * density).toInt()
                )
                setOnClickListener {
                    group = i
                    buildPresets()
                    updateSelection(keys.getOrNull(seg)?.curve)
                }
            }
            cats.add(cat)
            b.cvCats.addView(cat)
        }
        buildPresets()

        Track.ALL.forEach { t ->
            val tv = TextView(activity).apply {
                text = activity.getString(t.labelRes)
                textSize = 12f
                gravity = Gravity.CENTER
                val px = (10 * density).toInt()
                setPadding(px, 0, px, 0)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, (26 * density).toInt()
                ).apply { marginEnd = (6 * density).toInt() }
                setOnClickListener { pickRoom(t) }
            }
            roomTabs.add(tv)
            b.cvRooms.addView(tv)
        }

        // botões giratórios: giram o formato do gráfico (Bézier: suavidade do início e do fim; dinâmicas: seus números)
        b.cvKnobA.onChange = { v -> turnKnob(0, v) }
        b.cvKnobB.onChange = { v -> turnKnob(1, v) }
        b.cvKnobA.onEnd = { onCommit() }
        b.cvKnobB.onEnd = { onCommit() }

        b.cvEditor.onChange = { c -> applyCurve(c, commit = false) }
        b.cvEditor.onEnd = { onCommit() }
    }

    /**
     * Abre o painel na sala [room], no trecho [hint] (início do trecho = índice do keyframe)
     * ou no da agulha. Se a sala não tem 2 keyframes, tenta outra sala que tenha.
     */
    fun open(l: ShapeLayer, room: Track, hint: Int = -1) {
        fxE = null
        val use = if (l.keys(room).size >= 2) room
        else Track.ALL.firstOrNull { it.group == room.group && l.keys(it).size >= 2 }
        if (use == null) {
            Toast.makeText(activity, R.string.curve_need_two, Toast.LENGTH_SHORT).show()
            return
        }
        layer = l
        track = use
        seg = if (hint >= 0 && use == room) hint.coerceIn(0, l.keys(use).size - 2) else segmentAt()
        lastTime = currentTime()
        if (!isOpen) {
            isOpen = true
            b.root.visibility = View.VISIBLE
            onOpenChanged()
        }
        if (use != room) onRoom(use)
        show()
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        b.root.visibility = View.GONE
        layer = null
        fxE = null
        onOpenChanged()
    }

    /**
     * A agulha andou (ou desfazer mudou os keyframes): atualiza o ponto na curva.
     * Seleção automática: se a agulha mudou de lugar, o gráfico pula sozinho para o trecho
     * onde ela está agora. Se a agulha não se moveu (ex.: desfazer), mantém o trecho
     * escolhido pelas setas ou pelo losango. Nunca troca enquanto um ponto é arrastado.
     */
    fun refresh() {
        val l = layer ?: return
        if (keys.size < 2) {
            close()
            return
        }
        val now = currentTime()
        if (now != lastTime && !b.cvEditor.isDragging) {
            seg = segmentAt()
            lastTime = now
        }
        seg = seg.coerceIn(0, keys.size - 2)
        show()
    }

    /** Troca de sala pelas abas. */
    private fun pickRoom(t: Track) {
        val l = layer ?: return
        if (fxE != null || t == track) return
        if (l.keys(t).size < 2) {
            Toast.makeText(
                activity, activity.getString(R.string.room_need_two, activity.getString(t.labelRes)),
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        track = t
        seg = segmentAt()
        lastTime = currentTime()
        onRoom(t)
        show()
    }

    private fun segmentAt(): Int {
        val l = layer ?: return 0
        val k = keys
        val rel = currentTime() - l.start
        var i = 0
        while (i < k.size - 2 && rel >= k[i + 1].t) i++
        return i
    }

    private fun go(delta: Int) {
        if (layer == null) return
        seg = (seg + delta).coerceIn(0, keys.size - 2)
        lastTime = currentTime() // a escolha manual vale até a agulha andar de novo
        show()
    }

    private fun updateRoomTabs() {
        val l = layer ?: return
        if (fxE != null) {
            roomTabs.forEach { it.visibility = View.GONE }
            return
        }
        Track.ALL.forEachIndexed { i, t ->
            val tv = roomTabs[i]
            // transformação e forma têm abas diferentes: só mostra as do grupo atual
            tv.visibility = if (t.group == track.group) View.VISIBLE else View.GONE
            tv.text = activity.getString(ShapeParams.labelFor(l.type, t))
            val sel = t == track
            val usable = l.keys(t).size >= 2
            tv.background = GradientDrawable().apply {
                cornerRadius = 13f * density
                if (sel) setColor(accent) else {
                    setColor(0xFF150C24.toInt())
                    setStroke((1 * density).toInt(), 0xFF3A3A3A.toInt())
                }
            }
            tv.setTextColor(if (sel) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
            // sala sem curva possível fica apagada ("transparente")
            tv.alpha = if (sel || usable) 1f else 0.35f
        }
    }

    /** Monta a lista de curvas do grupo atual (coluna do meio). */
    private fun buildPresets() {
        b.cvPresets.removeAllViews()
        thumbs.clear()
        Curves.GROUPS[group].forEach { preset ->
            val thumb = CurveThumbView(activity).apply {
                curve = preset.c
                contentDescription = activity.getString(preset.nameRes)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, (56 * density).toInt()
                )
                setOnClickListener { applyCurve(preset.c.copyOf(), commit = true) }
            }
            thumbs.add(thumb)
            b.cvPresets.addView(thumb)
        }
    }

    /** Marca o grupo e a curva em uso. */
    private fun updateSelection(cur: FloatArray?) {
        cats.forEachIndexed { i, t -> t.selectedThumb = i == group }
        thumbs.forEachIndexed { i, t ->
            t.selectedThumb = cur != null && Curves.isKind(Curves.GROUPS[group][i].c, cur)
        }
    }

    private fun infoText(k0: CurveKey, k1: CurveKey): String {
        updateSelection(k0.curve)
        return activity.getString(
            R.string.curve_info_room,
            if (fxE != null) fxName else activity.getString(layer?.let { ShapeParams.labelFor(it.type, track) } ?: track.labelRes), seg + 1, keys.size - 1,
            String.format(ptBr, "%.2f", k0.t), String.format(ptBr, "%.2f", k1.t),
            activity.getString(Curves.nameRes(k0.curve))
        )
    }

    private fun show() {
        val l = layer ?: return
        val k = keys
        if (k.size < 2) return
        val k0 = k[seg]
        val k1 = k[seg + 1]
        val g = Curves.groupOf(k0.curve)
        if (g != group) {
            group = g
            buildPresets()
        }
        b.cvEditor.setCurve(k0.curve)
        b.cvInfo.text = infoText(k0, k1)
        syncKnobs(k0.curve)
        b.btnCvPrev.alpha = if (seg > 0) 1f else 0.35f
        b.btnCvNext.alpha = if (seg < k.size - 2) 1f else 0.35f
        updateRoomTabs()

        // onde a agulha está dentro deste trecho (para conferir a curva ao vivo)
        val span = (k1.t - k0.t).coerceAtLeast(0.0001f)
        b.cvEditor.progress = ((currentTime() - l.start - k0.t) / span).coerceIn(0f, 1f)
    }

    /** Troca a curva do trecho atual da sala; [commit] salva (pontos soltos já salvam no onEnd). */
    private fun applyCurve(c: FloatArray, commit: Boolean) {
        val l = layer ?: return
        val list = keys
        if (list.size < 2) return
        setCurveAt(seg, c)
        l.applyTime(currentTime())
        onChange()
        if (commit) onCommit()
        val k0 = list[seg]
        if (commit) b.cvEditor.setCurve(k0.curve)
        if (!knobBusy) syncKnobs(k0.curve)
        b.cvInfo.text = infoText(k0, list[seg + 1])
    }

    /** true enquanto um botão giratório muda a curva (o gráfico muda, mas os botões não se reajustam). */
    private var knobBusy = false

    private class KnobSpec(val title: String, val min: Float, val max: Float, val value: Float, val fmt: (Float) -> String)

    private fun pct(v: Float) = String.format(ptBr, "%.0f%%", v * 100f)

    /** O que cada botão controla na curva [c]: Bézier = suavidade do início/fim; dinâmicas = seus números. */
    private fun knobSpecs(c: FloatArray): Array<KnobSpec?> {
        val v = FloatArray(8).also { System.arraycopy(c, 0, it, 0, minOf(c.size, 8)) }
        return when (Curves.typeOf(c)) {
            Curves.T_BOUNCE -> arrayOf(KnobSpec("Saltos", 1f, 12f, v[5].coerceIn(1f, 12f)) { String.format(ptBr, "%.1f", it) }, null)
            Curves.T_STEPS -> arrayOf(KnobSpec("Degraus", 2f, 24f, v[5].coerceIn(2f, 24f)) { String.format(ptBr, "%.0f", it) }, null)
            Curves.T_WAVE -> arrayOf(KnobSpec("Ondas", 1f, 10f, v[5].coerceIn(1f, 10f)) { String.format(ptBr, "%.1f", it) }, null)
            Curves.T_SPRING -> arrayOf(
                KnobSpec("Balanços", 1f, 10f, v[5].coerceIn(1f, 10f)) { String.format(ptBr, "%.1f", it) },
                KnobSpec("Freio", 0.5f, 10f, v[6].coerceIn(0.5f, 10f)) { String.format(ptBr, "%.1f", it) }
            )
            Curves.T_NOISE -> arrayOf(
                KnobSpec("Força", 0f, 0.5f, v[5].coerceIn(0f, 0.5f)) { pct(it * 2f) },
                KnobSpec("Rapidez", 3f, 48f, v[6].coerceIn(3f, 48f)) { String.format(ptBr, "%.0f", it) }
            )
            else -> arrayOf(
                KnobSpec("Suave início", 0f, 1f, v[0].coerceIn(0f, 1f)) { pct(it) },
                KnobSpec("Suave fim", 0f, 1f, (1f - v[2]).coerceIn(0f, 1f)) { pct(it) }
            )
        }
    }

    private fun syncKnobs(c: FloatArray) {
        val sp = knobSpecs(c)
        val kn = arrayOf(b.cvKnobA, b.cvKnobB)
        for (i in 0..1) {
            val s = sp[i]
            val k = kn[i]
            k.isEnabled = s != null
            k.alpha = if (s != null) 1f else 0.25f
            if (s != null) {
                k.min = s.min
                k.max = s.max
                k.title = s.title
                k.format = s.fmt
                k.setValueSilently(s.value)
            } else {
                k.title = ""
                k.format = { "" }
                k.setValueSilently(k.min)
            }
        }
    }

    /** Girou o botão [which] (0 ou 1) para o valor [v]: muda a curva do trecho e o gráfico na hora. */
    private fun turnKnob(which: Int, v: Float) {
        val list = keys
        if (list.size < 2) return
        val cur = list[seg].curve
        val c = FloatArray(8).also { System.arraycopy(cur, 0, it, 0, minOf(cur.size, 8)) }
        when (Curves.typeOf(cur)) {
            Curves.T_BEZIER -> if (which == 0) c[0] = v else c[2] = 1f - v
            else -> c[5 + which] = v
        }
        knobBusy = true
        applyCurve(c, commit = false)
        knobBusy = false
        b.cvEditor.setCurve(c)
    }

    /**
     * Botão giratório: move o keyframe do FIM do trecho em passos de 0,1 s a partir de onde estava.
     * Não passa do keyframe seguinte (ou da duração da camada) nem encosta no keyframe do começo.
     */
    private fun turnDial(steps: Int) {
        val l = layer ?: return
        val list = keys
        if (dialStartT.isNaN() || seg + 1 >= list.size) return
        val lo = list[seg].t + 0.01f
        val hi = (if (seg + 2 < list.size) list[seg + 2].t - 0.01f else l.duration).coerceAtLeast(lo)
        val nt = (dialStartT + steps * 0.1f).coerceIn(lo, hi)
        if (nt == list[seg + 1].t) return
        val fe = fxE
        if (fe != null) fe.keys[fxP][seg + 1].t = nt
        else {
            val kl = l.keys(track)
            kl[seg + 1] = kl[seg + 1].at(nt)
        }
        l.applyTime(currentTime())
        onChange()
        show()
    }

    private fun showMore(anchor: View) {
        val l = layer ?: return
        val pm = PopupMenu(activity, anchor)
        pm.menu.add(0, 1, 0, R.string.curve_apply_all)
        pm.menu.add(0, 2, 1, R.string.curve_reset)
        pm.menu.add(0, 3, 2, R.string.curve_copy)
        pm.menu.add(0, 4, 3, R.string.curve_paste)
        pm.setOnMenuItemClickListener { item ->
            val list = keys
            if (list.size >= 2) {
                when (item.itemId) {
                    // copiar/colar a curva do trecho (vale entre trechos, salas e camadas)
                    3 -> {
                        EffectClipboard.curve = list[seg].curve.copyOf()
                        Toast.makeText(activity, R.string.curve_copied, Toast.LENGTH_SHORT).show()
                        return@setOnMenuItemClickListener true
                    }
                    4 -> {
                        val c = EffectClipboard.curve
                        if (c == null) {
                            Toast.makeText(activity, R.string.curve_nothing_copied, Toast.LENGTH_SHORT).show()
                            return@setOnMenuItemClickListener true
                        }
                        setCurveAt(seg, c.copyOf())
                    }
                    // "todos os trechos" = todos os trechos DESTA sala
                    1 -> {
                        val c = list[seg].curve
                        for (i in 0 until list.size - 1) setCurveAt(i, c.copyOf())
                    }
                    2 -> setCurveAt(seg, Curves.LINEAR.copyOf())
                }
                l.applyTime(currentTime())
                onChange()
                onCommit()
                show()
            }
            true
        }
        pm.show()
    }
}
