package com.edition.mynative.movemotion

import android.graphics.Bitmap

/**
 * Suaviza a borda de uma área desenhada (desfoque de caixa no canal alfa). Roda uma vez por imagem e fica no cache
 * da GPU. Como o resultado é só uma textura lida com filtro linear (por coordenada 0..1), quando o desfoque é
 * grande o cálculo é feito numa versão MENOR da área (lado maior até [MAX_SIDE]): o visual é o mesmo, com ~4x
 * menos pixels, memória e tempo (importante em aparelho fraco, onde isto trava o quadro em que a área aparece).
 */
object WarpMaskBlur {

    /** Lado maior (px) usado no cálculo quando o desfoque é grande. */
    private const val MAX_SIDE = 512

    /** Só reduz se o raio do desfoque (no tamanho original) for de pelo menos isto, em px: abaixo, a borda é fina. */
    private const val MIN_RADIUS_TO_SHRINK = 8

    fun soften(src: Bitmap, soft: Float): Bitmap {
        val big = maxOf(src.width, src.height)
        val rFull = (soft.coerceIn(0f, 1f) * 0.06f * big).toInt()
        val shrink = big > MAX_SIDE && rFull >= MIN_RADIUS_TO_SHRINK
        val base = if (shrink) {
            val k = MAX_SIDE.toFloat() / big
            Bitmap.createScaledBitmap(
                src, (src.width * k).toInt().coerceAtLeast(1), (src.height * k).toInt().coerceAtLeast(1), true
            )
        } else src
        try {
            return blurAlpha(base, soft)
        } finally {
            if (base !== src) base.recycle()
        }
    }

    private fun blurAlpha(src: Bitmap, soft: Float): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val a = FloatArray(w * h) { ((px[it] ushr 24) and 255) / 255f }
        val r = (soft.coerceIn(0f, 1f) * 0.06f * maxOf(w, h)).toInt().coerceIn(1, 40)
        val tmp = FloatArray(w * h)
        val col = FloatArray(w) // somas das colunas do desfoque vertical
        repeat(2) {
            blurH(a, tmp, w, h, r)
            blurV(tmp, a, w, h, r, col)
        }
        // reaproveita o vetor de pixels: o resultado é o mesmo alfa pré-multiplicado nos 4 canais
        for (i in px.indices) {
            val v = (a[i].coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            px[i] = (v shl 24) or (v shl 16) or (v shl 8) or v
        }
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        b.setPixels(px, 0, w, 0, 0, w, h)
        return b
    }

    private fun blurH(s: FloatArray, d: FloatArray, w: Int, h: Int, r: Int) {
        val inv = 1f / (2 * r + 1)
        for (y in 0 until h) {
            val o = y * w
            var sum = 0f
            for (k in -r..r) sum += s[o + k.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                d[o + x] = sum * inv
                sum += s[o + (x + r + 1).coerceAtMost(w - 1)] - s[o + (x - r).coerceAtLeast(0)]
            }
        }
    }

    /**
     * Vertical, andando LINHA por linha (a memória é lida em sequência) com uma soma por coluna: o jeito antigo
     * andava coluna por coluna, pulando [w] floats a cada leitura (muito mais lento no cache de aparelho fraco).
     * As contas são as mesmas, na mesma ordem: o resultado é idêntico.
     */
    private fun blurV(s: FloatArray, d: FloatArray, w: Int, h: Int, r: Int, col: FloatArray) {
        val inv = 1f / (2 * r + 1)
        java.util.Arrays.fill(col, 0f)
        for (k in -r..r) {
            val o = k.coerceIn(0, h - 1) * w
            for (x in 0 until w) col[x] += s[o + x]
        }
        for (y in 0 until h) {
            val o = y * w
            for (x in 0 until w) d[o + x] = col[x] * inv
            val add = (y + r + 1).coerceAtMost(h - 1) * w
            val sub = (y - r).coerceAtLeast(0) * w
            for (x in 0 until w) col[x] += s[add + x] - s[sub + x]
        }
    }
}
