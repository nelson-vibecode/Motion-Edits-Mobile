package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import kotlin.math.max

/** Fonte de pixels de uma camada (imagem, quadro de vídeo ou texto). A GL lê [bitmap] e [version]. */
abstract class MediaSource(val id: String) {
    @Volatile
    var bitmap: Bitmap? = null

    @Volatile
    var version = 0

    fun setFrame(b: Bitmap) {
        bitmap = b
        version++
    }

    open fun release() {}
}

class ImageSource(id: String) : MediaSource(id) {
    var aspect = 1f

    fun load(ctx: Context, uri: Uri, maxSide: Int = 2048): Boolean {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            var bmp = ctx.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return false
            val rot = exifRotation(ctx, uri)
            if (rot != 0) {
                val m = Matrix().apply { postRotate(rot.toFloat()) }
                bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            }
            aspect = bmp.width.toFloat() / bmp.height
            setFrame(bmp)
            true
        } catch (e: Exception) {
            false
        } catch (e: OutOfMemoryError) {
            false
        }
    }

    private fun exifRotation(ctx: Context, uri: Uri): Int {
        if (Build.VERSION.SDK_INT < 24) return 0
        return try {
            ctx.contentResolver.openInputStream(uri)?.use { s ->
                when (ExifInterface(s).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
        } catch (e: Exception) {
            0
        }
    }
}

class TextSource(id: String) : MediaSource(id) {
    var aspect = 1f
    private var lastText: String? = null
    private var lastColor = 0

    /** Redesenha só se o texto ou a cor mudaram (cor animada pela sala Cor). */
    fun update(text: String, color: Int) {
        if (text != lastText || color != lastColor) render(text, color)
    }

    fun render(text: String, color: Int) {
        lastText = text
        lastColor = color
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color or (0xFF shl 24)
            textSize = 160f
            typeface = Typeface.DEFAULT_BOLD
        }
        val lines = (if (text.isEmpty()) " " else text).split("\n")
        val fm = paint.fontMetrics
        val lineH = fm.descent - fm.ascent
        val widthPx = (lines.maxOf { paint.measureText(it) } + 40f).toInt().coerceIn(40, 4096)
        val heightPx = (lineH * lines.size + 40f).toInt().coerceIn(40, 4096)
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        lines.forEachIndexed { i, line ->
            c.drawText(line, 20f, 20f - fm.ascent + i * lineH, paint)
        }
        aspect = widthPx.toFloat() / heightPx
        setFrame(bmp)
    }
}

/**
 * Vídeo: quadros pedidos por tempo. No preview a busca roda numa thread própria e só o pedido
 * mais recente é atendido (rolar a timeline não enfileira trabalho). Na exportação usa [frameSync].
 */
