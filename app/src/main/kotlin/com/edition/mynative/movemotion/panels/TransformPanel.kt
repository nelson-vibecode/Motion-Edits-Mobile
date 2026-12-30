package com.edition.mynative.movemotion

import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.edition.mynative.movemotion.databinding.PanelTransformBinding
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * Painel "Movimentação e transformação": abas Mover (X, Y, Z), Girar (X, Y, Z), Escalar
 * (largura, altura) e Inclinar (X, Y). Cada aba tem campos numéricos (toque para digitar)
 * e um pad de deslizar. À esquerda: keyframe, suavização e mais opções.
 * Cada aba é uma "sala" de keyframes: o ◆ grava só na sala da aba, e editar só grava
 * keyframe nas salas que já estão animadas.
 */
class TransformPanel(
    private val activity: AppCompatActivity,
    private val b: PanelTransformBinding,
    private val project: () -> Project,
    /** Tamanho em pixels do preview na tela (o pad anda na mesma proporção do toque no preview). */
    private val previewSize: () -> Pair<Int, Int>,
    private val currentTime: () -> Float,
    private val onChange: () -> Unit,
    private val onCommit: () -> Unit,
    private val onOpenChanged: () -> Unit,
    /** Abre o editor de curva (botão de suavização). */
    private val onOpenCurve: () -> Unit,
    /** A sala de keyframes mudou (cada aba é uma sala). */
    private val onRoom: (Track) -> Unit,
    /** Pivot Tail ligado na aba Girar: o preview mostra o ponto da cauda e deixa arrastá-lo. */
    private val onPivotEdit: (Boolean) -> Unit = {},
    /** Aba Girar aberta: o preview mostra o alvo do ponto de giro e deixa arrastá-lo. */
    private val onAnchorEdit: (Boolean) -> Unit = {},
    /** Outras camadas visíveis (do mesmo grupo) onde a camada [l] pode encaixar ao ser movida no pad. */
    private val snapTargets: (ShapeLayer) -> List<ShapeLayer> = { emptyList() },
    /** Linhas-guia do encaixe no preview (px; NaN apaga). */
    private val onGuides: (Float, Float) -> Unit = { _, _ -> }
) {

    private enum class Tab { MOVE, ROTATE, SCALE, SKEW }

    private class Field(
        val label: String,
        val get: (ShapeLayer) -> Float,
        val set: (ShapeLayer, Float) -> Unit,
        /** Valor do campo dentro de um keyframe (para saber se está animado). */
        val inKey: (Keyframe) -> Float
    )

    var isOpen = false
        private set

    private var layer: ShapeLayer? = null
    private var tab = Tab.MOVE

    /** Sala de keyframes da aba atual. */
    val room: Track
        get() = when (tab) {
            Tab.MOVE -> Track.MOVE
            Tab.ROTATE -> Track.ROTATE
            Tab.SCALE -> Track.SCALE
            Tab.SKEW -> Track.SKEW
        }

    /** Aba Mover: false = X e Y juntos no pad; true = só Z (alterna tocando no ícone de novo). */
    private var moveZ = false
    private var anchorHintShown = false
    private var proportional = true
    private var fields: List<Field> = emptyList()

    private val accent = ContextCompat.getColor(activity, R.color.accent)
    private val white = ContextCompat.getColor(activity, R.color.white)
    private val labelNormal = ContextCompat.getColor(activity, R.color.text_secondary)
    private val density = activity.resources.displayMetrics.density
    private val ptBr = Locale("pt", "BR")

    private val fieldViews get() = listOf(b.tfField1, b.tfField2, b.tfField3)
    private val labelViews get() = listOf(b.tfLabel1, b.tfLabel2, b.tfLabel3)

    init {
        b.btnTfBack.setOnClickListener { close() }
        b.btnTfKey.setOnClickListener { toggleKeyframe() }
        b.btnTfEase.setOnClickListener { onOpenCurve() }
        b.btnTfMore.setOnClickListener { showMoreMenu(it) }
        b.btnTabMove.setOnClickListener {
            // tocar no ícone já selecionado separa/junta o Z
            if (isOpen && tab == Tab.MOVE) moveZ = !moveZ
            selectTab(Tab.MOVE)
        }
        b.btnTabRotate.setOnClickListener { selectTab(Tab.ROTATE) }
        b.btnAnchorReset.background = GradientDrawable().apply {
            cornerRadius = 16f * density
            setColor(0xFF150C24.toInt())
            setStroke((1f * density).toInt(), 0xFF5A4A80.toInt())
        }
        b.btnAnchorReset.setOnClickListener { resetAnchor() }
        b.btnTabScale.setOnClickListener { selectTab(Tab.SCALE) }
        b.btnTabSkew.setOnClickListener { selectTab(Tab.SKEW) }

        val bg = GradientDrawable().apply {
            setColor(0xFF150C24.toInt())
            cornerRadius = 10f * density
        }
        b.tfBoxA.background = bg
        b.tfField3.background = GradientDrawable().apply {
            setColor(0xFF150C24.toInt())
            cornerRadius = 10f * density
        }
        fieldViews.forEachIndexed { i, tv -> tv.setOnClickListener { editField(i) } }

        b.tfPad.onDelta = { dx, dy -> onPad(dx, dy) }
        b.tfPad.onEnd = {
            padInit = false
            snapX = false
            snapY = false
            onGuides(Float.NaN, Float.NaN)
            commitEdit()
        }

        // aba Girar: cada anel gira só o seu eixo
        b.tfGizmo.onRotate = { axis, deg -> onGizmo(axis, deg) }
        b.tfGizmo.onEnd = { commitEdit() }

        b.btnPivotTail.setOnClickListener { togglePivot() }

        // botão que abre/fecha a janela flutuante dos pontos do Pivot
        b.btnPivotWindow.setOnClickListener {
            pivotWinWanted = !pivotWinWanted
            layer?.let { syncPivotWindow(it) }
        }
    }

    /** A janela flutuante (criada na primeira vez que precisa). */
    private var pivotWinRef: PivotWindow? = null
    private val pivotWin: PivotWindow
        get() = pivotWinRef ?: PivotWindow(
            activity,
            onMove = { which, fx, fy -> movePivotPoint(which, fx, fy) },
            onEnd = { commitEdit() },
            onClosed = {
                pivotWinWanted = false
                styleWindowButton()
            }
        ).also { pivotWinRef = it }
    private var pivotWinWanted = false

    private fun styleWindowButton() {
        b.btnPivotWindow.background = GradientDrawable().apply {
            cornerRadius = 16f * density
            setColor(if (pivotWinWanted) 0xFF1DA777.toInt() else 0xFF150C24.toInt())
            setStroke((1f * density).toInt(), if (pivotWinWanted) 0xFF1DA777.toInt() else 0xFF5A4A80.toInt())
        }
        b.btnPivotWindow.setTextColor(white)
    }

    /** Move o ponto [which] (0 = início, 1 = fim) para as frações dadas; o outro fica onde está. */
    private fun movePivotPoint(which: Int, fx: Float, fy: Float) {
        val l = layer ?: return
        val bw = l.w * compW()
        val bh = l.h * compH()
        // sai do modo automático: o outro ponto fica fixo onde estava
        if (l.pivot2X.isNaN() || l.pivot2Y.isNaN()) {
            l.pivot2X = bendEndX(l.pivotX, l.pivot2X, bw, bh)
            l.pivot2Y = bendEndY(l.pivotY, l.pivot2Y, bw, bh)
        }
        if (which == 0) {
            l.pivotX = fx
            l.pivotY = fy
        } else {
            l.pivot2X = fx
            l.pivot2Y = fy
        }
        onChange()
    }

    private fun syncPivotWindow(l: ShapeLayer) {
        val usable = isOpen && tab == Tab.ROTATE && l.pivotOn
        b.btnPivotWindow.visibility = if (usable) View.VISIBLE else View.GONE
        styleWindowButton()
        if (!usable || !pivotWinWanted) {
            pivotWinRef?.hide()
            return
        }
        pivotWin.show()
        val bw = l.w * compW()
        val bh = l.h * compH()
        pivotWin.setState(
            bw, bh, l.pivotX, l.pivotY,
            bendEndX(l.pivotX, l.pivot2X, bw, bh), bendEndY(l.pivotY, l.pivot2Y, bw, bh)
        )
    }

    /** Volta o ponto de giro para o centro da camada (a camada não pula: a posição compensa o desvio). */
    private fun resetAnchor() {
        val l = layer ?: return
        val a = previewSize().let { (w, h) -> if (h > 0) w.toFloat() / h else 1f }
        val before = FloatArray(2)
        LayerLinks.anchorShift(l.anchorX, l.anchorY, l.w * l.link[2], l.h * l.link[3], l.rotation + l.link[4], a, before)
        l.anchorX = 0.5f
        l.anchorY = 0.5f
        if (l.keys(Track.MOVE).isEmpty()) {
            l.x += before[0]
            l.y += before[1]
        }
        onChange()
        onCommit()
        refresh()
    }

    /** Liga/desliga o Curvar: com ele ligado, o anel Z dobra a camada e X/Y ficam bloqueados. */
    private fun togglePivot() {
        val l = layer ?: return
        l.pivotOn = !l.pivotOn
        if (l.pivotOn) {
            pivotWinWanted = true // abre a janela dos pontos junto
            if (l.bend == 0f) l.resetPivot()
            Toast.makeText(activity, R.string.tf_hint_pivot, Toast.LENGTH_LONG).show()
        }
        onChange()
        onCommit()
        refresh()
    }

    private fun styleBend(on: Boolean) {
        b.btnPivotTail.background = GradientDrawable().apply {
            cornerRadius = 16f * density
            setColor(if (on) accent else 0xFF150C24.toInt())
            setStroke((1f * density).toInt(), if (on) accent else 0xFF5A4A80.toInt())
        }
        b.btnPivotTail.setTextColor(if (on) 0xFF04261A.toInt() else white)
    }

    // ---- Abrir / fechar ----

    fun open(l: ShapeLayer) {
        layer = l
        if (!isOpen) {
            isOpen = true
            b.root.visibility = View.VISIBLE
            onOpenChanged()
        }
        selectTab(tab)
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        pivotWinRef?.hide()
        onPivotEdit(false)
        onAnchorEdit(false)
        b.btnAnchorReset.visibility = View.GONE
        b.root.visibility = View.GONE
        layer = null
        onCommit()
        onOpenChanged()
    }

    /** Atualiza campos e botões (a agulha andou, a camada foi movida no preview, desfazer...). */
    fun refresh() {
        val l = layer ?: return
        val f = fields
        for (i in 0 until 3) {
            val tv = fieldViews[i]
            val lb = labelViews[i]
            // Pivot Tail ligado: só o Z (curvatura) vale; X e Y ficam apagados
            val blocked = tab == Tab.ROTATE && l.pivotOn && i < 2
            tv.alpha = if (blocked) 0.35f else 1f
            lb.alpha = if (blocked) 0.35f else 1f
            if (i < f.size) {
                tv.text = fmt(f[i].get(l))
                tv.setTextColor(if (isAnimated(l, f[i])) accent else white)
                lb.text = f[i].label
                lb.setTextColor(
                    if (tab == Tab.ROTATE || (tab == Tab.MOVE && moveZ && i == 2)) {
                        RotationGizmoView.COLORS[i]
                    } else labelNormal
                )
            }
        }
        b.tfGizmo.zOnly = l.pivotOn
        b.tfGizmo.setAngles(l.rotX, l.rotY, if (l.pivotOn) l.bend else l.rotation)
        styleBend(l.pivotOn)
        syncPivotWindow(l)
        onPivotEdit(isOpen && tab == Tab.ROTATE && l.pivotOn)
        val anchorUi = isOpen && tab == Tab.ROTATE && !l.pivotOn
        onAnchorEdit(anchorUi)
        b.btnAnchorReset.visibility = if (anchorUi && l.anchorMoved) View.VISIBLE else View.GONE
        val onKey = l.hasKeyframeAt(room, currentTime())
        b.btnTfKey.imageTintList = android.content.res.ColorStateList.valueOf(if (onKey) accent else white)
        b.btnTfEase.imageTintList = android.content.res.ColorStateList.valueOf(
            if (l.keys(room).any { !Curves.isLinear(it.curve) }) accent else white
        )
    }

    // ---- Abas ----

    private fun selectTab(t: Tab) {
        tab = t
        val tabs = listOf(
            Tab.MOVE to b.btnTabMove, Tab.ROTATE to b.btnTabRotate,
            Tab.SCALE to b.btnTabScale, Tab.SKEW to b.btnTabSkew
        )
        tabs.forEach { (tb, btn) ->
            val sel = tb == t
            btn.imageTintList = android.content.res.ColorStateList.valueOf(if (sel) accent else white)
            btn.background = if (sel) GradientDrawable().apply {
                setColor(0xFF150C24.toInt())
                cornerRadius = 10f * density
            } else null
        }
        fields = fieldsFor(t)
        val three = fields.size >= 3
        b.tfGroupB.visibility = if (three) View.VISIBLE else View.GONE
        b.tfPad.hint = activity.getString(
            when (t) {
                Tab.MOVE -> if (moveZ) R.string.tf_hint_move_z else R.string.tf_hint_move
                Tab.ROTATE -> R.string.tf_hint_rotate
                Tab.SCALE -> R.string.tf_hint_scale
                Tab.SKEW -> R.string.tf_hint_skew
            }
        )
        // ícone e pad mostram em qual modo o Mover está (XY ou Z)
        b.btnTabMove.setImageResource(if (moveZ) R.drawable.ic_tf_move_z else R.drawable.ic_tf_move)
        b.tfPad.tint = if (t == Tab.MOVE && moveZ) RotationGizmoView.COLORS[2] else 0xFFB5B5B5.toInt()
        // Girar usa o gizmo de anéis; as outras abas usam o pad de deslizar
        val rotate = t == Tab.ROTATE
        b.tfGizmo.visibility = if (rotate) View.VISIBLE else View.GONE
        b.tfPad.visibility = if (rotate) View.GONE else View.VISIBLE
        b.btnPivotTail.visibility = if (rotate) View.VISIBLE else View.GONE
        if (rotate && isOpen && !anchorHintShown) {
            anchorHintShown = true
            Toast.makeText(activity, R.string.tf_hint_anchor, Toast.LENGTH_LONG).show()
        }
        if (isOpen) onRoom(room)
        refresh()
    }

    private fun compW() = max(1, project().width).toFloat()
    private fun compH() = max(1, project().height).toFloat()

    private fun fieldsFor(t: Tab): List<Field> = when (t) {
        Tab.MOVE -> listOf(
            Field("X",
                { (it.x + it.w / 2f) * compW() },
                { l, v -> l.x = v / compW() - l.w / 2f },
                { it.x + it.w / 2f }),
            Field("Y",
                { (it.y + it.h / 2f) * compH() },
                { l, v -> l.y = v / compH() - l.h / 2f },
                { it.y + it.h / 2f }),
            Field("Z", { it.z * compW() }, { l, v -> l.z = v / compW() }, { it.z })
        )
        Tab.ROTATE -> listOf(
            Field("X", { it.rotX }, { l, v -> l.rotX = v }, { it.rotX }),
            Field("Y", { it.rotY }, { l, v -> l.rotY = v }, { it.rotY }),
            // com Pivot Tail ligado o Z é o ângulo da curvatura
            Field("Z",
                { if (it.pivotOn) it.bend else it.rotation },
                { l, v -> if (l.pivotOn) l.bend = v.coerceIn(-360f, 360f) else l.rotation = v },
                { k -> if (layer?.pivotOn == true) k.bend else k.rotation })
        )
        Tab.SCALE -> listOf(
            Field(activity.getString(R.string.tf_width),
                { it.w * compW() },
                { l, v -> setWidth(l, v / compW()) },
                { it.w }),
            Field(activity.getString(R.string.tf_height),
                { it.h * compH() },
                { l, v -> setHeight(l, v / compH()) },
                { it.h })
        )
        Tab.SKEW -> listOf(
            Field("X", { it.skewX }, { l, v -> l.skewX = v.coerceIn(-80f, 80f) }, { it.skewX }),
            Field("Y", { it.skewY }, { l, v -> l.skewY = v.coerceIn(-80f, 80f) }, { it.skewY })
        )
    }

    /** Muda a largura mantendo o centro; com proporção ligada a altura acompanha. */
    private fun setWidth(l: ShapeLayer, newW: Float) {
        val nw = max(newW, MIN_SIZE)
        val cx = l.x + l.w / 2f
        val cy = l.y + l.h / 2f
        if (proportional && l.w > 0f) {
            l.h = max(l.h * nw / l.w, MIN_SIZE)
            l.y = cy - l.h / 2f
        }
        l.w = nw
        l.x = cx - nw / 2f
    }

    private fun setHeight(l: ShapeLayer, newH: Float) {
        val nh = max(newH, MIN_SIZE)
        val cx = l.x + l.w / 2f
        val cy = l.y + l.h / 2f
        if (proportional && l.h > 0f) {
            l.w = max(l.w * nh / l.h, MIN_SIZE)
            l.x = cx - l.w / 2f
        }
        l.h = nh
        l.y = cy - nh / 2f
    }

    /** O campo está em verde quando varia entre os keyframes (propriedade animada). */
    private fun isAnimated(l: ShapeLayer, f: Field): Boolean {
        val keys = l.keys(room)
        if (keys.size < 2) return false
        var lo = Float.MAX_VALUE
        var hi = -Float.MAX_VALUE
        for (k in keys) {
            val v = f.inKey(k)
            if (v < lo) lo = v
            if (v > hi) hi = v
        }
        return hi - lo > 0.0001f
    }

    // ---- Campos numéricos ----

    private fun fmt(v: Float): String = String.format(ptBr, "%.2f", v)

    private fun editField(i: Int) {
        val l = layer ?: return
        val f = fields.getOrNull(i) ?: return
        if (tab == Tab.ROTATE && l.pivotOn && i < 2) return
        val input = EditText(activity).apply {
            setText(String.format(Locale.US, "%.2f", f.get(l)))
            setSelection(text.length)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or
                InputType.TYPE_NUMBER_FLAG_SIGNED
            hint = activity.getString(R.string.tf_edit_value)
        }
        val pad = (20 * density).toInt()
        val box = FrameLayout(activity).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(activity)
            .setTitle(f.label)
            .setView(box)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                val v = input.text.toString().trim().replace(',', '.').toFloatOrNull()
                if (v != null) {
                    f.set(l, v)
                    onChange()
                    commitEdit()
                }
            }
            .show()
    }

    // ---- Pad ----

    /** Encaixe no pad Mover: posição solta do centro (px do preview), antes do ímã. */
    private var padInit = false
    private var padCx = 0f
    private var padCy = 0f
    private var snapX = false
    private var snapY = false

    private fun onPad(dx: Float, dy: Float) {
        val l = layer ?: return
        val (pw, ph) = previewSize()
        if (pw <= 0 || ph <= 0) return
        when (tab) {
            Tab.MOVE -> {
                if (moveZ) {
                    // para cima aproxima (Z positivo), para baixo afasta
                    l.z += -dy / pw
                } else {
                    // 1 px de dedo = 1 px no preview, como arrastar a camada diretamente;
                    // perto do centro/bordas do quadro e de outras camadas, gruda (como no preview)
                    if (!padInit) {
                        padCx = (l.x + l.w / 2f) * pw
                        padCy = (l.y + l.h / 2f) * ph
                        padInit = true
                    }
                    padCx += dx
                    padCy += dy
                    val r = SnapHelper.snap(
                        l, snapTargets(l), padCx, padCy, pw, ph, 8f * activity.resources.displayMetrics.density
                    )
                    if (r.snappedX && !snapX || r.snappedY && !snapY) {
                        b.tfPad.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    }
                    snapX = r.snappedX
                    snapY = r.snappedY
                    onGuides(r.guideX, r.guideY)
                    l.x = r.cx / pw - l.w / 2f
                    l.y = r.cy / ph - l.h / 2f
                }
            }
            Tab.ROTATE -> Unit // girar é feito pelo gizmo
            Tab.SCALE -> {
                if (proportional) {
                    val k = (1f + (dx - dy) / pw).coerceIn(0.5f, 2f)
                    val cx = l.x + l.w / 2f
                    val cy = l.y + l.h / 2f
                    l.w = max(l.w * k, MIN_SIZE)
                    l.h = max(l.h * k, MIN_SIZE)
                    l.x = cx - l.w / 2f
                    l.y = cy - l.h / 2f
                } else {
                    val cx = l.x + l.w / 2f
                    val cy = l.y + l.h / 2f
                    l.w = max(l.w + dx / pw, MIN_SIZE)
                    l.h = max(l.h - dy / ph, MIN_SIZE)
                    l.x = cx - l.w / 2f
                    l.y = cy - l.h / 2f
                }
            }
            Tab.SKEW -> {
                l.skewX = (l.skewX + dx * 0.2f).coerceIn(-80f, 80f)
                l.skewY = (l.skewY - dy * 0.2f).coerceIn(-80f, 80f)
            }
        }
        onChange()
        refresh()
    }

    /** Gizmo: gira só o eixo do anel arrastado (0 = X, 1 = Y, 2 = Z). */
    private fun onGizmo(axis: Int, degrees: Float) {
        val l = layer ?: return
        when (axis) {
            RotationGizmoView.AXIS_X -> if (!l.pivotOn) l.rotX += degrees
            RotationGizmoView.AXIS_Y -> if (!l.pivotOn) l.rotY += degrees
            else -> if (l.pivotOn) l.bend = (l.bend + degrees).coerceIn(-360f, 360f) else l.rotation += degrees
        }
        onChange()
        refresh()
    }

    /** Fim de uma edição: grava keyframe nas salas animadas que mudaram; depois salva. */
    private fun commitEdit() {
        val l = layer ?: return
        l.captureChanged(currentTime())
        onCommit()
        refresh()
    }

    // ---- Keyframe, suavização, mais ----

    private fun toggleKeyframe() {
        val l = layer ?: return
        val t = currentTime()
        val r = room
        val name = activity.getString(r.labelRes)
        if (l.hasKeyframeAt(r, t)) {
            l.removeKeyframeAt(r, t)
            Toast.makeText(activity, activity.getString(R.string.room_key_removed, name), Toast.LENGTH_SHORT).show()
        } else {
            l.captureKeyframe(r, t)
            Toast.makeText(activity, activity.getString(R.string.room_key_added, name), Toast.LENGTH_SHORT).show()
        }
        onChange()
        onCommit()
        refresh()
    }

    private fun showMoreMenu(anchor: View) {
        val l = layer ?: return
        val pm = PopupMenu(activity, anchor)
        pm.menu.add(0, 1, 0, R.string.tf_center)
        pm.menu.add(0, 2, 1, R.string.tf_reset_rot)
        pm.menu.add(0, 3, 2, activity.getString(R.string.room_clear_keys, activity.getString(room.labelRes)))
        pm.menu.add(0, 5, 3, R.string.tf_clear_keys_all)
        pm.menu.add(0, 4, 4, if (proportional) R.string.tf_prop_on else R.string.tf_prop_off)
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> {
                    l.x = 0.5f - l.w / 2f
                    l.y = 0.5f - l.h / 2f
                    commitEdit()
                }
                2 -> {
                    l.rotation = 0f
                    l.rotX = 0f
                    l.rotY = 0f
                    l.bend = 0f
                    l.skewX = 0f
                    l.skewY = 0f
                    commitEdit()
                }
                3 -> {
                    l.keys(room).clear()
                    onCommit()
                }
                5 -> {
                    l.tracks.forEach { it.clear() }
                    onCommit()
                }
                4 -> proportional = !proportional
            }
            onChange()
            refresh()
            true
        }
        pm.show()
    }

    private companion object {
        const val MIN_SIZE = 0.005f
    }
}
