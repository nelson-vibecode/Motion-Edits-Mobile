package com.edition.mynative.movemotion.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Build
import android.os.Process
import android.os.SystemClock
import com.edition.mynative.movemotion.LayerKind
import com.edition.mynative.movemotion.ShapeLayer
import java.io.File
import java.util.Arrays
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Motor de áudio do preview.
 *
 * Por que existe: antes cada clipe tocava num MediaPlayer, corrigido com seeks a cada 0,4 s. Cada
 * seek faz um estalo/chiado e, com o vídeo pesado na CPU, os players engasgavam.
 *
 * Como funciona agora:
 *  1. cada clipe é decodificado uma vez para PCM 48 kHz estéreo ([AudioDecoder], em segundo plano);
 *  2. UMA thread de prioridade de áudio mistura todos os clipes na posição exata da agulha e
 *     escreve num único AudioTrack, com folga de ~200 ms contra engasgos;
 *  3. o relógio do AudioTrack (o que está saindo no alto-falante) é o relógio mestre da timeline:
 *     [clockTime] devolve o instante que está sendo OUVIDO, e o preview acompanha o som.
 *
 * Mesmas regras do exportador (posição = srcStart + (t - start) * velocidade), então o que se
 * ouve no preview é o que vai para o MP4.
 */
class AudioEngine(private val ctx: Context) {

    private class ClipSnap(
        val clip: PcmClip,
        val start: Float,
        val duration: Float,
        val speed: Float,
        val srcStart: Float,
        val volume: Float
    )

    @Volatile
    private var snaps: List<ClipSnap> = emptyList()
    private var signature = 0L
    private val clips = ArrayList<PcmClip>()
    private var player: Player? = null
    private var failed = false

    private val cacheDir = File(ctx.cacheDir, "audio_pcm").also {
        it.mkdirs()
        it.listFiles()?.forEach { f -> f.delete() } // sobras de sessões anteriores
    }

