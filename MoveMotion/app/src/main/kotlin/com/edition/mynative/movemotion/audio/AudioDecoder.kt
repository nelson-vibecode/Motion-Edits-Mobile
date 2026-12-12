package com.edition.mynative.movemotion.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Decodifica o trecho de [PcmClip] (qualquer formato que o aparelho leia) para PCM estéreo de
 * 16 bits a 48 kHz, cuidando do que costuma estragar o som:
 *  - taxa de amostragem diferente (reamostra com interpolação cúbica);
 *  - mono / 5.1 (vira estéreo);
 *  - decodificador que entrega float ou 8 bits em vez de 16 bits;
 *  - formato de saída que muda depois do início (ex.: AAC com SBR).
 */
object AudioDecoder {

    private const val TIMEOUT_US = 10_000L
    private const val RATE = PcmClip.RATE

    fun decode(ctx: Context, clip: PcmClip) {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            if (!clip.open()) {
                clip.failed = true
                return
            }
            ex.setDataSource(ctx, Uri.parse(clip.uri), null)
            var track = -1
            for (i in 0 until ex.trackCount) {
                val m = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                if (m.startsWith("audio/")) {
                    track = i
                    break
                }
            }
            if (track < 0) {
                clip.failed = true // vídeo sem som, por exemplo
                return
            }
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return
            val startUs = (clip.fromSec * 1_000_000f).toLong()
            val endUs = (clip.toSec * 1_000_000f).toLong()
            ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val c = MediaCodec.createDecoderByType(mime)
            codec = c
            c.configure(fmt, null, null, 0)
            c.start()

            var rate = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else RATE
            var ch = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
            var enc = AudioFormat.ENCODING_PCM_16BIT
            var resampler: Resampler? = null
            var resamplerRate = -1

            val info = MediaCodec.BufferInfo()
            var inDone = false
            var outDone = false
            var idle = 0
            while (!outDone && idle < 1000 && !clip.cancelled && !Thread.currentThread().isInterrupted) {
                var progressed = false
                if (!inDone) {
                    val ii = c.dequeueInputBuffer(TIMEOUT_US)
                    if (ii >= 0) {
                        progressed = true
                        val ib = c.getInputBuffer(ii)
                        val size = if (ib != null) ex.readSampleData(ib, 0) else -1
                        val t = ex.sampleTime
                        if (size < 0 || t > endUs + 500_000L) {
                            c.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            c.queueInputBuffer(ii, 0, size, t, 0)
                            ex.advance()
                        }
                    }
                }

                val oi = c.dequeueOutputBuffer(info, TIMEOUT_US)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    progressed = true
                    val f = c.outputFormat
                    if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    enc = if (f.containsKey("pcm-encoding")) f.getInteger("pcm-encoding") else AudioFormat.ENCODING_PCM_16BIT
                } else if (oi >= 0) {
                    progressed = true
                    val ob = c.getOutputBuffer(oi)
                    if (ob != null && info.size > 0) {
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        val st = toStereo(ob.order(ByteOrder.nativeOrder()), info, rate, ch.coerceAtLeast(1), enc, startUs, endUs)
                        if (st != null) {
                            val n = st.size / 2
                            val more = if (rate == RATE) {
                                clip.append(st, n)
                            } else {
                                if (resampler == null || resamplerRate != rate) {
                                    resampler = Resampler(rate, RATE)
                                    resamplerRate = rate
                                }
                                var ok = true
                                resampler.process(st, n) { out, cnt -> if (!clip.append(out, cnt)) ok = false }
                                ok
                            }
                            if (!more) outDone = true
                        }
                        if (info.presentationTimeUs >= endUs) outDone = true
                    }
                    c.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                }
                if (progressed) idle = 0 else idle++
            }
            if (clip.framesReady == 0L) clip.failed = true
        } catch (e: Exception) {
            if (clip.framesReady == 0L) clip.failed = true
        } finally {
            try {
                codec?.stop()
            } catch (e: Exception) {
            }
            try {
                codec?.release()
            } catch (e: Exception) {
            }
            ex.release()
            clip.done = true
        }
    }

    /**
     * Converte o bloco do decodificador em estéreo 16 bits (na taxa original), já cortado ao
     * trecho [startUs, endUs). Null se nada do bloco cai dentro do trecho.
     */
    private fun toStereo(
        buf: ByteBuffer,
        info: MediaCodec.BufferInfo,
        rate: Int,
        ch: Int,
        enc: Int,
        startUs: Long,
        endUs: Long
    ): ShortArray? {
        val bytesPer = when (enc) {
            AudioFormat.ENCODING_PCM_FLOAT -> 4
            AudioFormat.ENCODING_PCM_8BIT -> 1
            else -> 2
        }
        val frames = info.size / (bytesPer * ch)
        if (frames <= 0) return null

        val bufUs = info.presentationTimeUs
        var from = 0
        if (bufUs < startUs) from = (((startUs - bufUs) * rate) / 1_000_000L).toInt().coerceAtMost(frames)
        var to = frames
        val endFrame = ((endUs - bufUs) * rate) / 1_000_000L
        if (endFrame < frames) to = endFrame.toInt().coerceAtLeast(0)
        if (from >= to) return null

        val out = ShortArray((to - from) * 2)
        val sb = if (bytesPer == 2) buf.asShortBuffer() else null
        val fb = if (bytesPer == 4) buf.asFloatBuffer() else null
        val base = info.offset

        fun sample(frame: Int, c: Int): Float {
            val idx = frame * ch + c
            return when (bytesPer) {
                4 -> fb!!.get(idx) * 32767f
                1 -> (((buf.get(base + idx).toInt() and 0xFF) - 128) shl 8).toFloat()
                else -> sb!!.get(idx).toFloat()
            }
        }

        for (f in from until to) {
            var l = sample(f, 0)
            var r = if (ch >= 2) sample(f, 1) else l
            if (ch >= 3) { // 5.1 e afins: mistura o canal central nos dois lados
                val centre = sample(f, 2) * 0.7071f
                l += centre
                r += centre
            }
            val o = (f - from) * 2
            out[o] = l.coerceIn(-32768f, 32767f).toInt().toShort()
            out[o + 1] = r.coerceIn(-32768f, 32767f).toInt().toShort()
        }
        return out
    }
}
