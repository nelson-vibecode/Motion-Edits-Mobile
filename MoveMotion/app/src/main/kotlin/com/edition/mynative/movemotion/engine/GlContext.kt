package com.edition.mynative.movemotion.engine

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.GLES20

/**
 * Criação do contexto OpenGL ES: tenta o ES 3.x (todos os aparelhos-alvo têm: Mali-G71 = 3.2, Adreno 505 = 3.1,
 * Adreno 506 = 3.2) e cai para o ES 2.0 se o aparelho recusar. Os shaders continuam em GLSL ES 1.00, que o ES 3
 * aceita, então nada do desenho muda; o ES 3 só libera recursos (mipmaps em qualquer tamanho de textura, etc.).
 */
object GlContext {

    /** Verdadeiro se o contexto criado por último é ES 3.0 ou mais novo. */
    @Volatile var es3 = false
        private set

    fun create(display: EGLDisplay, config: EGLConfig): EGLContext {
        val v3 = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
        var c = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, v3, 0)
        if (c != EGL14.EGL_NO_CONTEXT) {
            es3 = true
            return c
        }
        val v2 = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        c = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, v2, 0)
        es3 = false
        return c
    }

    /** Confere a versão real depois do eglMakeCurrent (alguns drivers dão ES 2 mesmo pedindo 3). */
    fun confirm() {
        val ver = GLES20.glGetString(GLES20.GL_VERSION) ?: ""
        es3 = ver.contains("OpenGL ES 3")
    }
}
