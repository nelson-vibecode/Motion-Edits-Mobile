package com.edition.mynative.movemotion.engine

import android.graphics.Bitmap

/**
 * Ponte para a lib nativa do motor de efeitos (libmmfx.so, C++17). Se a lib não carregar por qualquer
 * motivo, [ok] fica false e o editor segue normal, só sem os efeitos do motor (nada quebra).
 */
object FxNative {

    var ok: Boolean = false
        private set

    init {
        ok = try {
            System.loadLibrary("mmfx")
            true
        } catch (e: UnsatisfiedLinkError) {
            false
        } catch (e: SecurityException) {
            false
        }
    }

    external fun nCreate(threads: Int, affinityMask: Long): Long
    external fun nDestroy(handle: Long)
    external fun nTrim(handle: Long)
    external fun nThreads(handle: Long): Int
    external fun nVersion(): String
    external fun nApply(
        handle: Long, src: Bitmap, dst: Bitmap, ops: IntArray, params: FloatArray, scale: Float
    ): Int

    /** 0 = ok; 1 argumentos inválidos; 2 erro nos bitmaps; 3 bitmap não é ARGB_8888; -1 lib indisponível. */
    fun apply(handle: Long, src: Bitmap, dst: Bitmap, ops: IntArray, params: FloatArray, scale: Float): Int =
        if (ok && handle != 0L) nApply(handle, src, dst, ops, params, scale) else -1
}
