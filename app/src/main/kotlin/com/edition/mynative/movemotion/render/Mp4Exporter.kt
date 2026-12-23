package com.edition.mynative.movemotion

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.graphics.Bitmap
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.Surface
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import com.edition.mynative.movemotion.engine.EncoderPipeline
import com.edition.mynative.movemotion.engine.Prefetcher
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ceil
import kotlin.math.max

/**
 * Exporta a composição em MP4 (H.264 + AAC) sem passar pela CPU para o vídeo:
 * o mesmo [GlDrawer] do preview desenha direto na Surface de entrada do codec de hardware.
 * Imagens, textos, vídeos, keyframes e efeitos saem iguais ao preview; o áudio dos clipes é mixado.
 * Roda numa thread própria (chamar fora da principal).
 */
object Mp4Exporter {

    enum class Outcome { OK, CANCELLED, FAILED }

    private const val MAX_SIDE = 1920
    /** Quadros de vídeo decodificados adiante (por clipe); o anel de bitmaps precisa ser maior que isto. */
    private const val PREFETCH_DEPTH = 2
    private const val RING_SIZE = 6

    private class VideoFeed(
        val layer: ShapeLayer,
        val src: VideoSource,
        val stream: VideoStream?
    ) {
        var prefetch: Prefetcher<Bitmap>? = null
    }