class VideoSource(
    private val ctx: Context,
    id: String,
    private val uri: Uri
) : MediaSource(id) {

    var durationSec = 0f
        private set
    var aspect = 16f / 9f
        private set

    /** Chamado (em thread de fundo) quando chega um quadro novo. */
    var onFrame: (() -> Unit)? = null

    private var retriever: MediaMetadataRetriever? = null
    private val lock = Any()
    private var wantedUs = -1L
    private var wantedSide = 1280
    private var busy = false
    private var thread: HandlerThread? = null
    private var handler: Handler? = null

    // decodificador sequencial do preview (criado na thread de fundo no primeiro pedido)
    private var rotation = 0
    private var stream: VideoStream? = null
    private var streamTried = false

    fun open(): Boolean = try {
        val r = MediaMetadataRetriever()
        r.setDataSource(ctx, uri)
        retriever = r
        rotation = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        val d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        durationSec = d / 1000f
        val first = frameSync(0L, 1280, false)
        if (first != null) {
            aspect = first.width.toFloat() / first.height
            setFrame(first)
        }
        first != null
    } catch (e: Exception) {
        false
    }

    /** Busca um quadro agora (bloqueia). [accurate] = quadro exato em vez do keyframe mais próximo. */
    fun frameSync(us: Long, side: Int, accurate: Boolean): Bitmap? {
        val r = retriever ?: return null
        val opt = if (accurate) {
            MediaMetadataRetriever.OPTION_CLOSEST
        } else {
            MediaMetadataRetriever.OPTION_CLOSEST_SYNC
        }
        return try {
            val full = r.getFrameAtTime(us.coerceAtLeast(0L), opt) ?: return null
            val big = max(full.width, full.height)
            if (big > side) {
                val s = side.toFloat() / big
                val scaled = Bitmap.createScaledBitmap(
                    full, (full.width * s).toInt().coerceAtLeast(1), (full.height * s).toInt().coerceAtLeast(1), true
                )
                if (scaled !== full) full.recycle()
                scaled
            } else {
                full
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Pede o quadro do instante [us] (microssegundos da fonte); só o último pedido vale. */
    fun request(us: Long, side: Int) {
        synchronized(lock) {
            wantedUs = us
            wantedSide = side
            if (busy) return
            busy = true
        }
        if (handler == null) {
            val t = HandlerThread("MoveMotion-video-$id").also { it.start() }
            thread = t
            handler = Handler(t.looper)
        }
        handler?.post(worker)
    }

    private fun nextWanted(): Long = synchronized(lock) {
        val us = wantedUs
        if (us < 0) busy = false
        wantedUs = -1L
        us
    }

    /** Decodificador sequencial; se não abrir (ou falhar depois) o preview usa o método antigo. */
    private fun ensureStream(): VideoStream? {
        stream?.let { return it }
        if (streamTried) return null
        streamTried = true
        val st = VideoStream(ctx, uri, rotation)
        if (!st.open()) {
            st.release()
            return null
        }
        stream = st
        return st
    }

    private val worker = Runnable {
        while (true) {
            val us = nextWanted()
            if (us < 0) break
            val side = wantedSide
            var b: Bitmap? = null
            var streamed = false
            val st = ensureStream()
            if (st != null) {
                b = st.frameAt(us, side)
                if (st.failed) {
                    stream = null
                    st.release()
                } else {
                    streamed = true
                }
            }
            if (!streamed) b = frameSync(us, side, false)
            if (b != null) {
                setFrame(b)
                onFrame?.invoke()
            }
        }
    }

    /** Decodificador sequencial exclusivo (exportação com decode-ahead). Null se não abrir. */
    fun newStream(ringSize: Int): VideoStream? {
        val st = VideoStream(ctx, uri, rotation, ringSize)
        if (!st.open()) {
            st.release()
            return null
        }
        return st
    }

    override fun release() {
        onFrame = null
        try {
            stream?.release()
        } catch (e: Exception) {
        }
        stream = null
        try {
            thread?.quitSafely()
        } catch (e: Exception) {
        }
        try {
            retriever?.release()
        } catch (e: Exception) {
        }
        retriever = null
    }
}

/** Duração (s) de um arquivo de áudio, ou 0 se não der para ler. */
fun audioDurationSec(ctx: Context, uri: Uri): Float = try {
    val r = MediaMetadataRetriever()
    r.setDataSource(ctx, uri)
    val d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    r.release()
    d / 1000f
} catch (e: Exception) {
    0f
}

/**
 * Som do preview. Um MediaPlayer por clipe de áudio/vídeo, SEMPRE alinhado com a agulha da timeline:
 *  - o player é preparado antes (clipes que começam em até 1,5 s, e os que estão sob a agulha com a
 *    reprodução parada), então apertar play não espera o preparo;
 *  - ao começar, vai para a posição certa AGORA (e não a de quando foi pedido) e só dá play depois do seek;
 *  - durante a reprodução, mede a deriva a cada 0,4 s e corrige o que passar de 90 ms;
 *  - pausar não destrói os players (ficam num pequeno pool e são reutilizados).
 */
class AudioPreview(private val ctx: Context) {

    private class Entry(val player: MediaPlayer, var layer: ShapeLayer) {
        var prepared = false
        var wantPlay = false
        var started = false
        var seeking = false
        var dead = false
        var speed = 1f
        var lastSeekMs = 0L
        var lastUsedMs = 0L
    }

    private val entries = HashMap<String, Entry>()
    private val touched = HashSet<String>()
    private var lastTime = 0f
    private var lastTimeNanos = 0L
    private var playingNow = false

    /** Chamar a cada quadro (reprodução) e ao pausar/tocar, com o instante atual da timeline. */
    fun update(layers: List<ShapeLayer>, time: Float, playing: Boolean) {
        val now = SystemClock.elapsedRealtime()
        playingNow = playing
        lastTime = time
        lastTimeNanos = System.nanoTime()
        touched.clear()
        for (l in layers) {
            if (l.kind != LayerKind.VIDEO && l.kind != LayerKind.AUDIO) continue
            val uri = l.uri ?: continue
            if (l.muted) continue
            val inRange = time >= l.start && time < l.start + l.duration
            val soon = playing && time < l.start && l.start - time <= PREWARM_S
            if (!inRange && !soon) continue
            var e = entries[l.id]
            if (e == null) {
                if (entries.size >= MAX_POOL && !makeRoom()) continue
                e = create(l, uri) ?: continue
            }
            e.layer = l
            e.lastUsedMs = now
            touched.add(l.id)
            if (inRange && playing) drive(e, now) else pauseEntry(e)
        }
        // quem não foi usado agora para; quem ficou parado muito tempo (ou quebrou) é liberado
        val it = entries.entries.iterator()
        while (it.hasNext()) {
            val en = it.next().value
            if (!touched.contains(en.layer.id)) {
                pauseEntry(en)
                if (en.dead || now - en.lastUsedMs > IDLE_RELEASE_MS) {
                    safeRelease(en.player)
                    it.remove()
                }
            }
        }
    }

    /** Pausa tudo mas mantém os players preparados para o próximo play. */
    fun pause() {
        for (e in entries.values) pauseEntry(e)
        playingNow = false
    }

    /** A agulha deu um salto (loop da timeline): confere a deriva já no próximo quadro. */
    fun resync() {
        for (e in entries.values) e.lastSeekMs = 0L
    }

    fun stopAll() {
        for (e in entries.values) safeRelease(e.player)
        entries.clear()
    }

    fun release() = stopAll()

    // ---- Internos ----

    private fun drive(e: Entry, now: Long) {
        e.wantPlay = true
        if (!e.prepared || e.dead) return
        if (e.seeking && now - e.lastSeekMs > SEEK_TIMEOUT_MS) e.seeking = false
        if (!e.started) {
            if (!e.seeking) seek(e) // o play vem quando o seek terminar
            return
        }
        applySpeed(e)
        if (e.seeking || now - e.lastSeekMs < RESEEK_GAP_MS) return
        val pos = try {
            e.player.currentPosition
        } catch (ex: Exception) {
            e.dead = true
            return
        }
        if (Math.abs(pos - expectedMs(e)) > DRIFT_MS) seek(e)
    }

    private fun pauseEntry(e: Entry) {
        e.wantPlay = false
        if (e.started) {
            try {
                if (e.player.isPlaying) e.player.pause()
            } catch (ex: Exception) {
                e.dead = true
            }
            e.started = false
        }
    }

    /** Posição (ms) da fonte que está tocando AGORA na agulha, com uma pequena folga da latência de saída. */
    private fun expectedMs(e: Entry): Int {
        val t = if (playingNow) lastTime + (System.nanoTime() - lastTimeNanos) / 1_000_000_000f else lastTime
        return (e.layer.sourceTime(t) * 1000f + LEAD_MS).toInt().coerceAtLeast(0)
    }

    private fun seek(e: Entry) {
        val ms = expectedMs(e)
        e.seeking = true
        e.lastSeekMs = SystemClock.elapsedRealtime()
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                e.player.seekTo(ms.toLong(), MediaPlayer.SEEK_CLOSEST)
            } else {
                e.player.seekTo(ms)
            }
        } catch (ex: Exception) {
            e.seeking = false
            e.dead = true
        }
    }

    private fun applySpeed(e: Entry) {
        if (Build.VERSION.SDK_INT < 23 || !e.started) return
        val sp = e.layer.speed
        if (sp == e.speed) return
        try {
            e.player.playbackParams = PlaybackParams().setSpeed(sp)
            e.speed = sp
        } catch (ex: Exception) {
            e.speed = sp // aparelho recusou essa velocidade: não insiste
        }
    }

    private fun create(l: ShapeLayer, uri: String): Entry? {
        val mp = MediaPlayer()
        val e = Entry(mp, l)
        try {
            if (Build.VERSION.SDK_INT >= 21) {
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                )
            }
            mp.setDataSource(ctx, Uri.parse(uri))
            mp.setOnPreparedListener {
                e.prepared = true
                if (e.wantPlay) seek(e)
            }
            mp.setOnSeekCompleteListener {
                e.seeking = false
                if (e.wantPlay) {
                    try {
                        if (!mp.isPlaying) mp.start()
                        e.started = true
                        applySpeed(e)
                    } catch (ex: Exception) {
                        e.dead = true
                    }
                }
            }
            mp.setOnErrorListener { _, _, _ ->
                e.dead = true
                true
            }
            mp.prepareAsync()
        } catch (ex: Exception) {
            safeRelease(mp)
            return null
        }
        entries[l.id] = e
        return e
    }

    /** Abre uma vaga no pool soltando o player mais antigo que não está em uso agora. */
    private fun makeRoom(): Boolean {
        var victim: Entry? = null
        for (en in entries.values) {
            if (touched.contains(en.layer.id)) continue
            if (victim == null || en.lastUsedMs < victim.lastUsedMs) victim = en
        }
        val v = victim ?: return false
        safeRelease(v.player)
        entries.remove(v.layer.id)
        return true
    }

    private fun safeRelease(p: MediaPlayer) {
        try {
            p.release()
        } catch (ex: Exception) {
        }
    }

    private companion object {
        const val PREWARM_S = 1.5f
        const val MAX_POOL = 6
        const val DRIFT_MS = 90
        const val RESEEK_GAP_MS = 400L
        const val SEEK_TIMEOUT_MS = 1500L
        const val IDLE_RELEASE_MS = 10_000L
        const val LEAD_MS = 40f
    }
}

