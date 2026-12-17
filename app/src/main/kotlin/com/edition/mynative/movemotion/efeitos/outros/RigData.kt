package com.edition.mynative.movemotion

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Rig de boneco (Rig humano / Rig stickman). A imagem do objeto é dividida em PARTES (cabeça, tronco, braço...):
 * [labels] é um mapa [w]x[h] com o número da parte de cada ponto (0 = não é de nenhuma parte, fica parado).
 * [joints] guarda a posição da junta de cada parte (x, y em fração do objeto) na pose de descanso.
 * Depois de pronto nunca muda (o editor cria outro), então pode ser compartilhado entre cópias.
 */
class RigData(val template: Int, val w: Int, val h: Int, val labels: ByteArray, val joints: FloatArray) {

    /** Pivot Tail por parte: 5 números por parte [ligado(0/1), início x, início y, fim x, fim y] (uv). Ligado: o "girar" da parte vira o ângulo da curva. */
    var bend: FloatArray = FloatArray(0)

    fun bendOn(k: Int) = k >= 1 && k * 5 < bend.size && bend[k * 5] > 0.5f

    /** "Grudar" (0..1): quanto a emenda das juntas estica como slime em vez de abrir um vão. */
    var soft: Float = 0.35f

    private var boxCache: FloatArray? = null

    /** Caixa (uv) de cada parte: minX, minY, maxX, maxY; vazia = minX > maxX. Calculada uma vez (as partes só mudam no editor, que cria outro RigData). */
    fun partBoxes(): FloatArray {
        boxCache?.let { return it }
        val n = RigTemplates.parts(template).size
        val b = FloatArray(n * 4)
        for (k in 0 until n) { b[k * 4] = 2f; b[k * 4 + 1] = 2f; b[k * 4 + 2] = -1f; b[k * 4 + 3] = -1f }
        for (y in 0 until h) {
            val row = y * w
            val fy = (y + 0.5f) / h
            for (x in 0 until w) {
                val id = labels[row + x].toInt() and 255
                if (id < 1 || id > n) continue
                val k = id - 1
                val fx = (x + 0.5f) / w
                if (fx < b[k * 4]) b[k * 4] = fx
                if (fy < b[k * 4 + 1]) b[k * 4 + 1] = fy
                if (fx > b[k * 4 + 2]) b[k * 4 + 2] = fx
                if (fy > b[k * 4 + 3]) b[k * 4 + 3] = fy
            }
        }
        boxCache = b
        return b
    }

    fun ensureBend() {
        val n = RigTemplates.parts(template).size * 5
        if (bend.size < n) bend = bend.copyOf(n)
    }

    fun copy() = RigData(template, w, h, labels.copyOf(), joints.copyOf()).also { it.bend = bend.copyOf(); it.soft = soft }

    fun hasParts(): Boolean {
        for (b in labels) if (b.toInt() != 0) return true
        return false
    }

    fun partPixels(k: Int): Int {
        var n = 0
        val id = (k + 1).toByte()
        for (b in labels) if (b == id) n++
        return n
    }

    fun labelsBase64(): String {
        val d = Deflater(6)
        d.setInput(labels)
        d.finish()
        val bos = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (!d.finished()) bos.write(buf, 0, d.deflate(buf))
        d.end()
        return android.util.Base64.encodeToString(bos.toByteArray(), android.util.Base64.NO_WRAP)
    }

    fun writeTo(f: File) {
        DataOutputStream(f.outputStream().buffered()).use {
            it.writeInt(template)
            it.writeInt(w)
            it.writeInt(h)
            it.writeInt(joints.size)
            for (j in joints) it.writeFloat(j)
            it.write(labels)
        }
    }

