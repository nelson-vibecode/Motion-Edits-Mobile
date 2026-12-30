package com.edition.mynative.movemotion

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sign
import kotlin.math.sin

/**
 * "Mover com": um objeto (filho) acompanha outro (pai). O filho segue o que o pai faz DESDE o momento da ligação:
 * andar, girar e mudar de tamanho. No instante da ligação nada se mexe.
 *
 * O resultado fica em [ShapeLayer.link] (deslocamento do centro, escala e rotação extra) e é somado só no desenho;
 * os valores guardados do filho não mudam.
 */
object LayerLinks {
    private const val MAX_DEPTH = 16

    /** Pose do objeto: centro X, centro Y, largura, altura (frações da composição) e rotação (graus). */
    fun basePose(l: ShapeLayer) = floatArrayOf(l.x + l.w / 2f, l.y + l.h / 2f, l.w, l.h, l.rotation)

    /** Pose depois da ligação (inclui o que o pai manda). Chame depois de [ShapeLayer.applyTime]. */
    fun effectivePose(l: ShapeLayer, layers: List<ShapeLayer>): FloatArray {
        val b = basePose(l)
        val k = l.link
        b[0] += k[0]
        b[1] += k[1]
        b[2] *= k[2]
        b[3] *= k[3]
        b[4] += k[4]
        return b
    }

    /**
     * Desvio do centro (frações da composição) quando a camada de [w] x [h] gira [rotDeg] graus em volta do
     * ponto de giro ([ax], [ay]) em vez do centro. Sem giro ou com o ponto no centro, é zero. Vale no espaço
     * com a proporção da tela ([aspect]), para o giro não entortar. Resultado em [out] (x, y).
     */
    fun anchorShift(
        ax: Float, ay: Float, w: Float, h: Float, rotDeg: Float, aspect: Float, out: FloatArray
    ) {
        out[0] = 0f
        out[1] = 0f
        if (ax == 0.5f && ay == 0.5f) return
        val a = if (aspect > 0.01f) aspect else 1f
        val r = Math.toRadians(rotDeg.toDouble())
        val c = cos(r).toFloat()
        val s = sin(r).toFloat()
        // do ponto de giro até o centro
        val vx = (0.5f - ax) * w * a
        val vy = (0.5f - ay) * h
        out[0] = (vx * c - vy * s - vx) / a
        out[1] = vx * s + vy * c - vy
    }

    /** Recalcula [ShapeLayer.link] de todas as camadas. [aspect] = largura / altura da composição. */
    fun update(layers: List<ShapeLayer>, aspect: Float) = solveParents(layers, aspect)

    /** Soma ao [ShapeLayer.link] o desvio do ponto de giro livre (o pai já inclui o dele quando o filho é calculado). */
    private fun addAnchor(l: ShapeLayer, aspect: Float) {
        if (!l.anchorMoved) return
        val shift = FloatArray(2)
        anchorShift(l.anchorX, l.anchorY, l.w * l.link[2], l.h * l.link[3], l.rotation + l.link[4], aspect, shift)
        l.link[0] += shift[0]
        l.link[1] += shift[1]
    }

    private fun solveParents(layers: List<ShapeLayer>, aspect: Float) {
        var any = false
        for (l in layers) {
            if (l.parentId != null) any = true else l.resetLink()
        }
        if (!any) {
            for (l in layers) addAnchor(l, aspect)
            return
        }
        val byId = HashMap<String, ShapeLayer>()
        for (l in layers) byId[l.id] = l
        val done = HashSet<String>()
        val busy = HashSet<String>()
        val a = if (aspect > 0.01f) aspect else 1f

        fun solve(l: ShapeLayer, depth: Int) {
            if (l.id in done) return
            val p = l.parentId?.let { byId[it] }
            if (p == null || p === l || depth > MAX_DEPTH || l.id in busy) {
                l.resetLink()
                addAnchor(l, a)
                done.add(l.id)
                return
            }
            busy.add(l.id)
            solve(p, depth + 1)
            busy.remove(l.id)
            val p1 = effectivePose(p, layers)
            val p0 = l.linkRef
            val sx = if (p0[2] > 1e-5f) p1[2] / p0[2] else 1f
            val sy = if (p0[3] > 1e-5f) p1[3] / p0[3] else 1f
            val rot = p1[4] - p0[4]
            val cx = l.x + l.w / 2f
            val cy = l.y + l.h / 2f
            // espaço com a proporção da tela (para girar sem entortar)
            var vx = (cx - p0[0]) * a * sx
            var vy = (cy - p0[1]) * sy
            val r = Math.toRadians(rot.toDouble())
            val c = cos(r).toFloat()
            val s = sin(r).toFloat()
            val rx = vx * c - vy * s
            val ry = vx * s + vy * c
            vx = rx
            vy = ry
            // o pai está curvado (Pivot Tail): o filho acompanha a curva, indo junto com o trecho que dobra
            var extraRot = 0f
            val gNow = bendGeo(p, p1, p.bend, a)
            val gRef = bendGeo(p, p1, p0[5], a)
            if (gNow != null || gRef != null) {
                val rp = Math.toRadians(p1[4].toDouble())
                val cp = cos(rp).toFloat()
                val sp = sin(rp).toFloat()
                // vetor no quadro do pai (sem a rotação dele)
                val lx = vx * cp + vy * sp
                val ly = -vx * sp + vy * cp
                val d = FloatArray(3)
                bendDelta(lx, ly, gNow, gRef, d)
                vx += d[0] * cp - d[1] * sp
                vy += d[0] * sp + d[1] * cp
                extraRot = d[2]
            }
            val nx = p1[0] + vx / a
            val ny = p1[1] + vy
            val k = l.link
            k[0] = nx - cx
            k[1] = ny - cy
            k[2] = sx
            k[3] = sy
            k[4] = rot + extraRot
            addAnchor(l, a)
            done.add(l.id)
        }
        for (l in layers) solve(l, 0)
    }