    /** Mostra o diálogo de progresso e exporta em segundo plano; [layers] deve ser uma cópia. */
    fun runWithDialog(
        activity: AppCompatActivity,
        p: Project,
        layers: List<ShapeLayer>,
        onFinished: () -> Unit = {}
    ) {
        val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val box = FrameLayout(activity).apply {
            setPadding(pad, pad, pad, pad)
            addView(bar)
        }
        val cancel = AtomicBoolean(false)
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.exporting)
            .setView(box)
            .setCancelable(false)
            .setNegativeButton(R.string.cancel) { _, _ -> cancel.set(true) }
            .show()
        val app = activity.applicationContext
        // exportar leva um tempo: a tela não pode apagar no meio
        activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Thread({
            var lastPct = -1
            val result = export(app, p, layers, cancel) { pct ->
                // só avisa a tela quando a porcentagem muda (a exportação rápida gera centenas de quadros por segundo)
                if (pct != lastPct) {
                    lastPct = pct
                    activity.runOnUiThread { bar.progress = pct }
                }
            }
            activity.runOnUiThread {
                activity.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (!activity.isFinishing && !activity.isDestroyed) dialog.dismiss()
                val msg = when (result) {
                    Outcome.OK -> R.string.export_done
                    Outcome.CANCELLED -> R.string.export_cancelled
                    Outcome.FAILED -> R.string.export_failed
                }
                Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
                onFinished()
            }
        }, "Claude-export").start()
    }

    fun export(
        ctx: Context,
        p: Project,
        layers: List<ShapeLayer>,
        cancel: AtomicBoolean,
        onProgress: (Int) -> Unit
    ): Outcome {
        val tmp = File(ctx.cacheDir, "export_${System.currentTimeMillis()}.mp4")
        val outcome = try {
            render(ctx, p, layers, tmp, cancel, onProgress)
        } catch (e: Exception) {
            Outcome.FAILED
        } catch (e: OutOfMemoryError) {
            Outcome.FAILED
        }
        if (outcome != Outcome.OK) {
            tmp.delete()
            return outcome
        }
        val saved = try {
            publish(ctx, tmp, p.name)
        } catch (e: Exception) {
            false
        }
        tmp.delete()
        return if (saved) Outcome.OK else Outcome.FAILED
    }

    private fun render(
        ctx: Context,
        p: Project,
        layers: List<ShapeLayer>,
        out: File,
        cancel: AtomicBoolean,
        onProgress: (Int) -> Unit
    ): Outcome {
        val fps = p.fps.coerceIn(1, 60)
        var w = p.width.coerceAtLeast(2)
        var h = p.height.coerceAtLeast(2)
        val big = max(w, h)
        if (big > MAX_SIDE) {
            val s = MAX_SIDE.toFloat() / big
            w = (w * s).toInt()
            h = (h * s).toInt()
        }
        // H.264 exige dimensões pares
        w = (w and 1.inv()).coerceAtLeast(2)
        h = (h and 1.inv()).coerceAtLeast(2)

        val total = (layers.maxOfOrNull { it.start + it.duration } ?: p.layerSeconds.toFloat())
            .coerceAtLeast(1f)
        val frames = ceil(total * fps).toInt().coerceAtLeast(1)
        val bitrate = (w.toLong() * h * fps * 0.1).toLong().coerceIn(1_000_000L, 40_000_000L).toInt()
        val outW = w
        val outH = h
        val side = max(outW, outH)
        val report = onProgress

        onProgress(0)

        // O áudio é mixado numa thread própria, EM PARALELO ao render do vídeo (Claude Engine)
        val hasSound = layers.any {
            (it.kind == LayerKind.VIDEO || it.kind == LayerKind.AUDIO) && !it.muted && it.volume > 0.001f && it.uri != null
        }
        var audioTask: FutureTask<EncoderPipeline.Audio?>? = null
        if (hasSound) {
            val task = FutureTask<EncoderPipeline.Audio?>(Callable<EncoderPipeline.Audio?> {
                val aac = try {
                    AudioMix.build(ctx, layers, total, cancel)
                } catch (e: Exception) {
                    null
                }
                if (aac == null) {
                    null
                } else {
                    EncoderPipeline.Audio(
                        aac.format,
                        aac.packets.map { EncoderPipeline.Packet(it.data, it.ptsUs, it.flags) }
                    )
                }
            })
            val t = Thread(task, "Claude-audio")
            t.isDaemon = true
            t.start()
            audioTask = task
        }

        // Fontes de pixels (imagem, texto, vídeo)
        val sources = HashMap<String, MediaSource>()
        val fillBitmaps = HashMap<String, Bitmap>()
        val feeds = ArrayList<VideoFeed>()

        try {
            for (l in layers) {
                if ((l.kind == LayerKind.SHAPE || l.kind == LayerKind.IMAGE || l.kind == LayerKind.VIDEO) && l.fillMode == 3) {
                    val u = l.fillUri
                    if (u != null) {
                        val s = ImageSource(l.id)
                        if (s.load(ctx, Uri.parse(u), 2048)) s.bitmap?.let { fillBitmaps[l.id] = it }
                    }
                }
                when (l.kind) {
                    LayerKind.TEXT -> {
                        val s = TextSource(l.id)
                        s.render(l.text, l.color)
                        sources[l.id] = s
                    }
                    LayerKind.IMAGE -> {
                        val u = l.uri ?: continue
                        val s = ImageSource(l.id)
                        if (s.load(ctx, Uri.parse(u), 4096)) sources[l.id] = s
                    }
                    LayerKind.VIDEO -> {
                        val u = l.uri ?: continue
                        val s = VideoSource(ctx, l.id, Uri.parse(u))
                        if (s.open()) {
                            sources[l.id] = s
                            feeds.add(VideoFeed(l, s, s.newStream(RING_SIZE)))
                        } else {
                            s.release()
                        }
                    }
                    else -> Unit
                }
            }

            // Decode-ahead: cada vídeo ganha uma thread que prepara os próximos quadros enquanto a GPU desenha
            for (feed in feeds) {
                val l = feed.layer
                feed.prefetch = Prefetcher<Bitmap>("Claude-decode", frames, PREFETCH_DEPTH) { i ->
                    val t = i.toFloat() / fps
                    if (t < l.start || t >= l.start + l.duration) {
                        null
                    } else {
                        val us = (l.sourceTime(t) * 1_000_000f).toLong().coerceAtLeast(0L)
                        val st = feed.stream
                        var f: Bitmap? = null
                        var streamed = false
                        if (st != null && !st.failed) {
                            f = st.frameAt(us, side)
                            streamed = !st.failed
                        }
                        // sem decodificador sequencial (ou ele falhou): método antigo, mais lento
                        if (!streamed) f = feed.src.frameSync(us, side, true)
                        f
                    }
                }.start()
            }

            val drawer = GlDrawer()
            val renderer = object : EncoderPipeline.Renderer {
                override fun init() {
                    check(drawer.init()) { "shader" }
                }

                override fun drawFrame(index: Int) {
                    // na exportação os efeitos podem usar mais amostras (ex.: desfoque de movimento)
                    EffectRegistry.exporting.set(true)
                    val t = index.toFloat() / fps
                    // um item por quadro, sempre em ordem; null = o quadro anterior ainda vale
                    for (feed in feeds) {
                        val f = feed.prefetch?.take(index)
                        if (f != null) feed.src.setFrame(f)
                    }
                    // Aplica os keyframes/curvas em TODAS as camadas, grupos inclusive, como o preview faz
                    // em setTime. buildSnaps só chama [snap] para camadas de objeto; o grupo é montado
                    // direto a partir dos próprios valores, então sem isto ele ficava parado no vídeo.
                    for (l in layers) l.applyTime(t)
                    LayerLinks.update(layers, p.width.toFloat() / p.height.coerceAtLeast(1))
                    // fim exclusivo: dois clipes colados nunca aparecem juntos no mesmo quadro
                    val snaps = buildSnaps(
                        layers,
                        visible = { it.shown && t >= it.start && t < it.start + it.duration },
                        snap = { l ->
                            var src: MediaSource? = null
                            var ok = true
                            if (l.kind != LayerKind.SHAPE) {
                                src = sources[l.id]
                                if (src == null) ok = false
                                else {
                                    if (src is TextSource) src.update(l.text, l.color)
                                    if (src.bitmap == null) ok = false
                                }
                            }
                            if (ok && !l.isNull) l.toSnap(src, fillBitmaps[l.id]) else null
                        }
                    )
                    drawer.draw(FrameSnap(p.background, snaps), outW, outH)
                }

                override fun release() {
                    drawer.release()
                }
            }
            val listener = object : EncoderPipeline.Listener {
                override fun onProgress(percent: Int) {
                    report(percent)
                }

                override fun isCancelled(): Boolean = cancel.get()
            }

            val cfg = EncoderPipeline.Config()
            cfg.width = outW
            cfg.height = outH
            cfg.fps = fps
            cfg.frames = frames
            cfg.bitrate = bitrate
            cfg.outPath = out.absolutePath

            val res = EncoderPipeline.run(cfg, renderer, audioTask, listener)
            return if (res == EncoderPipeline.Result.CANCELLED) Outcome.CANCELLED else Outcome.OK
        } finally {
            audioTask?.cancel(true)
            for (feed in feeds) feed.prefetch?.closeAndWait(2000)
            for (feed in feeds) feed.stream?.release()
            sources.values.forEach { it.release() }
        }
    }

    /** Copia o MP4 pronto para a galeria (Filmes/MoveMotion). */
    private fun publish(ctx: Context, src: File, projectName: String): Boolean {
        val safe = projectName.replace(Regex("[^A-Za-z0-9 _-]"), "_").trim().ifEmpty { "MoveMotion" }
        val fileName = "$safe-${System.currentTimeMillis()}.mp4"

        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/MoveMotion")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = ctx.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            return try {
                val output = resolver.openOutputStream(uri) ?: throw IllegalStateException()
                output.use { o -> src.inputStream().use { it.copyTo(o) } }
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                false
            }
        }

        val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: return false
        dir.mkdirs()
        src.copyTo(File(dir, fileName), overwrite = true)
        return true
    }
}