/** Cria e guarda as fontes de pixels de cada camada (carrega imagem/vídeo em segundo plano). */
class MediaHub(
    private val ctx: Context,
    private val onReady: () -> Unit,
    /** Uma fonte terminou de carregar (thread principal): o quadro precisa ser remontado. */
    private val onLoaded: () -> Unit = onReady
) {

    private val sources = HashMap<String, MediaSource>()
    private val loading = HashSet<String>()

    // imagens de preenchimento das formas: id da camada -> (uri, bitmap)
    private val fills = HashMap<String, Pair<String, Bitmap>>()
    private val fillLoading = HashSet<String>()
    private val main = Handler(ctx.mainLooper)

    /** Lado maior (px) dos quadros de vídeo no preview: FULL / 1/2 / 1/4. */
    var previewSide = 1920

    fun put(id: String, s: MediaSource) {
        sources[id] = s
        if (s is VideoSource) s.onFrame = { onReady() }
    }

    fun get(l: ShapeLayer): MediaSource? {
        if (l.kind == LayerKind.SHAPE || l.kind == LayerKind.AUDIO || l.kind == LayerKind.GROUP) return null
        sources[l.id]?.let {
            if (it is TextSource) it.update(l.text, l.color)
            return it
        }
        if (l.kind == LayerKind.TEXT) {
            val s = TextSource(l.id)
            s.render(l.text, l.color)
            sources[l.id] = s
            return s
        }
        val uriStr = l.uri ?: return null
        if (!loading.add(l.id)) return null
        val kind = l.kind
        val id = l.id
        Thread {
            val uri = Uri.parse(uriStr)
            val s: MediaSource? = if (kind == LayerKind.IMAGE) {
                ImageSource(id).takeIf { it.load(ctx, uri) }
            } else {
                VideoSource(ctx, id, uri).takeIf { it.open() }
            }
            main.post {
                loading.remove(id)
                if (s != null) {
                    put(id, s)
                    onLoaded()
                }
            }
        }.start()
        return null
    }

    /** Imagem que preenche a forma [l] (null enquanto carrega ou se não houver). */
    fun fillBitmap(l: ShapeLayer): Bitmap? {
        if (l.fillMode != 3 || l.kind == LayerKind.TEXT || l.kind == LayerKind.AUDIO || l.kind == LayerKind.GROUP) return null
        val uriStr = l.fillUri ?: return null
        fills[l.id]?.let { if (it.first == uriStr) return it.second }
        val key = l.id + "|" + uriStr
        if (!fillLoading.add(key)) return null
        val id = l.id
        Thread {
            val s = ImageSource(id)
            val ok = s.load(ctx, Uri.parse(uriStr), 2048)
            val bmp = s.bitmap
            main.post {
                fillLoading.remove(key)
                if (ok && bmp != null) {
                    fills[id] = uriStr to bmp
                    onLoaded()
                }
            }
        }.start()
        return null
    }

    /** Texto mudou (texto, cor ou desfazer): refaz o bitmap. */
    fun refreshText(l: ShapeLayer) {
        if (l.kind != LayerKind.TEXT) return
        val s = sources[l.id] as? TextSource ?: return
        s.render(l.text, l.color)
    }

    fun textAspect(l: ShapeLayer): Float = (sources[l.id] as? TextSource)?.aspect ?: 1f

    fun drop(id: String) {
        fills.remove(id)
        sources.remove(id)?.release()
    }

    fun release() {
        fills.clear()
        sources.values.forEach { it.release() }
        sources.clear()
    }
}
