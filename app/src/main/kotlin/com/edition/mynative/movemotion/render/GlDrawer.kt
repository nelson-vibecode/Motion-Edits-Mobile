package com.edition.mynative.movemotion

import com.edition.mynative.movemotion.engine.GlContext
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.opengl.GLES20
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tan

/**
 * Desenha um [FrameSnap] no contexto GL atual (um quad texturizado por camada).
 * Usado pelo player do preview e pelo exportador de MP4, então os dois saem idênticos.
 * Deve ser usado sempre na mesma thread/contexto em que foi criado.
 */
class GlDrawer {

    private var program = 0
    private var aPos = 0
    private var uRect = 0
    private var uTex = 0
    private var uAlpha = 0
    private var uBox = 0
    private var uRot = 0
    private var uView = 0
    private var uAdj = 0
    private var uFx = 0
    private var uTilt = 0
    private var uSkew = 0
    private var uBend = 0
    private var uZ = 0
    private var uFlip = 0
    private var uMask = 0
    private var uUseMask = 0
    private var uRimCol = 0
    private var uRimR = 0
    private var uGrow = 0
    private var uWA = -1
    private var uWB = -1
    private var uWC = -1
    private var uQuad = -1
    private var uWFlip = -1
    private var warpWasOn = false
    private val warpZero = FloatArray(12)

    /** Textura da mídia usada como máscara do preenchimento (0 = sem máscara). Vale só para o próximo desenho. */
    private var maskTex = 0

    /** Contornos prontos (borda de imagem/vídeo/texto), por mídia + versão + espessura + cor + proporção. */
    /**
     * Passada de desenho dentro de um grupo: 0 = normal, 1 = só os contornos (borda) das mídias, 2 = só o resto.
     * Assim a borda de uma camada do grupo nunca passa por cima de outra camada do mesmo grupo.
     */
    private var rimPass = 0

    private val rimCache = LinkedHashMap<String, Fbo>(8, 0.75f, true)

    // grupo com máscara: dois quadros fora da tela (conteúdo e máscara) + um programa que os junta
    private class Fbo(val fb: Int, val tex: Int, val w: Int, val h: Int)
    /**
     * Quadros fora da tela dos grupos, guardados POR TAMANHO. Antes havia um só por função e ele era apagado e
     * recriado sempre que o tamanho mudava; com vários grupos de caixas diferentes isso acontecia a cada
     * grupo, a cada quadro (muito caro na GPU). Agora cada tamanho é criado uma vez e reaproveitado.
     * Funções: 0 conteúdo, 1 máscara, 2 resultado (conteúdo x máscara).
     */
    // 3 quadros por nível de grupo (conteúdo, máscara, resultado): grupo dentro de grupo não pisa no de fora
    private val fboPool = Array(3 * MAX_GROUP_DEPTH) { LinkedHashMap<Long, Fbo>(8, 0.75f, true) }
    private var gProgram = 0
    private var gPos = 0
    private var gA = 0
    private var gM = 0
    private var gSize = 0
    private var gMode = 0
    private var gOp = 0
    private val ndc = java.nio.ByteBuffer.allocateDirect(32).order(java.nio.ByteOrder.nativeOrder())
        .asFloatBuffer().apply {
            put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
            position(0)
        }

    private class MediaTex(val id: Int, var version: Int) {
        var w = 0
        var h = 0
        var mips = false
    }

    private val media = HashMap<String, MediaTex>()

