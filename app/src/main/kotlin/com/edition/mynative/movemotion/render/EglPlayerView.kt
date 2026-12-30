package com.edition.mynative.movemotion

import com.edition.mynative.movemotion.engine.GlContext
import android.content.Context
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.util.AttributeSet
import android.view.TextureView
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean

/** Uma camada visível no instante atual (posição/tamanho em frações da composição). */
data class LayerSnap(
    val type: ShapeType,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val color: Int,
    val opacity: Float = 1f,
    val borderColor: Int = 0,
    val borderWidth: Float = 0f,
    /** Graus, sentido horário. */
    val rotation: Float = 0f,
    /** Imagem/vídeo/texto; null = forma desenhada por [type]. */
    val source: MediaSource? = null,
    val adjB: Float = 0f,
    val adjC: Float = 1f,
    val adjS: Float = 1f,
    val sepia: Float = 0f,
    val invert: Float = 0f,
    val blur: Float = 0f,
    val pixel: Float = 0f,
    val vignette: Float = 0f,
    val z: Float = 0f,
    val rotX: Float = 0f,
    val rotY: Float = 0f,
    val skewX: Float = 0f,
    val skewY: Float = 0f,
    /** Parâmetros da forma (ver [ShapeParams]); null = forma padrão. */
    val sp: FloatArray? = null,
    /** Preenchimento: 0 nenhum, 1 sólido, 2 degradê, 3 imagem. */
    val fillMode: Int = 1,
    val color2: Int = 0,
    val gradAngle: Float = 0f,
    val gradRadial: Boolean = false,
    /** Imagem de preenchimento (null enquanto carrega), identificador dela e ajuste. */
    val fillBmp: android.graphics.Bitmap? = null,
    val fillId: Long = 0L,
    val fillFit: Int = 0,
    /** Opacidade só do preenchimento (formas) ou do texto. */
    val fillAlpha: Float = 1f,
    /** Grupo: se não for null, esta camada é um grupo desenhado fora da tela (ver [GroupSnap]). */
    val group: GroupSnap? = null,
    /** Curvar: ângulo total (graus) e cauda fixa (frações 0..1 da caixa). 0 = reta. */
    val bend: Float = 0f,
    val pivotX: Float = 0f,
    val pivotY: Float = 0.5f,
    /** Ponto fim da dobra (NaN = automático). */
    val pivot2X: Float = Float.NaN,
    val pivot2Y: Float = Float.NaN,
    /** Redimensionar 2D: [z0, z1, perspectiva, ligado, x0, y0, x1, y1]; null = desligado. */
    val rs: FloatArray? = null,
    /** Imagem ou vídeo: aceita preenchimento (fundo atrás da mídia) e borda (moldura em volta). */
    val media: Boolean = false,
    /** Camada original deixada no lugar por efeitos de cópia (desenhada ANTES desta); ver buildSnaps. */
    val ghost: LayerSnap? = null,
    /** Cópias anteriores do desfoque de movimento (desenhadas antes desta, em ordem). */
    val pre: List<LayerSnap> = emptyList(),
    /** Distorção (efeitos de Distorção): até 3 efeitos empacotados (ver EffectRegistry.warpsOf); null = sem distorção. */
    val warp: WarpData? = null
)

/**
 * Grupo: o [content] (e a [mask], se houver) é desenhado fora da tela numa região [bx, by, bw, bh] (frações da
 * composição) e depois entra na tela como uma camada comum, com a transformação do próprio grupo.
 * [mode] 1: a máscara recorta (fica o que está dentro); 2: a máscara apaga; 0: sem máscara.
 */
class GroupSnap(
    val content: List<LayerSnap>,
    val mask: LayerSnap?,
    val mode: Int,
    val bx: Float,
    val by: Float,
    val bw: Float,
    val bh: Float
)

/** Quadro a desenhar: cor de fundo + formas visíveis, de baixo para cima. */
class FrameSnap(val background: Int, val layers: List<LayerSnap>)