    companion object {
        fun readFrom(f: File): RigData? = try {
            DataInputStream(f.inputStream().buffered()).use {
                val t = it.readInt()
                val w = it.readInt()
                val h = it.readInt()
                val n = it.readInt()
                if (w <= 0 || h <= 0 || w > 4096 || h > 4096 || n < 0 || n > 128) return null
                val j = FloatArray(n) { _ -> it.readFloat() }
                val lab = ByteArray(w * h)
                it.readFully(lab)
                RigData(t, w, h, lab, j)
            }
        } catch (e: Exception) {
            null
        }

        fun fromBase64(template: Int, w: Int, h: Int, labelsB64: String, joints: FloatArray): RigData? {
            return try {
                val raw = android.util.Base64.decode(labelsB64, android.util.Base64.NO_WRAP)
                val inf = Inflater()
                inf.setInput(raw)
                val out = ByteArray(w * h)
                var off = 0
                while (off < out.size && !inf.finished()) {
                    val n = inf.inflate(out, off, out.size - off)
                    if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
                    off += n
                }
                inf.end()
                if (off != out.size) null else RigData(template, w, h, out, joints)
            } catch (e: Exception) {
                null
            }
        }
    }
}

/** Uma parte do boneco no molde. Posições em fração da caixa do boneco (0..1, topo da cabeça = 0, pés = 1). */
class RigPartDef(
    val name: String,
    /** Índice da parte-mãe (-1 = a raiz). Sempre menor que o índice da própria parte. */
    val parent: Int,
    val jx: Float,
    val jy: Float,
    /** Ordem de desenho: menor = mais atrás. */
    val z: Int,
    /** Peso na divisão automática: maior pega mais área ao redor do osso (tronco, cabeça). */
    val weight: Float,
    /** Parte-filha cuja junta marca a ponta do osso (-1 = ponta solta, ver [leafLen]). */
    val endChild: Int,
    /** Ponta solta: continua a direção mãe -> junta por este tanto (>0), ou desce reto este tanto (<0). */
    val leafLen: Float
)

/** Moldes de boneco. O 0 é o humano (estilo Roblox R15, 15 partes); o 1 é o stickman (10 partes). */
object RigTemplates {

    val HUMAN: List<RigPartDef> = listOf(
        RigPartDef("Quadril", -1, 0.50f, 0.50f, 4, 1.5f, 1, 0f),
        RigPartDef("Tronco", 0, 0.50f, 0.42f, 5, 1.6f, 2, 0f),
        RigPartDef("Cabeça", 1, 0.50f, 0.17f, 6, 1.5f, -1, 0.8f),
        RigPartDef("Braço (esq.)", 1, 0.36f, 0.22f, 8, 1f, 4, 0f),
        RigPartDef("Antebraço (esq.)", 3, 0.28f, 0.37f, 8, 1f, 5, 0f),
        RigPartDef("Mão (esq.)", 4, 0.22f, 0.50f, 8, 1f, -1, 0.7f),
        RigPartDef("Braço (dir.)", 1, 0.64f, 0.22f, 7, 1f, 7, 0f),
        RigPartDef("Antebraço (dir.)", 6, 0.72f, 0.37f, 7, 1f, 8, 0f),
        RigPartDef("Mão (dir.)", 7, 0.78f, 0.50f, 7, 1f, -1, 0.7f),
        RigPartDef("Coxa (esq.)", 0, 0.44f, 0.52f, 2, 1.1f, 10, 0f),
        RigPartDef("Canela (esq.)", 9, 0.43f, 0.73f, 2, 1f, 11, 0f),
        RigPartDef("Pé (esq.)", 10, 0.43f, 0.93f, 2, 1f, -1, -0.06f),
        RigPartDef("Coxa (dir.)", 0, 0.56f, 0.52f, 1, 1.1f, 13, 0f),
        RigPartDef("Canela (dir.)", 12, 0.57f, 0.73f, 1, 1f, 14, 0f),
        RigPartDef("Pé (dir.)", 13, 0.57f, 0.93f, 1, 1f, -1, -0.06f)
    )

