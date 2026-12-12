package com.edition.mynative.movemotion.audio

/**
 * Reamostrador estéreo contínuo (interpolação cúbica Catmull-Rom), para levar qualquer taxa
 * de amostragem a [PcmClip.RATE] sem estalos nas emendas entre os blocos do decodificador.
 */
class Resampler(srcRate: Int, dstRate: Int) {

    private val step = srcRate.toDouble() / dstRate
    private var carry = ShortArray(2) // 1 quadro de silêncio antes do primeiro (precisa do i-1)
    private var carryFrames = 1
    private var pos = 1.0

    fun process(inp: ShortArray, inFrames: Int, sink: (ShortArray, Int) -> Unit) {
        if (inFrames <= 0) return
        val total = carryFrames + inFrames
        val w = ShortArray(total * 2)
        System.arraycopy(carry, 0, w, 0, carryFrames * 2)
        System.arraycopy(inp, 0, w, carryFrames * 2, inFrames * 2)

        val outMax = ((total - pos) / step).toInt() + 2
        val out = ShortArray(outMax * 2)
        var n = 0
        while (true) {
            val i = pos.toInt()
            if (i + 2 >= total || n >= outMax) break
            val t = (pos - i).toFloat()
            val t2 = t * t
            val t3 = t2 * t
            for (c in 0..1) {
                val p0 = w[(i - 1) * 2 + c].toFloat()
                val p1 = w[i * 2 + c].toFloat()
                val p2 = w[(i + 1) * 2 + c].toFloat()
                val p3 = w[(i + 2) * 2 + c].toFloat()
                val v = 0.5f * (2f * p1 + (-p0 + p2) * t +
                    (2f * p0 - 5f * p1 + 4f * p2 - p3) * t2 +
                    (-p0 + 3f * p1 - 3f * p2 + p3) * t3)
                out[n * 2 + c] = v.coerceIn(-32768f, 32767f).toInt().toShort()
            }
            n++
            pos += step
        }

        val keepFrom = pos.toInt() - 1
        if (keepFrom >= total) {
            // taxa de origem muito maior que a de saída: a posição já passou do bloco inteiro
            carry = ShortArray(0)
            carryFrames = 0
            pos -= total
        } else {
            carryFrames = total - keepFrom
            carry = w.copyOfRange(keepFrom * 2, total * 2)
            pos -= keepFrom
        }
        sink(out, n)
    }
}
