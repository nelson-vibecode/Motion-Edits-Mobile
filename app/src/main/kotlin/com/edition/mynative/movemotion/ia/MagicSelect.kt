package com.edition.mynative.movemotion

import android.graphics.Bitmap
import kotlin.math.cbrt
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Seleção por pontos de controle (como no Ibis Paint), mas mais esperta:
 *  - cada ponto "+" seleciona a área CONTÍNUA de cor parecida (não pega pedaços soltos da mesma cor);
 *  - segue degradês e sombras: pula de um pixel para o vizinho se a diferença for pequena;
 *  - sombra da mesma superfície (mesmo matiz, mais escura) entra junto, sem passar de linhas escuras;
 *  - buracos pequenos (nariz, boca, brilhos) são preenchidos;
 *  - cada ponto "−" disputa a área com os pontos "+": o pixel fica com quem chegar primeiro, e linhas e bordas atrapalham o caminho (assim rosto e pescoço se separam pela linha do queixo);
 *  - "limite" (0 a 1) regula o quanto de variação de cor ainda conta como a mesma área.
 * Tudo roda em até ~800 px (rápido no celular) e a máscara final sai no tamanho da imagem.
 */
class MagicSelect(private val src: Bitmap) {

    private val imgW = src.width
    private val imgH = src.height
    private val w: Int
    private val h: Int
    private val lab: FloatArray // L, a, b por pixel (tamanho de trabalho)

    init {
        val s = min(1f, 800f / max(imgW, imgH))
        w = max(1, (imgW * s).roundToInt())
        h = max(1, (imgH * s).roundToInt())
        val small = if (w == imgW && h == imgH) src else Bitmap.createScaledBitmap(src, w, h, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== src) small.recycle()
        lab = FloatArray(w * h * 3)
        val t = FloatArray(3)
        for (i in px.indices) {
            val c = px[i]
            val a = (c ushr 24) / 255f
            // transparente vira branco (assim o fundo vazio nunca entra como "objeto")
            val r = ((c shr 16) and 255) * a + 255f * (1f - a)
            val g = ((c shr 8) and 255) * a + 255f * (1f - a)
            val b = (c and 255) * a + 255f * (1f - a)
            toLab(r, g, b, t)
            lab[i * 3] = t[0]
            lab[i * 3 + 1] = t[1]
            lab[i * 3 + 2] = t[2]
        }
    }

    private fun toLab(r8: Float, g8: Float, b8: Float, out: FloatArray) {
        fun lin(v: Float): Float {
            val x = v / 255f
            return if (x <= 0.04045f) x / 12.92f else ((x + 0.055f) / 1.055f).pow(2.4f)
        }
        val r = lin(r8)
        val g = lin(g8)
        val b = lin(b8)
        val x = (0.4124f * r + 0.3576f * g + 0.1805f * b) / 0.95047f
        val y = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val z = (0.0193f * r + 0.1192f * g + 0.9505f * b) / 1.08883f
        fun f(t: Float): Float = if (t > 0.008856f) cbrt(t) else 7.787f * t + 16f / 116f
        val fx = f(x)
        val fy = f(y)
        val fz = f(z)
        out[0] = 116f * fy - 16f
        out[1] = 500f * (fx - fy)
        out[2] = 200f * (fy - fz)
    }

    /**
     * [pts]: (x, y, rótulo) em px da imagem (rótulo 1 = incluir, 0 = excluir). [limit] de 0 a 1.
     * Devolve uma máscara do tamanho da imagem (só o alfa importa) ou null se não há ponto de inclusão.
     */
    fun select(pts: List<FloatArray>, limit: Float): Bitmap? {
        val sx = w.toFloat() / imgW
        val sy = h.toFloat() / imgH
        val pos = pts.filter { it[2] > 0.5f }.map { intArrayOf((it[0] * sx).toInt().coerceIn(0, w - 1), (it[1] * sy).toInt().coerceIn(0, h - 1)) }
        val neg = pts.filter { it[2] <= 0.5f }.map { intArrayOf((it[0] * sx).toInt().coerceIn(0, w - 1), (it[1] * sy).toInt().coerceIn(0, h - 1)) }
        if (pos.isEmpty()) return null
        val t = limit.coerceIn(0f, 1f)
        val n = w * h
        val sel = BooleanArray(n)
        for (p in pos) {
            val r = region(p[0], p[1], t)
            growShadow(r, t)
            for (i in 0 until n) if (r[i]) sel[i] = true
        }
        fillHoles(sel, neg)
        if (neg.isNotEmpty()) compete(sel, pos, neg)
        return toMask(sel)
    }

