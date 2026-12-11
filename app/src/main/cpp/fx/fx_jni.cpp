// Claude FX — ponte JNI: liga o motor (fx_core) ao Kotlin (engine/FxNative.kt) e aos Bitmaps do Android.
#include <android/bitmap.h>
#include <android/log.h>
#include <jni.h>

#include <vector>

#include "fx_core.h"

#define FX_TAG "ClaudeFx"

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_edition_mynative_movemotion_engine_FxNative_nCreate(JNIEnv*, jobject, jint threads, jlong affinityMask) {
    int t = threads < 1 ? 1 : (threads > 8 ? 8 : threads);
    return reinterpret_cast<jlong>(new mmfx::Engine(t, static_cast<uint64_t>(affinityMask)));
}

JNIEXPORT void JNICALL
Java_com_edition_mynative_movemotion_engine_FxNative_nDestroy(JNIEnv*, jobject, jlong handle) {
    delete reinterpret_cast<mmfx::Engine*>(handle);
}

JNIEXPORT void JNICALL
Java_com_edition_mynative_movemotion_engine_FxNative_nTrim(JNIEnv*, jobject, jlong handle) {
    if (handle != 0) reinterpret_cast<mmfx::Engine*>(handle)->trim();
}

JNIEXPORT jint JNICALL
Java_com_edition_mynative_movemotion_engine_FxNative_nThreads(JNIEnv*, jobject, jlong handle) {
    return handle == 0 ? 0 : reinterpret_cast<mmfx::Engine*>(handle)->threads();
}

JNIEXPORT jstring JNICALL
Java_com_edition_mynative_movemotion_engine_FxNative_nVersion(JNIEnv* env, jobject) {
    return env->NewStringUTF("Claude FX 1.0 (C++17)");
}

// Retorna 0 = ok, 1 = argumentos inválidos, 2 = erro ao ler os bitmaps, 3 = formato não é ARGB_8888.
JNIEXPORT jint JNICALL
Java_com_edition_mynative_movemotion_engine_FxNative_nApply(JNIEnv* env, jobject, jlong handle, jobject srcBmp,
                                                            jobject dstBmp, jintArray opsArr, jfloatArray paramsArr,
                                                            jfloat scale) {
    if (handle == 0 || !srcBmp || !dstBmp || !opsArr || !paramsArr || srcBmp == dstBmp) return 1;
    const jsize n = env->GetArrayLength(opsArr);
    if (n < 0 || env->GetArrayLength(paramsArr) < n * mmfx::kStride) return 1;

    AndroidBitmapInfo si, di;
    if (AndroidBitmap_getInfo(env, srcBmp, &si) != ANDROID_BITMAP_RESULT_SUCCESS ||
        AndroidBitmap_getInfo(env, dstBmp, &di) != ANDROID_BITMAP_RESULT_SUCCESS)
        return 2;
    if (si.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || di.format != ANDROID_BITMAP_FORMAT_RGBA_8888) return 3;
    if (si.width != di.width || si.height != di.height) return 1;

    std::vector<jint> ops(static_cast<size_t>(n));
    std::vector<jfloat> params(static_cast<size_t>(n) * mmfx::kStride);
    if (n > 0) {
        env->GetIntArrayRegion(opsArr, 0, n, ops.data());
        env->GetFloatArrayRegion(paramsArr, 0, n * mmfx::kStride, params.data());
    }

    void* sp = nullptr;
    void* dp = nullptr;
    if (AndroidBitmap_lockPixels(env, srcBmp, &sp) != ANDROID_BITMAP_RESULT_SUCCESS) return 2;
    if (AndroidBitmap_lockPixels(env, dstBmp, &dp) != ANDROID_BITMAP_RESULT_SUCCESS) {
        AndroidBitmap_unlockPixels(env, srcBmp);
        return 2;
    }
    int rc = reinterpret_cast<mmfx::Engine*>(handle)->apply(
        static_cast<const uint8_t*>(sp), static_cast<int>(si.stride), static_cast<uint8_t*>(dp),
        static_cast<int>(di.stride), static_cast<int>(si.width), static_cast<int>(si.height),
        reinterpret_cast<const int*>(ops.data()), params.data(), static_cast<int>(n), scale);
    AndroidBitmap_unlockPixels(env, dstBmp);
    AndroidBitmap_unlockPixels(env, srcBmp);
    if (rc != 0) __android_log_print(ANDROID_LOG_WARN, FX_TAG, "apply falhou: %d", rc);
    return rc;
}

}  // extern "C"
