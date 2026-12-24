package com.edition.mynative.movemotion.engine

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Process
import android.view.Surface
import java.nio.ByteBuffer
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future

/**
 * Exportação de vídeo em três frentes que andam ao mesmo tempo:
 *
 *  1. thread de render (a que chama [run]): a GPU desenha cada quadro direto na Surface do codec;
 *  2. thread de drenagem: tira os pacotes H.264 prontos do codec e grava no MP4 sem nunca bloquear o render
 *     (guarda os pacotes na memória enquanto o áudio ainda está sendo mixado);
 *  3. o áudio é mixado por quem chama (Future), em paralelo ao render.
 *
 * O codec é configurado em modo "melhor esforço" quando o aparelho aceita; se recusar, cai na configuração comum.
 */
object EncoderPipeline {

    class Config {
        var width = 0
        var height = 0
        var fps = 0
        var frames = 0
        var bitrate = 0
        var outPath = ""
    }

    /** Desenho dos quadros; init/drawFrame/release rodam na thread de render, com o contexto GL atual. */
    interface Renderer {
        fun changed(index: Int): Boolean = true
        fun init()
        fun drawFrame(index: Int)
        fun release()
    }

    interface Listener {
        fun onProgress(percent: Int)
        fun isCancelled(): Boolean
    }

    class Packet(val data: ByteArray, val ptsUs: Long, val flags: Int)

    class Audio(val format: MediaFormat?, val packets: List<Packet>)

    enum class Result { OK, CANCELLED }

    private const val DEQUEUE_TIMEOUT_US = 10_000L
    private const val MAX_PENDING_BYTES = 96L * 1024L * 1024L

