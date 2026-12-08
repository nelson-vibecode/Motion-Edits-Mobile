package com.edition.mynative.movemotion.engine

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.view.Surface

/** Contexto OpenGL ES 2 ligado a uma Surface de codec (flag RECORDABLE), usado pela thread de render. */
class EglCore {

    private var display: EGLDisplay? = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext? = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface? = EGL14.EGL_NO_SURFACE
    private var config: EGLConfig? = null

    init {
        val d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(d != EGL14.EGL_NO_DISPLAY) { "eglGetDisplay falhou" }
        display = d
        val version = IntArray(2)
        check(EGL14.eglInitialize(d, version, 0, version, 1)) { "eglInitialize falhou" }
        val attribs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(d, attribs, 0, configs, 0, 1, count, 0) && count[0] > 0) {
            "eglChooseConfig falhou"
        }
        config = configs[0]
        val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        val c = EGL14.eglCreateContext(d, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
        check(c != EGL14.EGL_NO_CONTEXT) { "eglCreateContext falhou" }
        context = c
    }

    /** Cria a superfície de desenho sobre a Surface de entrada do codec. */
    fun attachSurface(target: Surface) {
        val attribs = intArrayOf(EGL14.EGL_NONE)
        val s = EGL14.eglCreateWindowSurface(display, config, target, attribs, 0)
        check(s != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface falhou" }
        surface = s
    }

    fun makeCurrent() {
        check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent falhou" }
    }

    /** Carimbo de tempo (ns) do próximo quadro; é ele que vira o tempo do vídeo. */
    fun setPresentationTime(nanos: Long) {
        EGLExt.eglPresentationTimeANDROID(display, surface, nanos)
    }

    fun swapBuffers(): Boolean = EGL14.eglSwapBuffers(display, surface)

    fun release() {
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            EGL14.eglTerminate(display)
        }
        display = EGL14.EGL_NO_DISPLAY
        context = EGL14.EGL_NO_CONTEXT
        surface = EGL14.EGL_NO_SURFACE
    }

    private companion object {
        const val EGL_RECORDABLE_ANDROID = 0x3142
    }
}
