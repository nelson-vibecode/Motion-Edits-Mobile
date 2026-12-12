package com.edition.mynative.movemotion.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Claude FX — motor de efeitos do MoveMotion, feito pelo Claude (Anthropic).
 *
 * Os efeitos rodam FORA da thread da interface e da thread do GL, para o editor nunca travar:
 *  - uma fila de trabalho própria, de prioridade de fundo, com "o mais novo vence" por chave: se você
 *    arrasta um controle e pede 30 versões, só a última é calculada (as velhas são puladas);
 *  - o cálculo pesado fica na lib C++ (libmmfx), que divide cada efeito em faixas processadas em
 *    paralelo por várias threads de prioridade baixa; efeitos de cor viram uma passada só;
 *  - resultados ficam num cache (por camada + versão da imagem + efeitos + escala): se nada mudou,
 *    o custo é zero; o cache tem limite de memória e descarta os mais antigos;
 *  - imagens muito grandes são reduzidas antes (o resultado traz o fator para o chamador esticar de volta);
 *  - o chamador recebe o resultado na thread principal e só então sobe a textura: nada espera nada.
 *
 * Uso típico:
 *   EffectsEngine.peek(...)?.let { usa(it) } ?: EffectsEngine.submit(...) { usa(it) }
 * Se a lib nativa não carregar, [available] é false e o editor segue sem esses efeitos (não quebra).
 */
object EffectsEngine {

    const val TAG = "ClaudeFx"

    /** Resultado de um efeito: [bitmap] já com as bordas extras ([padX], [padY]) para não cortar o desfoque. */
    class Result(
        val bitmap: Bitmap,
        val padX: Int,
        val padY: Int,
        /** Tamanho processado / tamanho original (1 = sem redução). */
        val factor: Float,
        val srcW: Int,
        val srcH: Int
    ) {
        val bytes: Long get() = bitmap.allocationByteCount.toLong()
    }

    val available: Boolean get() = FxNative.ok

    /** Memória máxima do cache de resultados (padrão 64 MB). */
    @Volatile
    var cacheLimitBytes: Long = 64L * 1024 * 1024

    private var handle = 0L
    private val tickets = ConcurrentHashMap<String, AtomicInteger>()
    private val cache = LinkedHashMap<String, Result>(16, 0.75f, true)
    private var cacheBytes = 0L
    private val main = Handler(Looper.getMainLooper())

    private val executor by lazy {
        Executors.newSingleThreadExecutor { r ->
            Thread({
                try {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                } catch (_: RuntimeException) {
                }
                r.run()
            }, "MoveMotion-FX")
        }
    }

    private fun ensureHandle(): Long {
        if (handle == 0L && FxNative.ok) {
            // quantas threads e em quais núcleos: escolha manual do usuário (FxSettings) ou leitura do processador
            handle = FxNative.nCreate(FxSettings.effectiveThreads(), FxSettings.effectiveMask())
        }
        return handle
    }

    private fun cacheKey(key: String, version: Int, stack: FxStack, scale: Float, maxPixels: Int) =
        "$key|$version|${stack.hash()}|$scale|$maxPixels"

    /** Resultado já pronto no cache (ou null). Não calcula nada. */
    fun peek(key: String, version: Int, stack: FxStack, scale: Float = 1f, maxPixels: Int = DEFAULT_MAX_PIXELS): Result? =
        synchronized(cache) { cache[cacheKey(key, version, stack, scale, maxPixels)] }

    /**
     * Pede os efeitos de [stack] sobre [src]. [key] identifica a camada (a versão mais nova da mesma chave
     * cancela as anteriores). [version] muda sempre que a imagem de origem muda. [onDone] roda na thread
     * principal. Retorna false se não há o que fazer (lib indisponível ou pilha vazia).
     *
     * O bitmap [src] só pode ser lido durante o cálculo: não o recicle nem o altere até [onDone].
     */
    fun submit(
        key: String,
        src: Bitmap,
        version: Int,
        stack: FxStack,
        scale: Float = 1f,
        maxPixels: Int = DEFAULT_MAX_PIXELS,
        onDone: (Result) -> Unit
    ): Boolean {
        if (!FxNative.ok || stack.isEmpty || src.isRecycled) return false
        val ck = cacheKey(key, version, stack, scale, maxPixels)
        synchronized(cache) { cache[ck] }?.let { hit ->
            main.post { onDone(hit) }
            return true
        }
        val mine = tickets.getOrPut(key) { AtomicInteger() }.incrementAndGet()
        executor.execute {
            // chegou outro pedido da mesma chave enquanto esperava na fila: este já é velho
            if (tickets[key]?.get() != mine || src.isRecycled) return@execute
            val res = try {
                process(src, stack, scale, maxPixels)
            } catch (e: Throwable) { // inclui OutOfMemoryError: o editor continua sem o efeito
                Log.w(TAG, "efeito falhou: $e")
                null
            } ?: return@execute
            store(ck, res)
            if (tickets[key]?.get() == mine) main.post { onDone(res) }
        }
        return true
    }

    /** Cancela o que estiver na fila ou calculando para essa chave. */
    fun cancel(key: String) {
        tickets[key]?.incrementAndGet()
    }

    /** Esquece os resultados guardados (por exemplo ao fechar o projeto). */
    fun clearCache() {
        synchronized(cache) {
            cache.clear()
            cacheBytes = 0L
        }
    }

