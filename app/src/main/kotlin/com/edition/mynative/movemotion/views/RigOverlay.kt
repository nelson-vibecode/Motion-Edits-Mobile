package com.edition.mynative.movemotion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/** Estado compartilhado da edição do boneco direto no preview (ligado/desligado, animar, parte escolhida). */
object RigEdit {
    /** Alças do boneco aparecem sobre o preview. */
    var on = true
    /** Ao mexer numa parte depois do início, grava keyframes (a primeira vez também guarda o ponto de partida em 0 s). */
    var animate = false
    /** Parte escolhida (índice no molde). */
    var sel = 1

    fun restValue(template: Int, i: Int): Float {
        if (i == 3) return 100f
        if (i < 4) return 0f
        val j = (i - 4) % 4
        return if (j == 3) 100f else 0f
    }

    /** Parâmetros (índices) de uma parte: [girar, mover X, mover Y, escala]. Parte 0 (quadril) usa as propriedades gerais. */
    fun paramsOf(k: Int): IntArray =
        if (k == 0) intArrayOf(RigTemplates.P_ROT, RigTemplates.P_MOVE_X, RigTemplates.P_MOVE_Y, RigTemplates.P_SCALE)
        else IntArray(4) { RigTemplates.partParam(k, it) }

    /** Grava [v] na propriedade [i] do efeito no instante [rel]: atualiza o keyframe, cria um (se "Animar") ou muda o valor fixo. */
    fun write(e: LayerEffect, i: Int, v: Float, rel: Float) {
        val ks = e.keys[i]
        if (ks.isNotEmpty()) {
            val k = e.keyAt(i, rel)
            if (k != null) k.v = v else {
                ks.add(EffKey(rel, v))
                ks.sortBy { it.t }
            }
        } else if (animate && rel > 0.02f) {
            ks.add(EffKey(0f, e.values[i]))
            ks.add(EffKey(rel, v))
        } else {
            e.values[i] = v
        }
    }

    /** Põe um keyframe com o valor de agora em todas as propriedades do boneco. */
    fun keyAll(e: LayerEffect, rel: Float) {
        for (i in e.values.indices) {
            val cur = e.valueAt(i, rel)
            val ks = e.keys[i]
            if (ks.isEmpty()) {
                if (rel > 0.02f) ks.add(EffKey(0f, e.values[i]))
                ks.add(EffKey(maxOf(rel, 0f), cur))
            } else if (e.keyAt(i, rel) == null) {
                ks.add(EffKey(rel, cur))
                ks.sortBy { it.t }
            }
        }
    }

    fun color(k: Int, a: Int = 255): Int {
        val hsv = floatArrayOf((k * 47f) % 360f, 0.65f, 1f)
        return Color.HSVToColor(a, hsv)
    }
}

/**
 * Alças do boneco sobre o preview. Trabalha em coordenadas locais do objeto (origem no centro, sem rotação, px):
 * a CompositionView converte o toque e gira a tela. Parte escolhida: círculo na ponta do osso GIRA, quadrado na junta
 * MOVE, losango ao lado do osso muda a ESCALA. Tocar numa parte (ou no ponto dela) escolhe.
 */
class RigOverlay(private val density: Float) {
    var layer: ShapeLayer? = null
    var effect: LayerEffect? = null
    var relTime: () -> Float = { 0f }
    var onChanged: () -> Unit = {}
    var onCommit: () -> Unit = {}
    /** Parte escolhida mudou (o painel atualiza o nome). */
    var onSelect: () -> Unit = {}

    private val rig get() = effect?.rig
    val active get() = RigEdit.on && effect != null && effect?.rig?.hasParts() == true