    val STICK: List<RigPartDef> = listOf(
        RigPartDef("Corpo", -1, 0.50f, 0.50f, 4, 1.3f, 1, 0f),
        RigPartDef("Cabeça", 0, 0.50f, 0.24f, 6, 1.5f, -1, 0.8f),
        RigPartDef("Braço (esq.)", 0, 0.50f, 0.28f, 8, 1f, 3, 0f),
        RigPartDef("Antebraço (esq.)", 2, 0.33f, 0.42f, 8, 1f, -1, 1f),
        RigPartDef("Braço (dir.)", 0, 0.50f, 0.28f, 7, 1f, 5, 0f),
        RigPartDef("Antebraço (dir.)", 4, 0.67f, 0.42f, 7, 1f, -1, 1f),
        RigPartDef("Coxa (esq.)", 0, 0.48f, 0.50f, 2, 1f, 7, 0f),
        RigPartDef("Canela (esq.)", 6, 0.40f, 0.74f, 2, 1f, -1, 1f),
        RigPartDef("Coxa (dir.)", 0, 0.52f, 0.50f, 1, 1f, 9, 0f),
        RigPartDef("Canela (dir.)", 8, 0.60f, 0.74f, 1, 1f, -1, 1f)
    )

    fun parts(template: Int): List<RigPartDef> = if (template == 1) STICK else HUMAN

    /** Posição do parâmetro "ângulo" da parte [k] (k >= 1) na lista de propriedades do efeito. */
    fun angleParam(k: Int) = partParam(k, 0)

    /** Propriedade [j] da parte [k]: 0 = girar (°), 1 = mover X (%), 2 = mover Y (%), 3 = escala (%). */
    fun partParam(k: Int, j: Int) = 4 + (k - 1) * 4 + j

    fun paramCount(template: Int) = 4 + 4 * (parts(template).size - 1)

    /** Pose neutra: tudo zerado, escalas em 100. */
    fun restPose(template: Int): FloatArray {
        val a = FloatArray(paramCount(template))
        a[3] = 100f
        for (k in 1 until parts(template).size) a[partParam(k, 3)] = 100f
        return a
    }

    const val P_MOVE_X = 0
    const val P_MOVE_Y = 1
    const val P_ROT = 2
    const val P_SCALE = 3 // atenção: "Tamanho" fica depois de "Girar tudo"; os ângulos começam em 4 (ver angleParam)

    /** Junta de cada parte em fração da caixa [bx0..bx1] x [by0..by1] do boneco dentro do objeto (frações 0..1 do objeto). */
    fun defaultJoints(template: Int, bx0: Float, by0: Float, bx1: Float, by1: Float): FloatArray {
        val p = parts(template)
        val out = FloatArray(p.size * 2)
        for (i in p.indices) {
            out[i * 2] = bx0 + (bx1 - bx0) * p[i].jx
            out[i * 2 + 1] = by0 + (by1 - by0) * p[i].jy
        }
        return out
    }
}

/** Matemática do rig: cada parte gira em volta da própria junta, carregando as partes-filhas (cinemática direta). */
object RigMath {

    // Transformação afim em 6 números [a, b, c, d, tx, ty]: x' = a*x + b*y + tx ; y' = c*x + d*y + ty (espaço uv da camada)

    fun identity() = floatArrayOf(1f, 0f, 0f, 1f, 0f, 0f)

    /** out = A ∘ B (aplica B primeiro). */
    fun mul(A: FloatArray, B: FloatArray, out: FloatArray) {
        val a = A[0] * B[0] + A[1] * B[2]
        val b = A[0] * B[1] + A[1] * B[3]
        val tx = A[0] * B[4] + A[1] * B[5] + A[4]
        val c = A[2] * B[0] + A[3] * B[2]
        val d = A[2] * B[1] + A[3] * B[3]
        val ty = A[2] * B[4] + A[3] * B[5] + A[5]
        out[0] = a; out[1] = b; out[2] = c; out[3] = d; out[4] = tx; out[5] = ty
    }

    /** Giro de [theta] rad em volta do ponto (jx, jy), com a proporção [ar] (largura/altura em px) respeitada. */
    fun rotAbout(jx: Float, jy: Float, theta: Float, ar: Float, out: FloatArray) {
        val cs = cos(theta)
        val sn = sin(theta)
        val a = cs
        val b = -sn / ar
        val c = sn * ar
        val d = cs
        out[0] = a; out[1] = b; out[2] = c; out[3] = d
        out[4] = jx - (a * jx + b * jy)
        out[5] = jy - (c * jx + d * jy)
    }

