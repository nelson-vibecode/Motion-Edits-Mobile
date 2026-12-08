package com.edition.mynative.movemotion

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** Faixa de frequência analisada pelo Beat Maker. */
enum class BeatBand { ALL, BASS, MID, HIGH }

/**
 * Detecta batidas de um trecho de áudio:
 *  1. decodifica para PCM (MediaCodec) e mistura em mono;
 *  2. filtra a faixa escolhida (graves ≈ bumbo, médios ≈ caixa/voz, agudos ≈ chimbal);
 *  3. mede a energia a cada 10 ms e calcula o "fluxo" (quanto a energia SOBE em relação ao instante anterior);
 *  4. pega os picos de fluxo acima de um limiar adaptativo (média + k·desvio numa janela de ±0,5 s;
 *     k cai com a sensibilidade);
 *  5. respeita o intervalo mínimo ficando sempre com o pico mais forte entre os vizinhos.
 * Os tempos devolvidos são da FONTE, em segundos.
 */
object BeatDetector {

    private const val HOP_PER_SEC = 100
    private const val WIN = 50 // ±0,5 s para o limiar adaptativo

    /** Filtro biquad (receita RBJ), Q = 0,707. */
    private class Biquad(low: Boolean, freq: Double, sr: Double) {
        private val b0: Double
        private val b1: Double
        private val b2: Double
        private val a1: Double
        private val a2: Double
        private var x1 = 0.0
        private var x2 = 0.0
        private var y1 = 0.0
        private var y2 = 0.0

        init {
            val w = 2.0 * PI * freq.coerceAtMost(sr * 0.45) / sr
            val alpha = sin(w) / (2.0 * 0.7071)
            val c = cos(w)
            val a0 = 1.0 + alpha
            if (low) {
                b0 = (1.0 - c) / 2.0 / a0
                b1 = (1.0 - c) / a0
                b2 = (1.0 - c) / 2.0 / a0
            } else {
                b0 = (1.0 + c) / 2.0 / a0
                b1 = -(1.0 + c) / a0
                b2 = (1.0 + c) / 2.0 / a0
            }
            a1 = -2.0 * c / a0
            a2 = (1.0 - alpha) / a0
        }

        fun process(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1
            x1 = x
            y2 = y1
            y1 = y
            return y
        }
    }

    private fun chain(band: BeatBand, sr: Double): List<Biquad> = when (band) {
        BeatBand.ALL -> emptyList()
        BeatBand.BASS -> listOf(Biquad(true, 150.0, sr), Biquad(true, 150.0, sr))
        BeatBand.MID -> listOf(
            Biquad(false, 200.0, sr), Biquad(false, 200.0, sr),
            Biquad(true, 2500.0, sr), Biquad(true, 2500.0, sr)
        )
        BeatBand.HIGH -> listOf(Biquad(false, 4000.0, sr), Biquad(false, 4000.0, sr))
    }

    /**
     * @param fromSec/toSec trecho da fonte a analisar
     * @param sensitivity 0..1 (1 = pega até batidas fracas)
     * @return tempos da fonte (s) das batidas, ou null se cancelado/sem áudio
     */
    fun detect(
        ctx: Context, uri: Uri, fromSec: Float, toSec: Float,
        band: BeatBand, sensitivity: Float, minIntervalMs: Int,
        cancelled: () -> Boolean
    ): List<Float>? {
        val env = decodeEnvelope(ctx, uri, fromSec, toSec, band, cancelled) ?: return null
        if (cancelled()) return null
        val hop = env.hop
        val n = env.values.size
        if (n < 8) return emptyList()

        var maxEnv = 0f
        for (v in env.values) if (v > maxEnv) maxEnv = v
        if (maxEnv <= 1e-6f) return emptyList()

        // energia comprimida (log) -> o ouvido percebe mudança relativa, não absoluta
        val lg = FloatArray(n) { ln(1.0 + 1000.0 * (env.values[it] / maxEnv)).toFloat() }
        // fluxo: subida em relação à média dos 3 instantes anteriores
        val flux = FloatArray(n)
        for (i in 1 until n) {
            var s = 0f
            var c = 0
            for (k in 1..3) if (i - k >= 0) { s += lg[i - k]; c++ }
            flux[i] = max(0f, lg[i] - s / c)
        }

        // média e desvio móveis via somas acumuladas
        val ps = DoubleArray(n + 1)
        val ps2 = DoubleArray(n + 1)
        for (i in 0 until n) {
            ps[i + 1] = ps[i] + flux[i]
            ps2[i + 1] = ps2[i] + flux[i].toDouble() * flux[i]
        }
        val k = 3.0 - 2.7 * sensitivity.coerceIn(0f, 1f)   // 3,0 (sens. 0) .. 0,3 (sens. 100%)
        val floor = 0.04f + 0.25f * (1f - sensitivity.coerceIn(0f, 1f)) // ignora ruído de fundo
        val gate = 0.02f * maxEnv

        class Cand(val i: Int, val strength: Float)
        val cands = ArrayList<Cand>()
        for (i in 1 until n) {
            val f = flux[i]
            if (f < floor || env.values[i] < gate) continue
            val lo = max(0, i - WIN)
            val hi = minOf(n, i + WIN + 1)
            val cnt = (hi - lo).toDouble()
            val mean = (ps[hi] - ps[lo]) / cnt
            val varr = (ps2[hi] - ps2[lo]) / cnt - mean * mean
            val std = sqrt(max(varr, 0.0))
            if (f < mean + k * std) continue
            // precisa ser o maior numa vizinhança de ±3 passos (30 ms)
            var isPeak = true
            for (j in max(0, i - 3)..minOf(n - 1, i + 3)) {
                if (j != i && (flux[j] > f || (flux[j] == f && j < i))) { isPeak = false; break }
            }
            if (isPeak) cands.add(Cand(i, f))
        }

        // intervalo mínimo: os mais fortes ganham
        val minSec = minIntervalMs.coerceAtLeast(0) / 1000.0
        cands.sortByDescending { it.strength }
        val accepted = ArrayList<Int>()
        for (c in cands) {
            val t = c.i * hop
            var ok = true
            for (a in accepted) {
                if (abs(a * hop - t) < minSec) { ok = false; break }
            }
            if (ok) accepted.add(c.i)
        }
        accepted.sort()
        return accepted.map { (env.start + it * hop).toFloat() }
    }