    private val pm = FloatArray(16 * 6)
    private val inv = FloatArray(6)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * density }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE; strokeWidth = 2f * density }
    private val dark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0A0612") }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 12f * density; setShadowLayer(3f * density, 0f, 0f, Color.BLACK) }
    private val path = Path()

    private var hw = 1f
    private var hh = 1f

    private fun pose(): FloatArray {
        val e = effect!!
        val rel = relTime()
        return FloatArray(e.values.size) { e.valueAt(it, rel) }
    }

    private fun matrices(pv: FloatArray) {
        RigMath.poseMatrices(rig!!, pv, hw / hh.coerceAtLeast(1e-3f), pm)
    }

    /** uv do objeto -> px local. */
    private fun px(u: Float, v: Float, out: FloatArray) {
        out[0] = (u - 0.5f) * 2f * hw
        out[1] = (v - 0.5f) * 2f * hh
    }

    private fun applyG(k: Int, u: Float, v: Float, out: FloatArray) {
        val o = k * 6
        val x = pm[o] * u + pm[o + 1] * v + pm[o + 4]
        val y = pm[o + 2] * u + pm[o + 3] * v + pm[o + 5]
        px(x, y, out)
    }

    /** Junta (J) e ponta (E) da parte [k] na pose atual, em px locais. */
    private fun jointEnd(k: Int, j: FloatArray, en: FloatArray) {
        val r = rig!!
        applyG(k, r.joints[k * 2], r.joints[k * 2 + 1], j)
        val e = FloatArray(2)
        RigMath.endOf(r, k, e)
        applyG(k, e[0], e[1], en)
    }

    private fun clampSel() {
        val n = RigTemplates.parts(rig!!.template).size
        if (RigEdit.sel !in 0 until n) RigEdit.sel = if (n > 1) 1 else 0
    }

    private fun handles(k: Int, j: FloatArray, en: FloatArray, sc: FloatArray) {
        val dx = en[0] - j[0]
        val dy = en[1] - j[1]
        val len = hypot(dx, dy)
        val nx: Float
        val ny: Float
        if (len < 1f) { nx = 0f; ny = 1f } else { nx = -dy / len; ny = dx / len }
        sc[0] = (j[0] + en[0]) / 2f + nx * 30f * density
        sc[1] = (j[1] + en[1]) / 2f + ny * 30f * density
    }

    fun draw(c: Canvas, hw: Float, hh: Float) {
        if (!active) return
        this.hw = hw
        this.hh = hh
        clampSel()
        val r = rig!!
        val parts = RigTemplates.parts(r.template)
        matrices(pose())
        val j = FloatArray(2)
        val en = FloatArray(2)
        val sc = FloatArray(2)
        // moldura leve do objeto
        ring.alpha = 70
        c.drawRect(-hw, -hh, hw, hh, ring)
        ring.alpha = 255
        for (k in parts.indices) {
            jointEnd(k, j, en)
            val sel = k == RigEdit.sel
            line.color = RigEdit.color(k, if (sel) 255 else 120)
            line.strokeWidth = (if (sel) 4f else 2.5f) * density
            c.drawLine(j[0], j[1], en[0], en[1], line)
            if (!sel) {
                // ponto de escolha no meio do osso
                fill.color = RigEdit.color(k, 230)
                c.drawCircle((j[0] + en[0]) / 2f, (j[1] + en[1]) / 2f, 6f * density, fill)
            }
        }
        // parte escolhida: três alças
        val k = RigEdit.sel
        jointEnd(k, j, en)
        handles(k, j, en, sc)
        val col = RigEdit.color(k)
        // girar (círculo na ponta)
        fill.color = col
        c.drawCircle(en[0], en[1], 12f * density, fill)
        c.drawCircle(en[0], en[1], 12f * density, ring)
        c.drawCircle(en[0], en[1], 3.5f * density, dark)
        // escala (losango)
        val d = 11f * density
        path.reset()
        path.moveTo(sc[0], sc[1] - d); path.lineTo(sc[0] + d, sc[1]); path.lineTo(sc[0], sc[1] + d); path.lineTo(sc[0] - d, sc[1]); path.close()
        fill.color = Color.WHITE
        c.drawPath(path, fill)
        fill.color = col
        c.drawCircle(sc[0], sc[1], 3.5f * density, fill)
        // mover (quadrado na junta)
        val s = 10f * density
        fill.color = Color.WHITE
        c.drawRect(j[0] - s, j[1] - s, j[0] + s, j[1] + s, fill)
        fill.color = col
        c.drawRect(j[0] - s * 0.45f, j[1] - s * 0.45f, j[0] + s * 0.45f, j[1] + s * 0.45f, fill)
        c.drawText(parts[k].name, j[0] + 14f * density, j[1] - 14f * density, txt)
    }

    // ---- toque ----

    private enum class Drag { NONE, ROT, MOVE, SCALE }

    private var drag = Drag.NONE
    private var dk = 0
    private var moved = false
    private var downX = 0f
    private var downY = 0f
    private val start = FloatArray(4)
    private val jw = FloatArray(2)
    private var v0Ang = 0f
    private val parentLin = FloatArray(4)
    private var changed = false

    private fun parentMat(k: Int): FloatArray {
        val p = if (k == 0) -1 else RigTemplates.parts(rig!!.template)[k].parent
        val o = p * 6
        return if (p < 0) RigMath.identity() else floatArrayOf(pm[o], pm[o + 1], pm[o + 2], pm[o + 3], pm[o + 4], pm[o + 5])
    }

    /** Toque novo (px locais). Devolve true se o boneco usou o toque. */
    fun down(lx: Float, ly: Float, hw: Float, hh: Float): Boolean {
        if (!active) return false
        this.hw = hw
        this.hh = hh
        clampSel()
        val pv = pose()
        matrices(pv)
        val k = RigEdit.sel
        val j = FloatArray(2)
        val en = FloatArray(2)
        val sc = FloatArray(2)
        jointEnd(k, j, en)
        handles(k, j, en, sc)
        drag = Drag.NONE
        moved = false
        changed = false
        downX = lx
        downY = ly
        dk = k
        val reach = 26f * density
        val pr = EffectRegistry.get(effect!!.id)?.params
        val pi = RigEdit.paramsOf(k)
        when {
            hypot(lx - en[0], ly - en[1]) <= reach -> drag = Drag.ROT
            hypot(lx - sc[0], ly - sc[1]) <= reach -> drag = Drag.SCALE
            hypot(lx - j[0], ly - j[1]) <= reach -> drag = Drag.MOVE
        }
        if (drag == Drag.NONE) {
            // tocar noutra parte: escolhe
            val pick = pickPart(lx, ly)
            if (pick >= 0 && pick != k) {
                RigEdit.sel = pick
                onSelect()
            }
            return true
        }
        start[0] = pv[pi[0]]; start[1] = pv[pi[1]]; start[2] = pv[pi[2]]; start[3] = pv[pi[3]]
        jw[0] = j[0]; jw[1] = j[1]
        val p = parentMat(k)
        parentLin[0] = p[0]; parentLin[1] = p[1]; parentLin[2] = p[2]; parentLin[3] = p[3]
        if (drag == Drag.ROT) {
            // direção do osso na pose SEM o giro próprio (só o que vem dos pais)
            val r = rig!!
            val e = FloatArray(2)
            RigMath.endOf(r, k, e)
            val ux = e[0] - r.joints[k * 2]
            val uy = e[1] - r.joints[k * 2 + 1]
            val vx = (p[0] * ux + p[1] * uy) * 2f * hw
            val vy = (p[2] * ux + p[3] * uy) * 2f * hh
            v0Ang = atan2(vy, vx)
        }
        if (pr == null) drag = Drag.NONE
        return true
    }

    fun move(lx: Float, ly: Float) {
        if (drag == Drag.NONE) return
        val e = effect ?: return
        val k = dk
        val pi = RigEdit.paramsOf(k)
        val pr = EffectRegistry.get(e.id)?.params ?: return
        val rel = relTime()
        if (!moved && hypot(lx - downX, ly - downY) < 4f * density) return
        moved = true
        when (drag) {
            Drag.ROT -> {
                var deg = Math.toDegrees((atan2(ly - jw[1], lx - jw[0]) - v0Ang).toDouble()).toFloat()
                // fica o mais perto possível do valor anterior (dá para girar voltas inteiras)
                val cur = e.valueAt(pi[0], rel)
                while (deg - cur > 180f) deg -= 360f
                while (deg - cur < -180f) deg += 360f
                RigEdit.write(e, pi[0], deg.coerceIn(pr[pi[0]].min, pr[pi[0]].max), rel)
            }
            Drag.MOVE -> {
                // arrastar da tela -> uv -> quadro do pai (inverso da parte linear)
                val du = (lx - downX) / (2f * hw)
                val dv = (ly - downY) / (2f * hh)
                val a = parentLin[0]; val b = parentLin[1]; val c = parentLin[2]; val d = parentLin[3]
                val det = a * d - b * c
                val id = if (abs(det) < 1e-9f) 1f else 1f / det
                val px = (d * du - b * dv) * id
                val py = (-c * du + a * dv) * id
                RigEdit.write(e, pi[1], (start[1] + px * 100f).coerceIn(pr[pi[1]].min, pr[pi[1]].max), rel)
                RigEdit.write(e, pi[2], (start[2] + py * 100f).coerceIn(pr[pi[2]].min, pr[pi[2]].max), rel)
            }
            Drag.SCALE -> {
                val d0 = hypot(downX - jw[0], downY - jw[1]).coerceAtLeast(8f * density)
                val d1 = hypot(lx - jw[0], ly - jw[1])
                RigEdit.write(e, pi[3], (start[3] * d1 / d0).coerceIn(pr[pi[3]].min, pr[pi[3]].max), rel)
            }
            Drag.NONE -> {}
        }
        changed = true
        onChanged()
    }

    fun up() {
        if (changed) onCommit()
        drag = Drag.NONE
        changed = false
    }

    /** Parte tocada: pelo corpo (da frente para trás) ou pelo ponto do osso mais perto. */
    private fun pickPart(lx: Float, ly: Float): Int {
        val r = rig ?: return -1
        val parts = RigTemplates.parts(r.template)
        // pontos de escolha (meio do osso) primeiro
        val j = FloatArray(2)
        val en = FloatArray(2)
        var best = -1
        var bd = 24f * density
        for (k in parts.indices) {
            jointEnd(k, j, en)
            val dd = hypot(lx - (j[0] + en[0]) / 2f, ly - (j[1] + en[1]) / 2f)
            if (dd < bd) { bd = dd; best = k }
        }
        if (best >= 0) return best
        // corpo: leva o ponto de volta à pose de descanso e lê o rótulo
        val u = lx / (2f * hw) + 0.5f
        val v = ly / (2f * hh) + 0.5f
        val order = parts.indices.sortedByDescending { parts[it].z }
        val g = FloatArray(6)
        for (k in order) {
            System.arraycopy(pm, k * 6, g, 0, 6)
            RigMath.invert(g, inv)
            val ru = inv[0] * u + inv[1] * v + inv[4]
            val rv = inv[2] * u + inv[3] * v + inv[5]
            val ix = (ru * r.w).toInt()
            val iy = (rv * r.h).toInt()
            if (ix < 0 || iy < 0 || ix >= r.w || iy >= r.h) continue
            if (r.labels[iy * r.w + ix].toInt() == k + 1) return k
        }
        return -1
    }
}
