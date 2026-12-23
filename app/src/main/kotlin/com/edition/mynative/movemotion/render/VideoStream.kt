package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

/** Conversão YUV -> RGBA em C++ (rápida). [ok] = false se a biblioteca nativa não carregou. */
object YuvNative {
    val ok: Boolean = try {
        System.loadLibrary("myapplication")
        true
    } catch (t: Throwable) {
        false
    }

    external fun convert(
        y: ByteBuffer, yRow: Int, yPix: Int,
        u: ByteBuffer, v: ByteBuffer, uvRow: Int, uvPix: Int,
        left: Int, top: Int, cw: Int, ch: Int,
        out: ByteBuffer, outW: Int, outH: Int,
        rotation: Int, matrix: Int, full: Boolean
    )
}

/**
 * Decodificador sequencial para o preview: lê os quadros em ordem (MediaCodec) em vez de pedir
 * um quadro isolado ao MediaMetadataRetriever (que só devolve keyframes e é lento).
 *
 *  - reprodução: decodifica para frente e só converte o quadro que vale para o instante pedido;
 *  - arrastar/voltar na timeline: busca o keyframe anterior e decodifica até o instante exato.
 * Se algo falhar, [failed] vira true e o chamador volta ao método antigo.
 */
class VideoStream(
    private val ctx: Context,
    private val uri: Uri,
    private val rotation: Int,
    /** Quantos bitmaps rodam em anel; a exportação com decode-ahead usa mais. */
    ringSize: Int = 3
) {

    @Volatile
    var failed = false
        private set

    private var extractor: MediaExtractor? = null
    private var codec: MediaCodec? = null
    private val info = MediaCodec.BufferInfo()

    private var inDone = false
    private var outDone = false
    private var lastPts = Long.MIN_VALUE
    private var lastSide = 0
    private var prevOut = Long.MIN_VALUE
    private var frameUs = 33_333L
    private var frameKnown = false

    private var colorStd = -1
    private var fullRange = false

    private var direct: ByteBuffer? = null
    private val ring = arrayOfNulls<Bitmap>(ringSize.coerceAtLeast(3))
    private var ringPos = 0

    @Synchronized
    fun open(): Boolean {
        if (!YuvNative.ok) {
            failed = true
            return false
        }
        try {
            val e = MediaExtractor()
            extractor = e
            e.setDataSource(ctx, uri, null)
            var track = -1
            var fmt: MediaFormat? = null
            for (i in 0 until e.trackCount) {
                val f = e.getTrackFormat(i)
                val m = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (m.startsWith("video/")) {
                    track = i
                    fmt = f
                    break
                }
            }
            val mime = fmt?.getString(MediaFormat.KEY_MIME)
            if (track < 0 || fmt == null || mime == null) {
                fail()
                return false
            }
            e.selectTrack(track)
            try {
                if (fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                    val fr = fmt.getInteger(MediaFormat.KEY_FRAME_RATE)
                    if (fr in 5..240) {
                        frameUs = 1_000_000L / fr
                        frameKnown = true
                    }
                }
            } catch (ex: Exception) {
                // taxa em float ou inválida: mede pelos quadros
            }
            fmt.setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
            )
            val c = MediaCodec.createDecoderByType(mime)
            codec = c
            c.configure(fmt, null, null, 0)
            c.start()
            return true
        } catch (ex: Exception) {
            fail()
            return false
        }
    }

    /**
     * Devolve o quadro do instante [target] (µs da fonte) já convertido para [side] px no lado maior.
     * Devolve null quando o quadro na tela ainda vale (nada a atualizar) ou se falhou ([failed]).
     */
    @Synchronized
    fun frameAt(target: Long, side: Int): Bitmap? {
        val c = codec ?: return null
        if (failed) return null
        try {
            // DESCER o tamanho (qualidade adaptativa, no play) NÃO busca de novo: o próximo quadro já sai menor.
            // Antes cada troca voltava ao keyframe e decodificava tudo outra vez, e em aparelho fraco o vídeo congelava.
            // SUBIR (ao pausar, para ficar nítido) refaz o quadro atual uma vez.
            val needSeek = lastPts == Long.MIN_VALUE || side > lastSide ||
                target < lastPts - frameUs || target - lastPts > JUMP_US
            if (!needSeek && target < lastPts + frameUs) return null
            if (needSeek) seek(c, target)
            return decodeTo(c, target, side)
        } catch (e: Exception) {
            fail()
            return null
        } catch (e: OutOfMemoryError) {
            fail()
            return null
        }
    }

    private fun seek(c: MediaCodec, target: Long) {
        extractor?.seekTo(target.coerceAtLeast(0L), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        c.flush()
        inDone = false
        outDone = false
        lastPts = Long.MIN_VALUE
        prevOut = Long.MIN_VALUE
    }

    private fun feed(c: MediaCodec) {
        val e = extractor ?: return
        var guard = 0
        while (!inDone && guard++ < 8) {
            val ii = c.dequeueInputBuffer(0)
            if (ii < 0) return
            val ib = c.getInputBuffer(ii)
            val size = if (ib != null) e.readSampleData(ib, 0) else -1
            if (size < 0) {
                c.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                inDone = true
            } else {
                c.queueInputBuffer(ii, 0, size, e.sampleTime, 0)
                e.advance()
            }
        }
    }

    /** Decodifica para frente descartando quadros velhos; converte só o quadro que cobre [target]. */
    private fun decodeTo(c: MediaCodec, target: Long, side: Int): Bitmap? {
        if (outDone) return null
        val deadline = SystemClock.uptimeMillis() + 3000
        while (SystemClock.uptimeMillis() < deadline) {
            feed(c)
            val oi = c.dequeueOutputBuffer(info, 5000)
            if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                readFormat(c.outputFormat)
                continue
            }
            if (oi < 0) continue

            val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
            val pts = info.presentationTimeUs
            var result: Bitmap? = null
            var done = false

            if (info.size > 0) {
                if (prevOut != Long.MIN_VALUE) {
                    val d = pts - prevOut
                    if (d in 8_000L..200_000L) {
                        frameUs = if (frameKnown) min(frameUs, d) else d
                        frameKnown = true
                    }
                }
                prevOut = pts
                val stale = pts + frameUs <= target && !eos
                if (!stale) {
                    val img = c.getOutputImage(oi)
                    if (img == null) {
                        c.releaseOutputBuffer(oi, false)
                        fail()
                        return null
                    }
                    try {
                        result = convert(img, side)
                    } finally {
                        img.close()
                    }
                    if (result == null) {
                        c.releaseOutputBuffer(oi, false)
                        fail()
                        return null
                    }
                    lastPts = pts
                    lastSide = side
                    done = true
                }
            }
            c.releaseOutputBuffer(oi, false)

            if (eos) {
                outDone = true
                if (lastPts == Long.MIN_VALUE) {
                    lastPts = target
                    lastSide = side
                }
                done = true
            }
            if (done) return result
        }
        fail() // sem resposta do decodificador: volta ao método antigo
        return null
    }

    private fun readFormat(f: MediaFormat) {
        try {
            if (f.containsKey("color-standard")) colorStd = f.getInteger("color-standard")
            if (f.containsKey("color-range")) fullRange = f.getInteger("color-range") == 1
        } catch (e: Exception) {
        }
    }

    private fun convert(img: Image, side: Int): Bitmap? {
        val crop = img.cropRect
        val cw = crop.width()
        val ch = crop.height()
        if (cw <= 0 || ch <= 0) return null
        val swap = rotation == 90 || rotation == 270
        val dw = if (swap) ch else cw
        val dh = if (swap) cw else ch
        val big = max(dw, dh)
        val sc = if (big > side) side.toFloat() / big else 1f
        val ow = max(2, (dw * sc).toInt())
        val oh = max(2, (dh * sc).toInt())

        val need = ow * oh * 4
        var buf = direct
        if (buf == null || buf.capacity() < need) {
            buf = ByteBuffer.allocateDirect(need)
            direct = buf
        }
        val matrix = when (colorStd) {
            1 -> 1 // BT.709
            2, 4 -> 0 // BT.601
            6 -> 2 // BT.2020
            else -> if (ch >= 720 || cw >= 1280) 1 else 0
        }
        val p = img.planes
        YuvNative.convert(
            p[0].buffer, p[0].rowStride, p[0].pixelStride,
            p[1].buffer, p[2].buffer, p[1].rowStride, p[1].pixelStride,
            crop.left, crop.top, cw, ch,
            buf, ow, oh, rotation, matrix, fullRange
        )
        buf.clear()
        buf.limit(need)

        var bmp = ring[ringPos]
        if (bmp == null || bmp.width != ow || bmp.height != oh) {
            bmp = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888)
            ring[ringPos] = bmp
        }
        bmp.copyPixelsFromBuffer(buf)
        ringPos = (ringPos + 1) % ring.size
        return bmp
    }

    private fun fail() {
        failed = true
        releaseInternal()
    }

    @Synchronized
    fun release() = releaseInternal()

    private fun releaseInternal() {
        try {
            codec?.stop()
        } catch (e: Exception) {
        }
        try {
            codec?.release()
        } catch (e: Exception) {
        }
        try {
            extractor?.release()
        } catch (e: Exception) {
        }
        codec = null
        extractor = null
    }

    private companion object {
        /** Salto para frente maior que isto = busca em vez de decodificar tudo no meio. */
        const val JUMP_US = 1_500_000L
    }
}
