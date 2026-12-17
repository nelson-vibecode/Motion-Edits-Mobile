package com.edition.mynative.movemotion

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.math.roundToInt

/**
 * Campo de deformação pintado à mão (Dissolver). Uma grade [w]x[h] na proporção do objeto; cada célula guarda,
 * em 16 bits, quanto buscar da imagem original em X e Y (fração do tamanho do objeto, -0,5..0,5):
 * bytes RGBA = X alto, X baixo, Y alto, Y baixo. Depois de pronto nunca muda (o editor cria outro).
 */
class DispField(val w: Int, val h: Int, val data: ByteArray) {

    /** Lê o campo em pixels da grade (positivo = busca mais à direita/embaixo). */
    fun toFloats(fx: FloatArray, fy: FloatArray) {
        for (i in 0 until w * h) {
            val a = (data[i * 4].toInt() and 255) * 256 + (data[i * 4 + 1].toInt() and 255)
            val b = (data[i * 4 + 2].toInt() and 255) * 256 + (data[i * 4 + 3].toInt() and 255)
            fx[i] = ((a / 65535f) - 0.5f) * w
            fy[i] = ((b / 65535f) - 0.5f) * h
        }
    }

    fun toBase64(): String {
        val d = Deflater(6)
        d.setInput(data)
        d.finish()
        val bos = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (!d.finished()) bos.write(buf, 0, d.deflate(buf))
        d.end()
        return android.util.Base64.encodeToString(bos.toByteArray(), android.util.Base64.NO_WRAP)
    }

    fun writeTo(f: File) {
        DataOutputStream(f.outputStream().buffered()).use {
            it.writeInt(w)
            it.writeInt(h)
            it.write(data)
        }
    }

    companion object {
        private var cacheFields: List<DispField>? = null
        private var cacheAmounts: FloatArray? = null
        private var cacheResult: DispField? = null

        /** Igual a [compose], mas guarda o último resultado: com as mesmas deformações e quantidades devolve o mesmo objeto. */
        @Synchronized
        fun composeCached(fields: List<DispField>, amounts: FloatArray): DispField {
            val cf = cacheFields
            val ca = cacheAmounts
            val cr = cacheResult
            if (cr != null && cf != null && ca != null && cf.size == fields.size && ca.contentEquals(amounts) &&
                cf.indices.all { cf[it] === fields[it] }
            ) return cr
            val r = compose(fields, amounts)
            cacheFields = ArrayList(fields)
            cacheAmounts = amounts.copyOf()
            cacheResult = r
            return r
        }

        /**
         * Junta várias deformações em uma só, aplicadas em sequência (a 1ª primeiro): o deslocamento final em cada ponto é
         * a1*d1(u) + a2*d2(u + a1*d1(u)) + ... A grade final tem o tamanho da primeira; as outras são lidas com mistura.
         */
        fun compose(fields: List<DispField>, amounts: FloatArray): DispField {
            val w = fields[0].w
            val h = fields[0].h
            val dx = Array(fields.size) { FloatArray(fields[it].w * fields[it].h) }
            val dy = Array(fields.size) { FloatArray(fields[it].w * fields[it].h) }
            for (k in fields.indices) {
                val f = fields[k]
                for (i in 0 until f.w * f.h) {
                    val a = (f.data[i * 4].toInt() and 255) * 256 + (f.data[i * 4 + 1].toInt() and 255)
                    val b = (f.data[i * 4 + 2].toInt() and 255) * 256 + (f.data[i * 4 + 3].toInt() and 255)
                    dx[k][i] = (a / 65535f) - 0.5f // fração do objeto
                    dy[k][i] = (b / 65535f) - 0.5f
                }
            }
            val ox = FloatArray(w * h)
            val oy = FloatArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                var u = (x + 0.5f) / w
                var v = (y + 0.5f) / h
                var tx = 0f
                var ty = 0f
                for (k in fields.indices) {
                    val f = fields[k]
                    val gx = (u * f.w - 0.5f).coerceIn(0f, f.w - 1f)
                    val gy = (v * f.h - 0.5f).coerceIn(0f, f.h - 1f)
                    val x0 = gx.toInt().coerceAtMost(maxOf(f.w - 2, 0))
                    val y0 = gy.toInt().coerceAtMost(maxOf(f.h - 2, 0))
                    val x1 = minOf(x0 + 1, f.w - 1)
                    val y1 = minOf(y0 + 1, f.h - 1)
                    val fx = gx - x0
                    val fy = gy - y0
                    val i00 = y0 * f.w + x0
                    val i10 = y0 * f.w + x1
                    val i01 = y1 * f.w + x0
                    val i11 = y1 * f.w + x1
                    val sx = (dx[k][i00] * (1 - fx) + dx[k][i10] * fx) * (1 - fy) + (dx[k][i01] * (1 - fx) + dx[k][i11] * fx) * fy
                    val sy = (dy[k][i00] * (1 - fx) + dy[k][i10] * fx) * (1 - fy) + (dy[k][i01] * (1 - fx) + dy[k][i11] * fx) * fy
                    val mx = sx * amounts[k]
                    val my = sy * amounts[k]
                    tx += mx
                    ty += my
                    u = (u + mx).coerceIn(0f, 1f)
                    v = (v + my).coerceIn(0f, 1f)
                }
                ox[y * w + x] = tx * w
                oy[y * w + x] = ty * h
            }
            return fromFloats(w, h, ox, oy)
        }

        /** Monta o campo a partir de deslocamentos em pixels da grade. */
        fun fromFloats(w: Int, h: Int, fx: FloatArray, fy: FloatArray): DispField {
            val out = ByteArray(w * h * 4)
            for (i in 0 until w * h) {
                val a = (((fx[i] / w).coerceIn(-0.5f, 0.499f) + 0.5f) * 65535f).roundToInt().coerceIn(0, 65535)
                val b = (((fy[i] / h).coerceIn(-0.5f, 0.499f) + 0.5f) * 65535f).roundToInt().coerceIn(0, 65535)
                out[i * 4] = (a shr 8).toByte()
                out[i * 4 + 1] = (a and 255).toByte()
                out[i * 4 + 2] = (b shr 8).toByte()
                out[i * 4 + 3] = (b and 255).toByte()
            }
            return DispField(w, h, out)
        }

        fun fromBase64(w: Int, h: Int, s: String): DispField? {
            return try {
                val raw = android.util.Base64.decode(s, android.util.Base64.NO_WRAP)
                val inf = Inflater()
                inf.setInput(raw)
                val out = ByteArray(w * h * 4)
                var off = 0
                while (off < out.size && !inf.finished()) {
                    val n = inf.inflate(out, off, out.size - off)
                    if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
                    off += n
                }
                inf.end()
                if (off != out.size) null else DispField(w, h, out)
            } catch (e: Exception) {
                null
            }
        }

        fun readFrom(f: File): DispField? {
            return try {
                DataInputStream(f.inputStream().buffered()).use {
                    val w = it.readInt()
                    val h = it.readInt()
                    if (w < 2 || h < 2 || w > 1024 || h > 1024) return null
                    val d = ByteArray(w * h * 4)
                    it.readFully(d)
                    DispField(w, h, d)
                }
            } catch (e: Exception) {
                null
            }
        }
    }
}