    fun invert(A: FloatArray, out: FloatArray) {
        val det = A[0] * A[3] - A[1] * A[2]
        val id = if (kotlin.math.abs(det) < 1e-9f) 1f else 1f / det
        val ia = A[3] * id
        val ib = -A[1] * id
        val ic = -A[2] * id
        val idd = A[0] * id
        out[0] = ia; out[1] = ib; out[2] = ic; out[3] = idd
        out[4] = -(ia * A[4] + ib * A[5])
        out[5] = -(ic * A[4] + idd * A[5])
    }

    /**
     * Transformação de cada parte na pose [pv] (valores das propriedades do efeito). [out] recebe 6 números por parte
     * (na ordem do molde). [ar] = largura/altura do objeto em px.
     */
    fun poseMatrices(rig: RigData, pv: FloatArray, ar: Float, out: FloatArray) {
        val parts = RigTemplates.parts(rig.template)
        val g = Array(parts.size) { identity() }
        val tmp = FloatArray(6)
        val rot = FloatArray(6)
        val j = rig.joints
        // figura inteira: tamanho e giro em volta da junta-raiz, depois mover (em % do objeto)
        val s = if (pv.size > 3) (pv[3] / 100f).coerceIn(0.01f, 20f) else 1f
        val th = Math.toRadians((if (pv.size > 2) pv[2] else 0f).toDouble()).toFloat()
        val j0x = j[0]
        val j0y = j[1]
        val sc = floatArrayOf(s, 0f, 0f, s, j0x - s * j0x, j0y - s * j0y)
        rotAbout(j0x, j0y, th, ar, rot)
        mul(rot, sc, tmp)
        tmp[4] += (if (pv.isNotEmpty()) pv[0] else 0f) / 100f
        tmp[5] += (if (pv.size > 1) pv[1] else 0f) / 100f
        System.arraycopy(tmp, 0, g[0], 0, 6)
        for (k in 1 until parts.size) {
            val pi = RigTemplates.partParam(k, 0)
            val ok = pi + 3 < pv.size
            val ang = if (ok && !rig.bendOn(k)) pv[pi] else 0f
            val ddx = if (ok) pv[pi + 1] / 100f else 0f
            val ddy = if (ok) pv[pi + 2] / 100f else 0f
            val ps = if (ok) (pv[pi + 3] / 100f).coerceIn(0.01f, 20f) else 1f
            val jx = j[k * 2]
            val jy = j[k * 2 + 1]
            rotAbout(jx, jy, Math.toRadians(ang.toDouble()).toFloat(), ar, rot)
            val ssc = floatArrayOf(ps, 0f, 0f, ps, jx - ps * jx, jy - ps * jy)
            mul(rot, ssc, tmp)
            tmp[4] += ddx
            tmp[5] += ddy
            mul(g[parts[k].parent], tmp, g[k])
        }
        for (k in parts.indices) System.arraycopy(g[k], 0, out, k * 6, 6)
    }

    /** Ponta do osso da parte [k] (uv), na pose de descanso. */
    fun endOf(rig: RigData, k: Int, outXY: FloatArray) {
        val parts = RigTemplates.parts(rig.template)
        val p = parts[k]
        val jx = rig.joints[k * 2]
        val jy = rig.joints[k * 2 + 1]
        if (p.endChild >= 0) {
            outXY[0] = rig.joints[p.endChild * 2]
            outXY[1] = rig.joints[p.endChild * 2 + 1]
        } else if (p.leafLen < 0f) {
            outXY[0] = jx
            outXY[1] = jy - p.leafLen
        } else {
            val px = rig.joints[p.parent * 2]
            val py = rig.joints[p.parent * 2 + 1]
            outXY[0] = jx + (jx - px) * p.leafLen
            outXY[1] = jy + (jy - py) * p.leafLen
        }
    }