/** Mixagem do áudio dos clipes (vídeo e áudio) em PCM 44,1 kHz estéreo e codificação em AAC. */
internal object AudioMix {

    const val RATE = 44100
    private const val TIMEOUT_US = 10_000L

    class Packet(val data: ByteArray, val ptsUs: Long, val flags: Int)

    class Aac(val format: MediaFormat, val packets: List<Packet>)

    private class ShortBuf {
        var a = ShortArray(1 shl 16)
        var n = 0
        fun add(v: Short) {
            if (n == a.size) a = a.copyOf(n * 2)
            a[n++] = v
        }
    }

    /** Devolve null se nenhum clipe tem som (o MP4 sai sem trilha de áudio). */
    fun build(ctx: Context, layers: List<ShapeLayer>, totalSec: Float, cancel: AtomicBoolean): Aac? {
        val audible = layers.filter {
            (it.kind == LayerKind.VIDEO || it.kind == LayerKind.AUDIO) && !it.muted && it.volume > 0.001f && it.uri != null
        }
        if (audible.isEmpty()) return null
        val totalFrames = (totalSec * RATE).toInt()
        val mix = IntArray(totalFrames * 2)
        var any = false
        // decodifica até 2 clipes ao mesmo tempo (em lotes, para não estourar a memória)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(minOf(2, audible.size))
        try {
            for (batch in audible.chunked(2)) {
                if (cancel.get()) return null
                val jobs = batch.map { l ->
                    pool.submit(java.util.concurrent.Callable<ShortArray?> {
                        if (cancel.get()) null else decode(ctx, Uri.parse(l.uri), l.srcStart, l.duration * l.speed)
                    })
                }
                for ((idx, l) in batch.withIndex()) {
                    val pcm = jobs[idx].get() ?: continue
                    any = true
                    val srcFrames = pcm.size / 2
                    val outFrames = (l.duration * RATE).toInt()
                    val startFrame = (l.start * RATE).toInt()
                    for (i in 0 until outFrames) {
                        val di = startFrame + i
                        if (di >= totalFrames) break
                        val pos = i * l.speed.toDouble()
                        val i0 = pos.toInt()
                        if (i0 >= srcFrames - 1) break
                        val f = (pos - i0).toFloat()
                        for (c in 0..1) {
                            val a0 = pcm[i0 * 2 + c].toInt()
                            val b0 = pcm[(i0 + 1) * 2 + c].toInt()
                            mix[di * 2 + c] += ((a0 + (b0 - a0) * f) * l.volume).toInt()
                        }
                    }
                }
            }
        } finally {
            pool.shutdownNow()
        }
        if (!any) return null
        return encode(mix)
    }

