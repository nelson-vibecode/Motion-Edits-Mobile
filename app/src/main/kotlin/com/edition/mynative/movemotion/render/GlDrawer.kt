package com.edition.mynative.movemotion

import com.edition.mynative.movemotion.engine.GlContext
import com.edition.mynative.movemotion.engine.ShaderCache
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
import android.opengl.GLES30
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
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
    private var uPP = -1
    private var uPQ = -1
    private var uPN = -1
    private var uFA = -1
    private var uFB = -1
    private var uFC = -1
    private var uFN = -1
    private var uFM = -1
    private var uFT = -1
    private var uFP = -1
    private var uDF = -1
    private var uKeyA = -1
    private var uKeyC = -1
    private var uShA = -1
    private var uShB = -1
    private var uShC = -1
    private var uDS = -1
    private var dfTex = 0
    private var uRG = -1
    private var uRM0 = -1
    private var uRM1 = -1
    private var uRL = -1
    private var rigTexId = 0
    private val rigPose = FloatArray(16 * 6)
    private val rigInv = FloatArray(6)
    private val rigTmp = FloatArray(6)
    private val rm0 = FloatArray(16 * 4)
    private val rm1 = FloatArray(16 * 4)
    private val rb = FloatArray(16 * 4)
    private var uRB = -1
    private var uRJ = -1
    private var uRX = -1
    private val rj = FloatArray(16 * 4)
    private val rx = FloatArray(16 * 4)
    private var uRC0 = -1
    private var uRC1 = -1
    private var uRA = -1
    private val rc0 = FloatArray(16 * 4)
    private val rc1 = FloatArray(16 * 4)
    private val ra = FloatArray(16 * 4)
    private val rigInv2 = FloatArray(6)
    private val rigM2 = FloatArray(6)

    private fun rig_k(rg: RigData, k: Int, pv: FloatArray): Float {
        val pi = RigTemplates.partParam(k, 0)
        return if (pi < pv.size) pv[pi] else 0f
    }

    /** Pivot Tail da parte [k] para o shader: curvatura, início (x com a proporção), início y, ângulo do eixo; zeros se reta. */
    private fun rigBendVec(rg: RigData, k: Int, pv: FloatArray, ar: Float, out: FloatArray, o: Int) {
        out[o] = 0f; out[o + 1] = 0f; out[o + 2] = 0f; out[o + 3] = 0f
        if (!rg.bendOn(k)) return
        val deg = rig_k(rg, k, pv)
        if (abs(deg) <= 0.01f) return
        val sx = rg.bend[k * 5 + 1] * ar
        val sy = rg.bend[k * 5 + 2]
        val dx = rg.bend[k * 5 + 3] * ar - sx
        val dy = rg.bend[k * 5 + 4] - sy
        val len = kotlin.math.hypot(dx, dy)
        out[o] = Math.toRadians(deg.toDouble()).toFloat() / max(len, 0.05f)
        out[o + 1] = sx; out[o + 2] = sy
        out[o + 3] = if (len < 1e-4f) (-Math.PI / 2).toFloat() else kotlin.math.atan2(dy, dx)
    }
    private val rigTexes = object : LinkedHashMap<RigData, Int>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<RigData, Int>): Boolean {
            if (size <= 4) return false
            GLES20.glDeleteTextures(1, intArrayOf(eldest.value), 0)
            return true
        }
    }

    /** Mapa de partes do Rig como textura de 1 byte por ponto (sem filtro: cada valor é o número de uma parte). */
    private fun rigTexture(r: RigData): Int {
        rigTexes[r]?.let { return it }
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        val bb = java.nio.ByteBuffer.allocateDirect(r.labels.size).order(java.nio.ByteOrder.nativeOrder())
        bb.put(r.labels)
        bb.position(0)
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, r.w, r.h, 0, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, bb)
        rigTexes[r] = t[0]
        return t[0]
    }

    private val fieldTexes = object : LinkedHashMap<DispField, Int>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<DispField, Int>): Boolean {
            if (size <= 4) return false
            GLES20.glDeleteTextures(1, intArrayOf(eldest.value), 0)
            return true
        }
    }

    /** Textura da deformação pintada: 16 bits por eixo em 4 bytes, SEM filtro (o shader mistura os vizinhos). */
    private fun fieldTexture(f: DispField): Int {
        fieldTexes[f]?.let { return it }
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        val bb = java.nio.ByteBuffer.allocateDirect(f.data.size).order(java.nio.ByteOrder.nativeOrder())
        bb.put(f.data)
        bb.position(0)
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, f.w, f.h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, bb)
        fieldTexes[f] = t[0]
        return t[0]
    }
    private val ptA = FloatArray(24 * 4)
    private val ptB = FloatArray(24 * 4)
    private var uQuad = -1
    private var uWFlip = -1
    private var uBx = -1
    private var uWM0 = -1
    private var uWM1 = -1
    private var uWM2 = -1
    private var uLod = -1
    private val wmTex = IntArray(3)

    /** Texturas das áreas desenhadas (cache por imagem + suavidade, as mais antigas saem). */
    private class WmKey(val bmp: Bitmap, val soft: Int) {
        override fun equals(other: Any?) = other is WmKey && other.bmp === bmp && other.soft == soft
        override fun hashCode() = System.identityHashCode(bmp) * 31 + soft
    }

    private val warpMasks = object : LinkedHashMap<WmKey, Int>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<WmKey, Int>): Boolean {
            if (size <= 12) return false
            GLES20.glDeleteTextures(1, intArrayOf(eldest.value), 0)
            return true
        }
    }

    /** O que o shader leve consegue sozinho: Recorte (máscara), Chroma key e Sombra em degradê. */
    private class LiteFx(val mask: WarpMask?, val key: FloatArray?, val shade: FloatArray?)

    /**
     * Camada cujos únicos efeitos são Recorte e/ou Chroma key (sem distorção, Rig ou outro efeito): o shader leve
     * resolve, sem usar o completo (que é pesado e derruba a taxa de quadros). Senão null.
     */
    private fun liteFx(w: WarpData): LiteFx? {
        val fx = w.fx ?: return null
        val n = w.fxCount
        if (n < 1 || n > 3 || fx.size < 36) return null
        if (w.v[0] != 0f || w.v[4] != 0f || w.v[8] != 0f) return null
        if (w.count > 0 || w.field != null || w.rig != null) return null
        var mask: WarpMask? = null
        var key: FloatArray? = null
        var shade: FloatArray? = null
        for (i in 0 until n) {
            val kind = fx[4 * i]
            if (kind == 29f) {
                if (mask != null || fx[4 * i + 1] > 0.5f) return null
                val t = w.fxt
                if (t != null && (t[4 * i] != 0f || t[4 * i + 1] != 0f || t[4 * i + 2] != 0f || t[4 * i + 3] != 1f)) return null
                val mi = w.fxm?.get(i)?.toInt() ?: return null
                mask = w.masks.getOrNull(mi) ?: return null
            } else if (kind == 30f) {
                if (key != null) return null
                key = floatArrayOf(fx[4 * i + 1], fx[4 * i + 2], fx[4 * i + 3], fx[12 + 4 * i], fx[13 + 4 * i], fx[14 + 4 * i])
            } else if (kind == 31f) {
                if (shade != null) return null
                shade = floatArrayOf(
                    fx[4 * i + 1], fx[4 * i + 2], fx[4 * i + 3], fx[12 + 4 * i], fx[13 + 4 * i],
                    fx[24 + 4 * i], fx[25 + 4 * i], fx[26 + 4 * i]
                )
            } else {
                return null
            }
        }
        return LiteFx(mask, key, shade)
    }

    private fun warpMaskTexture(m: WarpMask): Int {
        val key = WmKey(m.bmp, (m.soft * 100f).toInt())
        warpMasks[key]?.let { return it }
        val src = if (m.soft > 0.005f) WarpMaskBlur.soften(m.bmp, m.soft) else m.bmp
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, src, 0)
        if (src !== m.bmp) src.recycle()
        warpMasks[key] = t[0]
        return t[0]
    }
    private val warpZero = FloatArray(12)
    private val fxtId = floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    private val fxpId = floatArrayOf(0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f)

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
    private val bendGrids = HashMap<Int, FloatBuffer>()

    /** Grade de [n] x [n] células; [n] cresce com o tamanho do objeto e a força da curva (curva lisa mesmo em objeto grande). */
    private fun bendGridFor(n: Int): FloatBuffer = bendGrids.getOrPut(n) { buildBendGrid(n) }

    /** Células por lado: o erro da corda (c² · k / 8) fica abaixo de ~0,35 px; de 72 a 240, em degraus de 24. */
    private fun bendCells(l: LayerSnap, width: Int, height: Int, k: Float): Int {
        val diag = kotlin.math.hypot(l.w * width, l.h * height)
        val need = diag * kotlin.math.sqrt(abs(k) / 2.8f)
        val step = (kotlin.math.ceil(need / 24f) * 24f).toInt()
        return step.coerceIn(BEND_GRID, 240)
    }

    private fun buildBendGrid(n: Int): FloatBuffer {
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
        return ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            .apply { put(a); position(0) }
    }

    /** Um programa de shader (variante) com as localizações dos uniforms dele. */
    private class Prog(val id: Int, val locs: IntArray)

    /** Sem distorção (camadas comuns): o shader mais leve, usado na maioria dos desenhos. */
    private var progLight: Prog? = null

    /** Com distorção (ondas, pontos, deformação, área desenhada), sem efeitos por cima nem Rig. Compila ao usar. */
    private var progWarp: Prog? = null

    /** Completo (efeitos por cima e Rig): o mais pesado, só quando a camada precisa. Compila ao usar. */
    private var progFull: Prog? = null
    private var warpFailed = false
    private var fullFailed = false
    private var cur: Prog? = null
    private var viewW = 1f
    private var viewH = 1f

    /** Nomes dos uniforms, na ordem em que [applyLocs] os distribui pelos campos. */
    private val locNames = arrayOf(
        "uRect",
        "uTex",
        "uAlpha",
        "uBox",
        "uRot",
        "uView",
        "uAdj",
        "uFx",
        "uTilt",
        "uSkew",
        "uBend",
        "uFlip",
        "uMask",
        "uUseMask",
        "uRimCol",
        "uRimR",
        "uGrow",
        "uZ",
        "uWA[0]",
        "uWB[0]",
        "uWC[0]",
        "uPP[0]",
        "uPQ[0]",
        "uPN",
        "uFA[0]",
        "uFB[0]",
        "uFC[0]",
        "uFN",
        "uFM",
        "uRG",
        "uRM0[0]",
        "uRM1[0]",
        "uRB[0]",
        "uRJ[0]",
        "uRX[0]",
        "uRC0[0]",
        "uRC1[0]",
        "uRA[0]",
        "uRL",
        "uFT[0]",
        "uFP[0]",
        "uDF",
        "uDS",
        "uQuad",
        "uWFlip",
        "uWM0",
        "uWM1",
        "uWM2",
        "uLod",
        "uBx",
        "uKeyA",
        "uKeyC",
        "uShA",
        "uShB",
        "uShC"
    )

    private fun applyLocs(a: IntArray) {
        uRect = a[0]
        uTex = a[1]
        uAlpha = a[2]
        uBox = a[3]
        uRot = a[4]
        uView = a[5]
        uAdj = a[6]
        uFx = a[7]
        uTilt = a[8]
        uSkew = a[9]
        uBend = a[10]
        uFlip = a[11]
        uMask = a[12]
        uUseMask = a[13]
        uRimCol = a[14]
        uRimR = a[15]
        uGrow = a[16]
        uZ = a[17]
        uWA = a[18]
        uWB = a[19]
        uWC = a[20]
        uPP = a[21]
        uPQ = a[22]
        uPN = a[23]
        uFA = a[24]
        uFB = a[25]
        uFC = a[26]
        uFN = a[27]
        uFM = a[28]
        uRG = a[29]
        uRM0 = a[30]
        uRM1 = a[31]
        uRB = a[32]
        uRJ = a[33]
        uRX = a[34]
        uRC0 = a[35]
        uRC1 = a[36]
        uRA = a[37]
        uRL = a[38]
        uFT = a[39]
        uFP = a[40]
        uDF = a[41]
        uDS = a[42]
        uQuad = a[43]
        uWFlip = a[44]
        uBx = a[49]
        uKeyA = a[50]
        uKeyC = a[51]
        uShA = a[52]
        uShB = a[53]
        uShC = a[54]
        uWM0 = a[45]
        uWM1 = a[46]
        uWM2 = a[47]
        uLod = a[48]
    }

    /** Precisa de um contexto GL atual. Só o shader leve é compilado aqui; os outros compilam quando alguma camada precisa. */
    fun init(): Boolean {
        warpFailed = false
        fullFailed = false
        // o nome da GPU ajuda a escolher o nível-base de qualidade dos efeitos (aparelho com GPU fraca)
        try {
            com.edition.mynative.movemotion.engine.DeviceTier.noteGpu(GLES20.glGetString(GLES20.GL_RENDERER))
        } catch (_: Throwable) {
        }
        val p = linkVariant(0) ?: return false
        progLight = p
        aPos = 0
        cur = null
        useProg(p, true)
        return true
    }

    /** [flags]: 1 = distorção (MM_WARP), 2 = efeitos por cima e Rig (MM_FX). Devolve null se o aparelho recusar. */
    private fun linkVariant(flags: Int): Prog? {
        val defs = (if (flags and 1 != 0) "#define MM_WARP\n" else "") + (if (flags and 2 != 0) "#define MM_FX\n" else "")
        // a posição do vértice fica sempre no atributo 0, igual nas três variantes
        val p = linkCached(VERTEX, defs + FRAGMENT, "aPos")
        if (p == 0) return null
        return Prog(p, IntArray(locNames.size) { GLES20.glGetUniformLocation(p, locNames[it]) })
    }

    /**
     * Compila e liga um programa, usando o binário guardado no disco quando existe (ES 3+; ver [ShaderCache]).
     * [bind0]: atributo que fica na posição 0 (null = não fixa). Devolve 0 se o aparelho recusar.
     */
    private fun linkCached(vsSrc: String, fsSrc: String, bind0: String?): Int {
        val key = ShaderCache.key(vsSrc, fsSrc, bind0 ?: "")
        if (key != null) {
            val bin = ShaderCache.read(key)
            if (bin != null) {
                while (GLES20.glGetError() != GLES20.GL_NO_ERROR) { /* limpa erros antigos */ }
                val cp = GLES20.glCreateProgram()
                var good = false
                try {
                    GLES30.glProgramBinary(cp, bin.format, bin.data, bin.data.capacity())
                    val st = IntArray(1)
                    GLES20.glGetProgramiv(cp, GLES20.GL_LINK_STATUS, st, 0)
                    good = st[0] != 0 && GLES20.glGetError() == GLES20.GL_NO_ERROR
                } catch (_: Throwable) {
                }
                if (good) return cp
                // driver não aceitou o binário (atualizou, arquivo ruim): apaga e compila de novo
                GLES20.glDeleteProgram(cp)
                ShaderCache.delete(key)
            }
        }
        val vs = compile(GLES20.GL_VERTEX_SHADER, vsSrc)
        if (vs == 0) return 0
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, fsSrc)
        if (fs == 0) {
            GLES20.glDeleteShader(vs)
            return 0
        }
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vs)
        GLES20.glAttachShader(p, fs)
        if (bind0 != null) GLES20.glBindAttribLocation(p, 0, bind0)
        if (key != null) {
            try {
                GLES30.glProgramParameteri(p, GLES30.GL_PROGRAM_BINARY_RETRIEVABLE_HINT, GLES20.GL_TRUE)
            } catch (_: Throwable) {
            }
        }
        GLES20.glLinkProgram(p)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            GLES20.glDeleteProgram(p)
            return 0
        }
        if (key != null) ShaderCache.save(key, p)
        return p
    }

    /** Compila já as variantes de distorção (1) e/ou completa (2), antes de alguma camada precisar delas (thread do GL). */
    fun warmPrograms(flags: Int) {
        if (flags and 1 != 0) variantWarp(false)
        if (flags and 2 != 0) variantWarp(true)
    }

    /** A variante com distorção ([full] = com efeitos por cima e Rig); compila na primeira vez. Null se não compilar. */
    private fun variantWarp(full: Boolean): Prog? {
        if (full) {
            if (progFull == null && !fullFailed) {
                progFull = linkVariant(3)
                if (progFull == null) fullFailed = true
            }
            return progFull
        }
        if (progWarp == null && !warpFailed) {
            progWarp = linkVariant(1)
            if (progWarp == null) warpFailed = true
        }
        return progWarp
    }

    /**
     * Liga o programa [p] e refaz nele o que vale para o desenho todo: unidades das texturas, grade padrão e o
     * tamanho da saída. Cada programa guarda os seus próprios uniforms, então isto roda ao TROCAR de programa.
     */
    private fun useProg(p: Prog, force: Boolean = false) {
        if (!force && cur === p) return
        cur = p
        program = p.id
        GLES20.glUseProgram(p.id)
        applyLocs(p.locs)
        GLES20.glUniform1i(uTex, 0)
        GLES20.glUniform1i(uMask, 1)
        GLES20.glUniform1i(uWM0, 2)
        GLES20.glUniform1i(uWM1, 3)
        GLES20.glUniform1i(uWM2, 4)
        GLES20.glUniform1i(uDF, 5)
        GLES20.glUniform1i(uRL, 6)
        GLES20.glUniform4f(uDS, 0f, 0f, 1f, 1f)
        GLES20.glUniform1f(uUseMask, 0f)
        GLES20.glUniform2f(uView, viewW, viewH)
    }

    /** Tamanho da saída atual (px): guardado para valer também no programa que for ligado depois. */
    private fun setView(w: Float, h: Float) {
        viewW = w
        viewH = h
        GLES20.glUniform2f(uView, w, h)
    }

    fun release() {
        if (textures.isNotEmpty()) {
            val ids = textures.values.toIntArray()
            GLES20.glDeleteTextures(ids.size, ids, 0)
        }
        textures.clear()
        if (warpMasks.isNotEmpty()) {
            val ids = warpMasks.values.toIntArray()
            GLES20.glDeleteTextures(ids.size, ids, 0)
        }
        warpMasks.clear()
        if (fieldTexes.isNotEmpty()) {
            val ids = fieldTexes.values.toIntArray()
            GLES20.glDeleteTextures(ids.size, ids, 0)
        }
        fieldTexes.clear()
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
        for (pr in arrayOf(progLight, progWarp, progFull)) if (pr != null) GLES20.glDeleteProgram(pr.id)
        progLight = null
        progWarp = null
        progFull = null
        cur = null
        program = 0
    }

    /** Desenha [f] num quadro fora da tela [w]x[h] com fundo transparente e devolve como Bitmap (null se falhar). */
    fun renderToBitmap(f: FrameSnap, w: Int, h: Int): Bitmap? {
        val fbo = makeFbo(w, h) ?: return null
        try {
            draw(f, w, h, 0f)
            val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
            buf.rewind()
            val raw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            raw.copyPixelsFromBuffer(buf)
            // a leitura começa por baixo: vira de cima para baixo
            val m = Matrix()
            m.postScale(1f, -1f)
            val out = Bitmap.createBitmap(raw, 0, 0, w, h, m, false)
            if (out !== raw) raw.recycle()
            return out
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            freeFbo(fbo)
        }
    }

    fun draw(f: FrameSnap, width: Int, height: Int, clearAlpha: Float = 1f) {
        GLES20.glViewport(0, 0, width, height)
        val bg = f.background
        GLES20.glClearColor(
            Color.red(bg) / 255f * clearAlpha, Color.green(bg) / 255f * clearAlpha,
            Color.blue(bg) / 255f * clearAlpha, clearAlpha
        )
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (f.layers.isEmpty()) return

        viewW = width.toFloat()
        viewH = height.toFloat()
        // cada desenho escolhe o programa que precisa; o quadro começa no leve (liga o programa, as unidades das
        // texturas e o tamanho da saída)
        val light = progLight ?: return
        useProg(light, true)
        GLES20.glEnable(GLES20.GL_BLEND)
        // bitmaps do Android são pré-multiplicados
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)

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
                if (rim != null) drawQuad(l, rim.tex, width, height, offX, offY, 1f, gx, gy, false)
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
        growX: Float = 1f, growY: Float = 1f, warpOn: Boolean = true
    ) {
        // distorção (categoria Distorção): na camada em si e no quadro do grupo; nunca no contorno (borda)
        val wp = l.warp
        var warpUse = warpOn && !warpFailed && wp != null && wp.v.size >= 36
        // só o Recorte (sem distorção, Rig ou outro efeito): o shader leve recorta pela máscara, sem engasgar o vídeo
        var lite = if (warpUse) liteFx(wp!!) else null
        if (lite != null && lite.mask != null && flip != 0f) lite = null // a máscara do Recorte só vale fora do quadro de grupo
        val cutMask = lite?.mask
        val cutTex = if (cutMask != null) warpMaskTexture(cutMask) else 0
        if (lite != null && (cutMask == null || cutTex != 0)) warpUse = false
        val keyArr = if (lite != null && !warpUse) lite.key else null
        val shadeArr = if (lite != null && !warpUse) lite.shade else null
        // efeitos por cima (Aura, Fumaça, desfoques...) e Rig só existem no shader COMPLETO, o mais pesado
        var fxUse = warpUse && ((wp!!.fx != null && wp.fxCount > 0) || (wp.rig != null && wp.rigV != null))
        var prog: Prog? = null
        if (warpUse) {
            prog = variantWarp(fxUse)
            if (prog == null && fxUse) {
                // o completo não compilou neste aparelho: segue só com a distorção
                fxUse = false
                prog = variantWarp(false)
            }
            if (prog == null) warpUse = false
        }
        // camada comum: shader leve (uma fração do custo); distorção: sem fx/Rig; completo: só se precisar
        useProg(prog ?: progLight ?: return)
        dfTex = 0
        if (warpUse && wp!!.field != null) dfTex = fieldTexture(wp.field)
        // Rig de boneco: o quadro cresce para os braços e pernas poderem passar da caixa original do objeto
        val rigOn = fxUse && wp!!.rig != null && wp.rigV != null
        rigTexId = if (rigOn) rigTexture(wp!!.rig!!) else 0
        val rgrow = if (rigOn) 2f else 1f
        val gX = growX * rgrow
        val gY = growY * rgrow
        if (warpUse) {
            // texturas das áreas desenhadas: criadas antes de ligar a textura da camada (criar mexe na unidade 0)
            for (i in 0..2) {
                val m = wp!!.masks[i]
                wmTex[i] = if (m != null) warpMaskTexture(m) else 0
            }
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        // texto: a opacidade da cor vale para o texto todo (formas já levam isso na textura)
        val alpha = if (l.source is TextSource) l.opacity * l.fillAlpha else l.opacity
        GLES20.glUniform1f(uAlpha, alpha.coerceIn(0f, 1f))
        GLES20.glUniform1f(uFlip, flip)
        if (warpUse) {
            GLES20.glUniform2f(uBx, if (rigOn) 1f else growX, if (rigOn) 1f else growY)
            val wv = wp!!.v
            GLES20.glUniform4fv(uWA, 3, wv, 0)
            GLES20.glUniform4fv(uWB, 3, wv, 12)
            GLES20.glUniform4fv(uWC, 3, wv, 24)
            if (dfTex != 0) {
                GLES20.glActiveTexture(GLES20.GL_TEXTURE5)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, dfTex)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glUniform4f(uDS, wp.fieldAmount, 1f, wp.field!!.w.toFloat(), wp.field.h.toFloat())
            } else {
                GLES20.glUniform4f(uDS, 0f, 0f, 1f, 1f)
            }
            val pp = wp.pts
            if (pp != null && wp.count > 0) {
                for (j in 0 until wp.count) {
                    ptA[j * 4] = pp[j * 8]
                    ptA[j * 4 + 1] = pp[j * 8 + 1]
                    ptA[j * 4 + 2] = pp[j * 8 + 2]
                    ptA[j * 4 + 3] = pp[j * 8 + 3]
                    ptB[j * 4] = pp[j * 8 + 4]
                    ptB[j * 4 + 1] = pp[j * 8 + 5]
                    ptB[j * 4 + 2] = pp[j * 8 + 6]
                    ptB[j * 4 + 3] = 0f
                }
                GLES20.glUniform4fv(uPP, wp.count, ptA, 0)
                GLES20.glUniform4fv(uPQ, wp.count, ptB, 0)
                GLES20.glUniform1f(uPN, wp.count.toFloat())
            } else {
                GLES20.glUniform1f(uPN, 0f)
            }
            for (i in 0..2) {
                if (wmTex[i] != 0) {
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE2 + i)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, wmTex[i])
                }
            }
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            val fxa = wp.fx
            if (fxUse && fxa != null && wp.fxCount > 0) {
                GLES20.glUniform4fv(uFA, 3, fxa, 0)
                GLES20.glUniform4fv(uFB, 3, fxa, 12)
                GLES20.glUniform4fv(uFC, 3, fxa, 24)
                GLES20.glUniform1f(uFN, wp.fxCount.toFloat())
                val fmv = wp.fxm
                GLES20.glUniform3f(uFM, fmv?.get(0) ?: -1f, fmv?.get(1) ?: -1f, fmv?.get(2) ?: -1f)
                GLES20.glUniform4fv(uFT, 3, wp.fxt ?: fxtId, 0)
                GLES20.glUniform2fv(uFP, 3, wp.fxp ?: fxpId, 0)
            } else {
                GLES20.glUniform1f(uFN, 0f)
            }
            GLES20.glUniform2f(uQuad, l.w * width * gX, l.h * height * gY)
            // aparelho fraco: os efeitos da GPU leem menos amostras (na exportação é sempre 0 = cheio)
            GLES20.glUniform1f(uLod, EffectRegistry.effectLod())
            if (rigOn) {
                val rg = wp.rig!!
                val parts = RigTemplates.parts(rg.template)
                val ar = (l.w * width) / (l.h * height).coerceAtLeast(1e-3f)
                RigMath.poseMatrices(rg, wp.rigV!!, ar, rigPose)
                // do mais atrás para o mais à frente; o shader usa a matriz INVERSA (de onde buscar cada ponto)
                val order = parts.indices.sortedBy { parts[it].z }
                for ((n, k) in order.withIndex()) {
                    System.arraycopy(rigPose, k * 6, rigTmp, 0, 6)
                    RigMath.invert(rigTmp, rigInv)
                    rm0[n * 4] = rigInv[0]; rm0[n * 4 + 1] = rigInv[1]; rm0[n * 4 + 2] = rigInv[2]; rm0[n * 4 + 3] = rigInv[3]
                    rm1[n * 4] = rigInv[4]; rm1[n * 4 + 1] = rigInv[5]; rm1[n * 4 + 2] = (k + 1).toFloat(); rm1[n * 4 + 3] = 0f
                    // Pivot Tail da parte: [curvatura (rad/unid.), início x (já com a proporção), início y, ângulo do eixo]
                    rigBendVec(rg, k, wp.rigV!!, ar, rb, n * 4)
                    // emenda mole (slime): região do pai perto da junta, que a parte puxa junto; e caixa da parte para pular leituras
                    val bxs = rg.partBoxes()
                    val rad = if (k >= 1) rg.soft * 0.09f else 0f
                    val jxk = rg.joints[k * 2]
                    val jyk = rg.joints[k * 2 + 1]
                    rj[n * 4] = jxk; rj[n * 4 + 1] = jyk
                    rj[n * 4 + 2] = (parts[k].parent + 1).toFloat(); rj[n * 4 + 3] = rad
                    var x0 = bxs[k * 4]; var y0 = bxs[k * 4 + 1]; var x1 = bxs[k * 4 + 2]; var y1 = bxs[k * 4 + 3]
                    if (x0 > x1) { x0 = jxk; y0 = jyk; x1 = jxk; y1 = jyk }
                    if (rad > 0f) {
                        x0 = min(x0, jxk - rad / ar); x1 = max(x1, jxk + rad / ar)
                        y0 = min(y0, jyk - rad); y1 = max(y1, jyk + rad)
                    }
                    rx[n * 4] = x0 - 0.01f; rx[n * 4 + 1] = y0 - 0.01f; rx[n * 4 + 2] = x1 + 0.01f; rx[n * 4 + 3] = y1 + 0.01f
                    // se um ancestral está dobrado, as partes filhas acompanham a dobra dele:
                    // luz -> inversa do ancestral -> desfaz a curva dele -> (inversa da parte)·(ancestral) -> parte
                    var anc = parts[k].parent
                    while (anc >= 1 && !rg.bendOn(anc)) anc = parts[anc].parent
                    rc0[n * 4] = 1f; rc0[n * 4 + 1] = 0f; rc0[n * 4 + 2] = 0f; rc0[n * 4 + 3] = 1f
                    rc1[n * 4] = 0f; rc1[n * 4 + 1] = 0f; rc1[n * 4 + 2] = 0f; rc1[n * 4 + 3] = 0f
                    ra[n * 4] = 0f; ra[n * 4 + 1] = 0f; ra[n * 4 + 2] = 0f; ra[n * 4 + 3] = 0f
                    if (anc >= 1 && abs(rig_k(rg, anc, wp.rigV!!)) > 0.01f) {
                        rigBendVec(rg, anc, wp.rigV!!, ar, ra, n * 4)
                        System.arraycopy(rigPose, anc * 6, rigTmp, 0, 6)
                        RigMath.invert(rigTmp, rigInv2)
                        // primeira etapa passa a ser a inversa do ancestral
                        rm0[n * 4] = rigInv2[0]; rm0[n * 4 + 1] = rigInv2[1]; rm0[n * 4 + 2] = rigInv2[2]; rm0[n * 4 + 3] = rigInv2[3]
                        rm1[n * 4] = rigInv2[4]; rm1[n * 4 + 1] = rigInv2[5]
                        // segunda etapa: inversa da parte depois do giro do ancestral
                        System.arraycopy(rigPose, k * 6, rigTmp, 0, 6)
                        RigMath.invert(rigTmp, rigInv)
                        System.arraycopy(rigPose, anc * 6, rigTmp, 0, 6)
                        RigMath.mul(rigInv, rigTmp, rigM2)
                        rc0[n * 4] = rigM2[0]; rc0[n * 4 + 1] = rigM2[1]; rc0[n * 4 + 2] = rigM2[2]; rc0[n * 4 + 3] = rigM2[3]
                        rc1[n * 4] = rigM2[4]; rc1[n * 4 + 1] = rigM2[5]
                    }
                }
                GLES20.glUniform4fv(uRM0, 16, rm0, 0)
                GLES20.glUniform4fv(uRM1, 16, rm1, 0)
                GLES20.glUniform4fv(uRB, 16, rb, 0)
                GLES20.glUniform4fv(uRJ, 16, rj, 0)
                GLES20.glUniform4fv(uRX, 16, rx, 0)
                GLES20.glUniform4fv(uRC0, 16, rc0, 0)
                GLES20.glUniform4fv(uRC1, 16, rc1, 0)
                GLES20.glUniform4fv(uRA, 16, ra, 0)
                GLES20.glUniform4f(uRG, parts.size.toFloat(), ar, rgrow, rgrow)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE6)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, rigTexId)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            } else {
                GLES20.glUniform4f(uRG, 0f, 0f, 1f, 1f)
            }
            GLES20.glUniform1f(uWFlip, flip)
        }
        if (keyArr != null) {
            GLES20.glUniform4f(uKeyA, 1f, keyArr[0], keyArr[1], keyArr[2])
            GLES20.glUniform3f(uKeyC, keyArr[3], keyArr[4], keyArr[5])
        } else {
            GLES20.glUniform4f(uKeyA, 0f, 0f, 0f, 0f)
        }
        if (shadeArr != null) {
            val ow = l.w * width
            val oh = l.h * height
            val mn = minOf(ow, oh).coerceAtLeast(1f)
            GLES20.glUniform4f(uShA, 1f, shadeArr[0], shadeArr[1], shadeArr[2])
            GLES20.glUniform4f(uShB, shadeArr[3], shadeArr[4], ow / mn, oh / mn)
            GLES20.glUniform3f(uShC, shadeArr[5], shadeArr[6], shadeArr[7])
        } else {
            GLES20.glUniform4f(uShA, 0f, 0f, 0f, 0f)
        }
        val useMask = if (maskTex != 0) maskTex else cutTex
        if (useMask != 0) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, useMask)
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
            l.w * width / 2f * gX, l.h * height / 2f * gY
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
            val bn = bendCells(l, width, height, bp[0])
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, bendGridFor(bn))
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, bn * bn * 6)
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quad)
        } else {
            GLES20.glUniform4f(uBend, 0f, 0f, 0f, 0f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }
        if (keyArr != null) GLES20.glUniform4f(uKeyA, 0f, 0f, 0f, 0f)
        if (shadeArr != null) GLES20.glUniform4f(uShA, 0f, 0f, 0f, 0f)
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
        val p = linkCached(
            "attribute vec2 aP; void main() { gl_Position = vec4(aP, 0.0, 1.0); }",
            "precision mediump float;" +
                "uniform sampler2D uA; uniform sampler2D uM; uniform vec2 uSize;" +
                "uniform float uMode; uniform float uOp;" +
                "void main() {" +
                "  vec2 uv = gl_FragCoord.xy / uSize;" +
                "  vec4 c = texture2D(uA, uv);" +
                "  float m = texture2D(uM, uv).a;" +
                "  float k = uMode < 1.5 ? m : 1.0 - m;" +
                "  gl_FragColor = c * (k * uOp);" +
                "}",
            null
        )
        if (p == 0) return 0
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
        // em degraus de 32 px: mexer no giro/posição de um membro não muda o tamanho do quadro a cada passo
        // (cada tamanho novo é uma textura nova na GPU, e isso engasgava ao arrastar valores dentro de grupos)
        val extraX = if (ox > 0.5f) (Math.ceil(((ox + 2f) / 32f).toDouble()).toFloat() * 32f).coerceAtMost(width.toFloat()) else 0f
        val extraY = if (oy > 0.5f) (Math.ceil(((oy + 2f) / 32f).toDouble()).toFloat() * 32f).coerceAtMost(height.toFloat()) else 0f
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
        setView(bw.toFloat(), bh.toFloat())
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
        setView(dstW.toFloat(), dstH.toFloat())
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

        // cheio: descarta o mais antigo (vídeo gera um por quadro). Se tem o MESMO tamanho do que vai ser feito,
        // o quadro é reaproveitado (o vídeo repete o tamanho a cada quadro): criar/apagar textura e FBO por
        // quadro é caro em GPU fraca. O conteúdo antigo é apagado logo abaixo (glClear).
        var reuse: Fbo? = null
        while (rimCache.size >= MAX_RIMS) {
            val it = rimCache.entries.iterator()
            if (!it.hasNext()) break
            val e = it.next()
            if (reuse == null && e.value.w == fw && e.value.h == fh) reuse = e.value else freeFbo(e.value)
            it.remove()
        }
        val prevFb = IntArray(1)
        val prevVp = IntArray(4)
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, prevFb, 0)
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, prevVp, 0)
        val fbo = reuse ?: makeFbo(fw, fh)
        if (fbo == null) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, prevFb[0])
            return null
        }

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo.fb)
        GLES20.glViewport(0, 0, fw, fh)
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        // o contorno usa sempre o shader leve (e não herda distorção de um desenho anterior)
        useProg(progLight ?: return null)
        setView(fw.toFloat(), fh.toFloat())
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
        setView(prevVp[2].toFloat(), prevVp[3].toFloat())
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
        const val FBO_POOL_MAIN = 6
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
                // ordem: primeiro o giro 3D (X, depois Y) nos eixos do PRÓPRIO objeto, depois o giro no plano (Z).
                // Assim, com o Z girado, o objeto inclina em torno do seu próprio eixo e não entorta.
                float y1 = lp.y * uTilt.x;
                float z1 = lp.y * uTilt.y;
                float x2 = lp.x * uTilt.z + z1 * uTilt.w;
                float z2 = -lp.x * uTilt.w + z1 * uTilt.z;
                vec2 r = vec2(uRot.x * x2 - uRot.y * y1, uRot.y * x2 + uRot.x * y1);
                float d = max(uView.x, uView.y);
                float p = d / max(d - (z2 + uZ), 0.05 * d);
                vec2 px = uBox.xy + r * p;
                vTex = vec2(aPos.x, mix(aPos.y, 1.0 - aPos.y, uFlip));
                gl_Position = vec4(px.x / uView.x * 2.0 - 1.0, 1.0 - px.y / uView.y * 2.0, 0.0, 1.0);
            }
        """

        // O texto do shader passa de 64 KB: o Kotlin/JVM não aceita uma constante de texto desse tamanho
        // ("UTF8 string too large"). Por isso ele vem em duas partes (val comum, juntadas na hora de rodar).
        // Cada parte deve ficar abaixo de 60000 bytes; se passar, divida de novo.
        private val FRAGMENT_A = """
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            varying vec2 vTex;
            uniform sampler2D uTex;
            uniform sampler2D uMask;
            uniform float uUseMask;
            uniform vec4 uKeyA;  // Chroma key no shader leve: ligado, tolerância, suavidade, reflexo
            uniform vec3 uKeyC;  // cor a apagar
            uniform vec4 uShA;   // Sombra em degradê no shader leve: ligado, intensidade, ângulo, posição
            uniform vec4 uShB;   // tamanho, luz oposta, proporção x, y do objeto
            uniform vec3 uShC;   // cor da sombra
            uniform vec3 uRimCol;
            uniform vec2 uRimR;
            uniform vec2 uGrow;
            uniform float uAlpha;
            uniform vec4 uAdj;  // brilho (soma), contraste, saturação, sépia
            uniform vec4 uFx;   // inverter, desfoque, pixelizar (células), vinheta
            // Sombra em degradê (31): escurece um lado DENTRO do objeto; só muda cor, nunca o alfa
            vec4 shadeCore(vec4 o, vec2 uv, vec2 sc, float pw, float ang, float pos, float size, float lt, vec3 col) {
                if (o.a <= 0.001) return o;
                vec2 d = vec2(cos(ang), sin(ang));
                vec2 q = (uv - 0.5) * sc;
                float hx = 0.5 * (abs(d.x * sc.x) + abs(d.y * sc.y));
                float tt = dot(q, d) / max(2.0 * hx, 0.0001) + 0.5;
                float w = size * 0.5 + 0.002;
                float s = smoothstep((1.0 - pos) - w, (1.0 - pos) + w, tt);
                vec3 rgb = o.rgb / o.a;
                rgb = mix(rgb, col, s * pw);
                rgb = 1.0 - (1.0 - rgb) * (1.0 - vec3((1.0 - s) * lt * 0.6));
                return vec4(clamp(rgb, 0.0, 1.0) * o.a, o.a);
            }
            #ifdef MM_WARP
            uniform vec4 uWA[3];  // distorção: por slot (até 3 efeitos): tipo, p0, p1, p2
            uniform vec4 uWB[3];  // p3..p6
            uniform vec4 uWC[3];  // p7..p10
            uniform vec4 uPP[24]; // pontos de esticar: x, y, raio, suavidade
            uniform vec4 uPQ[24]; // dx, dy, índice da área (-1 = nenhuma), reserva
            uniform float uPN;    // quantos pontos
            uniform vec4 uFA[3];  // efeitos por cima (JJK): tipo, p0, p1, p2
            uniform vec4 uFB[3];  // p3..p6
            uniform vec4 uFC[3];  // p7..p10
            uniform float uFN;    // quantos
            uniform vec3 uFM;     // índice da área desenhada de cada efeito (-1 = nenhuma)
            uniform vec4 uFT[3];  // área desenhada: mover x, y, girar (rad), tamanho
            uniform vec2 uFP[3];  // centro da área desenhada
            uniform sampler2D uDF; // deformação pintada (Dissolver): 16 bits por eixo
            uniform sampler2D uRL; // Rig: mapa das partes (1 byte por ponto)
            uniform vec4 uRG;      // Rig: x = nº de partes, zw = quanto o quadro cresceu
            uniform vec4 uRM0[16]; // Rig: inversa de cada parte (a, b, c, d), do fundo para a frente
            uniform vec4 uRM1[16]; // Rig: (tx, ty, número da parte, 0)
            uniform vec4 uRC0[16]; // Rig: 2ª etapa das filhas de uma parte dobrada
            uniform vec4 uRC1[16];
            uniform vec4 uRA[16];  // Rig: curva do ancestral dobrado
            uniform vec4 uRJ[16];  // Rig: (junta x, junta y, rótulo do pai, raio da emenda mole)
            uniform vec4 uRX[16];  // Rig: caixa da parte no desenho original
            uniform vec4 uRB[16];  // Rig: Pivot Tail de cada parte (curvatura, início x, início y, ângulo do eixo); uRG.y = proporção
            uniform vec4 uDS;      // quantidade, ligado, largura e altura da grade
            uniform sampler2D uWM0; // área desenhada do slot 0, 1 e 2 (alfa = onde o efeito age)
            uniform sampler2D uWM1;
            uniform sampler2D uWM2;
            uniform vec2 uQuad;   // tamanho da camada na tela (px)
            uniform vec2 uBx; // quanto a caixa de um grupo cresceu (1 = nada): a distorção usa a caixa original
            uniform float uWFlip; // 1 = textura de quadro fora da tela (nasce de ponta-cabeça)
            uniform float uLod;   // 0 = qualidade cheia; 1..4 = menos amostras nos efeitos (aparelho fraco / engasgando)
            const float PI = 3.14159265;
            const float TAU = 6.28318531;
            float gMask;
            float gFix; // 1 = há uma área desenhada: disfarça os buracos que a onda abre
            float gFixIdx; // qual área desenhada (para achar a emenda dela)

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
            float vnoise(vec2 p) {
                vec2 i = floor(p);
                vec2 f = fract(p);
                f = f * f * (3.0 - 2.0 * f);
                float a = hash22(i).x;
                float b = hash22(i + vec2(1.0, 0.0)).x;
                float c = hash22(i + vec2(0.0, 1.0)).x;
                float d = hash22(i + vec2(1.0, 1.0)).x;
                return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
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
                    // 3 REDEMOINHO: A=(k, cx, cy, raio) B=(ângulo, esticar raio X, esticar raio Y)
                    vec2 d = P - c0;
                    vec2 st = vec2(B.y > 0.001 ? B.y : 1.0, B.z > 0.001 ? B.z : 1.0);
                    float t = clamp(1.0 - length(d / st) / A.w, 0.0, 1.0);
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
                    float oct = A.w > 0.5 ? max(1.0, A.w - min(uLod, 2.0)) : A.w;
                    for (int i = 0; i < 4; i++) {
                        if (float(i) >= oct) break;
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
                } else if (k < 15.5) {
                // 15 CURVATURA DO FRACTAL: A=(k, quantidade, tamanho, iterações) B=(fase)
                float kf = TAU / A.z;
                float iters = A.w > 0.5 ? max(1.0, A.w - min(uLod, 2.0)) : A.w;
                for (int i = 0; i < 4; i++) {
                    if (float(i) >= iters) break;
                    float fi = float(i) + 1.0;
                    vec2 o = vec2(sin(P.y * kf * fi + B.x * (1.0 + 0.37 * fi)), cos(P.x * kf * fi + B.x * (1.3 + 0.23 * fi)));
                    P += o * (A.y / fi);
                }
                return P;
                } else if (k < 16.5) {
                    // 16 TRAÇO TREMIDO: A=(k, intensidade, escala, semente do quadro)
                    vec2 nz = vec2(vnoise(P * A.z * 10.0 + vec2(A.w * 7.31, A.w * 2.17)),
                                   vnoise(P * A.z * 10.0 + vec2(A.w * 3.91 + 11.0, A.w * 5.43)));
                    return P + (nz - 0.5) * 2.0 * A.y;
                } else if (k < 17.5) {
                    // 17 PARALAXE 2.5D: A=(k, câmera x, câmera y, profundidade) B=(foco, inverter, contraste)
                    // a profundidade vem da luz da imagem; 3 passos acham de onde ler com o deslocamento já aplicado
                    vec2 cam = A.yz * A.w;
                    vec2 Pn = P;
                    for (int i = 0; i < 3; i++) {
                        vec2 u = Pn / sc + 0.5;
                        vec2 ut = vec2(u.x, mix(u.y, 1.0 - u.y, uWFlip));
                        vec4 tx = texture2D(uTex, clamp(ut, 0.0, 1.0));
                        float dep = dot(tx.rgb / max(tx.a, 0.001), vec3(0.299, 0.587, 0.114));
                        if (B.y > 0.5) dep = 1.0 - dep;
                        dep = clamp((dep - 0.5) * B.z + 0.5, 0.0, 1.0);
                        dep = mix(B.x, dep, step(0.02, tx.a));
                        Pn = P + cam * (dep - B.x);
                    }
                    return Pn;
                } else if (k < 18.5) {
                    // 18 PERSPECTIVA 3D: A=(k, inclinar x, inclinar y, distância da câmera) B=(giro, zoom)
                    // a folha gira no espaço; para cada ponto da tela achamos de onde da folha ele vem (raio x plano)
                    float cr = cos(-B.x);
                    float sr = sin(-B.x);
                    vec2 q = vec2(cr * P.x - sr * P.y, sr * P.x + cr * P.y) / max(B.y, 0.01);
                    float ca = cos(A.y);
                    float sa = sin(A.y);
                    float cb = cos(A.z);
                    float sb = sin(A.z);
                    float D = A.w;
                    vec3 nrm = vec3(ca * sb, -sa, ca * cb);
                    float den = nrm.z * D - nrm.x * q.x - nrm.y * q.y;
                    if (abs(den) < 0.0001) return vec2(9.0);
                    float tt = nrm.z * D / den;
                    if (tt <= 0.0) return vec2(9.0);
                    vec3 X = vec3(tt * q.x, tt * q.y, D * (1.0 - tt));
                    vec3 Y1 = vec3(X.x * cb - X.z * sb, X.y, X.x * sb + X.z * cb);
                    return vec2(Y1.x, Y1.y * ca + Y1.z * sa);
                }
                return P;
            }

            float areaAt(int i, vec2 uv) {
                if (i == 0) return texture2D(uWM0, uv).a;
                if (i == 1) return texture2D(uWM1, uv).a;
                return texture2D(uWM2, uv).a;
            }

            vec2 dfDec(vec4 t) {
                return vec2((t.r * 255.0 * 256.0 + t.g * 255.0) / 65535.0, (t.b * 255.0 * 256.0 + t.a * 255.0) / 65535.0) - 0.5;
            }

            // busca da deformação pintada, misturando as 4 células vizinhas (cada uma lida sem filtro e decodificada)
            vec2 dfAt(vec2 uv) {
                vec2 g = uv * uDS.zw - 0.5;
                vec2 i0 = floor(g);
                vec2 f = g - i0;
                vec2 inv = 1.0 / uDS.zw;
                vec2 a = dfDec(texture2D(uDF, (i0 + vec2(0.5, 0.5)) * inv));
                vec2 b = dfDec(texture2D(uDF, (i0 + vec2(1.5, 0.5)) * inv));
                vec2 c = dfDec(texture2D(uDF, (i0 + vec2(0.5, 1.5)) * inv));
                vec2 d = dfDec(texture2D(uDF, (i0 + vec2(1.5, 1.5)) * inv));
                return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
            }

            // uv da camada (origem no topo) -> uv de onde ler; gMask apaga o que veio de fora da camada
            vec2 warpUV(vec2 uv) {
                vec2 bq = uQuad / uBx;
                vec2 sc = bq / min(bq.x, bq.y);
                vec2 P = (uv - 0.5) * uBx * sc;
                gFix = 0.0;
                for (int i = 0; i < 3; i++) {
                    if (uWA[i].x < 0.5) break;
                    vec2 P0 = P;
                    P = warpOne(P, uWA[i], uWB[i], uWC[i], sc);
                    if (uWC[i].w > 0.5) {
                        P = mix(P0, P, areaAt(i, P0 / sc + 0.5)); // só age na área desenhada
                        gFix = 1.0;
                        gFixIdx = float(i);
                    }
                }
                for (int j = 0; j < 24; j++) {
                    if (float(j) >= uPN) break;
                    vec4 pa = uPP[j];
                    vec4 pb = uPQ[j];
                    vec2 pc = (pa.xy - 0.5) * sc;
                    float tt = clamp(1.0 - length(P - pc) / max(pa.z, 0.001), 0.0, 1.0);
                    float ww = pow(tt * tt * (3.0 - 2.0 * tt), mix(2.2, 0.7, pa.w));
                    vec2 Pn = P - pb.xy * ww;
                    if (pb.z > -0.5) {
                        Pn = mix(P, Pn, areaAt(int(pb.z + 0.5), P / sc + 0.5));
                        gFix = 1.0;
                        gFixIdx = pb.z;
                    }
                    P = Pn;
                }
                if (uDS.y > 0.5) {
                    vec2 uvq = clamp(P / sc + 0.5, 0.0, 1.0);
                    P += dfAt(uvq) * uDS.x * sc;
                }
                vec2 r = (P / sc) / uBx + 0.5;
                vec2 e = clamp(r * uQuad + 0.5, 0.0, 1.0) * clamp((1.0 - r) * uQuad + 0.5, 0.0, 1.0);
                gMask = e.x * e.y;
                return r;
            }

            #ifdef MM_FX
            // ---------- efeitos desenhados por cima da camada (Black Flash, Impacto, Fumaça, Aura, Cortes) ----------
            float fh(float n) { return fract(sin(n * 12.9898 + 78.233) * 43758.5453); }
            float fh2(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
            float fnoise(vec2 p) {
                vec2 i = floor(p);
                vec2 f = fract(p);
                f = f * f * (3.0 - 2.0 * f);
                return mix(mix(fh2(i), fh2(i + vec2(1.0, 0.0)), f.x), mix(fh2(i + vec2(0.0, 1.0)), fh2(i + vec2(1.0, 1.0)), f.x), f.y);
            }
            float ffbm(vec2 p) {
                float s = 0.0;
                float a = 0.5;
                for (int i = 0; i < 5; i++) {
                    if (float(i) >= 4.0 - min(uLod, 1.0)) break;
                    s += a * fnoise(p);
                    p = p * 2.03 + vec2(17.1, 9.3);
                    a *= 0.5;
                }
                return s;
            }
            vec3 fhsv(float h, float s, float v) {
                vec3 k = clamp(abs(fract(h + vec3(0.0, 0.6666667, 0.3333333)) * 6.0 - 3.0) - 1.0, 0.0, 1.0);
                return v * mix(vec3(1.0), k, s);
            }
            // pré-multiplicado: "por cima" (ov sobre o)
            vec4 fxOver(vec4 o, vec4 ov) { return ov + o * (1.0 - ov.a); }

            vec4 fxBlack(vec4 o, vec2 q, vec2 sc, vec4 a, vec4 b, vec4 c) {
                float t = a.y; float inten = a.z; float cnt = a.w;
                float thick = b.x; vec2 ctr = vec2(b.y, b.z) * sc; float seed = b.w;
                float flash = c.x; float glow = c.y; float len = c.z; float jit = c.w;
                float ft = floor(t * 12.0);
                float flick = 0.78 + 0.22 * fh(ft * 1.37 + seed);
                vec2 r = q - ctr;
                float rl = length(r);
                float core = 0.0;
                float gw = 0.0;
                for (int i = 0; i < 12; i++) {
                    if (float(i) >= cnt) break;
                    float fi = float(i);
                    float ang = fh(fi * 3.7 + seed * 1.3) * TAU + (fh(fi + seed + ft * 0.37) - 0.5) * 0.12;
                    vec2 d = vec2(cos(ang), sin(ang));
                    vec2 n = vec2(-d.y, d.x);
                    float al = dot(r, d);
                    float L = len * (0.5 + 0.8 * fh(fi * 9.1 + seed));
                    if (al < 0.0 || al > L) continue;
                    float pp = dot(r, n);
                    float u = al / L;
                    float off = (fnoise(vec2(al * 9.0, fi * 13.0 + ft * 1.7)) - 0.5) * 2.0
                              + (fnoise(vec2(al * 23.0, fi * 5.0 + ft * 2.9)) - 0.5) * 0.8;
                    off *= jit * 0.12 * (0.25 + u);
                    float dist = abs(pp - off);
                    float w = thick * 0.035 * (1.0 - u * 0.8) + 0.003;
                    float fade = 1.0 - smoothstep(0.85, 1.0, u);
                    core = max(core, smoothstep(w, w * 0.6, dist) * fade);
                    gw = max(gw, exp(-dist / (glow * 0.04 + 0.002)) * (1.0 - u * 0.6) * fade);
                }
                float k = inten * flick;
                o.rgb *= 1.0 - 0.45 * k * gw;
                vec3 red = vec3(0.95, 0.05, 0.12);
                float ga = clamp(gw * k * 0.9, 0.0, 1.0);
                o = fxOver(o, vec4(red * ga, ga * 0.85));
                o = fxOver(o, vec4(0.0, 0.0, 0.0, clamp(core * k, 0.0, 1.0)));
                float fl = flash * k * exp(-rl * 1.8) * (0.55 + 0.45 * fh(ft + seed));
                o += vec4(vec3(1.0, 0.45, 0.5) * fl, fl * 0.7);
                return o;
            }

            vec4 fxImpact(vec4 o, vec2 q, vec2 sc, vec4 a, vec4 b, vec4 c) {
                float t = a.y; float inten = a.z; float lines = a.w;
                float inner = b.x; vec2 ctr = vec2(b.y, b.z) * sc; float inv = b.w;
                float contrast = c.x; float flash = c.y; float seed = c.z; float lcol = c.w;
                float ft = floor(t * 12.0);
                vec3 rgb = o.rgb / max(o.a, 0.001);
                rgb = mix(rgb, 1.0 - rgb, clamp(inv * inten, 0.0, 1.0));
                float l = dot(rgb, vec3(0.299, 0.587, 0.114));
                rgb = mix(rgb, vec3(step(0.5, l)), clamp(contrast * inten, 0.0, 1.0));
                o.rgb = rgb * o.a;
                vec2 r = q - ctr;
                float rl = length(r);
                float n = 24.0 + lines * 1.2;
                float cell = (atan(r.y, r.x) / TAU + 0.5) * n;
                float id = floor(cell);
                float f = fract(cell) - 0.5;
                float hh = fh(id * 1.7 + seed + ft * 5.3);
                float hw = fh(id * 4.1 + seed * 2.0 + ft * 3.1);
                float hs = fh(id * 2.3 + seed + ft * 1.9);
                float present = step(0.3, hh) * step(0.5, lines);
                float width = 0.12 + 0.38 * hw;
                float start = inner * (0.7 + 0.6 * hs);
                float la = present * smoothstep(width, width * 0.55, abs(f)) * smoothstep(start, start + 0.05, rl) * clamp(inten, 0.0, 1.0);
                vec3 lc = vec3(1.0 - lcol);
                o = fxOver(o, vec4(lc * la, la));
                float fl = flash * inten * exp(-rl * 2.0);
                o += vec4(vec3(fl), fl);
                return o;
            }

            vec4 fxSmoke(vec4 o, vec2 q, vec2 fu, vec4 a, vec4 b, vec4 c) {
                float t = a.y; float opac = a.z; float scl = a.w;
                float turb = b.x; float cover = b.y; float bias = b.z; float bright = b.w;
                float seed = c.x; float soft = c.y; float wind = c.z;
                vec2 p = q * scl;
                p.y += t * 0.35;
                p.x += t * wind * 0.3 + seed * 7.0;
                vec2 w1 = vec2(ffbm(p * 1.3 + vec2(0.0, t * 0.15)), ffbm(p * 1.3 + vec2(5.2, 1.3) - t * 0.1));
                float nz = ffbm(p + turb * 2.0 * (w1 - 0.5));
                float edge = mix(0.8, 0.25, cover);
                float dens = smoothstep(edge, edge + soft * 0.4 + 0.03, nz);
                float g = bias >= 0.0 ? mix(1.0, fu.y, bias) : mix(1.0, 1.0 - fu.y, -bias);
                dens *= g;
                float al = clamp(dens * opac, 0.0, 1.0);
                vec3 col = vec3(mix(bright * 0.6, bright, nz));
                return fxOver(o, vec4(col * al, al));
            }

            // silhueta da aura: o desenho da área (se houver) ou a transparência da camada
            vec4 gAT = vec4(0.0, 0.0, 0.0, 1.0);
            vec2 gAP = vec2(0.5);
            vec2 gASC = vec2(1.0);
            vec4 rigSample(vec2 lu);
            float auraSrc(vec2 tv, float mi) {
                if (mi < -0.5) {
                    // com Rig a silhueta é a do boneco já na pose (não a imagem parada)
                    if (uRG.x > 0.5) {
                        vec2 rl = vec2(tv.x, mix(tv.y, 1.0 - tv.y, uWFlip));
                        rl = (rl - 0.5) * uRG.zw + 0.5;
                        return rigSample(rl).a;
                    }
                    return texture2D(uTex, tv).a;
                }
                vec2 lv = vec2(tv.x, mix(tv.y, 1.0 - tv.y, uWFlip));
                // mover / girar / mudar o tamanho do desenho (a busca faz o caminho inverso)
                vec2 p = (lv - gAP - gAT.xy) * gASC;
                float cs = cos(gAT.z);
                float sn = sin(gAT.z);
                p = vec2(cs * p.x + sn * p.y, -sn * p.x + cs * p.y) / gAT.w;
                lv = p / gASC + gAP;
                lv = (lv - 0.5) * uBx + 0.5; // área desenhada: relativa à caixa original
                if (lv.x < 0.0 || lv.x > 1.0 || lv.y < 0.0 || lv.y > 1.0) return 0.0;
                return areaAt(int(mi + 0.5), lv);
            }

            vec4 fxDomain(vec4 o, vec4 a, vec4 b, vec4 c, float mi) {
                float t = a.y; float inten = a.z; float R = a.w * 2.5;
                float hue = b.x; float sat = b.y; float flick = b.z; float wob = b.w;
                float seed = c.x; float core = c.y; float ink = c.w;
                float ft = floor(t * 12.0);
                float k = inten * (1.0 - flick * 0.35 * fh(ft + seed));
                float sp = step(1.5, c.z); // 1 = SPLASH (labaredas grossas que sobem)
                float dn = mix(1.0, -1.0, uWFlip);
                vec2 lift = vec2(0.0, dn * wob * R * 0.8 * sp);
                float cen = auraSrc(vTex, mi);
                float acc = cen * 0.6;
                float wsum = 0.6;
                float rj = 0.5;
                // com Rig cada leitura percorre as partes: menos amostras (qualidade menor, bem mais leve)
                float rigQ = uRG.x > 0.5 ? 1.0 : 0.0;
                // Aura SIMPLES: 8 direções x 4 passos = 32 leituras (eram 12 x 8 = 96); modo fraco 6x3 ou 4x3; com Rig, no máximo 6x3
                float nI = 8.0 - 2.0 * min(uLod, 2.0);
                float nJ = 4.0 - min(uLod, 1.0);
                if (rigQ > 0.5) {
                    nI = min(nI, 6.0);
                    nJ = min(nJ, 3.0);
                }
                // direções giradas por ponto (granulado fino em vez de gomos)
                float rot = 0.2 + fh2(vTex * 57.0 + vec2(seed, 3.0)) * (6.2832 / nI);
                for (int i = 0; i < 12; i++) {
                    if (float(i) >= nI) break;
                    for (int j = 0; j < 8; j++) {
                        if (float(j) >= nJ) break;
                        float fj = (float(j) + rj) / nJ;
                        float ang = float(i) * (6.2832 / nI) + rot + float(j) * 0.2618 * (8.0 / nJ);
                        vec2 d = vec2(cos(ang), sin(ang));
                        float wt = 0.4 + fj;
                        acc += auraSrc(vTex + d * R * fj + lift * fj, mi) * wt;
                        wsum += wt;
                    }
                }
                float best = acc / wsum;
                vec2 nq = mix(vTex * 5.0, vec2(vTex.x * 4.0, vTex.y * 2.2), sp) + vec2(seed, mix(t * 0.6, -dn * t * 0.7, sp));
                float thr = 0.13 + (ffbm(nq) - 0.5) * (0.07 + wob * 0.12 + sp * (0.12 + wob * 0.12))
                          + (fnoise(vTex * 42.0 + vec2(ft * 1.3, seed)) - 0.5) * (0.012 + sp * 0.016);
                float d = best - thr;
                float inside = smoothstep(-0.004, 0.004, d);
                float w = 0.02 + ink * 0.07 + sp * 0.012;
                float inkA = inside * (1.0 - smoothstep(w * 0.55, w, d));
                float glowA = inside * exp(-max(d - w * 0.6, 0.0) / 0.09) * 0.85;
                float outer = (1.0 - inside) * exp(d / 0.025) * 0.6;
                vec3 col = fhsv(hue, sat, 1.0);
                col = mix(col, vec3(1.0), core * glowA * glowA * 0.6);
                float fill = mix(glowA + outer + inside * 0.14, inside * (0.4 + 0.55 * exp(-max(d - w * 0.6, 0.0) / 0.14)) + outer * 0.5, sp);
                float ga = clamp(fill * k, 0.0, 1.0);
                float ia = clamp(inkA * k, 0.0, 1.0);
                vec4 ov = (vec4(0.0, 0.0, 0.0, ia) + vec4(col * ga, ga) * (1.0 - ia)) * (1.0 - cen);
                return ov + o * (1.0 - ov.a);
            }

            vec4 fxAura(vec4 o, vec4 a, vec4 b, vec4 c, float mi) {
                if (c.z > 0.5) return fxDomain(o, a, b, c, mi);
                float cen = auraSrc(vTex, mi);
                float t = a.y; float inten = a.z; float rad = a.w;
                float hue = b.x; float sat = b.y; float flick = b.z; float rise = b.w;
                float seed = c.x; float core = c.y;
                float ft = floor(t * 12.0);
                float dn = mix(1.0, -1.0, uWFlip);
                float k = inten * (1.0 - flick * 0.5 * fh(ft + seed));
                float best = 0.0;
                float rigQa = uRG.x > 0.5 ? 1.0 : 0.0;
                // Aura SIMPLES: 8 direções x 3 passos = 24 leituras (eram 16 x 5 = 80). No aparelho fraco (uLod) 6x2 ou 4x2;
                // com Rig, no máximo 6x2 (cada leitura monta o boneco). A rotação das direções é sorteada por ponto: em
                // vez de "gomos" de um polígono de 8 lados, a borda da chama vira granulado fino.
                float nA = 8.0 - 2.0 * min(uLod, 2.0);
                float nS = 3.0 - min(uLod, 1.0);
                if (rigQa > 0.5) {
                    nA = min(nA, 6.0);
                    nS = min(nS, 2.0);
                }
                float ja = fh2(vTex * 57.0 + vec2(seed, 3.0));
                for (int i = 0; i < 16; i++) {
                    if (float(i) >= nA) break;
                    float ang = (float(i) + ja) * (6.2832 / nA);
                    vec2 d = vec2(cos(ang), sin(ang));
                    float wob = 0.55 + 0.9 * fnoise(d * 3.0 + vec2(seed, t * 2.0 * (0.3 + rise)));
                    for (int j = 1; j <= 5; j++) {
                        if (float(j) > nS) break;
                        float fj = clamp(float(j) / nS + (fh2(vTex * 431.0 + float(i)) - 0.5) * 0.18, 0.05, 1.0);
                        vec2 pp = vTex + d * rad * wob * fj + vec2(0.0, dn * rise * rad * 0.9 * fj);
                        float sa = auraSrc(pp, mi);
                        best = max(best, sa * (1.0 - fj * 0.9));
                    }
                }
                float au = clamp(best * (1.0 - cen) * k, 0.0, 1.0);
                vec3 col = fhsv(hue, sat, 1.0);
                col = mix(col, vec3(1.0), core * au * au);
                vec4 ov = vec4(col * au, au);
                return ov + o * (1.0 - ov.a);
            }

            vec4 fxSlash(vec4 o, vec2 q, vec2 sc, vec4 a, vec4 b, vec4 c) {
                float t = a.y; float inten = a.z; float cnt = a.w;
                float thick = b.x; vec2 ctr = vec2(b.y, b.z) * sc; float ang0 = b.w;
                float seed = c.x; float glow = c.y; float len = c.z; float hue = c.w;
                float ft = floor(t * 12.0);
                float flick = 0.7 + 0.3 * fh(ft * 2.1 + seed);
                vec2 r = q - ctr;
                float core = 0.0;
                float gw = 0.0;
                for (int i = 0; i < 10; i++) {
                    if (float(i) >= cnt) break;
                    float fi = float(i);
                    float ang = ang0 + (fh(fi * 5.1 + seed) - 0.5) * 0.9;
                    vec2 d = vec2(cos(ang), sin(ang));
                    vec2 n = vec2(-d.y, d.x);
                    float off = (fh(fi * 7.7 + seed * 1.1 + floor(ft / 3.0)) - 0.5) * 0.5;
                    float al = dot(r, d);
                    float pp = dot(r, n) - off;
                    float L = len * (0.6 + 0.6 * fh(fi * 2.9 + seed));
                    float u = abs(al) / L;
                    if (u > 1.0) continue;
                    float dist = abs(pp);
                    float w = (thick * 0.018 + 0.002) * (1.0 - u * u);
                    float vis = step(0.25, fh(fi + ft * 1.3 + seed));
                    core = max(core, smoothstep(w, w * 0.3, dist) * vis);
                    gw = max(gw, exp(-dist / (glow * 0.03 + 0.002)) * (1.0 - u) * vis * 0.7);
                }
                float k = inten * flick;
                vec3 gc = fhsv(hue, 0.7, 1.0);
                float ga = clamp(gw * k, 0.0, 1.0);
                o = fxOver(o, vec4(gc * ga, ga * 0.8));
                float ca = clamp(core * k, 0.0, 1.0);
                return fxOver(o, vec4(vec3(ca), ca));
            }

            vec2 gUV;
            vec2 gRL; // ponto no espaço do objeto (usado pelo Rig)

            // ---- Desfoques (tipos 6 a 9) e cor (tipo 10): lidos da textura em volta do ponto, fora da caixa = vazio
            vec4 fxTap(vec2 p) {
                if (p.x < 0.0 || p.x > 1.0 || p.y < 0.0 || p.y > 1.0) return vec4(0.0);
                return texture2D(uTex, p);
            }

            vec4 fxBlur(vec4 c, vec2 uv, vec4 a, vec4 b) {
                float kind = a.x;
                float amt = a.y;
                vec2 sc = uQuad / min(uQuad.x, uQuad.y);
                vec2 ct = vec2(a.z, mix(a.w, 1.0 - a.w, uWFlip));
                vec4 s = vec4(0.0);
                float ws = 0.0;
                // um ruído por ponto troca as faixas/anéis dos poucos pontos de leitura por granulado fino
                float jt = fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233))) * 43758.5453);
                // Qualidade cheia (uLod = 0: exportação, parado, aparelho folgado): sempre 32 leituras, como antes.
                // Aparelho fraco / engasgando (uLod >= 1): lê menos, conforme a extensão do borrão neste ponto em px
                // (borrão pequeno precisa de poucas leituras; o granulado fixo por ponto esconde o resto) e conforme o nível.
                float n = 32.0;
                if (uLod > 0.5) {
                    float minSide = min(uQuad.x, uQuad.y);
                    float span;
                    if (kind < 6.5) span = amt * minSide * 2.0;
                    else if (kind < 8.5) span = amt * length((uv - ct) * uQuad);
                    else span = amt * minSide;
                    n = clamp(ceil(span * 1.5), 12.0, 32.0);
                    n = max(ceil(n / (1.0 + 0.4 * (uLod - 1.0))), 8.0);
                }
                if (kind < 6.5) {
                    // gaussiano: espiral de pontos; o giro de cada ponto vem da anterior (sem cos/sen no loop) e o
                    // peso cai por multiplicação (sem exp no loop)
                    vec2 dir = vec2(cos(jt * 6.2832), sin(jt * 6.2832));
                    float w = exp(-2.0 * jt / n);
                    float wd = exp(-2.0 / n);
                    for (int i = 0; i < 32; i++) {
                        if (float(i) >= n) break;
                        float t = (float(i) + jt) / n;
                        vec2 p = uv + dir * (sqrt(t) * amt) / sc;
                        s += fxTap(p) * w;
                        ws += w;
                        w *= wd;
                        dir = vec2(dir.x * -0.737366696 - dir.y * 0.675492676, dir.x * 0.675492676 + dir.y * -0.737366696);
                    }
                } else if (kind < 7.5) {
                    // radial (zoom)
                    for (int i = 0; i < 32; i++) {
                        if (float(i) >= n) break;
                        float t = (float(i) + jt) / n;
                        s += fxTap(ct + (uv - ct) * (1.0 - amt * t));
                    }
                    ws = n;
                } else if (kind < 8.5) {
                    // rotacional: o ângulo de cada ponto vem do anterior (um giro fixo por passo)
                    float a0 = (jt / n - 0.5) * amt;
                    float da = amt / n;
                    float cs = cos(a0);
                    float sn = sin(a0);
                    float cd = cos(da);
                    float sd = sin(da);
                    vec2 d = (uv - ct) * sc;
                    for (int i = 0; i < 32; i++) {
                        if (float(i) >= n) break;
                        s += fxTap(ct + vec2(d.x * cs - d.y * sn, d.x * sn + d.y * cs) / sc);
                        float ncs = cs * cd - sn * sd;
                        sn = sn * cd + cs * sd;
                        cs = ncs;
                    }
                    ws = n;
                } else {
                    // direcional (movimento): passo fixo ao longo da direção
                    vec2 dr = vec2(cos(b.x), mix(sin(b.x), -sin(b.x), uWFlip));
                    vec2 stp = dr * amt / (sc * n);
                    vec2 p = uv + dr * ((jt / n - 0.5) * amt) / sc;
                    for (int i = 0; i < 32; i++) {
                        if (float(i) >= n) break;
                        s += fxTap(p);
                        p += stp;
                    }
                    ws = n;
                }
                return s / ws;
            }

        """

        private val FRAGMENT_B = """            vec4 fxColor(vec4 o, vec4 a, vec4 b, vec4 c) {
                float al = o.a;
                vec3 rgb = al > 0.0 ? o.rgb / al : vec3(0.0);
                rgb += a.y;
                rgb = (rgb - 0.5) * a.z + 0.5;
                if (abs(a.w) > 0.0001) {
                    float cs = cos(a.w);
                    float sn = sin(a.w);
                    vec3 yiq = vec3(
                        dot(rgb, vec3(0.299, 0.587, 0.114)),
                        dot(rgb, vec3(0.596, -0.274, -0.322)),
                        dot(rgb, vec3(0.211, -0.523, 0.312)));
                    float i2 = yiq.y * cs - yiq.z * sn;
                    float q2 = yiq.y * sn + yiq.z * cs;
                    rgb = vec3(yiq.x + 0.956 * i2 + 0.621 * q2, yiq.x - 0.272 * i2 - 0.647 * q2, yiq.x - 1.106 * i2 + 1.703 * q2);
                }
                float g = dot(rgb, vec3(0.299, 0.587, 0.114));
                rgb = mix(vec3(g), rgb, b.x);
                rgb = mix(rgb, 1.0 - rgb, b.y);
                g = dot(rgb, vec3(0.299, 0.587, 0.114));
                rgb = mix(rgb, vec3(g), b.z);
                vec3 tn = vec3(g) * (c.xyz * 1.7);
                rgb = mix(rgb, tn, b.w);
                return vec4(clamp(rgb, 0.0, 1.0) * al, al);
            }

            // Brilho de borda (tipo 11): só acende/escurece a borda virada para a luz
            vec4 fxRim(vec4 o, vec2 uv, vec4 a, vec4 b, vec4 c) {
                if (o.a <= 0.001) return o;
                vec2 sc = uQuad / min(uQuad.x, uQuad.y);
                bool rg = uRG.x > 0.5;
                bool red = rg || uLod > 0.5; // aparelho fraco: o mesmo caminho reduzido do Rig (3 x 4 leituras em vez de 5 x 6)
                float rim = 0.0;
                float nj = 0.0;
                for (int j = 0; j < 5; j++) {
                    // no Rig cada leitura monta o boneco inteiro: menos direções e passos (3 x 4) para não pesar
                    if (red && (j == 1 || j == 3)) continue;
                    float ang = a.z + (float(j) - 2.0) * 0.5 * a.w;
                    vec2 L = vec2(cos(ang), -sin(ang));
                    float open = 0.0;
                    float nk = 0.0;
                    for (int k = 1; k <= 6; k++) {
                        if (red && k > 4) break;
                        float kk = red ? float(k) / 4.0 : float(k) / 6.0;
                        float d = a.y * kk;
                        float ta;
                        if (rg) {
                            ta = rigSample(gRL + L * d / sc * uRG.z).a;
                        } else {
                            vec2 Lt = vec2(L.x, mix(L.y, -L.y, uWFlip));
                            ta = fxTap(uv + Lt * d / sc).a;
                        }
                        open += 1.0 - ta;
                        nk += 1.0;
                    }
                    rim += open / nk;
                    nj += 1.0;
                }
                rim /= nj;
                rim = pow(clamp(rim, 0.0, 1.0), mix(2.5, 0.7, b.y)) * b.x;
                if (b.z > 0.5) {
                    return vec4(o.rgb * (1.0 - clamp(rim * 0.9, 0.0, 1.0)), o.a);
                }
                return vec4(o.rgb + c.xyz * rim * o.a, o.a);
            }

            // ---- Efeitos de borda (tipos 12 a 15): usam a mesma leitura de "borda" do Brilho de borda
            // quanto da vizinhança (até a distância th) está vazia: 0 = longe da borda, ~0,5 = na borda reta
            float edgeAmt(vec2 uv, float th) {
                vec2 sc = uQuad / min(uQuad.x, uQuad.y);
                bool rg = uRG.x > 0.5;
                bool red = rg || uLod > 0.5; // aparelho fraco / Rig: metade das direções
                float open = 0.0;
                float n = 0.0;
                for (int j = 0; j < 8; j++) {
                    if (red && (j == 1 || j == 3 || j == 5 || j == 7)) continue;
                    float ang = float(j) * 0.7854;
                    vec2 L = vec2(cos(ang), -sin(ang));
                    vec2 Lt = vec2(L.x, mix(L.y, -L.y, uWFlip));
                    for (int k = 1; k <= 3; k++) {
                        float d = th * float(k) / 3.0;
                        float ta;
                        if (rg) ta = rigSample(gRL + L * d / sc * uRG.z).a;
                        else ta = fxTap(uv + Lt * d / sc).a;
                        open += 1.0 - ta;
                        n += 1.0;
                    }
                }
                return clamp(open / n * 2.0, 0.0, 1.0);
            }
            // posição do ponto no objeto, centrada e com a proporção certa; volta da borda 0..1
            float edgeTurn() {
                vec2 sc = uQuad / min(uQuad.x, uQuad.y);
                vec2 fu = vec2(gUV.x, mix(gUV.y, 1.0 - gUV.y, uWFlip));
                vec2 p = (fu - 0.5) * sc;
                return atan(p.y, p.x) * 0.1591549 + 0.5;
            }
            vec3 edgeHsv(float h, float s) {
                vec3 p = abs(fract(vec3(h) + vec3(1.0, 0.6666667, 0.3333333)) * 6.0 - 3.0);
                return mix(vec3(1.0), clamp(p - 1.0, 0.0, 1.0), s);
            }
            // Contorno neon (12): a=(12, espessura, pulso, suavidade) b=(intensidade) c=cor
            vec4 fxNeon(vec4 o, vec2 uv, vec4 a, vec4 b, vec4 c) {
                if (o.a <= 0.001) return o;
                float e = edgeAmt(uv, a.y);
                float glow = pow(e, mix(2.2, 0.7, a.w));
                float core = pow(e, 3.0);
                vec3 add = (c.xyz * glow + vec3(0.35) * core) * b.x * a.z;
                return vec4(o.rgb + add * o.a, o.a);
            }
            // Luz percorrendo a borda (13): a=(13, espessura, cabeça, comprimento) b=(intensidade, rastro, luz base, sentido)
            vec4 fxRunner(vec4 o, vec2 uv, vec4 a, vec4 b, vec4 c) {
                if (o.a <= 0.001) return o;
                float e = edgeAmt(uv, a.y);
                float t01 = edgeTurn();
                float d = b.w > 0.0 ? fract(a.z - t01) : fract(t01 - a.z);
                float k = clamp(1.0 - d / max(a.w, 0.01), 0.0, 1.0);
                k = pow(k, mix(3.0, 1.0, b.y));
                float lit = mix(b.z, 1.0, k);
                float glow = pow(e, 1.1);
                vec3 add = (c.xyz * glow * lit + vec3(0.4) * pow(e, 3.0) * k) * b.x;
                return vec4(o.rgb + add * o.a, o.a);
            }
            // Borda elétrica (14): a=(14, espessura, semente, piscada) b=(escala, dureza, intensidade) c=cor
            vec4 fxElectric(vec4 o, vec2 uv, vec4 a, vec4 b, vec4 c) {
                if (o.a <= 0.001) return o;
                float e = edgeAmt(uv, a.y);
                if (e <= 0.001) return o;
                vec2 sc = uQuad / min(uQuad.x, uQuad.y);
                vec2 fu = vec2(gUV.x, mix(gUV.y, 1.0 - gUV.y, uWFlip));
                vec2 p = (fu - 0.5) * sc * b.x;
                float n = ffbm(p + vec2(a.z * 7.13, a.z * 3.71));
                float width = mix(0.22, 0.03, b.y);
                float bolt = 1.0 - smoothstep(0.0, width, abs(n - 0.5));
                float lit = e * (0.15 + 0.85 * bolt);
                vec3 add = (c.xyz * lit + vec3(0.3) * e * bolt * bolt) * b.z * a.w;
                return vec4(o.rgb + add * o.a, o.a);
            }
            // Borda arco-íris (15): a=(15, espessura, fase, suavidade) b=(intensidade, repetições, saturação)
            vec4 fxHolo(vec4 o, vec2 uv, vec4 a, vec4 b, vec4 c) {
                if (o.a <= 0.001) return o;
                float e = edgeAmt(uv, a.y);
                float hue = fract(edgeTurn() * b.y + a.z);
                vec3 col = edgeHsv(hue, b.z);
                float glow = pow(e, mix(2.2, 0.7, a.w));
                return vec4(o.rgb + col * glow * b.x * o.a, o.a);
            }

            // Aberração cromática (16): a=(16, distância, radial, ângulo) b=(força da batida)
            vec4 fxChroma(vec4 o, vec2 uv, vec4 a, vec4 b, vec4 c) {
                float amt = a.y * b.x;
                if (amt < 0.00005 || uRG.x > 0.5) return o;
                vec2 sc = uQuad / min(uQuad.x, uQuad.y);
                vec2 off;
                if (a.z > 0.5) {
                    off = (uv - 0.5) * 2.0 * amt;
                } else {
                    vec2 L = vec2(cos(a.w), -sin(a.w));
                    off = vec2(L.x, mix(L.y, -L.y, uWFlip)) * amt / sc;
                }
                vec4 r = fxTap(uv + off);
                vec4 g = fxTap(uv);
                vec4 bl = fxTap(uv - off);
                return vec4(r.r, g.g, bl.b, max(max(r.a, g.a), bl.a));
            }
            // Onda de choque (17): a=(17, força, progresso, largura) b=(cx, cy, brilho, alcance) c=cor do anel
            vec4 fxShock(vec4 o, vec2 uv, vec4 a, vec4 b, vec4 c) {
                if (uRG.x > 0.5) return o;
                vec2 sc = uQuad / min(uQuad.x, uQuad.y);
                vec2 fu = vec2(uv.x, mix(uv.y, 1.0 - uv.y, uWFlip));
                vec2 r = fu * sc - vec2(b.x, b.y) * sc;
                float rl = length(r);
                float R = a.z * b.w * length(sc) * 0.5;
                float w = max(a.w, 0.002) * length(sc) * 0.5;
                float d = (rl - R) / w;
                float env = exp(-d * d);
                vec2 dirq = r / max(rl, 0.0001);
                vec2 offq = dirq * (-d * env) * a.y * w;
                vec2 offu = offq / sc;
                offu.y = mix(offu.y, -offu.y, uWFlip);
                vec4 s = fxTap(uv - offu);
                s.rgb += c.xyz * env * b.z * (1.0 - a.z) * s.a;
                return s;
            }

            // ---- Estilo mangá (tipos 18 a 21)
            float mLuma(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
            // Retícula (18): a=(18, tamanho, ângulo, intensidade) b=(1/contraste, modo, papel, suavidade) c=tinta
            vec4 fxHalftone(vec4 o, vec2 uv, vec4 a, vec4 b, vec4 c) {
                if (o.a <= 0.001) return o;
                vec3 rgb = o.rgb / o.a;
                float l = pow(clamp(mLuma(rgb), 0.0, 1.0), b.x);
                vec2 sc = uQuad / min(uQuad.x, uQuad.y);
                vec2 fu = vec2(uv.x, mix(uv.y, 1.0 - uv.y, uWFlip));
                vec2 p = (fu - 0.5) * sc;
                float cs = cos(a.z);
                float sn = sin(a.z);
                p = vec2(cs * p.x + sn * p.y, -sn * p.x + cs * p.y) / max(a.y, 0.002);
                vec2 cell = fract(p) - 0.5;
                float radius = sqrt(clamp(1.0 - l, 0.0, 1.0)) * 0.72;
                float dd = length(cell);
                float dot0 = 1.0 - smoothstep(radius - b.w, radius + b.w, dd);
                vec3 ink = b.y > 0.5 ? rgb : c.xyz;
                vec3 col = mix(vec3(1.0), ink, dot0);
                float al = o.a * mix(b.z, 1.0, dot0);
                vec4 res = vec4(col * al, al);
                return mix(o, res, a.w);
            }
            // Preto e branco de mangá (19): a=(19, limiar, suavidade, inverter) b=(níveis, papel transparente)
            vec4 fxMangaBW(vec4 o, vec2 uv, vec4 a, vec4 b, vec4 c) {
                if (o.a <= 0.001) return o;
                float l = clamp(mLuma(o.rgb / o.a), 0.0, 1.0);
                float v;
                if (b.x < 2.5) {
                    v = smoothstep(a.y - max(a.z, 0.003), a.y + max(a.z, 0.003), l);
                } else {
                    float l2 = clamp(l + (0.5 - a.y), 0.0, 1.0);
                    v = clamp(floor(l2 * b.x) / (b.x - 1.0), 0.0, 1.0);
                }
                if (a.w > 0.5) v = 1.0 - v;
                if (b.y > 0.5) return vec4(vec3(0.0), o.a * (1.0 - v));
                return vec4(vec3(v) * o.a, o.a);
            }
            // Hachura (20): a=(20, espaçamento, ângulo, espessura) b=(intensidade, camadas, ângulo entre camadas, tremida) c=(tinta, sobre a imagem)
            vec4 fxHatch(vec4 o, vec2 uv, vec4 a, vec4 b, vec4 c) {
                if (o.a <= 0.001) return o;
                vec3 rgb = o.rgb / o.a;
                float l = mLuma(rgb);
                vec2 sc = uQuad / min(uQuad.x, uQuad.y);
                vec2 fu = vec2(uv.x, mix(uv.y, 1.0 - uv.y, uWFlip));
                vec2 p = (fu - 0.5) * sc;
                float ink = 0.0;
                for (int i = 0; i < 3; i++) {
                    if (float(i) >= b.y) break;
                    float ang = a.z + float(i) * b.z;
                    vec2 n = vec2(-sin(ang), cos(ang));
                    float u = dot(p, n) / max(a.y, 0.002);
                    if (b.w > 0.5) u += (fnoise(p * 9.0 + vec2(b.w * 3.1, float(i) * 7.7)) - 0.5) * 0.5 + fh(b.w * 1.7 + float(i)) * 0.5;
                    float dist = abs(fract(u) - 0.5);
                    float hw = a.w * 0.5;
                    float line = 1.0 - smoothstep(hw - 0.07, hw + 0.07, dist);
                    float thr = 0.8 - float(i) * 0.27;
                    float dark = smoothstep(thr, thr - 0.12, l);
                    ink = max(ink, line * dark);
                }
                ink *= b.x;
                vec3 base = c.w > 0.5 ? rgb : vec3(1.0);
                return vec4(mix(base, c.xyz, ink) * o.a, o.a);
            }
            // Contorno de tinta (21): a=(21, raio, sensibilidade, grosso/fino) b=(ângulo da luz, linhas internas, tremida, só linhas) c=tinta
            float inkF(vec2 p, float inner) {
                vec4 t = fxTap(p);
                return t.a + inner * mLuma(t.rgb);
            }
            vec4 fxInkLine(vec4 o, vec2 uv, vec4 a, vec4 b, vec4 c) {
                if (uRG.x > 0.5) return o;
                vec2 sc = uQuad / min(uQuad.x, uQuad.y);
                vec2 r = vec2(a.y) / sc;
                r.y = mix(r.y, -r.y, uWFlip);
                vec2 jit = vec2(0.0);
                if (c.w > 0.5) jit = (vec2(fh(c.w * 1.7), fh(c.w * 3.3)) - 0.5) * a.y * 0.9 / sc;
                vec2 q = uv + jit;
                float fE = inkF(q + vec2(r.x, 0.0), b.y);
                float fW = inkF(q - vec2(r.x, 0.0), b.y);
                float fN = inkF(q + vec2(0.0, r.y), b.y);
                float fS = inkF(q - vec2(0.0, r.y), b.y);
                float gx = fE - fW;
                float gy = fN - fS;
                if (uLod < 0.5) {
                    float fNE = inkF(q + r, b.y);
                    float fSW = inkF(q - r, b.y);
                    float fNW = inkF(q + vec2(-r.x, r.y), b.y);
                    float fSE = inkF(q + vec2(r.x, -r.y), b.y);
                    gx = 2.0 * gx + (fNE + fSE - fNW - fSW);
                    gy = 2.0 * gy + (fNE + fNW - fSE - fSW);
                    gx *= 0.25;
                    gy *= 0.25;
                }
                gy *= mix(1.0, -1.0, uWFlip);
                vec2 g = vec2(gx, gy);
                float mag = length(g) * a.z;
                float line = smoothstep(0.08, 0.4, mag);
                // grosso de um lado (o da sombra) e fino do outro
                vec2 L = vec2(cos(b.x), -sin(b.x));
                float side = 0.5 - 0.5 * dot(normalize(g + vec2(0.00001)), L);
                line *= mix(1.0, side, a.w);
                if (b.w > 0.5) return vec4(c.xyz * line, line);
                return vec4(o.rgb * (1.0 - line) + c.xyz * line, o.a * (1.0 - line) + line);
            }

            // ---- Linhas, símbolos e fundos de mangá (tipos 22 a 27)
            // atrás do objeto (padrão) ou por cima
            vec4 mOver(vec4 o, vec4 ov, float above) {
                if (above > 0.5) return ov + o * (1.0 - ov.a);
                return o + ov * (1.0 - o.a);
            }
            vec2 mPos() {
                vec2 sc = uQuad / min(uQuad.x, uQuad.y);
                vec2 fu = vec2(gUV.x, mix(gUV.y, 1.0 - gUV.y, uWFlip));
                return (fu - 0.5) * sc;
            }
            // Linhas de velocidade (22): a=(22, quantidade, ângulo, comprimento) b=(espessura, intensidade, semente, por cima) c=(cor, cobertura)
            vec4 fxSpeed(vec4 o, vec2 uv, vec4 a, vec4 b, vec4 c) {
                vec2 sc = uQuad / min(uQuad.x, uQuad.y);
                vec2 p = mPos();
                vec2 d = vec2(cos(a.z), sin(a.z));
                vec2 n = vec2(-d.y, d.x);
                float u = dot(p, n) * a.y;
                float id = floor(u);
                float f = fract(u) - 0.5;
                float r1 = fh(id * 7.31 + b.z * 1.13);
                float r2 = fh(id * 3.17 + b.z * 2.71);
                float r3 = fh(id * 5.53 + b.z * 0.93);
                if (r1 > c.w) return o;
                float len = a.w * (0.4 + 0.9 * r3);
                float start = (r2 * 2.0 - 1.0) * max(sc.x, sc.y) * 0.6 - len * 0.5;
                float tt = (dot(p, d) - start) / max(len, 0.01);
                if (tt < 0.0 || tt > 1.0) return o;
                float w = b.x * (0.25 + 0.75 * r3) * tt;
                float line = 1.0 - smoothstep(w * 0.5 * 0.7, w * 0.5, abs(f));
                float al = line * b.y;
                return mOver(o, vec4(c.xyz * al, al), 0.0 + step(0.5, b.w));
            }
            // Linhas de foco (23): a=(23, quantidade, centro livre, espessura) b=(intensidade, semente, por cima, cx) c=(cor, cy)
            vec4 fxFocus(vec4 o, vec2 uv, vec4 a, vec4 b, vec4 c) {
                vec2 sc = uQuad / min(uQuad.x, uQuad.y);
                vec2 r = mPos() - (vec2(b.w, c.w) - 0.5) * sc;
                float rl = length(r);
                float ang = atan(r.y, r.x) * 0.1591549 + 0.5;
                float u = ang * a.y;
                float id = floor(u);
                float f = fract(u) - 0.5;
                float r1 = fh(id * 7.31 + b.y * 1.13);
                float r2 = fh(id * 3.17 + b.y * 2.71);
                if (r1 > 0.85) return o;
                float inner = a.z * (0.7 + 0.6 * r2);
                float vis = smoothstep(inner, inner + 0.05, rl);
                float w = a.w * (0.3 + 0.7 * r2) * smoothstep(inner, inner + 0.9, rl);
                float line = (1.0 - smoothstep(w * 0.5 * 0.7, w * 0.5, abs(f))) * vis;
                float al = line * b.x;
                return mOver(o, vec4(c.xyz * al, al), step(0.5, b.z));
            }
            // Brilho Kira (24): a=(24, quantidade, tamanho, fase) b=(intensidade, semente, só sobre o objeto) c=cor
            vec4 fxKira(vec4 o, vec2 uv, vec4 a, vec4 b, vec4 c) {
                vec2 sc = uQuad / min(uQuad.x, uQuad.y);
                vec2 p = mPos();
                float acc = 0.0;
                for (int i = 0; i < 12; i++) {
                    if (float(i) >= a.y) break;
                    if (uLod > 0.5 && i > 7) break;
                    float fi = float(i);
                    float ph = a.w * (0.6 + 0.8 * fh(fi * 2.3 + b.y)) + fh(fi * 4.1 + b.y);
                    float cyc = floor(ph);
                    float life = ph - cyc;
                    vec2 pos = vec2(fh(fi * 9.7 + cyc * 3.3 + b.y), fh(fi * 5.9 + cyc * 7.1 + b.y * 1.7));
                    if (b.z > 0.5 && fxTap(vec2(pos.x, mix(pos.y, 1.0 - pos.y, uWFlip))).a < 0.5) continue;
                    float s = max(a.z * sin(3.14159 * life) * (0.5 + 0.8 * fh(fi * 1.3 + b.y)), 0.0001);
                    vec2 d = p - (pos - 0.5) * sc;
                    float v = sqrt(abs(d.x) / s) + sqrt(abs(d.y) / s);
                    float star = clamp(1.0 - v, 0.0, 1.0);
                    float glow = exp(-length(d) / s * 2.5);
                    acc += star * star * 1.2 + glow * 0.5;
                }
                acc = clamp(acc * b.x, 0.0, 1.0);
                vec3 col = mix(c.xyz, vec3(1.0), acc * 0.6);
                return vec4(o.rgb + col * acc, clamp(o.a + acc, 0.0, 1.0));
            }
            // gota de suor (ponta para cima, y para cima): 1 dentro, 0 fora; e fora de [0,1] no contorno
            float mTear(vec2 q) {
                float w;
                if (q.y < 0.0) w = sqrt(max(1.0 - q.y * q.y, 0.0));
                else w = pow(max(1.0 - q.y / 2.6, 0.0), 1.3);
                float e = w - abs(q.x);
                return (q.y > -1.0 && q.y < 2.6) ? e : -1.0;
            }
            // Marcas de emoção (25): a=(25, tipo, tamanho, quantidade) b=(x, y, fase, intensidade) c=cor
            vec4 fxEmotion(vec4 o, vec2 uv, vec4 a, vec4 b, vec4 c) {
                vec2 sc = uQuad / min(uQuad.x, uQuad.y);
                vec2 p = mPos();
                vec2 base = (vec2(b.x, b.y) - 0.5) * sc;
                float v = 0.0;
                float edge = 0.0;
                if (a.y < 0.5) {
                    for (int i = 0; i < 5; i++) {
                        if (float(i) >= a.w) break;
                        float fi = float(i);
                        float ph = fract(b.z + fi * 0.31);
                        vec2 pos = base + vec2(sin(fi * 2.1) * a.z * 1.8, cos(fi * 1.3) * a.z * 1.2 + ph * a.z * 3.0);
                        vec2 q = (p - pos) / a.z;
                        q.y = -q.y;
                        float e = mTear(q);
                        float fade = smoothstep(0.0, 0.12, ph) * (1.0 - smoothstep(0.7, 1.0, ph));
                        float m = smoothstep(-0.03, 0.03, e) * fade;
                        v = max(v, m);
                        edge = max(edge, m * (1.0 - smoothstep(0.0, 0.2, e)));
                    }
                } else {
                    float pulse = 1.0 + 0.18 * sin(b.z * 6.28318);
                    vec2 d = (p - base) / (a.z * pulse);
                    for (int j = 0; j < 4; j++) {
                        float sx = mod(float(j), 2.0) < 0.5 ? 1.0 : -1.0;
                        float sy = j < 2 ? 1.0 : -1.0;
                        vec2 cr = vec2(sx, sy) * 0.45;
                        float dc = length(d - cr);
                        float ring = 1.0 - smoothstep(0.07, 0.11, abs(dc - 0.42));
                        float facing = step(0.0, dot(d - cr, -cr));
                        v = max(v, ring * facing);
                    }
                }
                vec3 col = mix(c.xyz * 0.35, c.xyz, 1.0 - edge);
                float al = v * b.w;
                return vec4(col * al, al) + o * (1.0 - al);
            }
            // Fundo de ação (26): a=(26, desenho, quantidade, giro) b=(intensidade, cx, cy, escala) c=(cor, outra cor)
            vec4 fxActionBG(vec4 o, vec2 uv, vec4 a, vec4 b, vec4 c) {
                if (o.a >= 0.999) return o;
                vec2 sc = uQuad / min(uQuad.x, uQuad.y);
                vec2 p = mPos();
                vec2 r = p - (vec2(b.y, b.z) - 0.5) * sc;
                float rl = length(r);
                float an = atan(r.y, r.x) + a.w;
                float m;
                if (a.y < 0.5) {
                    float w = an * 0.1591549 * a.z;
                    m = smoothstep(0.42, 0.58, fract(w + 0.25 * fh(floor(w))));
                } else if (a.y < 1.5) {
                    m = smoothstep(0.38, 0.62, 0.5 + 0.5 * sin(an * floor(a.z * 0.25 + 1.0) + log(rl + 0.05) * a.z * 0.5 / max(b.w, 0.05)));
                } else if (a.y < 2.5) {
                    float cs = cos(a.w);
                    float sn = sin(a.w);
                    vec2 pr = vec2(cs * r.x + sn * r.y, -sn * r.x + cs * r.y);
                    m = smoothstep(0.42, 0.58, fract(pr.x * a.z * 0.5 / max(b.w, 0.05)));
                } else {
                    float cs = cos(a.w);
                    float sn = sin(a.w);
                    vec2 pr = vec2(cs * r.x + sn * r.y, -sn * r.x + cs * r.y) * a.z * 0.25 / max(b.w, 0.05);
                    float rad = 0.12 + 0.34 * clamp(rl / (1.2 * max(b.w, 0.05)), 0.0, 1.0);
                    m = 1.0 - smoothstep(rad - 0.06, rad + 0.06, length(fract(pr) - 0.5));
                }
                vec3 col = mix(vec3(c.w), c.xyz, m);
                float al = b.x;
                return o + vec4(col * al, al) * (1.0 - o.a);
            }
            // Poeira e fragmentos (27): a=(27, quantidade, ângulo, alcance) b=(tamanho, intensidade, fase, fragmentos) c=(cor, abertura)
            vec4 fxDust(vec4 o, vec2 uv, vec4 a, vec4 b, vec4 c) {
                vec2 sc = uQuad / min(uQuad.x, uQuad.y);
                vec2 p = mPos();
                vec2 d = vec2(cos(a.z), sin(a.z));
                float acc = 0.0;
                for (int i = 0; i < 24; i++) {
                    if (float(i) >= a.y) break;
                    if (uLod > 0.5 && mod(float(i), 2.0) > 0.5) continue;
                    float fi = float(i);
                    float h1 = fh(fi * 3.7 + 1.3);
                    float h2 = fh(fi * 7.1 + 2.9);
                    float h3 = fh(fi * 5.3 + 4.4);
                    float h4 = fh(fi * 9.9 + 0.7);
                    float ph = fract(b.z * (0.6 + 0.8 * h1) + h2);
                    vec2 start = (vec2(h3, h4) - 0.5) * sc;
                    vec2 pos = start + d * (ph - 0.5) * a.w + vec2(-d.y, d.x) * (h1 - 0.5) * c.w * ph;
                    vec2 dd = p - pos;
                    float s = b.x * (0.4 + 0.8 * h2);
                    float shape;
                    if (b.w < 0.5) {
                        shape = 1.0 - smoothstep(s * 0.5, s, length(dd));
                    } else {
                        float ang = fi * 1.7 + ph * 6.0;
                        vec2 q = vec2(cos(ang) * dd.x + sin(ang) * dd.y, -sin(ang) * dd.x + cos(ang) * dd.y);
                        shape = 1.0 - smoothstep(s * 0.8, s, abs(q.x) + abs(q.y) * 2.4);
                    }
                    acc = max(acc, shape * sin(3.14159 * ph));
                }
                float al = acc * b.y;
                return vec4(c.xyz * al, al) + o * (1.0 - al);
            }

            // Brilho total (28): a=(28, força, cobertura, borda) b=(desfoque, luz rgb) c=(estouro, borda rgb)
            vec4 fxGlowTotal(vec4 o, vec2 uv, vec4 a, vec4 b, vec4 c, float mi) {
                float gate = 1.0;
                if (mi > -0.5) gate = auraSrc(uv, mi);
                if (gate <= 0.001) return o;
                vec2 sc = uQuad / min(uQuad.x, uQuad.y);
                float turn = fh(dot(gl_FragCoord.xy, vec2(0.1299, 0.7823))) * 0.785398;
                float open = 0.0;
                vec3 bl = vec3(0.0);
                for (int j = 0; j < 8; j++) {
                    float ang = float(j) * 0.785398 + turn;
                    float r = mod(float(j), 2.0) < 0.5 ? 1.0 : 0.5;
                    vec4 s = fxTap(uv + vec2(cos(ang), sin(ang)) * (a.w * r) / sc);
                    open += 1.0 - s.a;
                    bl += s.rgb * smoothstep(0.55, 0.95, dot(s.rgb, vec3(0.299, 0.587, 0.114)));
                }
                open *= 0.125;
                bl *= 0.125;
                float edge = clamp(open * 2.0, 0.0, 1.0);
                float al = o.a;
                vec3 rgb = al > 0.001 ? o.rgb / al : vec3(0.0);
                rgb = 1.0 - (1.0 - rgb) * (1.0 - clamp(b.yzw * a.z * a.y, 0.0, 1.0));
                rgb += bl * c.x * a.y * 1.5 * mix(vec3(1.0), b.yzw, 0.5);
                float eg = clamp(pow(edge, mix(3.0, 0.8, b.x)) * a.y, 0.0, 1.0);
                rgb = 1.0 - (1.0 - clamp(rgb, 0.0, 1.0)) * (1.0 - c.yzw * eg);
                rgb = clamp(rgb + vec3(0.45) * pow(edge, 3.0) * a.y, 0.0, 1.0);
                float halo = clamp((1.0 - open) * 2.0 * a.y, 0.0, 1.0);
                vec4 lit = vec4(rgb * al, al) + vec4(c.yzw * halo, halo) * (1.0 - al);
                return mix(o, lit, gate);
            }

            // Chroma key (30): a=(30, tolerância, suavidade, reflexo) b.xyz=cor a apagar
            vec4 fxKey(vec4 o, vec4 a, vec4 b) {
                if (o.a <= 0.001) return o;
                vec3 rgb = o.rgb / o.a;
                vec3 lum = vec3(0.299, 0.587, 0.114);
                vec3 cb = vec3(-0.169, -0.331, 0.5);
                vec3 cr = vec3(0.5, -0.419, -0.081);
                vec2 p = vec2(dot(rgb, cb), dot(rgb, cr));
                vec2 kc = vec2(dot(b.xyz, cb), dot(b.xyz, cr));
                float keep = smoothstep(a.y, a.y + a.z + 0.001, distance(p, kc));
                float len = length(kc);
                if (len > 0.01) {
                    vec2 dir = kc / len;
                    p -= dir * max(dot(p, dir), 0.0) * a.w;
                    float y = dot(rgb, lum);
                    rgb = clamp(vec3(y + 1.402 * p.y, y - 0.344 * p.x - 0.714 * p.y, y + 1.772 * p.x), 0.0, 1.0);
                }
                float al = o.a * keep;
                return vec4(rgb * al, al);
            }

            vec4 fxStack(vec4 o) {
                vec2 sc = uQuad / min(uQuad.x, uQuad.y);
                vec2 fu = vec2(vTex.x, mix(vTex.y, 1.0 - vTex.y, uWFlip));
                vec2 q = fu * sc;
                float cut = 1.0;
                for (int i = 0; i < 3; i++) {
                    if (float(i) >= uFN) break;
                    vec4 a = uFA[i];
                    vec4 b = uFB[i];
                    vec4 c = uFC[i];
                    if (a.x < 1.5) o = fxBlack(o, q, sc, a, b, c);
                    else if (a.x < 2.5) o = fxImpact(o, q, sc, a, b, c);
                    else if (a.x < 3.5) o = fxSmoke(o, q, fu, a, b, c);
                    else if (a.x < 4.5) {
                        gAT = uFT[i];
                        gAP = uFP[i];
                        gASC = sc;
                        o = fxAura(o, a, b, c, uFM[i]);
                    }
                    else if (a.x < 5.5) o = fxSlash(o, q, sc, a, b, c);
                    else if (a.x > 9.5 && a.x < 10.5) o = fxColor(o, a, b, c);
                    else if (a.x > 10.5 && a.x < 11.5) o = fxRim(o, gUV, a, b, c);
                    else if (a.x > 11.5 && a.x < 12.5) o = fxNeon(o, gUV, a, b, c);
                    else if (a.x > 12.5 && a.x < 13.5) o = fxRunner(o, gUV, a, b, c);
                    else if (a.x > 13.5 && a.x < 14.5) o = fxElectric(o, gUV, a, b, c);
                    else if (a.x > 14.5 && a.x < 15.5) o = fxHolo(o, gUV, a, b, c);
                    else if (a.x > 15.5 && a.x < 16.5) o = fxChroma(o, gUV, a, b, c);
                    else if (a.x > 16.5 && a.x < 17.5) o = fxShock(o, gUV, a, b, c);
                    else if (a.x > 17.5 && a.x < 18.5) o = fxHalftone(o, gUV, a, b, c);
                    else if (a.x > 18.5 && a.x < 19.5) o = fxMangaBW(o, gUV, a, b, c);
                    else if (a.x > 19.5 && a.x < 20.5) o = fxHatch(o, gUV, a, b, c);
                    else if (a.x > 20.5 && a.x < 21.5) o = fxInkLine(o, gUV, a, b, c);
                    else if (a.x > 21.5 && a.x < 22.5) o = fxSpeed(o, gUV, a, b, c);
                    else if (a.x > 22.5 && a.x < 23.5) o = fxFocus(o, gUV, a, b, c);
                    else if (a.x > 23.5 && a.x < 24.5) o = fxKira(o, gUV, a, b, c);
                    else if (a.x > 24.5 && a.x < 25.5) o = fxEmotion(o, gUV, a, b, c);
                    else if (a.x > 25.5 && a.x < 26.5) o = fxActionBG(o, gUV, a, b, c);
                    else if (a.x > 26.5 && a.x < 27.5) o = fxDust(o, gUV, a, b, c);
                    else if (a.x > 27.5 && a.x < 28.5) {
                        gAT = uFT[i];
                        gAP = uFP[i];
                        gASC = sc;
                        o = fxGlowTotal(o, gUV, a, b, c, uFM[i]);
                    }
                    else if (a.x > 28.5 && a.x < 29.5 && uFM[i] > -0.5) {
                        gAT = uFT[i];
                        gAP = uFP[i];
                        gASC = sc;
                        float m = auraSrc(gUV, uFM[i]); // acompanha a distorção da imagem
                        cut *= a.y > 0.5 ? 1.0 - m : m;
                    }
                    else if (a.x > 29.5 && a.x < 30.5) o = fxKey(o, a, b);
                    else if (a.x > 30.5 && a.x < 31.5) o = shadeCore(o, gUV, sc, a.y, a.z, a.w, b.x, b.y, c.xyz);
                }
                return clamp(o, 0.0, 1.0) * cut;
            }

            vec2 rigTv(vec2 lu) { return vec2(lu.x, mix(lu.y, 1.0 - lu.y, uWFlip)); }

            // Rig: cada parte do boneco é lida da imagem original pela transformação inversa da pose
            // desfaz a curva (inversa do Curvar da camada): do ponto dobrado para o original
            vec2 rigUnbend(vec2 q, vec4 bd) {
                vec2 ps = vec2(q.x * uRG.y, q.y);
                vec2 dir = vec2(cos(bd.w), sin(bd.w));
                vec2 nrm = vec2(-dir.y, dir.x);
                vec2 dd = ps - bd.yz;
                float al = dot(dd, dir);
                float pe = dot(dd, nrm);
                float rr = 1.0 / bd.x;
                float sg = rr < 0.0 ? -1.0 : 1.0;
                float bb = rr - pe;
                float th = atan(al * sg, bb * sg);
                float uu = th / bd.x;
                if (uu > 0.0) {
                    float vv = rr - sg * length(vec2(al, bb));
                    ps = bd.yz + dir * uu + nrm * vv;
                    return vec2(ps.x / uRG.y, ps.y);
                }
                return q;
            }
            vec4 rigSample(vec2 lu) {
                vec4 acc = vec4(0.0);
                if (lu.x >= 0.0 && lu.x <= 1.0 && lu.y >= 0.0 && lu.y <= 1.0) {
                    float l0 = texture2D(uRL, lu).r * 255.0;
                    if (l0 < 0.5) acc = texture2D(uTex, rigTv(lu));
                }
                for (int i = 0; i < 16; i++) {
                    if (float(i) >= uRG.x) break;
                    vec4 m0 = uRM0[i];
                    vec4 m1 = uRM1[i];
                    vec2 q = vec2(m0.x * lu.x + m0.y * lu.y + m1.x, m0.z * lu.x + m0.w * lu.y + m1.y);
                    vec4 ba = uRA[i];
                    if (abs(ba.x) > 0.000001) {
                        q = rigUnbend(q, ba);
                        vec4 c0 = uRC0[i];
                        vec4 c1 = uRC1[i];
                        q = vec2(c0.x * q.x + c0.y * q.y + c1.x, c0.z * q.x + c0.w * q.y + c1.y);
                    }
                    vec4 bd = uRB[i];
                    if (abs(bd.x) > 0.000001) q = rigUnbend(q, bd);
                    if (q.x < 0.0 || q.x > 1.0 || q.y < 0.0 || q.y > 1.0) continue;
                    if (ba.x == 0.0 && bd.x == 0.0) {
                        // fora da caixa da parte: nem lê o rótulo
                        vec4 bx = uRX[i];
                        if (q.x < bx.x || q.x > bx.z || q.y < bx.y || q.y > bx.w) continue;
                    }
                    float lab = texture2D(uRL, q).r * 255.0;
                    float wgt = 0.0;
                    if (abs(lab - m1.z) < 0.5) {
                        wgt = 1.0;
                    } else {
                        vec4 rj = uRJ[i];
                        if (rj.w > 0.0 && abs(lab - rj.z) < 0.5) {
                            // emenda mole: o pedaço do pai perto da junta também é puxado pela parte, com borda suave
                            wgt = 1.0 - smoothstep(0.0, rj.w, length((q - rj.xy) * vec2(uRG.y, 1.0)));
                        }
                    }
                    if (wgt > 0.0) {
                        vec4 tc = texture2D(uTex, rigTv(q)) * wgt;
                        acc = tc + acc * (1.0 - tc.a);
                    }
                }
                return acc;
            }
            #endif // MM_FX
            #endif // MM_WARP
            #ifdef MM_FX
            #define NOT_RIG (uRG.x < 0.5)
            #else
            #define NOT_RIG true
            #endif
            // Chroma key só com a conta dele (camada que tem apenas Chroma key / Recorte): não precisa do shader completo
            vec4 kyLight(vec4 o) {
                if (o.a <= 0.001) return o;
                vec3 rgb = o.rgb / o.a;
                vec3 lum = vec3(0.299, 0.587, 0.114);
                vec3 cb = vec3(-0.169, -0.331, 0.5);
                vec3 cr = vec3(0.5, -0.419, -0.081);
                vec2 p = vec2(dot(rgb, cb), dot(rgb, cr));
                vec2 kc = vec2(dot(uKeyC, cb), dot(uKeyC, cr));
                float keep = smoothstep(uKeyA.y, uKeyA.y + uKeyA.z + 0.001, distance(p, kc));
                float len = length(kc);
                if (len > 0.01) {
                    vec2 dir = kc / len;
                    p -= dir * max(dot(p, dir), 0.0) * uKeyA.w;
                    float y = dot(rgb, lum);
                    rgb = clamp(vec3(y + 1.402 * p.y, y - 0.344 * p.x - 0.714 * p.y, y + 1.772 * p.x), 0.0, 1.0);
                }
                float al = o.a * keep;
                return vec4(rgb * al, al);
            }
            void main() {
                vec2 uv = vTex;
                float wmask = 1.0;
                #ifdef MM_WARP
                vec2 rigLu = vec2(vTex.x, mix(vTex.y, 1.0 - vTex.y, uWFlip));
                rigLu = (rigLu - 0.5) * uRG.zw + 0.5; // o quadro do Rig é maior que o objeto
                if (uWA[0].x > 0.5 || uPN > 0.5 || uDS.y > 0.5) {
                    // distorção (efeitos da categoria Distorção): trabalha no espaço da camada, sem o giro do quadro fora da tela
                    vec2 lu = warpUV(rigLu);
                    rigLu = lu;
                    uv = vec2(lu.x, mix(lu.y, 1.0 - lu.y, uWFlip));
                    wmask = gMask;
                }
                #endif
                if (uFx.z > 0.5) {
                    uv = (floor(uv * uFx.z) + 0.5) / uFx.z;
                }
                vec4 c = texture2D(uTex, uv);
                #ifdef MM_FX
                if (uRG.x > 0.5) c = rigSample(rigLu);
                #endif
                if (uFx.y > 0.0 && NOT_RIG) {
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
                #ifdef MM_FX
                if (uFN > 0.5 && uRG.x < 0.5) {
                    for (int bi = 0; bi < 3; bi++) {
                        if (float(bi) >= uFN) break;
                        if (uFA[bi].x > 5.5 && uFA[bi].x < 9.5) c = fxBlur(c, uv, uFA[bi], uFB[bi]);
                    }
                }
                #endif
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
                vec4 oc = vec4(rgb * a, a);
                if (uKeyA.x > 0.5) oc = kyLight(oc);
                if (uShA.x > 0.5) oc = shadeCore(oc, uv, uShB.zw, uShA.y, uShA.z, uShA.w, uShB.x, uShB.y, uShC);
                #ifdef MM_FX
                if (uFN > 0.5) { gUV = uv; gRL = rigLu; oc = fxStack(oc); }
                #endif
                gl_FragColor = oc * uAlpha;
            }
        """

        val FRAGMENT: String = FRAGMENT_A + FRAGMENT_B
    }
}
