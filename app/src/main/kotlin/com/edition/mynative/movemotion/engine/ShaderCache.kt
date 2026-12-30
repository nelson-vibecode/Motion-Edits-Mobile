package com.edition.mynative.movemotion.engine

import android.opengl.GLES20
import android.opengl.GLES30
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Cache dos shaders já compilados no disco (glGetProgramBinary / glProgramBinary, ES 3.0+).
 * Compilar o shader completo é o que trava a primeira vez que se usa um efeito; com o binário salvo, as
 * próximas aberturas do app carregam em milissegundos. Cada aparelho guarda o seu: a chave inclui GPU, versão
 * do driver, versão do Android e o texto do shader, então driver ou shader novo = cache novo. Se qualquer
 * coisa falhar, o chamador compila como sempre. Só mexer nisto na thread do GL.
 */
object ShaderCache {

    /** Pasta do cache (definida ao abrir o app); null = cache desligado. */
    @Volatile var dir: File? = null

    private const val MAX_FILES = 24
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "MoveMotion-shader-cache").also { it.isDaemon = true } }

    class Bin(val format: Int, val data: ByteBuffer)

    private var env: String? = null

    /** Chave do programa, ou null se o cache não vale (sem pasta ou contexto sem ES 3). */
    fun key(vararg parts: String): String? {
        if (dir == null || !GlContext.es3) return null
        var e = env
        if (e == null) {
            e = (GLES20.glGetString(GLES20.GL_VENDOR) ?: "") + "|" + (GLES20.glGetString(GLES20.GL_RENDERER) ?: "") +
                "|" + (GLES20.glGetString(GLES20.GL_VERSION) ?: "") + "|" + android.os.Build.FINGERPRINT
            env = e
        }
        return try {
            val md = MessageDigest.getInstance("SHA-1")
            md.update(e.toByteArray())
            for (p in parts) {
                md.update(0)
                md.update(p.toByteArray())
            }
            md.digest().joinToString("") { "%02x".format(it) }
        } catch (t: Throwable) {
            null
        }
    }

    fun read(key: String): Bin? {
        val f = File(dir ?: return null, "$key.bin")
        return try {
            if (!f.isFile || f.length() < 16) return null
            val bytes = f.readBytes()
            val fmt = ByteBuffer.wrap(bytes, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
            val buf = ByteBuffer.allocateDirect(bytes.size - 4)
            buf.put(bytes, 4, bytes.size - 4)
            buf.position(0)
            Bin(fmt, buf)
        } catch (t: Throwable) {
            null
        }
    }

    fun delete(key: String) {
        try {
            File(dir ?: return, "$key.bin").delete()
        } catch (_: Throwable) {
        }
    }

    /** Pede ao driver o binário do programa [prog] (já ligado) e grava em segundo plano. */
    fun save(key: String, prog: Int) {
        val d = dir ?: return
        try {
            val len = IntArray(1)
            GLES20.glGetProgramiv(prog, GLES30.GL_PROGRAM_BINARY_LENGTH, len, 0)
            if (len[0] <= 0 || GLES20.glGetError() != GLES20.GL_NO_ERROR) return
            val buf = ByteBuffer.allocateDirect(len[0])
            val n = IntArray(1)
            val fmt = IntArray(1)
            GLES30.glGetProgramBinary(prog, len[0], n, 0, fmt, 0, buf)
            if (n[0] <= 0 || GLES20.glGetError() != GLES20.GL_NO_ERROR) return
            val out = ByteArray(n[0] + 4)
            ByteBuffer.wrap(out, 0, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(fmt[0])
            buf.position(0)
            buf.get(out, 4, n[0])
            writer.execute {
                try {
                    d.mkdirs()
                    val tmp = File(d, "$key.tmp")
                    tmp.writeBytes(out)
                    if (!tmp.renameTo(File(d, "$key.bin"))) tmp.delete()
                    prune(d)
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
        }
    }

    /** Mantém a pasta pequena: apaga os mais antigos. */
    private fun prune(d: File) {
        val files = d.listFiles { f -> f.name.endsWith(".bin") } ?: return
        if (files.size <= MAX_FILES) return
        files.sortedBy { it.lastModified() }.take(files.size - MAX_FILES).forEach { it.delete() }
    }
}