    /** Decodifica o trecho [startSec, startSec+lenSec) da fonte para PCM estéreo em [RATE]. */
    private fun decode(ctx: Context, uri: Uri, startSec: Float, lenSec: Float): ShortArray? {
        val ex = MediaExtractor()
        var dec: MediaCodec? = null
        try {
            ex.setDataSource(ctx, uri, null)
            var track = -1
            for (i in 0 until ex.trackCount) {
                val m = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                if (m.startsWith("audio/")) {
                    track = i
                    break
                }
            }
            if (track < 0) return null
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return null
            val startUs = (startSec * 1_000_000f).toLong()
            val endUs = startUs + (lenSec * 1_000_000f).toLong()
            ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val d = MediaCodec.createDecoderByType(mime)
            dec = d
            d.configure(fmt, null, null, 0)
            d.start()

            var rate = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else RATE
            var ch = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
            val out = ShortBuf()
            val info = MediaCodec.BufferInfo()
            var inDone = false
            var outDone = false
            var idle = 0
            while (!outDone && idle < 600) {
                var progressed = false
                if (!inDone) {
                    val ii = d.dequeueInputBuffer(TIMEOUT_US)
                    if (ii >= 0) {
                        progressed = true
                        val ib = d.getInputBuffer(ii)
                        val size = if (ib != null) ex.readSampleData(ib, 0) else -1
                        val t = ex.sampleTime
                        if (size < 0 || t > endUs) {
                            d.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            d.queueInputBuffer(ii, 0, size, t, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = d.dequeueOutputBuffer(info, TIMEOUT_US)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = d.outputFormat
                    if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    progressed = true
                } else if (oi >= 0) {
                    progressed = true
                    val ob = d.getOutputBuffer(oi)
                    if (ob != null && info.size > 0) {
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        val sb = ob.order(ByteOrder.nativeOrder()).asShortBuffer()
                        val samples = ShortArray(sb.remaining())
                        sb.get(samples)
                        val chs = ch.coerceAtLeast(1)
                        val frames = samples.size / chs
                        for (f in 0 until frames) {
                            val tUs = info.presentationTimeUs + f * 1_000_000L / rate
                            if (tUs < startUs || tUs >= endUs) continue
                            val l = samples[f * chs]
                            val r = if (chs >= 2) samples[f * chs + 1] else l
                            out.add(l)
                            out.add(r)
                        }
                    }
                    d.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                }
                if (progressed) idle = 0 else idle++
            }

            val frames = out.n / 2
            if (frames == 0) return null
            if (rate == RATE) return out.a.copyOf(frames * 2)
            // reamostragem linear para 44,1 kHz
            val outFrames = (frames.toLong() * RATE / rate).toInt()
            val res = ShortArray(outFrames * 2)
            for (i in 0 until outFrames) {
                val pos = i.toDouble() * rate / RATE
                val i0 = pos.toInt().coerceAtMost(frames - 1)
                val i1 = (i0 + 1).coerceAtMost(frames - 1)
                val f = (pos - i0).toFloat()
                for (c in 0..1) {
                    val a = out.a[i0 * 2 + c].toInt()
                    val b = out.a[i1 * 2 + c].toInt()
                    res[i * 2 + c] = (a + (b - a) * f).toInt().toShort()
                }
            }
            return res
        } catch (e: Exception) {
            return null
        } finally {
            try {
                dec?.stop()
            } catch (e: Exception) {
            }
            try {
                dec?.release()
            } catch (e: Exception) {
            }
            ex.release()
        }
    }

    private fun encode(mix: IntArray): Aac? {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
            val packets = ArrayList<Packet>()
            var outFormat: MediaFormat? = null
            val info = MediaCodec.BufferInfo()
            var pos = 0
            var inDone = false
            var outDone = false
            var idle = 0
            while (!outDone && idle < 600) {
                var progressed = false
                if (!inDone) {
                    val ii = enc.dequeueInputBuffer(TIMEOUT_US)
                    val ib = if (ii >= 0) enc.getInputBuffer(ii) else null
                    if (ii >= 0 && ib != null) {
                        progressed = true
                        ib.clear()
                        val n = minOf(ib.remaining() / 2, mix.size - pos)
                        val ptsUs = (pos / 2).toLong() * 1_000_000L / RATE
                        if (n <= 0) {
                            enc.queueInputBuffer(ii, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            val sb = ib.order(ByteOrder.nativeOrder()).asShortBuffer()
                            for (k in 0 until n) sb.put(mix[pos + k].coerceIn(-32768, 32767).toShort())
                            enc.queueInputBuffer(ii, 0, n * 2, ptsUs, 0)
                            pos += n
                        }
                    }
                }
                val oi = enc.dequeueOutputBuffer(info, TIMEOUT_US)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    outFormat = enc.outputFormat
                    progressed = true
                } else if (oi >= 0) {
                    progressed = true
                    val ob = enc.getOutputBuffer(oi)
                    if (ob != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val data = ByteArray(info.size)
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        ob.get(data)
                        packets.add(Packet(data, info.presentationTimeUs, info.flags))
                    }
                    enc.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                }
                if (progressed) idle = 0 else idle++
            }
            val f = outFormat ?: return null
            return Aac(f, packets)
        } finally {
            try {
                enc.stop()
            } catch (e: Exception) {
            }
            enc.release()
        }
    }
}