    /** Disputa entre pontos "+" e "−": cada um cresce pela área; atravessar linhas/bordas custa caro. Tira o que for dos "−". */
    private fun compete(sel: BooleanArray, pos: List<IntArray>, neg: List<IntArray>) {
        val n = w * h
        val dist = IntArray(n) { Int.MAX_VALUE }
        val owner = ByteArray(n) // 1 = incluir, 2 = excluir
        val pq = java.util.PriorityQueue<Long>()
        for (p in pos) {
            val i = p[1] * w + p[0]
            dist[i] = 0
            owner[i] = 1
            pq.add(i.toLong())
        }
        for (p in neg) {
            val i = p[1] * w + p[0]
            if (!sel[i] || owner[i].toInt() != 0) continue
            dist[i] = 0
            owner[i] = 2
            pq.add(i.toLong())
        }
        while (pq.isNotEmpty()) {
            val key = pq.poll()!!
            val i = (key and 0xFFFFFFFFL).toInt()
            val d = (key ushr 32).toInt()
            if (d > dist[i]) continue
            val x = i % w
            val y = i / w
            val li = lab[i * 3]
            val ai = lab[i * 3 + 1]
            val bi = lab[i * 3 + 2]
            for (k in 0 until 4) {
                val j = when (k) {
                    0 -> if (x > 0) i - 1 else -1
                    1 -> if (x < w - 1) i + 1 else -1
                    2 -> if (y > 0) i - w else -1
                    else -> if (y < h - 1) i + w else -1
                }
                if (j < 0 || !sel[j]) continue
                val dl = lab[j * 3] - li
                val da = lab[j * 3 + 1] - ai
                val db = lab[j * 3 + 2] - bi
                val nd = d + 16 + (9.6f * sqrt(dl * dl + da * da + db * db)).toInt()
                if (nd < dist[j]) {
                    dist[j] = nd
                    owner[j] = owner[i]
                    pq.add((nd.toLong() shl 32) or j.toLong())
                }
            }
        }
        for (i in 0 until n) if (owner[i].toInt() == 2) sel[i] = false
    }

    /** Área contínua parecida com a cor tocada. */
    private fun region(sx: Int, sy: Int, t: Float): BooleanArray {
        val n = w * h
        val out = BooleanArray(n)
        // cor de referência: mediana de 5x5 em volta do toque
        val l = ArrayList<Float>()
        val a = ArrayList<Float>()
        val b = ArrayList<Float>()
        for (y in max(0, sy - 2)..min(h - 1, sy + 2)) for (x in max(0, sx - 2)..min(w - 1, sx + 2)) {
            val i = (y * w + x) * 3
            l.add(lab[i]); a.add(lab[i + 1]); b.add(lab[i + 2])
        }
        l.sort(); a.sort(); b.sort()
        val cl = l[l.size / 2]
        val ca = a[a.size / 2]
        val cb = b[b.size / 2]
        val tt = 4f + 56f * t          // distância máxima até a cor tocada
        val maxSeed2 = tt * tt
        val maxFar2 = (2.2f * tt) * (2.2f * tt)
        val ss = 0.28f * tt            // salto máximo entre vizinhos (segue degradê e sombra)
        val maxStep2 = ss * ss
        val queue = IntArray(n)
        var head = 0
        var tail = 0
        val s0 = sy * w + sx
        out[s0] = true
        queue[tail++] = s0
        while (head < tail) {
            val i = queue[head++]
            val x = i % w
            val y = i / w
            val li = lab[i * 3]
            val ai = lab[i * 3 + 1]
            val bi = lab[i * 3 + 2]
            for (k in 0 until 4) {
                val j = when (k) {
                    0 -> if (x > 0) i - 1 else -1
                    1 -> if (x < w - 1) i + 1 else -1
                    2 -> if (y > 0) i - w else -1
                    else -> if (y < h - 1) i + w else -1
                }
                if (j < 0 || out[j]) continue
                val lj = lab[j * 3]
                val aj = lab[j * 3 + 1]
                val bj = lab[j * 3 + 2]
                val ds = (lj - cl) * (lj - cl) + (aj - ca) * (aj - ca) + (bj - cb) * (bj - cb)
                var ok = ds <= maxSeed2
                if (!ok && ds <= maxFar2) {
                    val st = (lj - li) * (lj - li) + (aj - ai) * (aj - ai) + (bj - bi) * (bj - bi)
                    ok = st <= maxStep2
                }
                if (ok) {
                    out[j] = true
                    queue[tail++] = j
                }
            }
        }
        return out
    }