    /** Curva do pai no espaço "unidade = altura da composição": curvatura k (rad/unid.), início (sx, sy) e eixo (dx, dy). */
    private class BendGeo(val k: Float, val sx: Float, val sy: Float, val dx: Float, val dy: Float)

    private fun bendGeo(p: ShapeLayer, pose: FloatArray, bendDeg: Float, a: Float): BendGeo? {
        if (abs(bendDeg) <= 0.01f) return null
        val bw = max(pose[2] * a, 1e-5f)
        val bh = max(pose[3], 1e-5f)
        val sx = (p.pivotX - 0.5f) * bw
        val sy = (p.pivotY - 0.5f) * bh
        val ex = (bendEndX(p.pivotX, p.pivot2X, bw, bh) - 0.5f) * bw
        val ey = (bendEndY(p.pivotY, p.pivot2Y, bw, bh) - 0.5f) * bh
        val ddx = ex - sx
        val ddy = ey - sy
        val len = hypot(ddx, ddy)
        val minLen = max(bw, bh) * 0.05f
        val ang = if (len < 1e-4f) (if (bw >= bh) 0f else (-Math.PI / 2).toFloat()) else atan2(ddy, ddx)
        val k = Math.toRadians(bendDeg.toDouble()).toFloat() / max(len, minLen)
        return BendGeo(k, sx, sy, cos(ang), sin(ang))
    }

    /**
     * Quanto um ponto do quadro do pai ([lx], [ly], relativo ao centro dele) se desloca quando a curva vai de [ref]
     * (a do momento da ligação) para [now] (a de agora), e quanto a direção local gira (graus). Sai em [out]: dx, dy, giro.
     */
    private fun bendDelta(lx: Float, ly: Float, now: BendGeo?, ref: BendGeo?, out: FloatArray) {
        var ux = lx
        var uy = ly
        var thRef = 0f
        // 1) desfaz a curva que já existia ao ligar (volta ao pai reto)
        if (ref != null) {
            val ddx = lx - ref.sx
            val ddy = ly - ref.sy
            val nxr = -ref.dy
            val nyr = ref.dx
            val aa = ddx * ref.dx + ddy * ref.dy
            val bb = ddx * nxr + ddy * nyr
            val rr = 1f / ref.k
            val sg = sign(rr)
            val q = rr - bb
            val th = atan2(aa * sg, q * sg)
            val u = th / ref.k
            if (u > 0f) {
                val v = rr - sg * hypot(aa, q)
                ux = ref.sx + ref.dx * u + nxr * v
                uy = ref.sy + ref.dy * u + nyr * v
                thRef = th
            }
        }
        // 2) aplica a curva de agora
        var nx = ux
        var ny = uy
        var thNow = 0f
        if (now != null) {
            val ddx = ux - now.sx
            val ddy = uy - now.sy
            val nxn = -now.dy
            val nyn = now.dx
            val u = ddx * now.dx + ddy * now.dy
            val v = ddx * nxn + ddy * nyn
            if (u > 0f) {
                val rr = 1f / now.k
                val th = u * now.k
                val al = (rr - v) * sin(th)
                val pe = rr - (rr - v) * cos(th)
                nx = now.sx + now.dx * al + nxn * pe
                ny = now.sy + now.dy * al + nyn * pe
                thNow = th
            }
        }
        out[0] = nx - lx
        out[1] = ny - ly
        out[2] = Math.toDegrees((thNow - thRef).toDouble()).toFloat()
    }

    /** Liga [child] a [parent]: guarda a pose atual do pai como referência (nada se mexe agora). */
    fun attach(child: ShapeLayer, parent: ShapeLayer, layers: List<ShapeLayer>) {
        child.parentId = parent.id
        effectivePose(parent, layers).copyInto(child.linkRef)
        child.linkRef[5] = parent.bend
        child.resetLink()
    }

    fun detach(child: ShapeLayer) {
        child.parentId = null
        child.resetLink()
    }

    /** [candidate] é o próprio [l] ou depende dele (não pode virar pai dele: daria um laço). */
    fun dependsOn(candidate: ShapeLayer, l: ShapeLayer, layers: List<ShapeLayer>): Boolean {
        var cur: ShapeLayer? = candidate
        var n = 0
        while (cur != null && n++ < 64) {
            if (cur.id == l.id) return true
            val pid = cur.parentId ?: return false
            cur = layers.firstOrNull { it.id == pid }
        }
        return false
    }

    /** Camadas que podem ser pai de [l]. */
    fun candidates(l: ShapeLayer, layers: List<ShapeLayer>): List<ShapeLayer> =
        layers.filter { it.id != l.id && it.kind != LayerKind.AUDIO && !dependsOn(it, l, layers) }

    /** Ao apagar camadas: quem seguia alguma delas fica solto (na pose em que está agora). */
    fun orphan(layers: List<ShapeLayer>, removedIds: Set<String>) {
        for (l in layers) {
            val pid = l.parentId ?: continue
            if (pid in removedIds) detach(l)
        }
    }
}