    /**
     * Divide o objeto em partes sozinho: cada ponto visível (alfa > 0) vai para a parte cujo osso (junta -> ponta) está
     * mais perto, com peso. [alpha] é o alfa 0..255 do objeto na grade [w]x[h]; [ar] a proporção do objeto.
     */
    fun autoLabels(template: Int, joints: FloatArray, alpha: ByteArray, w: Int, h: Int, ar: Float): ByteArray {
        val parts = RigTemplates.parts(template)
        val n = parts.size
        val rig = RigData(template, w, h, ByteArray(0), joints)
        val ax = FloatArray(n)
        val ay = FloatArray(n)
        val bx = FloatArray(n)
        val by = FloatArray(n)
        val e = FloatArray(2)
        for (k in 0 until n) {
            endOf(rig, k, e)
            ax[k] = joints[k * 2] * ar
            ay[k] = joints[k * 2 + 1]
            bx[k] = e[0] * ar
            by[k] = e[1]
        }
        val out = ByteArray(w * h)
        for (y in 0 until h) {
            val py = (y + 0.5f) / h
            for (x in 0 until w) {
                if ((alpha[y * w + x].toInt() and 255) < 6) continue
                val px = (x + 0.5f) / w * ar
                var best = Float.MAX_VALUE
                var bk = 0
                for (k in 0 until n) {
                    val vx = bx[k] - ax[k]
                    val vy = by[k] - ay[k]
                    val len2 = vx * vx + vy * vy
                    var t = if (len2 < 1e-9f) 0f else ((px - ax[k]) * vx + (py - ay[k]) * vy) / len2
                    t = t.coerceIn(0f, 1f)
                    val dx = px - (ax[k] + vx * t)
                    val dy = py - (ay[k] + vy * t)
                    val dd = (dx * dx + dy * dy) / (parts[k].weight * parts[k].weight)
                    if (dd < best) {
                        best = dd
                        bk = k
                    }
                }
                out[y * w + x] = (bk + 1).toByte()
            }
        }
        return out
    }

    /** Estende cada parte um pouco sobre as bordas semi-transparentes vizinhas (para não sobrar contorno parado). */
    fun dilateLabels(labels: ByteArray, alpha: ByteArray, w: Int, h: Int, passes: Int) {
        var src = labels.copyOf()
        for (p in 0 until passes) {
            val dst = src.copyOf()
            for (y in 0 until h) for (x in 0 until w) {
                val i = y * w + x
                val al = alpha[i].toInt() and 255
                // só borda macia (semi-transparente): pontos opacos sem parte nunca são engolidos, a área pintada não cresce
                if (src[i].toInt() != 0 || al < 3 || al > 235) continue
                var l = 0
                if (x > 0 && src[i - 1].toInt() != 0) l = src[i - 1].toInt()
                else if (x < w - 1 && src[i + 1].toInt() != 0) l = src[i + 1].toInt()
                else if (y > 0 && src[i - w].toInt() != 0) l = src[i - w].toInt()
                else if (y < h - 1 && src[i + w].toInt() != 0) l = src[i + w].toInt()
                if (l != 0) dst[i] = l.toByte()
            }
            src = dst
        }
        System.arraycopy(src, 0, labels, 0, labels.size)
    }

    /** Caixa (frações do objeto) dos pontos visíveis; se não houver nenhum, o objeto todo. */
    fun alphaBox(alpha: ByteArray, w: Int, h: Int): FloatArray {
        var x0 = w
        var y0 = h
        var x1 = -1
        var y1 = -1
        for (y in 0 until h) for (x in 0 until w) {
            if ((alpha[y * w + x].toInt() and 255) > 30) {
                x0 = min(x0, x)
                y0 = min(y0, y)
                x1 = max(x1, x)
                y1 = max(y1, y)
            }
        }
        if (x1 < 0) return floatArrayOf(0f, 0f, 1f, 1f)
        return floatArrayOf(x0.toFloat() / w, y0.toFloat() / h, (x1 + 1f) / w, (y1 + 1f) / h)
    }
}