/**
 * Player de preview com EGL/OpenGL ES 2.0 próprio, numa thread dedicada.
 *
 * Otimizações:
 *  - só desenha quando há quadro novo (pedidos seguidos viram um único desenho);
 *  - cada forma vira uma textura criada uma vez (cache por forma+cor) e depois é só um quad;
 *  - nenhuma alocação por quadro na thread de render;
 *  - eglSwapInterval(1) sincroniza com o vsync.
 * O mesmo caminho (um quad texturizado por camada) servirá para quadros de vídeo depois.
 */
class EglPlayerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : TextureView(context, attrs), TextureView.SurfaceTextureListener {

    @Volatile
    private var frame = FrameSnap(Color.BLACK, emptyList())
    private var renderer: Renderer? = null

    init {
        surfaceTextureListener = this
        isOpaque = true
    }

    /**
     * Desenha [f] fora da tela, num bitmap [w]x[h] com fundo transparente, e entrega em [done] (na thread principal;
     * null se não deu). Usado para mostrar o objeto no editor da área do efeito.
     */
    fun capture(f: FrameSnap, w: Int, h: Int, done: (android.graphics.Bitmap?) -> Unit) {
        val r = renderer
        if (r == null) {
            done(null)
            return
        }
        r.post { drawer ->
            val bmp = try {
                drawer.renderToBitmap(f, w, h)
            } catch (e: Throwable) {
                null
            }
            post { done(bmp) }
        }
    }

    /** Define o próximo quadro e pede um desenho. Pode ser chamado da thread principal. */
    fun setFrame(f: FrameSnap) {
        frame = f
        renderer?.requestRender()
    }

    @Volatile
    private var warm: List<LayerSnap>? = null

    /** Resolução do preview: lado MENOR do quadro em px (144, 240, 360...); 0 = o tamanho da tela (FULL). */
    @Volatile
    private var previewShort = 0

    /**
     * Muda só o tamanho em que o preview é DESENHADO (o quadro fica menor e a tela o estica). Não mexe no
     * projeto, nas mídias nem na exportação.
     */
    @Volatile
    private var renderScale = 1f

    /** Escala extra do desenho durante o play (1 = cheio). Só muda o tamanho do desenho, nunca o projeto. */
    fun setRenderScale(s: Float) {
        val v = s.coerceIn(0.3f, 1f)
        if (Math.abs(v - renderScale) < 0.01f) return
        renderScale = v
        renderer?.applySize()
    }

    fun setPreviewResolution(shortSide: Int) {
        previewShort = shortSide
        renderer?.applySize()
    }

    /** Reaplica o tamanho atual da view ao desenho (volta do segundo plano, rotação, barra do sistema). */
    fun refreshSize() {
        val w = width
        val h = height
        if (w > 0 && h > 0) renderer?.resize(w, h)
    }

    /** Pede para criar já as texturas dessas camadas (sem desenhar), antes do primeiro play. */
    fun prewarm(snaps: List<LayerSnap>) {
        if (snaps.isEmpty()) return
        warm = snaps
        renderer?.requestRender()
    }

    /** Pede que os shaders de distorção ([flags] 1) e completo (2) sejam compilados já, fora do meio de um arrasto. */
    fun warmPrograms(flags: Int) {
        renderer?.post { it.warmPrograms(flags) }
    }

