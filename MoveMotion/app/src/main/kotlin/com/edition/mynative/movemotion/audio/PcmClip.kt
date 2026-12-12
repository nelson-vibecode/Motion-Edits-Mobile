package com.edition.mynative.movemotion.audio

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * Trecho de áudio já decodificado: PCM estéreo de 16 bits a [RATE] Hz.
 *
 * Fica num arquivo temporário mapeado em memória (não pesa no heap, o sistema libera as páginas
 * quando precisa). O decodificador vai escrevendo aos poucos e o mixer lê o que já está pronto
 * ([framesReady]), então dá para tocar enquanto ainda decodifica.
 */
class PcmClip(
    val uri: String,
    /** Trecho da fonte (s) que este clipe cobre. */
    val fromSec: Float,
    val toSec: Float,
    private val file: File
) {
    @Volatile var framesReady = 0L
    @Volatile var done = false
    @Volatile var failed = false
    @Volatile var cancelled = false
    @Volatile var lastUsedMs = 0L

    /** Limite de segurança (60 min de áudio ≈ 700 MB de disco). */
    val maxFrames: Long =
        (((toSec - fromSec).coerceAtLeast(0.1f) + 1f) * RATE).toLong().coerceAtMost(RATE * 3600L)

    private var raf: RandomAccessFile? = null
    private var channel: FileChannel? = null
    private val wins = arrayOfNulls<ByteBuffer>(((maxFrames * 4 + WIN - 1) / WIN + 1).toInt())
    private var written = 0L

    fun open(): Boolean = try {
        val r = RandomAccessFile(file, "rw")
        raf = r
        channel = r.channel
        true
    } catch (e: Exception) {
        false
    }

    private fun win(k: Int): ByteBuffer {
        wins[k]?.let { return it }
        val b = channel!!.map(FileChannel.MapMode.READ_WRITE, k.toLong() * WIN, WIN.toLong())
            .order(ByteOrder.nativeOrder())
        wins[k] = b
        return b
    }

    /** Só o decodificador chama. [data] é estéreo intercalado. Retorna falso quando bateu no limite. */
    fun append(data: ShortArray, frames: Int): Boolean {
        var i = 0
        while (i < frames && written < maxFrames) {
            val byteIdx = written * 4
            val k = (byteIdx shr WIN_SHIFT).toInt()
            val off = (byteIdx and WIN_MASK).toInt()
            val w = win(k)
            w.putShort(off, data[i * 2])
            w.putShort(off + 2, data[i * 2 + 1])
            written++
            i++
        }
        framesReady = written // volatile: publica o que foi escrito
        return written < maxFrames
    }

    private fun s(frame: Long, ch: Int): Int {
        val b = frame * 4 + ch * 2
        return wins[(b shr WIN_SHIFT).toInt()]!!.getShort((b and WIN_MASK).toInt()).toInt()
    }

    /**
     * Lê a posição [fp] (em frames, fracionária) com interpolação linear, normalizada em -1..1.
     * Falso se essa posição ainda não foi decodificada (ou não existe).
     */
    fun read(fp: Double, ready: Long, out: FloatArray): Boolean {
        if (fp < 0.0) return false
        val i0 = fp.toLong()
        if (i0 >= ready) return false
        val i1 = if (i0 + 1 < ready) i0 + 1 else i0
        val f = (fp - i0).toFloat()
        val l0 = s(i0, 0)
        val r0 = s(i0, 1)
        out[0] = (l0 + (s(i1, 0) - l0) * f) * INV
        out[1] = (r0 + (s(i1, 1) - r0) * f) * INV
        return true
    }

    fun release() {
        cancelled = true
        try {
            channel?.close()
            raf?.close()
        } catch (e: Exception) {
        }
        file.delete()
    }

    companion object {
        const val RATE = 48_000
        private const val WIN_SHIFT = 22
        private const val WIN = 1 shl WIN_SHIFT // 4 MB por janela (~21 s)
        private const val WIN_MASK = (WIN - 1).toLong()
        private const val INV = 1f / 32768f
    }
}