    /** Recria as threads do motor (depois de mudar a quantidade nas configurações). */
    fun restart() {
        if (!FxNative.ok) return
        executor.execute {
            if (handle != 0L) {
                FxNative.nDestroy(handle)
                handle = 0L
            }
        }
        clearCache()
    }

    /** Libera a memória dos buffers do motor (chamar quando o editor ficar parado). */
    fun trim() {
        if (!FxNative.ok) return
        executor.execute { if (handle != 0L) FxNative.nTrim(handle) }
    }

    private fun store(ck: String, r: Result) {
        synchronized(cache) {
            cache.put(ck, r)?.let { cacheBytes -= it.bytes }
            cacheBytes += r.bytes
            val iter = cache.entries.iterator()
            // descarta os menos usados; o resultado novo fica sempre
            while (cacheBytes > cacheLimitBytes && cache.size > 1 && iter.hasNext()) {
                val e = iter.next()
                if (e.value === r) continue
                cacheBytes -= e.value.bytes
                iter.remove()
            }
        }
    }

    private fun process(src: Bitmap, stack: FxStack, scale: Float, maxPixels: Int): Result? {
        val h = ensureHandle()
        if (h == 0L) return null
        val w0 = src.width
        val h0 = src.height
        var factor = 1f
        var work = src
        val px = w0.toLong() * h0
        if (px > maxPixels) {
            factor = sqrt(maxPixels.toFloat() / px)
            work = Bitmap.createScaledBitmap(src, max(1, (w0 * factor).toInt()), max(1, (h0 * factor).toInt()), true)
        }
        val s = scale * factor
        val pad = stack.margin(s)
        val input = if (pad == 0 && work.config == Bitmap.Config.ARGB_8888) {
            work
        } else {
            // ganha uma borda transparente (o desfoque e a sombra se espalham) e vira ARGB_8888
            val b = Bitmap.createBitmap(work.width + 2 * pad, work.height + 2 * pad, Bitmap.Config.ARGB_8888)
            Canvas(b).drawBitmap(work, pad.toFloat(), pad.toFloat(), null)
            b
        }
        val out = Bitmap.createBitmap(input.width, input.height, Bitmap.Config.ARGB_8888)
        val rc = FxNative.apply(h, input, out, stack.ops(), stack.params(), s)
        if (input !== work && input !== src) input.recycle()
        if (work !== src) work.recycle()
        if (rc != 0) {
            Log.w(TAG, "nApply retornou $rc")
            out.recycle()
            return null
        }
        return Result(out, pad, pad, factor, w0, h0)
    }

    const val DEFAULT_MAX_PIXELS = 1600 * 1600

    /**
     * Mede quanto cada efeito leva neste aparelho (imagem 1280x720). Demora alguns segundos: chame numa
     * thread de fundo. Devolve um texto pronto para mostrar.
     */
    fun benchmark(width: Int = 1280, height: Int = 720): String {
        if (!FxNative.ok) return "Claude FX indisponível (libmmfx não carregou)"
        val h = ensureHandle()
        if (h == 0L) return "Claude FX indisponível"
        val src = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(width * height)
        val cx = width / 2f
        val cy = height / 2f
        val rad = min(width, height) * 0.4f
        for (y in 0 until height) for (x in 0 until width) {
            val dx = x - cx
            val dy = y - cy
            val a = (((rad - sqrt(dx * dx + dy * dy)) / 8f + 0.5f).coerceIn(0f, 1f) * 255f).toInt()
            val r = (a * (x * 255 / width)) / 255
            val g = (a * (y * 255 / height)) / 255
            val b = (a * 200) / 255
            pixels[y * width + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        src.setPixels(pixels, 0, width, 0, 0, width, height)
        val dst = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val tests = listOf(
            "Cor (brilho+sépia+vinheta)" to FxStack(listOf(FxEffect.adjust(0.1f, 0.2f, 0.3f), FxEffect.sepia(0.5f), FxEffect.vignette(0.6f))),
            "Desfoque 8" to FxStack(listOf(FxEffect.blur(8f))),
            "Desfoque 30" to FxStack(listOf(FxEffect.blur(30f))),
            "Pixelizar 12" to FxStack(listOf(FxEffect.pixelate(12f))),
            "Brilho (glow) 30" to FxStack(listOf(FxEffect.glow(30f))),
            "Sombra 20" to FxStack(listOf(FxEffect.shadow(20f, 10f, 10f))),
            "Separar cores" to FxStack(listOf(FxEffect.rgbSplit(6f, 3f))),
            "Tudo junto" to FxStack(listOf(FxEffect.adjust(0.1f, 0.1f, 0.1f), FxEffect.blur(10f), FxEffect.glow(25f), FxEffect.shadow(15f, 8f, 8f)))
        )
        val sb = StringBuilder()
        sb.append(FxNative.nVersion()).append(" · ").append(FxNative.nThreads(h)).append(" threads\n")
        sb.append(CpuTopology.describe()).append('\n')
        sb.append("Imagem ${width}x$height\n\n")
        for ((name, stack) in tests) {
            FxNative.apply(h, src, dst, stack.ops(), stack.params(), 1f) // aquece
            val t0 = SystemClock.elapsedRealtimeNanos()
            val runs = 4
            repeat(runs) { FxNative.apply(h, src, dst, stack.ops(), stack.params(), 1f) }
            val ms = (SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000.0 / runs
            sb.append(String.format(java.util.Locale.US, "%-28s %6.1f ms\n", name, ms))
        }
        src.recycle()
        dst.recycle()
        Log.i(TAG, sb.toString())
        return sb.toString()
    }
}