    /** Sombra da mesma superfície: mesmo matiz, mais escura (ou igual), perto da área e sem linhas escuras. */
    private fun growShadow(r: BooleanArray, t: Float) {
        val n = w * h
        val ls = ArrayList<Float>()
        val aa = ArrayList<Float>()
        val bb = ArrayList<Float>()
        val step = max(1, n / 3000)
        var i0 = 0
        while (i0 < n) {
            if (r[i0]) {
                val x = i0 % w
                val y = i0 / w
                if (x > 2 && x < w - 3 && y > 2 && y < h - 3 && r[i0 - 2] && r[i0 + 2] && r[i0 - 2 * w] && r[i0 + 2 * w]) {
                    ls.add(lab[i0 * 3]); aa.add(lab[i0 * 3 + 1]); bb.add(lab[i0 * 3 + 2])
                }
            }
            i0 += step
        }
        if (ls.size < 20) return
        ls.sort(); aa.sort(); bb.sort()
        val mL = ls[ls.size / 2]
        val mA = aa[aa.size / 2]
        val mB = bb[bb.size / 2]
        val tol = 4f + 14f * t
        val tol2 = tol * tol
        var cand = BooleanArray(n)
        for (i in 0 until n) {
            val l = lab[i * 3]
            val da = lab[i * 3 + 1] - mA
            val db = lab[i * 3 + 2] - mB
            cand[i] = l > 35f && l <= mL + 3f && da * da + db * db < tol2
        }
        cand = open3(cand)
        val maxD = max(2, (0.05f * max(w, h)).toInt())
        val dist = IntArray(n) { if (r[it]) 0 else -1 }
        val queue = IntArray(n)
        var head = 0
        var tail = 0
        for (i in 0 until n) if (r[i]) queue[tail++] = i
        while (head < tail) {
            val i = queue[head++]
            val d = dist[i]
            if (d >= maxD) continue
            val x = i % w
            val y = i / w
            for (k in 0 until 4) {
                val j = when (k) {
                    0 -> if (x > 0) i - 1 else -1
                    1 -> if (x < w - 1) i + 1 else -1
                    2 -> if (y > 0) i - w else -1
                    else -> if (y < h - 1) i + w else -1
                }
                if (j < 0 || dist[j] >= 0) continue
                if (cand[j]) {
                    dist[j] = d + 1
                    r[j] = true
                    queue[tail++] = j
                } else {
                    dist[j] = maxD + 1
                }
            }
        }
    }