    private class Envelope(val start: Double, val hop: Double, val values: FloatArray)

    private fun decodeEnvelope(
        ctx: Context, uri: Uri, fromSec: Float, toSec: Float,
        band: BeatBand, cancelled: () -> Boolean
    ): Envelope? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(ctx, uri, null)
            var track = -1
            var fmt: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    track = i
                    fmt = f
                    break
                }
            }
            if (track < 0 || fmt == null) return null
            ex.selectTrack(track)
            val fromUs = (fromSec.coerceAtLeast(0f) * 1_000_000L).toLong()
            val toUs = (toSec * 1_000_000L).toLong()
            ex.seekTo(fromUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return null
            val dec = MediaCodec.createDecoderByType(mime)
            codec = dec
            dec.configure(fmt, null, null, 0)
            dec.start()

            var sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            var isFloat = false
            var filters = chain(band, sr.toDouble())

            val out = ArrayList<Float>()
            var sumSq = 0.0
            var inHop = 0
            var hopSamples = (sr / HOP_PER_SEC).coerceAtLeast(1)
            var sampleIdx = 0L
            var t0 = -1.0
            var envStart = -1.0

            val info = MediaCodec.BufferInfo()
            var inDone = false
            var outDone = false
            var guard = 0
            while (!outDone) {
                if (cancelled()) return null
                if (!inDone) {
                    val ii = dec.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val buf = dec.getInputBuffer(ii)
                        val size = if (buf != null) ex.readSampleData(buf, 0) else -1
                        val pts = ex.sampleTime
                        if (size < 0 || pts > toUs + 500_000L) {
                            dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            dec.queueInputBuffer(ii, 0, size, pts, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = dec.dequeueOutputBuffer(info, 10_000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = dec.outputFormat
                    if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sr = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                    isFloat = f.containsKey("pcm-encoding") && f.getInteger("pcm-encoding") == 4
                    filters = chain(band, sr.toDouble())
                    hopSamples = (sr / HOP_PER_SEC).coerceAtLeast(1)
                } else if (oi >= 0) {
                    val ob = dec.getOutputBuffer(oi)
                    if (ob != null && info.size > 0) {
                        if (t0 < 0) t0 = info.presentationTimeUs / 1_000_000.0
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        ob.order(ByteOrder.nativeOrder())
                        val bytes = if (isFloat) 4 else 2
                        val frames = info.size / (bytes * ch)
                        for (fr in 0 until frames) {
                            var m = 0.0
                            for (c in 0 until ch) {
                                m += if (isFloat) ob.float.toDouble() else ob.short / 32768.0
                            }
                            var x = m / ch
                            for (f in filters) x = f.process(x)
                            val t = t0 + sampleIdx.toDouble() / sr
                            sampleIdx++
                            if (t < fromSec) continue
                            if (t > toSec) { outDone = true; break }
                            if (envStart < 0) envStart = t
                            sumSq += x * x
                            if (++inHop >= hopSamples) {
                                out.add(sqrt(sumSq / inHop).toFloat())
                                sumSq = 0.0
                                inHop = 0
                            }
                        }
                    }
                    dec.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                } else if (oi == MediaCodec.INFO_TRY_AGAIN_LATER && inDone) {
                    if (++guard > 300) outDone = true // decodificador parou de responder
                }
            }
            if (envStart < 0) return null
            return Envelope(envStart, hopSamples.toDouble() / sr, out.toFloatArray())
        } finally {
            try { codec?.stop() } catch (e: Exception) { }
            try { codec?.release() } catch (e: Exception) { }
            ex.release()
        }
    }
}