    /**
     * Roda a exportação inteira. [audio] pode ser null (vídeo mudo) ou um Future que ainda está sendo
     * calculado. Lança exceção se algo falhar; devolve CANCELLED se o usuário cancelou.
     */
    fun run(cfg: Config, renderer: Renderer, audio: Future<Audio?>?, listener: Listener): Result {
        ClaudeEngine.setPriority(Process.THREAD_PRIORITY_FOREGROUND)

        var encoder: MediaCodec? = null
        var input: Surface? = null
        var egl: EglCore? = null
        var muxer: MediaMuxer? = null
        var drain: Drain? = null
        var rendererReady = false
        var cancelled = false

        try {
            val enc = createEncoder(cfg)
            encoder = enc
            val surf = enc.createInputSurface()
            input = surf
            enc.start()
            val mux = MediaMuxer(cfg.outPath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mux

            val core = EglCore()
            egl = core
            core.attachSurface(surf)
            core.makeCurrent()
            renderer.init()
            rendererReady = true

            val dr = Drain(enc, mux, audio)
            drain = dr
            dr.start()

            for (i in 0 until cfg.frames) {
                if (listener.isCancelled()) {
                    cancelled = true
                    break
                }
                dr.rethrowIfFailed()
                // quadro igual ao anterior: não redesenha (o player segura o último na tela)
                if (i < cfg.frames - 1 && !renderer.changed(i)) {
                    listener.onProgress(i * 100 / cfg.frames)
                    continue
                }
                renderer.drawFrame(i)
                core.setPresentationTime(i * 1_000_000_000L / cfg.fps)
                core.swapBuffers()
                listener.onProgress(i * 100 / cfg.frames)
            }

            if (!cancelled) {
                enc.signalEndOfInputStream()
                dr.finish(60_000L)
                check(dr.muxerStarted) { "nenhum quadro gravado" }
                listener.onProgress(100)
            }
            return if (cancelled) Result.CANCELLED else Result.OK
        } finally {
            drain?.stopNow()
            if (rendererReady) runCatching { renderer.release() }
            egl?.let { runCatching { it.release() } }
            input?.let { runCatching { it.release() } }
            encoder?.let {
                runCatching { it.stop() }
                runCatching { it.release() }
            }
            muxer?.let {
                if (drain?.muxerStarted == true) runCatching { it.stop() }
                runCatching { it.release() }
            }
        }
    }

    private fun createEncoder(cfg: Config): MediaCodec {
        var last: RuntimeException? = null
        for (attempt in 0 until 2) {
            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            try {
                codec.configure(buildFormat(cfg, attempt == 0), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                return codec
            } catch (e: RuntimeException) {
                codec.release()
                last = e
            }
        }
        throw last ?: IllegalStateException("codificador indisponível")
    }

    private fun buildFormat(cfg: Config, fast: Boolean): MediaFormat {
        val f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, cfg.width, cfg.height)
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        f.setInteger(MediaFormat.KEY_BIT_RATE, cfg.bitrate)
        f.setInteger(MediaFormat.KEY_FRAME_RATE, cfg.fps)
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        if (fast && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            // exportar não é tempo real: deixa o codec ir o mais rápido que o hardware aguentar
            f.setInteger(MediaFormat.KEY_PRIORITY, 1)
            f.setInteger(MediaFormat.KEY_OPERATING_RATE, Short.MAX_VALUE.toInt())
        }
        return f
    }

    /** Thread que esvazia o codec e grava o MP4; o render nunca espera por ela. */
    private class Drain(
        private val encoder: MediaCodec,
        private val muxer: MediaMuxer,
        private val audioFuture: Future<Audio?>?
    ) : Thread("Claude-encoder-drain") {

        private val pending = ArrayList<Packet>()
        private var pendingBytes = 0L
        private var videoFormat: MediaFormat? = null
        private var videoTrack = -1

        @Volatile
        var muxerStarted = false

        @Volatile
        private var stopped = false

        @Volatile
        private var error: Throwable? = null

        init {
            isDaemon = true
        }

        override fun run() {
            ClaudeEngine.setPriority(Process.THREAD_PRIORITY_FOREGROUND)
            val info = MediaCodec.BufferInfo()
            try {
                while (!stopped) {
                    val index = encoder.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US)
                    if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        startMuxerIfReady(false)
                        continue
                    }
                    if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        videoFormat = encoder.outputFormat
                        startMuxerIfReady(false)
                        continue
                    }
                    if (index < 0) continue
                    val buf = encoder.getOutputBuffer(index)
                    val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    val config = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (buf != null && info.size > 0 && !config) {
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        if (muxerStarted) {
                            muxer.writeSampleData(videoTrack, buf, info)
                        } else {
                            val copy = ByteArray(info.size)
                            buf.get(copy)
                            pending.add(Packet(copy, info.presentationTimeUs, info.flags))
                            pendingBytes += copy.size
                        }
                    }
                    encoder.releaseOutputBuffer(index, false)
                    if (!muxerStarted) {
                        startMuxerIfReady(eos || pendingBytes > MAX_PENDING_BYTES)
                    }
                    if (eos) break
                }
            } catch (t: Throwable) {
                error = t
            }
        }

        /**
         * Liga o muxer quando já dá para saber o formato do vídeo E o áudio está pronto.
         * Com [mustWait] espera o áudio terminar (fim do vídeo ou memória cheia).
         */
        private fun startMuxerIfReady(mustWait: Boolean) {
            val vf = videoFormat
            if (muxerStarted || vf == null) return
            var audio: Audio? = null
            val fut = audioFuture
            if (fut != null) {
                if (!fut.isDone && !mustWait) return // o render continua; os pacotes de vídeo ficam guardados
                audio = try {
                    fut.get()
                } catch (e: ExecutionException) {
                    null // sem áudio: o vídeo sai mudo em vez de falhar
                } catch (e: CancellationException) {
                    null
                }
            }
            videoTrack = muxer.addTrack(vf)
            var audioTrack = -1
            val af = audio?.format
            if (audio != null && af != null) audioTrack = muxer.addTrack(af)
            muxer.start()
            if (audio != null && audioTrack >= 0) {
                for (p in audio.packets) writePacket(audioTrack, p)
            }
            for (p in pending) writePacket(videoTrack, p)
            pending.clear()
            pendingBytes = 0
            muxerStarted = true
        }

        private fun writePacket(track: Int, p: Packet) {
            val bi = MediaCodec.BufferInfo()
            bi.set(0, p.data.size, p.ptsUs, p.flags)
            muxer.writeSampleData(track, ByteBuffer.wrap(p.data), bi)
        }

        fun rethrowIfFailed() {
            val t = error ?: return
            if (t is Exception) throw t
            throw IllegalStateException(t)
        }

        /** Espera o fim do fluxo (depois do signalEndOfInputStream). */
        fun finish(timeoutMs: Long) {
            join(timeoutMs)
            if (isAlive) {
                stopped = true
                throw IllegalStateException("o codificador não terminou a tempo")
            }
            rethrowIfFailed()
        }

        fun stopNow() {
            stopped = true
            try {
                join(2000)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }
}
