package com.edition.mynative.movemotion

import android.graphics.Bitmap

/** Suaviza a borda de uma área desenhada (desfoque de caixa no canal alfa). Roda uma vez por imagem e fica no cache da GPU. */
object WarpMaskBlur {
    fun soften(src: Bitmap, soft: Float): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        var a = FloatArray(w * h) { ((px[it] ushr 24) and 255) / 255f }
        val r = (soft.coerceIn(0f, 1f) * 0.06f * maxOf(w, h)).toInt().coerceIn(1, 40)
        var tmp = FloatArray(w * h)
        repeat(2) {
            blurH(a, tmp, w, h, r)
            blurV(tmp, a, w, h, r)
        }
        val out = IntArray(w * h)
        for (i in out.indices) {
            val v = (a[i].coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            out[i] = (v shl 24) or (v shl 16) or (v shl 8) or v // pré-multiplicado
        }
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        b.setPixels(out, 0, w, 0, 0, w, h)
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

    private fun blurV(s: FloatArray, d: FloatArray, w: Int, h: Int, r: Int) {
        val inv = 1f / (2 * r + 1)
        for (x in 0 until w) {
            var sum = 0f
            for (k in -r..r) sum += s[k.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                d[y * w + x] = sum * inv
                sum += s[(y + r + 1).coerceAtMost(h - 1) * w + x] - s[(y - r).coerceAtLeast(0) * w + x]
            }
        }
    }
}