    /** Redesenha o quadro atual (uma fonte de vídeo recebeu um quadro novo). Qualquer thread. */
    fun redraw() {
        renderer?.requestRender()
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
        renderer = Renderer(st, width, height).also {
            it.start()
            it.requestRender()
        }
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
        renderer?.resize(width, height)
    }

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        renderer?.shutdown()
        renderer = null
        return true
    }

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit

    private inner class Renderer(
        private val surface: SurfaceTexture,
        w: Int,
        h: Int
    ) : Thread("MoveMotion-EGL") {

        private val signal = Semaphore(0)
        private val pending = AtomicBoolean(false)

        @Volatile
        private var running = true

        @Volatile
        private var width = w

        @Volatile
        private var height = h

        /** Tamanho da view na tela (o de desenho pode ser menor, ver [setPreviewResolution]). */
        @Volatile
        private var viewW = w

        @Volatile
        private var viewH = h

        /** Calcula o tamanho de desenho pela resolução escolhida e avisa o SurfaceTexture. */
        fun applySize() {
            val vw = viewW
            val vh = viewH
            val shortView = minOf(vw, vh)
            val p = previewShort
            var ew = vw
            var eh = vh
            val target = (if (p > 0 && p < shortView) p.toFloat() else shortView.toFloat()) * renderScale
            if (shortView > 0 && target < shortView) {
                val k = target / shortView
                ew = Math.round(vw * k).coerceAtLeast(2)
                eh = Math.round(vh * k).coerceAtLeast(2)
            }
            if (ew <= 0 || eh <= 0) return
            try {
                surface.setDefaultBufferSize(ew, eh)
            } catch (e: Exception) {
            }
            width = ew
            height = eh
            requestRender()
        }

        private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

        private val drawer = GlDrawer()

        fun requestRender() {
            if (pending.compareAndSet(false, true)) signal.release()
        }

        private val tasks = java.util.concurrent.ConcurrentLinkedQueue<(GlDrawer) -> Unit>()

        /** Roda [t] na thread de desenho (onde o contexto GL existe), no começo do próximo ciclo. */
        fun post(t: (GlDrawer) -> Unit) {
            tasks.add(t)
            requestRender()
        }

        fun resize(w: Int, h: Int) {
            viewW = w
            viewH = h
            applySize()
        }

        fun shutdown() {
            running = false
            signal.release()
            try {
                join(1000)
            } catch (e: InterruptedException) {
            }
        }

        override fun run() {
            try {
                // o desenho é o caminho crítico do play: prioridade de tela, igual à do sistema
                try {
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY)
                } catch (_: RuntimeException) {
                }
                applySize()
                if (!initEgl()) return
                while (running) {
                    signal.acquire()
                    if (!running) break
                    pending.set(false)
                    drawFrame()
                }
            } catch (e: InterruptedException) {
            } finally {
                releaseEgl()
            }
        }

        private fun initEgl(): Boolean {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == EGL14.EGL_NO_DISPLAY) return false
            val version = IntArray(2)
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) return false

            val attribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            if (!EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0) || count[0] <= 0) {
                return false
            }
            val config = configs[0] ?: return false

            eglContext = GlContext.create(display, config)
            if (eglContext == EGL14.EGL_NO_CONTEXT) return false

            eglSurface = EGL14.eglCreateWindowSurface(
                display, config, surface, intArrayOf(EGL14.EGL_NONE), 0
            )
            if (eglSurface == EGL14.EGL_NO_SURFACE) return false
            if (!EGL14.eglMakeCurrent(display, eglSurface, eglSurface, eglContext)) return false
            GlContext.confirm()

            EGL14.eglSwapInterval(display, 1)
            return drawer.init()
        }

        private fun releaseEgl() {
            if (display != EGL14.EGL_NO_DISPLAY) {
                if (eglContext != EGL14.EGL_NO_CONTEXT && eglSurface != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglMakeCurrent(display, eglSurface, eglSurface, eglContext)
                    drawer.release()
                }
                EGL14.eglMakeCurrent(
                    display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT
                )
                if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface)
                if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, eglContext)
                EGL14.eglTerminate(display)
            }
            display = EGL14.EGL_NO_DISPLAY
            eglContext = EGL14.EGL_NO_CONTEXT
            eglSurface = EGL14.EGL_NO_SURFACE
        }

        private val dim = IntArray(1)

        private fun drawFrame() {
            // tamanho REAL do buffer em que se desenha agora. Quando a resolução muda (pausar, escala do play),
            // o buffer novo só chega no próximo quadro: desenhar com o tamanho novo num buffer antigo dava um
            // "zoom" de um quadro. Usando o tamanho do próprio buffer, o quadro sempre sai inteiro.
            var dw = width
            var dh = height
            if (EGL14.eglQuerySurface(display, eglSurface, EGL14.EGL_WIDTH, dim, 0) && dim[0] > 0) dw = dim[0]
            if (EGL14.eglQuerySurface(display, eglSurface, EGL14.EGL_HEIGHT, dim, 0) && dim[0] > 0) dh = dim[0]
            while (true) {
                val t = tasks.poll() ?: break
                t(drawer)
            }
            val w = warm
            if (w != null) {
                warm = null
                drawer.prewarm(w, dw, dh)
            }
            drawer.draw(frame, dw, dh)
            EGL14.eglSwapBuffers(display, eglSurface)
        }
    }
}