    /** Abertura 3x3 (tira pontes finas, como o antialias de uma linha). */
    private fun open3(a: BooleanArray): BooleanArray {
        val e = BooleanArray(a.size)
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            e[i] = a[i] && a[i - 1] && a[i + 1] && a[i - w] && a[i + w] &&
                a[i - w - 1] && a[i - w + 1] && a[i + w - 1] && a[i + w + 1]
        }
        val o = BooleanArray(a.size)
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            o[i] = e[i] || e[i - 1] || e[i + 1] || e[i - w] || e[i + w] ||
                e[i - w - 1] || e[i - w + 1] || e[i + w - 1] || e[i + w + 1]
        }
        return o
    }

    /** Preenche buracos pequenos que não encostam na borda (nariz, boca, brilho), menos onde há ponto "−". */
    private fun fillHoles(sel: BooleanArray, neg: List<IntArray>) {
        val n = w * h
        var total = 0
        for (i in 0 until n) if (sel[i]) total++
        val maxHole = (0.04f * total).toInt().coerceAtLeast(1)
        val seen = BooleanArray(n)
        val queue = IntArray(n)
        for (s in 0 until n) {
            if (sel[s] || seen[s]) continue
            var head = 0
            var tail = 0
            seen[s] = true
            queue[tail++] = s
            var border = false
            var hasNeg = false
            while (head < tail) {
                val i = queue[head++]
                val x = i % w
                val y = i / w
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1) border = true
                for (p in neg) if (p[0] == x && p[1] == y) hasNeg = true
                for (k in 0 until 4) {
                    val j = when (k) {
                        0 -> if (x > 0) i - 1 else -1
                        1 -> if (x < w - 1) i + 1 else -1
                        2 -> if (y > 0) i - w else -1
                        else -> if (y < h - 1) i + w else -1
                    }
                    if (j < 0 || sel[j] || seen[j]) continue
                    seen[j] = true
                    queue[tail++] = j
                }
            }
            if (!border && !hasNeg && tail <= maxHole) for (q in 0 until tail) sel[queue[q]] = true
        }
    }

    /** Seleção de trabalho -> máscara do tamanho da imagem, com borda suave (1 px a mais para pegar o antialias). */
    private fun toMask(sel: BooleanArray): Bitmap {
        val n = w * h
        val d = BooleanArray(n)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            var v = sel[i]
            if (!v) {
                if (x > 0 && sel[i - 1]) v = true
                else if (x < w - 1 && sel[i + 1]) v = true
                else if (y > 0 && sel[i - w]) v = true
                else if (y < h - 1 && sel[i + w]) v = true
            }
            d[i] = v
        }
        // desfoque de 3x3 para a borda ficar suave ao ampliar
        val f = FloatArray(n)
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0f
            var c = 0
            for (dy in -1..1) for (dx in -1..1) {
                val xx = x + dx
                val yy = y + dy
                if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue
                c++
                if (d[yy * w + xx]) s += 1f
            }
            f[y * w + x] = s / c
        }
        val out = IntArray(imgW * imgH)
        val kx = w.toFloat() / imgW
        val ky = h.toFloat() / imgH
        for (y in 0 until imgH) {
            val gy = ((y + 0.5f) * ky - 0.5f).coerceIn(0f, h - 1f)
            val y0 = gy.toInt()
            val y1 = min(h - 1, y0 + 1)
            val fy = gy - y0
            for (x in 0 until imgW) {
                val gx = ((x + 0.5f) * kx - 0.5f).coerceIn(0f, w - 1f)
                val x0 = gx.toInt()
                val x1 = min(w - 1, x0 + 1)
                val fx = gx - x0
                val a = f[y0 * w + x0] * (1f - fx) + f[y0 * w + x1] * fx
                val b = f[y1 * w + x0] * (1f - fx) + f[y1 * w + x1] * fx
                val v = a * (1f - fy) + b * fy
                val s = ((v - 0.5f) * 3f + 0.5f).coerceIn(0f, 1f)
                out[y * imgW + x] = ((s * 255f).roundToInt() shl 24) or 0x00FFFFFF
            }
        }
        val bmp = Bitmap.createBitmap(imgW, imgH, Bitmap.Config.ARGB_8888)
        bmp.setPixels(out, 0, imgW, 0, 0, imgW, imgH)
        return bmp
    }
}