    private val textures = LinkedHashMap<Long, Int>(16, 0.75f, true)
    private val quad: FloatBuffer = ByteBuffer.allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
            position(0)
        }

    /**
     * Grade de [BEND_GRID] x [BEND_GRID] células (triângulos soltos) para curvar a camada em QUALQUER direção
     * (o eixo da dobra vai do ponto início ao ponto fim e pode ficar na diagonal).
     */
    private val bendGrid: FloatBuffer by lazy {
        val n = BEND_GRID
        val a = FloatArray(n * n * 12)
        var o = 0
        for (j in 0 until n) for (i in 0 until n) {
            val x0 = i.toFloat() / n
            val x1 = (i + 1).toFloat() / n
            val y0 = j.toFloat() / n
            val y1 = (j + 1).toFloat() / n
            val q = floatArrayOf(x0, y0, x1, y0, x0, y1, x1, y0, x1, y1, x0, y1)
            for (v in q) a[o++] = v
        }
        ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            .apply { put(a); position(0) }
    }

    /** Precisa de um contexto GL atual. */
    fun init(): Boolean {
        program = buildProgram()
        if (program == 0) return false
        aPos = GLES20.glGetAttribLocation(program, "aPos")
        uRect = GLES20.glGetUniformLocation(program, "uRect")
        uTex = GLES20.glGetUniformLocation(program, "uTex")
        uAlpha = GLES20.glGetUniformLocation(program, "uAlpha")
        uBox = GLES20.glGetUniformLocation(program, "uBox")
        uRot = GLES20.glGetUniformLocation(program, "uRot")
        uView = GLES20.glGetUniformLocation(program, "uView")
        uAdj = GLES20.glGetUniformLocation(program, "uAdj")
        uFx = GLES20.glGetUniformLocation(program, "uFx")
        uTilt = GLES20.glGetUniformLocation(program, "uTilt")
        uSkew = GLES20.glGetUniformLocation(program, "uSkew")
        uBend = GLES20.glGetUniformLocation(program, "uBend")
        uFlip = GLES20.glGetUniformLocation(program, "uFlip")
        uMask = GLES20.glGetUniformLocation(program, "uMask")
        uUseMask = GLES20.glGetUniformLocation(program, "uUseMask")
        uRimCol = GLES20.glGetUniformLocation(program, "uRimCol")
        uRimR = GLES20.glGetUniformLocation(program, "uRimR")
        uGrow = GLES20.glGetUniformLocation(program, "uGrow")
        uZ = GLES20.glGetUniformLocation(program, "uZ")
        uWA = GLES20.glGetUniformLocation(program, "uWA[0]")
        uWB = GLES20.glGetUniformLocation(program, "uWB[0]")
        uWC = GLES20.glGetUniformLocation(program, "uWC[0]")
        uQuad = GLES20.glGetUniformLocation(program, "uQuad")
        uWFlip = GLES20.glGetUniformLocation(program, "uWFlip")
        return true
    }

    fun release() {
        if (textures.isNotEmpty()) {
            val ids = textures.values.toIntArray()
            GLES20.glDeleteTextures(ids.size, ids, 0)
        }
        textures.clear()
        if (media.isNotEmpty()) {
            val ids = media.values.map { it.id }.toIntArray()
            GLES20.glDeleteTextures(ids.size, ids, 0)
        }
        media.clear()
        rimCache.values.forEach { freeFbo(it) }
        rimCache.clear()
        for (pool in fboPool) {
            pool.values.forEach { freeFbo(it) }
            pool.clear()
        }
        if (gProgram != 0) GLES20.glDeleteProgram(gProgram)
        gProgram = 0
        if (program != 0) GLES20.glDeleteProgram(program)
        program = 0
    }

    fun draw(f: FrameSnap, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        val bg = f.background
        GLES20.glClearColor(
            Color.red(bg) / 255f, Color.green(bg) / 255f, Color.blue(bg) / 255f, 1f
        )
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (f.layers.isEmpty()) return

        GLES20.glUseProgram(program)
        GLES20.glEnable(GLES20.GL_BLEND)
        // bitmaps do Android são pré-multiplicados
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glUniform1i(uTex, 0)
        GLES20.glUniform1i(uMask, 1)
        GLES20.glUniform1f(uUseMask, 0f)

        GLES20.glUniform2f(uView, width.toFloat(), height.toFloat())

        for (l in f.layers) {
            val g = l.group
            if (g != null) drawGroup(l, g, width, height) else drawOne(l, width, height)
        }
        GLES20.glDisableVertexAttribArray(aPos)
    }


    /** Desenha uma camada no quadro atual; [offX]/[offY] (px) deslocam a origem (quadros de grupo). */
    private fun drawOne(l: LayerSnap, width: Int, height: Int, offX: Float = 0f, offY: Float = 0f) {
        val src = l.source
        if (rimPass == 1 && !((l.media || src is TextSource) && src != null && borderSteps(l) > 0)) return
        val tex = if (src != null) mediaTexture(src) else textureFor(l, l.w * width, l.h * height)
        if (tex == 0) return
        if ((l.media || src is TextSource) && src != null) {
            // imagem/vídeo/texto: borda por cima no retângulo da camada; imagem/vídeo também têm o fundo
            // (preenchimento) atrás (no texto o preenchimento é a cor das letras)
            val qw = l.w * width
            val qh = l.h * height
            // preenchimento de imagem/vídeo: troca os pixels da própria mídia POR DENTRO (cor, degradê ou imagem
            // no lugar da imagem original, respeitando a transparência dela); nada aparece atrás ou fora dela
            // borda: contorno que segue a silhueta (o recorte da imagem, ou as letras), desenhado ATRÁS e para fora
            if (rimPass != 2 && borderSteps(l) > 0 && src != null) {
                val f = rimFrac(l)
                val rpx = f * kotlin.math.sqrt(qw * qh)
                val ru = rpx / max(qw, 1f)
                val rv = rpx / max(qh, 1f)
                val gx = 1f + 2f * ru
                val gy = 1f + 2f * rv
                // o contorno é calculado UMA vez (num quadro pequeno guardado em cache) e depois é só uma textura
                val rim = rimFbo(l, src, tex, qw, qh, ru, rv, gx, gy)
                if (rim != null) drawQuad(l, rim.tex, width, height, offX, offY, 1f, gx, gy)
            }
            if (rimPass == 1) return
            val fillTex = if (l.media && l.fillMode != 0 && !(l.fillMode == 3 && l.fillBmp == null)) {
                textureFor(l, qw, qh, fillOn = true, borderOn = false, shape = ShapeType.SQUARE)
            } else 0
            if (fillTex != 0) {
                maskTex = tex
                drawQuad(l, fillTex, width, height, offX, offY, 0f)
                maskTex = 0
            } else {
                drawQuad(l, tex, width, height, offX, offY, 0f)
            }
            return
        }
        drawQuad(l, tex, width, height, offX, offY, 0f)
    }

    /** [flip] 1 vira a textura de cabeça para baixo (os quadros fora da tela nascem de ponta-cabeça). */
    private fun drawQuad(
        l: LayerSnap, tex: Int, width: Int, height: Int, offX: Float, offY: Float, flip: Float,
        growX: Float = 1f, growY: Float = 1f
    ) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        // texto: a opacidade da cor vale para o texto todo (formas já levam isso na textura)
        val alpha = if (l.source is TextSource) l.opacity * l.fillAlpha else l.opacity
        GLES20.glUniform1f(uAlpha, alpha.coerceIn(0f, 1f))
        GLES20.glUniform1f(uFlip, flip)
        // distorção (categoria Distorção): só na camada em si, nunca no contorno (que usa quad maior)
        val wp = l.warp
        if (warpOk && wp != null && growX == 1f && growY == 1f && wp.size >= 36) {
            GLES20.glUniform4fv(uWA, 3, wp, 0)
            GLES20.glUniform4fv(uWB, 3, wp, 12)
            GLES20.glUniform4fv(uWC, 3, wp, 24)
            GLES20.glUniform2f(uQuad, l.w * width, l.h * height)
            GLES20.glUniform1f(uWFlip, flip)
            warpWasOn = true
        } else if (warpWasOn && warpOk) {
            GLES20.glUniform4fv(uWA, 3, warpZero, 0)
            warpWasOn = false
        }
        if (maskTex != 0) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTex)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glUniform1f(uUseMask, 1f)
        } else {
            GLES20.glUniform1f(uUseMask, 0f)
        }
        val rad = Math.toRadians(l.rotation.toDouble())
        GLES20.glUniform2f(uRot, cos(rad).toFloat(), sin(rad).toFloat())
        GLES20.glUniform4f(
            uBox,
            (l.x + l.w / 2f) * width - offX, (l.y + l.h / 2f) * height - offY,
            l.w * width / 2f * growX, l.h * height / 2f * growY
        )
        val rx = Math.toRadians(l.rotX.toDouble())
        val ry = Math.toRadians(l.rotY.toDouble())
        GLES20.glUniform4f(
            uTilt, cos(rx).toFloat(), sin(rx).toFloat(), cos(ry).toFloat(), sin(ry).toFloat()
        )
        GLES20.glUniform2f(
            uSkew,
            tan(Math.toRadians(l.skewX.toDouble().coerceIn(-80.0, 80.0))).toFloat(),
            tan(Math.toRadians(l.skewY.toDouble().coerceIn(-80.0, 80.0))).toFloat()
        )
        GLES20.glUniform1f(uZ, l.z * width)
        GLES20.glUniform4f(uAdj, l.adjB, l.adjC, l.adjS, l.sepia)
        GLES20.glUniform4f(uFx, l.invert, l.blur, l.pixel, l.vignette)
        val bp = bendParams(l, width, height)
        if (bp != null) {
            GLES20.glUniform4f(uBend, bp[0], bp[1], bp[2], bp[3])
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, bendGrid)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, BEND_GRID * BEND_GRID * 6)
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quad)
        } else {
            GLES20.glUniform4f(uBend, 0f, 0f, 0f, 0f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }
    }

    private fun makeFbo(w: Int, h: Int): Fbo? {
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null
        )
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        val f = IntArray(1)
        GLES20.glGenFramebuffers(1, f, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, f[0])
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, t[0], 0
        )
        val ok = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE
        val fbo = Fbo(f[0], t[0], w, h)
        if (!ok) {
            freeFbo(fbo)
            return null
        }
        return fbo
    }

    private fun freeFbo(f: Fbo?) {
        if (f == null) return
        GLES20.glDeleteFramebuffers(1, intArrayOf(f.fb), 0)
        GLES20.glDeleteTextures(1, intArrayOf(f.tex), 0)
    }

    private fun ensureFbo(slot: Int, w: Int, h: Int): Fbo? {
        val pool = fboPool[slot]
        val key = (w.toLong() shl 32) or h.toLong()
        pool[key]?.let { return it }
        // cheio: descarta o tamanho menos usado desta função
        val cap = if (slot % 3 == 0) FBO_POOL_MAIN else FBO_POOL_MASK
        while (pool.size >= cap) {
            val it = pool.entries.iterator()
            if (!it.hasNext()) break
            val e = it.next()
            freeFbo(e.value)
            it.remove()
        }
        val f = makeFbo(w, h) ?: return null
        pool[key] = f
        return f
    }

    /**
     * Cria já as texturas das formas (e sobe as imagens prontas) sem desenhar nada, para o primeiro play
     * não ter de criar tudo de uma vez. Roda na thread do GL.
     */
    fun prewarm(snaps: List<LayerSnap>, width: Int, height: Int) {
        for (l in snaps) {
            val src = l.source
            if (src != null) mediaTexture(src) else textureFor(l, l.w * width, l.h * height)
        }
    }

    private fun buildGroupProgram(): Int {
        val vs = compile(
            GLES20.GL_VERTEX_SHADER,
            "attribute vec2 aP; void main() { gl_Position = vec4(aP, 0.0, 1.0); }"
        )
        val fs = compile(
            GLES20.GL_FRAGMENT_SHADER,
            "precision mediump float;" +
                "uniform sampler2D uA; uniform sampler2D uM; uniform vec2 uSize;" +
                "uniform float uMode; uniform float uOp;" +
                "void main() {" +
                "  vec2 uv = gl_FragCoord.xy / uSize;" +
                "  vec4 c = texture2D(uA, uv);" +
                "  float m = texture2D(uM, uv).a;" +
                "  float k = uMode < 1.5 ? m : 1.0 - m;" +
                "  gl_FragColor = c * (k * uOp);" +
                "}"
        )
        if (vs == 0 || fs == 0) return 0
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vs)
        GLES20.glAttachShader(p, fs)
        GLES20.glLinkProgram(p)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            GLES20.glDeleteProgram(p)
            return 0
        }
        gPos = GLES20.glGetAttribLocation(p, "aP")
        gA = GLES20.glGetUniformLocation(p, "uA")
        gM = GLES20.glGetUniformLocation(p, "uM")
        gSize = GLES20.glGetUniformLocation(p, "uSize")
        gMode = GLES20.glGetUniformLocation(p, "uMode")
        gOp = GLES20.glGetUniformLocation(p, "uOp")
        return p
    }

    /**
     * Curvar: [curvatura (rad/px), início x, início y (px do centro), ângulo do eixo início->fim], ou null se
     * a camada é reta. Usado ao desenhar e ao medir até onde a camada curvada chega.
     */
    private fun bendParams(l: LayerSnap, width: Int, height: Int): FloatArray? {
        if (abs(l.bend) <= 0.01f) return null
        val bw = max(l.w * width, 1f)
        val bh = max(l.h * height, 1f)
        val sx = (l.pivotX - 0.5f) * bw
        val sy = (l.pivotY - 0.5f) * bh
        val ex = (bendEndX(l.pivotX, l.pivot2X, bw, bh) - 0.5f) * bw
        val ey = (bendEndY(l.pivotY, l.pivot2Y, bw, bh) - 0.5f) * bh
        val dx = ex - sx
        val dy = ey - sy
        val len = kotlin.math.hypot(dx, dy)
        val minLen = max(bw, bh) * 0.05f
        // pontos colados: usa o eixo do lado maior, como antes
        val ang = if (len < 1f) (if (bw >= bh) 0f else (-Math.PI / 2).toFloat()) else kotlin.math.atan2(dy, dx)
        val k = Math.toRadians(l.bend.toDouble()).toFloat() / max(len, minLen)
        return floatArrayOf(k, sx, sy, ang)
    }

    /**
     * Quanto (px) o conteúdo do grupo passa da caixa-base para os lados e para cima/baixo: [horizontal, vertical].
     * Mede os pontos da camada já girados, inclinados e curvados (o mesmo caminho do desenho); sem isso um braço
     * que sai da caixa era cortado na borda. É igual dos dois lados para o giro do grupo continuar no centro.
     */
    private fun groupOverflow(g: GroupSnap, width: Int, height: Int): FloatArray {
        val bl = g.bx * width
        val bt = g.by * height
        val br = bl + g.bw * width
        val bb = bt + g.bh * height
        var minX = bl
        var maxX = br
        var minY = bt
        var maxY = bb
        val n = 24
        for (s in g.content) {
            // grupo de dentro: a camada dele cresce pelo próprio excesso (mesma conta do desenho)
            val sg = s.group
            var gx = if (sg != null) 1f else rimGrow(s)
            var gy = gx
            if (sg != null) {
                val o = groupOverflow(sg, width, height)
                val bwPx = max(sg.bw * width, 1f)
                val bhPx = max(sg.bh * height, 1f)
                gx = (bwPx + 2f * o[0]) / bwPx
                gy = (bhPx + 2f * o[1]) / bhPx
            }
            val hw = max(s.w * width / 2f * gx, 1f)
            val hh = max(s.h * height / 2f * gy, 1f)
            val cx = (s.x + s.w / 2f) * width
            val cy = (s.y + s.h / 2f) * height
            val bp = bendParams(s, width, height)
            val rad = Math.toRadians(s.rotation.toDouble())
            val c = cos(rad).toFloat()
            val sn = sin(rad).toFloat()
            val tsx = tan(Math.toRadians(s.skewX.toDouble().coerceIn(-80.0, 80.0))).toFloat()
            val tsy = tan(Math.toRadians(s.skewY.toDouble().coerceIn(-80.0, 80.0))).toFloat()
            for (j in 0..n) for (i in 0..n) {
                var lx = (i.toFloat() / n - 0.5f) * 2f * hw
                var ly = (j.toFloat() / n - 0.5f) * 2f * hh
                if (bp != null) {
                    val dx = cos(bp[3])
                    val dy = sin(bp[3])
                    val nx = -dy
                    val ny = dx
                    val ddx = lx - bp[1]
                    val ddy = ly - bp[2]
                    val u = ddx * dx + ddy * dy
                    val v = ddx * nx + ddy * ny
                    if (u > 0f) {
                        val rr = 1f / bp[0]
                        val th = u * bp[0]
                        val al = (rr - v) * sin(th)
                        val pe = rr - (rr - v) * cos(th)
                        lx = bp[1] + dx * al + nx * pe
                        ly = bp[2] + dy * al + ny * pe
                    }
                }
                val kx = lx + ly * tsx
                val ky = ly + lx * tsy
                val px = cx + c * kx - sn * ky
                val py = cy + sn * kx + c * ky
                if (px < minX) minX = px
                if (px > maxX) maxX = px
                if (py < minY) minY = py
                if (py > maxY) maxY = py
            }
        }
        val ox = max(bl - minX, maxX - br)
        val oy = max(bt - minY, maxY - bb)
        // 2 px de folga; limite para o quadro fora da tela não passar de 4096
        val extraX = if (ox > 0.5f) (ox + 2f).coerceAtMost(width.toFloat()) else 0f
        val extraY = if (oy > 0.5f) (oy + 2f).coerceAtMost(height.toFloat()) else 0f
        return floatArrayOf(extraX, extraY)
    }

    /**
     * Grupo: o conteúdo vai para um quadro fora da tela do tamanho da caixa-base; se houver máscara, ela vai
     * para outro e os dois se juntam num terceiro (conteúdo x máscara, ou x (1 - máscara)). O resultado entra
     * na tela como uma camada comum, com a posição, escala, giro e opacidade do grupo.
     */
    private fun drawGroup(
        l: LayerSnap, g: GroupSnap, width: Int, height: Int,
        depth: Int = 0, dstW: Int = width, dstH: Int = height, dstOffX: Float = 0f, dstOffY: Float = 0f
    ) {
        if (depth >= MAX_GROUP_DEPTH) return
        val prev = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, prev, 0)
        // a caixa de desenho cresce até caber tudo o que os membros ocupam (giro, curva, inclinação)
        val ov = groupOverflow(g, width, height)
        val baseWpx = max(g.bw * width, 1f)
        val baseHpx = max(g.bh * height, 1f)
        val fullW = baseWpx + 2f * ov[0]
        val fullH = baseHpx + 2f * ov[1]
        val bw = Math.round(fullW).coerceIn(1, 4096)
        val bh = Math.round(fullH).coerceIn(1, 4096)
        val offX = g.bx * width - ov[0]
        val offY = g.by * height - ov[1]
        val a = ensureFbo(depth * 3, bw, bh)
        var m: Fbo? = null
        var c: Fbo? = null
        if (g.mask != null) {
            m = ensureFbo(depth * 3 + 1, bw, bh)
            c = ensureFbo(depth * 3 + 2, bw, bh)
            if (gProgram == 0) gProgram = buildGroupProgram()
        }
        val ok = a != null && (g.mask == null || (m != null && c != null && gProgram != 0))
        if (!ok) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, prev[0])
            return
        }

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glUniform2f(uView, bw.toFloat(), bh.toFloat())
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, a!!.fb)
        GLES20.glViewport(0, 0, bw, bh)
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val savedPass = rimPass
        // 1ª passada: só os contornos de todas as mídias do grupo (ficam por baixo); 2ª: as camadas em si
        val hasRims = g.content.any {
            it.group == null && (it.media || it.source is TextSource) && it.source != null && borderSteps(it) > 0
        }
        if (hasRims) {
            rimPass = 1
            for (cl in g.content) if (cl.group == null) drawLayerInto(cl, width, height, offX, offY, bw, bh, depth + 1)
            rimPass = 2
        }
        for (cl in g.content) drawLayerInto(cl, width, height, offX, offY, bw, bh, depth + 1)
        rimPass = savedPass
        var result = a.tex

        if (g.mask != null && m != null && c != null) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, m.fb)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            drawLayerInto(g.mask, width, height, offX, offY, bw, bh, depth + 1)

            // junta: conteúdo x máscara (modo 1) ou conteúdo x (1 - máscara) (modo 2), no terceiro quadro
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, c.fb)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            GLES20.glUseProgram(gProgram)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, a.tex)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, m.tex)
            GLES20.glUniform1i(gA, 0)
            GLES20.glUniform1i(gM, 1)
            GLES20.glUniform2f(gSize, bw.toFloat(), bh.toFloat())
            GLES20.glUniform1f(gMode, g.mode.toFloat())
            GLES20.glUniform1f(gOp, 1f)
            GLES20.glEnableVertexAttribArray(gPos)
            GLES20.glVertexAttribPointer(gPos, 2, GLES20.GL_FLOAT, false, 0, ndc)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(gPos)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glUseProgram(program)
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quad)
            GLES20.glUniform1i(uTex, 0)
            result = c.tex
        }

        // de volta à tela: o grupo entra como uma camada, com a transformação dele
        // (para um grupo de dentro, o destino é o quadro do grupo de fora, com o deslocamento dele)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, prev[0])
        GLES20.glViewport(0, 0, dstW, dstH)
        GLES20.glUniform2f(uView, dstW.toFloat(), dstH.toFloat())
        // a camada do grupo cresce na mesma proporção, em volta do mesmo centro (o giro não muda)
        drawQuad(l, result, width, height, dstOffX, dstOffY, 1f, fullW / baseWpx, fullH / baseHpx)
        GLES20.glUniform1f(uFlip, 0f)
    }

    /** Desenha [l] dentro de um quadro de grupo (de [dstW] x [dstH] px): camada comum ou outro grupo. */
    private fun drawLayerInto(
        l: LayerSnap, width: Int, height: Int, offX: Float, offY: Float, dstW: Int, dstH: Int, depth: Int
    ) {
        val g = l.group
        if (g != null) drawGroup(l, g, width, height, depth, dstW, dstH, offX, offY)
        else drawOne(l, width, height, offX, offY)
    }

    private fun compile(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            GLES20.glDeleteShader(s)
            return 0
        }
        return s
    }

    private fun buildProgram(): Int {
        val vs = compile(GLES20.GL_VERTEX_SHADER, VERTEX)
        if (vs == 0) return 0
        // primeiro com distorção; se o aparelho recusar o shader (compilar ou ligar), cai para a versão sem
        // distorção: o resto do desenho continua igual
        for (warp in booleanArrayOf(true, false)) {
            val fs = compile(GLES20.GL_FRAGMENT_SHADER, (if (warp) "#define MM_WARP\n" else "") + FRAGMENT)
            if (fs == 0) continue
            val p = GLES20.glCreateProgram()
            GLES20.glAttachShader(p, vs)
            GLES20.glAttachShader(p, fs)
            GLES20.glLinkProgram(p)
            GLES20.glDeleteShader(fs)
            val ok = IntArray(1)
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
            if (ok[0] != 0) {
                GLES20.glDeleteShader(vs)
                warpOk = warp
                return p
            }
            GLES20.glDeleteProgram(p)
        }
        GLES20.glDeleteShader(vs)
        return 0
    }

    /** O shader com distorção compilou neste aparelho. */
    private var warpOk = false

    private var npotChecked = false
    private var npotOk = false

    /** A GPU aceita mipmaps em texturas de tamanho qualquer (GL_OES_texture_npot)? Vê uma vez. */
    private fun npotMipmaps(): Boolean {
        if (GlContext.es3) return true // ES 3: mipmaps em qualquer tamanho fazem parte do núcleo
        if (!npotChecked) {
            npotChecked = true
            val ext = GLES20.glGetString(GLES20.GL_EXTENSIONS) ?: ""
            npotOk = ext.contains("GL_OES_texture_npot") || ext.contains("GL_ARB_texture_non_power_of_two")
        }
        return npotOk
    }

    /** Textura de imagem/vídeo/texto; sobe de novo só quando a fonte muda de versão. */
    private fun mediaTexture(s: MediaSource): Int {
        val bmp = s.bitmap ?: return 0
        var t = media[s.id]
        if (t == null) {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            t = MediaTex(ids[0], -1)
            media[s.id] = t
        }
        val version = s.version
        if (t.version != version) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t.id)
            try {
                if (t.w == bmp.width && t.h == bmp.height) {
                    // mesmo tamanho: troca só os pixels (bem mais barato que realocar a textura)
                    GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bmp)
                } else {
                    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
                    t.w = bmp.width
                    t.h = bmp.height
                }
                t.version = version
                // imagens grandes (estáticas) ganham mipmaps: ao desenhar pequeno, a GPU lê a versão já reduzida
                // em vez de amostrar a imagem inteira. Menos banda de memória e sem cintilar. Vídeo e texto não.
                if (s is ImageSource && max(bmp.width, bmp.height) >= MIPMAP_MIN_SIDE && npotMipmaps()) {
                    GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
                    if (!t.mips) {
                        GLES20.glTexParameteri(
                            GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_NEAREST
                        )
                        t.mips = true
                    }
                }
            } catch (e: Exception) {
                return 0
            }
        }
        return t.id
    }

    /** Espessura da borda em passos (0..BORDER_STEPS); 0 = sem borda. */
    private fun borderSteps(l: LayerSnap) = (l.borderWidth.coerceIn(0f, 1f) * BORDER_STEPS).toInt()

    /**
     * Contorno (borda) da silhueta de [src]: roda o filtro pesado UMA vez num quadro pequeno e guarda. Os
     * quadros seguintes só desenham essa textura (antes eram ~36 leituras por pixel a cada quadro).
     * Vídeo muda a cada quadro, então usa um quadro ainda menor.
     */
    private fun rimFbo(
        l: LayerSnap, src: MediaSource, tex: Int, qw: Float, qh: Float,
        ru: Float, rv: Float, gx: Float, gy: Float
    ): Fbo? {
        val steps = borderSteps(l)
        val aspect = Math.round(qw / max(qh, 1f) * 20f)
        val key = src.id + "|" + src.version + "|" + steps + "|" + l.borderColor + "|" + aspect
        rimCache[key]?.let { return it }

        val long = if (src is VideoSource) 256 else 512
        val ar = (gx * qw) / max(gy * qh, 1f)
        val fw = (if (ar >= 1f) long else Math.round(long * ar)).coerceAtLeast(16)
        val fh = (if (ar >= 1f) Math.round(long / ar) else long).coerceAtLeast(16)

        // cheio: descarta o mais antigo (vídeo gera um por quadro)
        while (rimCache.size >= MAX_RIMS) {
            val it = rimCache.entries.iterator()
            if (!it.hasNext()) break
            val e = it.next()
            freeFbo(e.value)
            it.remove()
        }
        val prevFb = IntArray(1)
        val prevVp = IntArray(4)
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, prevFb, 0)
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, prevVp, 0)
        val fbo = makeFbo(fw, fh)
        if (fbo == null) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, prevFb[0])
            return null
        }

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo.fb)
        GLES20.glViewport(0, 0, fw, fh)
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        GLES20.glUniform2f(uView, fw.toFloat(), fh.toFloat())
        GLES20.glUniform4f(uBox, fw / 2f, fh / 2f, fw / 2f, fh / 2f)
        GLES20.glUniform2f(uRot, 1f, 0f)
        GLES20.glUniform4f(uTilt, 1f, 0f, 1f, 0f)
        GLES20.glUniform2f(uSkew, 0f, 0f)
        GLES20.glUniform1f(uZ, 0f)
        GLES20.glUniform4f(uAdj, 0f, 1f, 1f, 0f)
        GLES20.glUniform4f(uFx, 0f, 0f, 0f, 0f)
        GLES20.glUniform4f(uBend, 0f, 0f, 0f, 0f)
        GLES20.glUniform1f(uAlpha, 1f)
        GLES20.glUniform1f(uFlip, 0f)
        GLES20.glUniform2f(uRimR, ru, rv)
        GLES20.glUniform2f(uGrow, gx, gy)
        val bc = l.borderColor
        GLES20.glUniform3f(uRimCol, Color.red(bc) / 255f, Color.green(bc) / 255f, Color.blue(bc) / 255f)
        GLES20.glUniform1f(uUseMask, 2f)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glUniform1f(uUseMask, 0f)

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, prevFb[0])
        GLES20.glViewport(prevVp[0], prevVp[1], prevVp[2], prevVp[3])
        GLES20.glUniform2f(uView, prevVp[2].toFloat(), prevVp[3].toFloat())
        rimCache[key] = fbo
        return fbo
    }

    /** Espessura da borda como fração do tamanho da camada. */
    private fun rimFrac(l: LayerSnap) = borderSteps(l) * BORDER_PX_PER_STEP / TEX_SIZE

    /** Crescimento do quad por causa do contorno (imagem, vídeo e texto com borda). */
    private fun rimGrow(l: LayerSnap): Float =
        if ((l.media || l.source is TextSource) && borderSteps(l) > 0) 1f + 2f * rimFrac(l) else 1f

    /** Textura da forma (cache por forma + cor + borda); a escala é feita pelo quad. */
    private fun textureFor(
        l: LayerSnap, quadW: Float, quadH: Float,
        fillOn: Boolean = true, borderOn: Boolean = true, shape: ShapeType = l.type
    ): Int {
        // mídia: só o retângulo da camada (os parâmetros de forma de outro tipo não valem)
        val sp = if (shape == l.type) l.sp else null
        val steps = if (borderOn) borderSteps(l) else 0
        val fillRgb = l.color.toLong() and 0xFFFFFFL
        val borderRgb = if (steps == 0) 0L else l.borderColor.toLong() and 0xFFFFFFL
        var key = fillRgb or (borderRgb shl 24) or
            (shape.ordinal.toLong() shl 48) or (steps.toLong() shl 53)
        // os parâmetros da forma (pontos, raio...) também entram na chave do cache
        sp?.let { sp ->
            var h = 1469598103934665603L
            for (v in sp) h = (h xor Math.round(v * 20f).toLong()) * 1099511628211L
            key = key xor h
        }
        // opacidade só do preenchimento
        val fa = Math.round(l.fillAlpha.coerceIn(0f, 1f) * 255f)
        if (fa != 255) key = key xor ((fa.toLong() + 1L) * -7046029254386353131L)
        // preenchimento (nenhum / degradê / imagem) também faz parte da identidade da textura
        val mode = if (fillOn) l.fillMode.coerceIn(0, 3) else 0
        val hasImg = mode == 3 && l.fillBmp != null
        if (mode != 1) {
            var h = 1469598103934665603L xor mode.toLong()
            h = (h xor (if (mode == 2) (l.color2.toLong() and 0xFFFFFFL) else 0L)) * 1099511628211L
            h = (h xor (if (mode == 2) Math.round(l.gradAngle * 4f).toLong() else 0L)) * 1099511628211L
            h = (h xor (if (mode == 2 && l.gradRadial) 1L else 0L)) * 1099511628211L
            h = (h xor (if (hasImg) l.fillId else 0L)) * 1099511628211L
            h = (h xor (if (hasImg) l.fillFit.toLong() else 0L)) * 1099511628211L
            if (hasImg && l.fillFit == 0) {
                // "cobrir" depende da proporção da forma na tela
                h = (h xor Math.round(quadW / quadH.coerceAtLeast(1f) * 20f).toLong()) * 1099511628211L
            }
            key = key xor h
        }
        textures[key]?.let { return it }

        // cheio: descarta só a textura menos usada (animar um parâmetro gera uma por quadro)
        if (textures.size >= MAX_TEXTURES) {
            val eldest = textures.entries.iterator()
            if (eldest.hasNext()) {
                val e = eldest.next()
                GLES20.glDeleteTextures(1, intArrayOf(e.value), 0)
                eldest.remove()
            }
        }

        val ts = if (hasImg) IMAGE_TEX_SIZE else TEX_SIZE
        val bmp = Bitmap.createBitmap(ts, ts, Bitmap.Config.ARGB_8888)
        val stroke = steps * BORDER_PX_PER_STEP * ts / TEX_SIZE
        val inset = 1f + stroke / 2f
        val path = shape.path(RectF(inset, inset, ts - inset, ts - inset), sp)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = l.color or (0xFF shl 24)
            alpha = fa // vale também para degradê e imagem (o shader usa o alpha da paint)
        }
        when (mode) {
            0 -> Unit // sem preenchimento: só a borda (se houver)
            2 -> {
                val c1 = l.color or (0xFF shl 24)
                val c2 = l.color2 or (0xFF shl 24)
                val half = ts / 2f
                if (l.gradRadial) {
                    paint.shader = RadialGradient(half, half, half * 1.0f, c1, c2, Shader.TileMode.CLAMP)
                } else {
                    val a = Math.toRadians(l.gradAngle.toDouble())
                    val reach = half * (abs(cos(a)) + abs(sin(a))).toFloat()
                    val dx = cos(a).toFloat() * reach
                    val dy = sin(a).toFloat() * reach
                    paint.shader = LinearGradient(
                        half - dx, half - dy, half + dx, half + dy, c1, c2, Shader.TileMode.CLAMP
                    )
                }
                canvas.drawPath(path, paint)
                paint.shader = null
            }
            3 -> {
                val img = l.fillBmp
                if (img != null && img.width > 0 && img.height > 0) {
                    val qw = quadW.coerceAtLeast(1f)
                    val qh = quadH.coerceAtLeast(1f)
                    val sx: Float
                    val sy: Float
                    if (l.fillFit == 1) {
                        sx = ts.toFloat() / img.width
                        sy = ts.toFloat() / img.height
                    } else {
                        // cobrir: mantém a proporção da imagem na forma (o quad estica a textura)
                        val s = max(qw / img.width, qh / img.height)
                        sx = s * ts / qw
                        sy = s * ts / qh
                    }
                    val m = Matrix()
                    m.setScale(sx, sy)
                    m.postTranslate((ts - img.width * sx) / 2f, (ts - img.height * sy) / 2f)
                    val shader = BitmapShader(img, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                    shader.setLocalMatrix(m)
                    paint.shader = shader
                    paint.isFilterBitmap = true
                }
                // imagem ainda carregando: cor sólida provisória
                canvas.drawPath(path, paint)
                paint.shader = null
            }
            else -> canvas.drawPath(path, paint)
        }
        if (steps > 0) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = stroke
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = l.borderColor or (0xFF shl 24)
            canvas.drawPath(path, paint)
        }

        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        bmp.recycle()

        textures[key] = ids[0]
        return ids[0]
    }

    private companion object {
        /** Imagens com o lado maior a partir daqui ganham mipmaps. */
        const val MIPMAP_MIN_SIDE = 512
        const val TEX_SIZE = 512
        const val IMAGE_TEX_SIZE = 1024
        const val MAX_TEXTURES = 32
        const val FBO_POOL_MAIN = 4
        const val FBO_POOL_MASK = 2
        const val BORDER_STEPS = 40
        const val MAX_RIMS = 8
        const val BORDER_PX_PER_STEP = 0.8f
        const val BEND_GRID = 72

        const val VERTEX = """
            attribute vec2 aPos;
            uniform vec4 uBox;   // centro (px), meia largura e meia altura (px)
            uniform vec2 uRot;   // cos, sen da rotação no plano (horário, y para baixo)
            uniform vec2 uView;  // largura e altura da saída (px)
            uniform vec4 uTilt;  // cos X, sen X, cos Y, sen Y (giro 3D)
            uniform vec2 uSkew;  // tan da inclinação em X e em Y
            uniform vec4 uBend;  // curvar: curvatura (rad/px), início x e y (px do centro), ângulo do eixo início->fim (rad)
            uniform float uZ;    // profundidade (px); positivo = mais perto
            uniform float uFlip; // 1 = textura de quadro fora da tela (nasce de ponta-cabeça)
            varying vec2 vTex;
            void main() {
                vec2 lp = (aPos - 0.5) * 2.0 * uBox.zw;
                if (abs(uBend.x) > 0.000001) {
                    // só o trecho DEPOIS do início dobra num arco ao longo do eixo início->fim;
                    // o trecho de trás fica congelado (reto e parado)
                    vec2 dir = vec2(cos(uBend.w), sin(uBend.w));
                    vec2 nrm = vec2(-dir.y, dir.x);
                    vec2 d = lp - uBend.yz;
                    float u = dot(d, dir);
                    float v = dot(d, nrm);
                    if (u > 0.0) {
                        float rr = 1.0 / uBend.x;
                        float th = u * uBend.x;
                        float al = (rr - v) * sin(th);
                        float pe = rr - (rr - v) * cos(th);
                        lp = uBend.yz + dir * al + nrm * pe;
                    }
                }
                lp = vec2(lp.x + lp.y * uSkew.x, lp.y + lp.x * uSkew.y);
                vec2 r = vec2(uRot.x * lp.x - uRot.y * lp.y, uRot.y * lp.x + uRot.x * lp.y);
                float y1 = r.y * uTilt.x;
                float z1 = r.y * uTilt.y;
                float x2 = r.x * uTilt.z + z1 * uTilt.w;
                float z2 = -r.x * uTilt.w + z1 * uTilt.z;
                float d = max(uView.x, uView.y);
                float p = d / max(d - (z2 + uZ), 0.05 * d);
                vec2 px = uBox.xy + vec2(x2, y1) * p;
                vTex = vec2(aPos.x, mix(aPos.y, 1.0 - aPos.y, uFlip));
                gl_Position = vec4(px.x / uView.x * 2.0 - 1.0, 1.0 - px.y / uView.y * 2.0, 0.0, 1.0);
            }
        """

        const val FRAGMENT = """
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            varying vec2 vTex;
            uniform sampler2D uTex;
            uniform sampler2D uMask;
            uniform float uUseMask;
            uniform vec3 uRimCol;
            uniform vec2 uRimR;
            uniform vec2 uGrow;
            uniform float uAlpha;
            uniform vec4 uAdj;  // brilho (soma), contraste, saturação, sépia
            uniform vec4 uFx;   // inverter, desfoque, pixelizar (células), vinheta
            #ifdef MM_WARP
            uniform vec4 uWA[3];  // distorção: por slot (até 3 efeitos): tipo, p0, p1, p2
            uniform vec4 uWB[3];  // p3..p6
            uniform vec4 uWC[3];  // p7..p10
            uniform vec2 uQuad;   // tamanho da camada na tela (px)
            uniform float uWFlip; // 1 = textura de quadro fora da tela (nasce de ponta-cabeça)
            const float PI = 3.14159265;
            const float TAU = 6.28318531;
            float gMask;

            vec2 rot2(vec2 p, float a) {
                float c = cos(a);
                float s = sin(a);
                return vec2(c * p.x - s * p.y, s * p.x + c * p.y);
            }

            vec2 hash22(vec2 p) {
                vec3 p3 = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
                p3 += dot(p3, p3.yzx + 33.33);
                return fract((p3.xx + p3.yz) * p3.zy);
            }

            // ruído de gradientes que giram com o tempo (cs = cos, sen da "evolução"): muda suave, sem pular
            float gnoise(vec2 p, vec2 cs) {
                vec2 i = floor(p);
                vec2 f = fract(p);
                vec2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
                vec2 g = hash22(i) * 2.0 - 1.0;
                float a = dot(vec2(g.x * cs.x - g.y * cs.y, g.x * cs.y + g.y * cs.x), f);
                g = hash22(i + vec2(1.0, 0.0)) * 2.0 - 1.0;
                float b = dot(vec2(g.x * cs.x - g.y * cs.y, g.x * cs.y + g.y * cs.x), f - vec2(1.0, 0.0));
                g = hash22(i + vec2(0.0, 1.0)) * 2.0 - 1.0;
                float c = dot(vec2(g.x * cs.x - g.y * cs.y, g.x * cs.y + g.y * cs.x), f - vec2(0.0, 1.0));
                g = hash22(i + vec2(1.0, 1.0)) * 2.0 - 1.0;
                float d = dot(vec2(g.x * cs.x - g.y * cs.y, g.x * cs.y + g.y * cs.x), f - vec2(1.0, 1.0));
                return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
            }

            // P: ponto da camada em unidades do menor lado (centro = 0,0). Devolve de onde ler a textura.
            vec2 warpOne(vec2 P, vec4 A, vec4 B, vec4 C, vec2 sc) {
                float k = A.x;
                vec2 c0 = (A.yz - 0.5) * sc;
                if (k < 1.5) {
                    // 1 ONDA: A=(k, ângulo, largura, altura) B=(fase, tipo, fixar bordas)
                    vec2 dir = vec2(cos(A.y), sin(A.y));
                    float x = dot(P, dir) / A.z - B.x;
                    float w;
                    if (B.y < 0.5) w = sin(TAU * x);
                    else if (B.y < 1.5) w = abs(fract(x - 0.25) * 4.0 - 2.0) - 1.0;
                    else w = fract(x) * 2.0 - 1.0;
                    float amp = A.w;
                    if (B.z > 0.5) {
                        vec2 uv = P / sc + 0.5;
                        float e = min(min(uv.x, 1.0 - uv.x), min(uv.y, 1.0 - uv.y));
                        amp *= smoothstep(0.0, 0.12, e);
                    }
                    return P + vec2(-dir.y, dir.x) * (amp * w);
                } else if (k < 2.5) {
                    // 2 ONDULAÇÃO CIRCULAR: A=(k, cx, cy, altura) B=(largura, fase, raio, atenuação)
                    vec2 d = P - c0;
                    float r = length(d);
                    if (r < 0.00001) return P;
                    float w = sin(TAU * (r / B.x - B.y));
                    float fall = smoothstep(0.0, B.x * 0.5, r) * exp(-B.w * r);
                    if (B.z > 0.0) fall *= 1.0 - smoothstep(0.0, B.z, r);
                    return P + d / r * (A.w * w * fall);
                } else if (k < 3.5) {
                    // 3 REDEMOINHO: A=(k, cx, cy, raio) B=(ângulo)
                    vec2 d = P - c0;
                    float t = clamp(1.0 - length(d) / A.w, 0.0, 1.0);
                    return c0 + rot2(d, -B.x * t * t * (3.0 - 2.0 * t));
                } else if (k < 4.5) {
                    // 4 PINÇAR/SALIÊNCIAS: A=(k, cx, cy, raio) B=(quantidade -1..1)
                    vec2 d = P - c0;
                    float len = length(d);
                    float r = len / A.w;
                    if (r >= 1.0 || len < 0.00001) return P;
                    return c0 + d * (pow(r, 1.0 + B.x) / r);
                } else if (k < 5.5) {
                    // 5 PITADA/DILATAÇÃO INTERNA: A=(k, cx, cy, raio) B=(ampliação, suavidade da borda)
                    vec2 d = P - c0;
                    float r = length(d) / A.w;
                    if (r >= 1.0) return P;
                    float w = B.y > 0.0 ? smoothstep(1.0 - B.y, 1.0, r) : 0.0;
                    return c0 + mix(d / B.x, d, w);
                } else if (k < 6.5) {
                    // 6 APERTAR: A=(k, eixo, quantidade, centro)
                    vec2 uv = P / sc + 0.5;
                    if (A.y < 0.5) {
                        float x = uv.x * 2.0 - 1.0;
                        float s = 1.0 + A.z * (1.0 - x * x);
                        float cy = (A.w - 0.5) * sc.y;
                        return vec2(P.x, cy + (P.y - cy) * s);
                    }
                    float y = uv.y * 2.0 - 1.0;
                    float s2 = 1.0 + A.z * (1.0 - y * y);
                    float cx = (A.w - 0.5) * sc.x;
                    return vec2(cx + (P.x - cx) * s2, P.y);
                } else if (k < 7.5) {
                    // 7 PIXELATE: A=(k, largura, altura) em unidades do menor lado
                    vec2 uv = P / sc + 0.5;
                    vec2 cell = vec2(A.y, A.z) / sc;
                    uv = (floor(uv / cell) + 0.5) * cell;
                    uv = min(uv, vec2(1.0) - 0.5 / uQuad);
                    return (uv - 0.5) * sc;
                } else if (k < 8.5) {
                    // 8 DESLOCAMENTO TURBULENTO: A=(k, quantidade, tamanho, complexidade) B=(cos evol, sen evol, desl x, desl y) C=(semente, fixar)
                    vec2 q = P / A.z + B.zw + vec2(C.x * 13.37, C.x * 7.91);
                    vec2 sum = vec2(0.0);
                    float amp = 1.0;
                    float norm = 0.0;
                    float fr = 1.0;
                    for (int i = 0; i < 4; i++) {
                        if (float(i) >= A.w) break;
                        sum += amp * vec2(gnoise(q * fr, B.xy), gnoise(q * fr + 31.7, B.xy));
                        norm += amp;
                        amp *= 0.5;
                        fr *= 2.0;
                    }
                    float f = 1.0;
                    if (C.y > 0.5) {
                        vec2 uv = P / sc + 0.5;
                        float e = min(min(uv.x, 1.0 - uv.x), min(uv.y, 1.0 - uv.y));
                        f = smoothstep(0.0, 0.12, e);
                    }
                    return P + sum / norm * (A.y * 1.6 * f);
                } else if (k < 9.5) {
                    // 9 ESPELHAR: A=(k, cx, cy, ângulo) B=(inverter lado)
                    vec2 n = vec2(cos(A.w), sin(A.w));
                    float dd = dot(P - c0, n);
                    float s = B.x > 0.5 ? -1.0 : 1.0;
                    if (dd * s < 0.0) P -= 2.0 * dd * n;
                    return P;
                } else if (k < 10.5) {
                    // 10 CALEIDOSCÓPIO: A=(k, cx, cy, segmentos) B=(rotação, ângulo da fonte, zoom)
                    vec2 d = P - c0;
                    float r = length(d) / B.z;
                    float seg = TAU / A.w;
                    float a = mod(atan(d.y, d.x) - B.x, seg);
                    a = abs(a - seg * 0.5) + B.y;
                    return c0 + r * vec2(cos(a), sin(a));
                } else if (k < 11.5) {
                    // 11 COORDENADAS POLARES: A=(k, cx, cy, modo) B=(interpolação)
                    vec2 uv0 = P / sc + 0.5;
                    float Rm = 0.5 * length(sc);
                    vec2 mapped;
                    if (A.w < 0.5) {
                        vec2 d = P - c0;
                        mapped = vec2(atan(d.x, -d.y) / TAU + 0.5, length(d) / Rm);
                    } else {
                        float ang = (uv0.x - 0.5) * TAU;
                        float rad = uv0.y * Rm;
                        mapped = (c0 + rad * vec2(sin(ang), -cos(ang))) / sc + 0.5;
                    }
                    return (mix(uv0, mapped, B.x) - 0.5) * sc;
                } else if (k < 12.5) {
                    // 12 GIRAR A PEÇA: A=(k, bloco, ângulo, aleatoriedade) B=(semente)
                    vec2 Q = P / A.y;
                    vec2 cell = floor(Q);
                    vec2 loc = fract(Q) - 0.5;
                    float h = hash22(cell + B.x * 7.0).x * 2.0 - 1.0;
                    loc = rot2(loc, A.z * mix(1.0, h, A.w));
                    return (cell + 0.5 + loc) * A.y;
                } else if (k < 13.5) {
                    // 13 MUDAR A PEÇA: A=(k, largura, altura, deslocamento) B=(semente, densidade, passo, direção) C=(aleatoriedade da direção)
                    vec2 cell = floor(P / vec2(A.y, A.z));
                    vec2 h = hash22(cell + vec2(B.x * 3.7 + B.z * 11.3, B.x * 1.9 - B.z * 5.1));
                    if (h.x > B.y) return P;
                    vec2 h2 = hash22(cell + vec2(B.z * 17.0 + 5.5, B.x * 9.1 + 2.2));
                    float a = B.w + C.x * (h2.x * 2.0 - 1.0) * PI;
                    return P + vec2(cos(a), sin(a)) * (A.w * (h2.y * 2.0 - 1.0));
                } else if (k < 14.5) {
                    // 14 AZULEJOS: A=(k, tamanho, ângulo, espelhar) B=(desl x, desl y)
                    vec2 Q = rot2(P, -A.z) / (A.y * sc) + 0.5 + B.xy;
                    if (A.w > 0.5) Q = 1.0 - abs(1.0 - mod(Q, 2.0));
                    else Q = fract(Q);
                    return (Q - 0.5) * sc;
                }
                // 15 CURVATURA DO FRACTAL: A=(k, quantidade, tamanho, iterações) B=(fase)
                float kf = TAU / A.z;
                for (int i = 0; i < 4; i++) {
                    if (float(i) >= A.w) break;
                    float fi = float(i) + 1.0;
                    vec2 o = vec2(sin(P.y * kf * fi + B.x * (1.0 + 0.37 * fi)), cos(P.x * kf * fi + B.x * (1.3 + 0.23 * fi)));
                    P += o * (A.y / fi);
                }
                return P;
            }

            // uv da camada (origem no topo) -> uv de onde ler; gMask apaga o que veio de fora da camada
            vec2 warpUV(vec2 uv) {
                float m = min(uQuad.x, uQuad.y);
                vec2 sc = uQuad / m;
                vec2 P = (uv - 0.5) * sc;
                for (int i = 0; i < 3; i++) {
                    if (uWA[i].x < 0.5) break;
                    P = warpOne(P, uWA[i], uWB[i], uWC[i], sc);
                }
                vec2 r = P / sc + 0.5;
                vec2 e = clamp(r * uQuad + 0.5, 0.0, 1.0) * clamp((1.0 - r) * uQuad + 0.5, 0.0, 1.0);
                gMask = e.x * e.y;
                return r;
            }
            #endif
            void main() {
                vec2 uv = vTex;
                float wmask = 1.0;
                #ifdef MM_WARP
                if (uWA[0].x > 0.5) {
                    // distorção (efeitos da categoria Distorção): trabalha no espaço da camada, sem o giro do quadro fora da tela
                    vec2 lu = warpUV(vec2(vTex.x, mix(vTex.y, 1.0 - vTex.y, uWFlip)));
                    uv = vec2(lu.x, mix(lu.y, 1.0 - lu.y, uWFlip));
                    wmask = gMask;
                }
                #endif
                if (uFx.z > 0.5) {
                    uv = (floor(uv * uFx.z) + 0.5) / uFx.z;
                }
                vec4 c = texture2D(uTex, uv);
                if (uFx.y > 0.0) {
                    float r = uFx.y;
                    vec4 s = c;
                    s += texture2D(uTex, uv + vec2(r, 0.0));
                    s += texture2D(uTex, uv + vec2(-r, 0.0));
                    s += texture2D(uTex, uv + vec2(0.0, r));
                    s += texture2D(uTex, uv + vec2(0.0, -r));
                    s += texture2D(uTex, uv + vec2(r, r));
                    s += texture2D(uTex, uv + vec2(-r, r));
                    s += texture2D(uTex, uv + vec2(r, -r));
                    s += texture2D(uTex, uv + vec2(-r, -r));
                    c = s / 9.0;
                }
                c *= wmask;
                if (uUseMask > 1.5) {
                    // contorno: maior opacidade da silhueta num anel em volta (uv da mídia; fora do quadro = vazio)
                    vec2 m0 = (vTex - 0.5) * uGrow + 0.5;
                    float best = 0.0;
                    for (int i = 0; i < 12; i++) {
                        float ang = float(i) * 0.5236;
                        vec2 d = vec2(cos(ang), sin(ang)) * uRimR;
                        for (int k = 1; k <= 3; k++) {
                            vec2 p = m0 + d * (float(k) / 3.0);
                            if (p.x >= 0.0 && p.x <= 1.0 && p.y >= 0.0 && p.y <= 1.0) {
                                best = max(best, texture2D(uMask, p).a);
                            }
                        }
                    }
                    c = vec4(uRimCol * best, best);
                } else if (uUseMask > 0.5) c *= texture2D(uMask, uv).a;
                float a = c.a;
                vec3 rgb = a > 0.0 ? c.rgb / a : vec3(0.0);
                rgb += uAdj.x;
                rgb = (rgb - 0.5) * uAdj.y + 0.5;
                float g = dot(rgb, vec3(0.299, 0.587, 0.114));
                rgb = mix(vec3(g), rgb, uAdj.z);
                vec3 sep = vec3(
                    dot(rgb, vec3(0.393, 0.769, 0.189)),
                    dot(rgb, vec3(0.349, 0.686, 0.168)),
                    dot(rgb, vec3(0.272, 0.534, 0.131)));
                rgb = mix(rgb, sep, uAdj.w);
                rgb = mix(rgb, 1.0 - rgb, uFx.x);
                float v = 1.0 - uFx.w * smoothstep(0.35, 0.95, length(vTex - 0.5) * 1.414);
                rgb = clamp(rgb * v, 0.0, 1.0);
                gl_FragColor = vec4(rgb * a, a) * uAlpha;
            }
        """
    }
}