    private val decoder: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread {
            Process.setThreadPriority(2)
            r.run()
        }.apply { name = "MoveMotion-AudioDecode" }
    }

    // ---- API (thread principal) ----

    /** Começa a decodificar o som das camadas (chame ao abrir o projeto e depois de editar). */
    fun prepare(layers: List<ShapeLayer>) = sync(layers)

    /** Chamar a cada quadro (reprodução) e ao tocar/pausar, com o instante atual da timeline. */
    fun update(layers: List<ShapeLayer>, time: Float, playing: Boolean) {
        sync(layers)
        if (!playing || snaps.isEmpty()) {
            stopPlayback()
            return
        }
        if (failed) return
        if (player == null) {
            startPlayback(time)
            return
        }
        val clock = clockTime()
        if (failed) {
            stopPlayback()
            return
        }
        if (clock.isNaN() || abs(clock - time) > RESYNC_S) startPlayback(time)
    }

    /**
     * Instante da timeline (s) que está saindo no alto-falante agora, ou NaN se o motor não está
     * tocando (sem áudio no projeto, ou o aparelho não abriu a saída: aí a timeline usa o relógio
     * de vídeo). Enquanto o primeiro som não sai, devolve o ponto de partida: o preview espera.
     */
    fun clockTime(): Float {
        val p = player ?: return Float.NaN
        if (failed) return Float.NaN
        val played = p.playedFrames()
        if (played <= 0L) {
            if (SystemClock.elapsedRealtime() - p.createdMs > START_TIMEOUT_MS) {
                failed = true
                return Float.NaN
            }
            return p.startTime
        }
        return p.startTime + played.toFloat() / PcmClip.RATE
    }

    /** Pausa tudo (os clipes decodificados continuam prontos para o próximo play). */
    fun pause() {
        stopPlayback()
        failed = false
    }

    /** A agulha deu um salto (loop da timeline): o próximo update recomeça o som no lugar certo. */
    fun resync() {
        stopPlayback()
    }

    fun stopAll() {
        stopPlayback()
    }

    fun release() {
        stopPlayback()
        decoder.shutdownNow()
        clips.forEach { it.release() }
        clips.clear()
        snaps = emptyList()
        cacheDir.listFiles()?.forEach { it.delete() }
    }

    // ---- Internos ----

    private fun usable(l: ShapeLayer) =
        (l.kind == LayerKind.VIDEO || l.kind == LayerKind.AUDIO) && !l.muted && l.volume > 0.001f && l.uri != null

    /** Refaz a lista de clipes só quando algo que importa para o som mudou. */
    private fun sync(layers: List<ShapeLayer>) {
        var h = 17L
        for (l in layers) {
            if (!usable(l)) continue
            h = h * 31 + l.id.hashCode()
            h = h * 31 + l.uri.hashCode()
            h = h * 31 + l.start.toBits()
            h = h * 31 + l.duration.toBits()
            h = h * 31 + l.speed.toBits()
            h = h * 31 + l.srcStart.toBits()
            h = h * 31 + l.volume.toBits()
        }
        if (h == signature) return
        signature = h

        val list = ArrayList<ClipSnap>()
        for (l in layers) {
            if (!usable(l)) continue
            val from = l.srcStart.coerceAtLeast(0f)
            val to = from + l.duration * l.speed + 0.1f
            val clip = clipFor(l.uri!!, from, to)
            list.add(ClipSnap(clip, l.start, l.duration, l.speed, l.srcStart, l.volume))
        }
        snaps = list
        evict(list)
    }

    /** Reaproveita um trecho já decodificado que cubra o pedido; senão decodifica um novo. */
    private fun clipFor(uri: String, from: Float, to: Float): PcmClip {
        val now = SystemClock.elapsedRealtime()
        for (c in clips) {
            if (c.uri == uri && c.fromSec <= from + 0.001f && c.toSec >= to - 0.001f) {
                c.lastUsedMs = now
                return c
            }
        }
        val clip = PcmClip(uri, from, to, File(cacheDir, UUID.randomUUID().toString() + ".pcm"))
        clip.lastUsedMs = now
        clips.add(clip)
        try {
            decoder.execute { AudioDecoder.decode(ctx, clip) }
        } catch (e: Exception) {
            clip.failed = true
        }
        return clip
    }

    private fun evict(active: List<ClipSnap>) {
        if (clips.size <= MAX_CLIPS) return
        val inUse = active.map { it.clip }.toSet()
        for (c in clips.sortedBy { it.lastUsedMs }) {
            if (clips.size <= MAX_CLIPS) break
            if (c in inUse) continue
            c.release()
            clips.remove(c)
        }
    }

    private fun startPlayback(time: Float) {
        stopPlayback()
        val p = Player(time)
        player = p
        p.start()
    }

    private fun stopPlayback() {
        val p = player ?: return
        player = null
        p.running = false // a thread solta o AudioTrack sozinha
    }

    /** Thread de áudio: mistura em blocos de 20 ms e escreve no AudioTrack (a escrita bloqueia e dá o ritmo). */
    private inner class Player(val startTime: Float) : Thread("MoveMotion-Audio") {
        val createdMs = SystemClock.elapsedRealtime()

        @Volatile
        var running = true

        @Volatile
        var track: AudioTrack? = null

        @Volatile
        var framesWritten = 0L

        private var bufFrames = 0
        private val ts = AudioTimestamp()
        private val block = ShortArray(BLOCK * 2)
        private val acc = FloatArray(BLOCK * 2)
        private val tmp = FloatArray(2)

        /** Quadros que já SAÍRAM no alto-falante (timestamp do sistema, extrapolado até agora). */
        fun playedFrames(): Long {
            val t = track ?: return 0L
            return try {
                val fw = framesWritten
                val v = if (t.getTimestamp(ts)) {
                    ts.framePosition + (System.nanoTime() - ts.nanoTime) * PcmClip.RATE / 1_000_000_000L
                } else {
                    t.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                }
                v.coerceIn(0L, fw)
            } catch (e: Exception) {
                0L
            }
        }

        private fun createTrack(): AudioTrack? {
            val minBuf = AudioTrack.getMinBufferSize(
                PcmClip.RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) return null
            // pelo menos ~200 ms de folga: aguenta o aparelho ocupado com o vídeo sem chiar
            val bytes = maxOf(minBuf * 3, PcmClip.RATE / 5 * 4)
            bufFrames = bytes / 4
            val t = if (Build.VERSION.SDK_INT >= 23) {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(PcmClip.RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setBufferSizeInBytes(bytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            } else {
                @Suppress("DEPRECATION")
                AudioTrack(
                    AudioManager.STREAM_MUSIC, PcmClip.RATE, AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT, bytes, AudioTrack.MODE_STREAM
                )
            }
            if (t.state != AudioTrack.STATE_INITIALIZED) {
                t.release()
                return null
            }
            return t
        }

        override fun run() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val t = try {
                createTrack()
            } catch (e: Exception) {
                null
            } ?: return
            track = t
            try {
                // enche o buffer ANTES do play, para não começar já em falta de dados
                var pre = 0
                while (running && pre + BLOCK <= bufFrames) {
                    render()
                    val n = t.write(block, 0, block.size)
                    if (n <= 0) break
                    framesWritten += n / 2
                    pre += n / 2
                }
                if (running) t.play()
                while (running) {
                    render()
                    val n = t.write(block, 0, block.size)
                    if (n < 0) break
                    framesWritten += n / 2
                }
            } catch (e: Exception) {
            } finally {
                track = null
                try {
                    t.pause()
                    t.flush()
                } catch (e: Exception) {
                }
                t.release()
            }
        }

        /** Mistura os próximos [BLOCK] quadros: todos os clipes que estão sob a agulha nesse trecho. */
        private fun render() {
            val t0 = startTime.toDouble() + framesWritten.toDouble() / PcmClip.RATE
            val blockSec = BLOCK.toDouble() / PcmClip.RATE
            Arrays.fill(acc, 0f)

            for (s in snaps) {
                val c = s.clip
                if (c.failed) continue
                val ready = c.framesReady
                if (ready <= 0L) continue
                val cs = s.start.toDouble()
                val ce = cs + s.duration
                if (t0 + blockSec <= cs || t0 >= ce) continue
                val j0 = maxOf(0, ceil((cs - t0) * PcmClip.RATE).toInt())
                val j1 = minOf(BLOCK, ceil((ce - t0) * PcmClip.RATE).toInt())
                if (j0 >= j1) continue

                val spd = s.speed.toDouble()
                var fp = ((s.srcStart + (t0 + j0.toDouble() / PcmClip.RATE - cs) * spd) - c.fromSec) * PcmClip.RATE
                for (j in j0 until j1) {
                    if (c.read(fp, ready, tmp)) {
                        // rampa curtíssima nas pontas do clipe: sem estalo de corte seco
                        val tl = t0 + j.toDouble() / PcmClip.RATE
                        val rel = (tl - cs) * PcmClip.RATE
                        val rem = (ce - tl) * PcmClip.RATE
                        var g = s.volume
                        if (rel < FADE) g = s.volume * (rel / FADE).toFloat()
                        if (rem < FADE) g = minOf(g, s.volume * (rem / FADE).toFloat())
                        acc[j * 2] += tmp[0] * g
                        acc[j * 2 + 1] += tmp[1] * g
                    }
                    fp += spd
                }
            }

            val base = framesWritten
            for (i in 0 until BLOCK) {
                val fi = base + i
                val gain = if (fi < START_FADE) fi.toFloat() / START_FADE else 1f
                block[i * 2] = (soft(acc[i * 2] * gain) * 32767f).toInt().toShort()
                block[i * 2 + 1] = (soft(acc[i * 2 + 1] * gain) * 32767f).toInt().toShort()
            }
        }
    }

    /** Limitador suave: perto do teto a curva achata em vez de cortar seco (corte seco é chiado). */
    private fun soft(x: Float): Float {
        val a = abs(x)
        if (a <= 0.9f) return x
        val d = (a - 0.9f) / 0.1f
        val y = 0.9f + 0.1f * d / (1f + d)
        return if (x < 0f) -y else y
    }

    private companion object {
        const val BLOCK = 960 // 20 ms a 48 kHz
        const val FADE = 144f // 3 ms
        const val START_FADE = 480L // 10 ms ao iniciar
        const val RESYNC_S = 0.12f
        const val START_TIMEOUT_MS = 1500L
        const val MAX_CLIPS = 12
    }
}
