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
