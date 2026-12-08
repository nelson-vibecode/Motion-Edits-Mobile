#include <jni.h>
#include <string>
#include <vector>
#include <cstdint>

extern "C" JNIEXPORT jstring JNICALL
Java_com_edition_mynative_movemotion_MainActivity_stringFromJNI(
        JNIEnv* env,
        jobject /* this */) {
    std::string hello = "Hello from C++";
    return env->NewStringUTF(hello.c_str());
}

static inline uint8_t clamp8(int v) {
    return (uint8_t) (v < 0 ? 0 : (v > 255 ? 255 : v));
}

/**
 * YUV 4:2:0 (planar ou semi-planar, via strides) -> RGBA, com recorte, rotação (0/90/180/270,
 * sentido horário) e redução por vizinho mais próximo. Usado pelo preview de vídeo.
 * matrix: 0 = BT.601, 1 = BT.709, 2 = BT.2020. full: faixa total (0..255) em vez de limitada.
 */
extern "C" JNIEXPORT void JNICALL
Java_com_edition_mynative_movemotion_YuvNative_convert(
        JNIEnv* env, jobject /* this */,
        jobject yBuf, jint yRow, jint yPix,
        jobject uBuf, jobject vBuf, jint uvRow, jint uvPix,
        jint left, jint top, jint cw, jint ch,
        jobject outBuf, jint outW, jint outH,
        jint rotation, jint matrix, jboolean full) {
    const uint8_t* yp = (const uint8_t*) env->GetDirectBufferAddress(yBuf);
    const uint8_t* up = (const uint8_t*) env->GetDirectBufferAddress(uBuf);
    const uint8_t* vp = (const uint8_t*) env->GetDirectBufferAddress(vBuf);
    uint8_t* out = (uint8_t*) env->GetDirectBufferAddress(outBuf);
    if (!yp || !up || !vp || !out || outW <= 0 || outH <= 0 || cw <= 0 || ch <= 0) return;

    double kr, kb;
    if (matrix == 0) { kr = 0.299; kb = 0.114; }
    else if (matrix == 2) { kr = 0.2627; kb = 0.0593; }
    else { kr = 0.2126; kb = 0.0722; }
    const double kg = 1.0 - kr - kb;
    const bool fr = full != JNI_FALSE;
    const double ys = fr ? 1.0 : 255.0 / 219.0;
    const double cs = fr ? 1.0 : 255.0 / 224.0;
    const int yOff = fr ? 0 : 16;
    const int YS = (int) (ys * 256.0 + 0.5);
    const int RV = (int) (2.0 * (1.0 - kr) * cs * 256.0 + 0.5);
    const int BU = (int) (2.0 * (1.0 - kb) * cs * 256.0 + 0.5);
    const int GU = (int) (2.0 * kb * (1.0 - kb) / kg * cs * 256.0 + 0.5);
    const int GV = (int) (2.0 * kr * (1.0 - kr) / kg * cs * 256.0 + 0.5);

    // mx indexado por coluna de saída, my por linha de saída
    std::vector<int> mx(outW), my(outH);
    const bool swap = (rotation == 90 || rotation == 270);
    if (!swap) {
        for (int ox = 0; ox < outW; ox++) {
            int s = (int) ((int64_t) ox * cw / outW);
            mx[ox] = (rotation == 180) ? (cw - 1 - s) : s;
        }
        for (int oy = 0; oy < outH; oy++) {
            int s = (int) ((int64_t) oy * ch / outH);
            my[oy] = (rotation == 180) ? (ch - 1 - s) : s;
        }
    } else {
        // mx[ox] -> linha da fonte (py); my[oy] -> coluna da fonte (px)
        for (int ox = 0; ox < outW; ox++) {
            int s = (int) ((int64_t) ox * ch / outW);
            mx[ox] = (rotation == 90) ? (ch - 1 - s) : s;
        }
        for (int oy = 0; oy < outH; oy++) {
            int s = (int) ((int64_t) oy * cw / outH);
            my[oy] = (rotation == 90) ? s : (cw - 1 - s);
        }
    }

    uint8_t* dst = out;
    for (int oy = 0; oy < outH; oy++) {
        for (int ox = 0; ox < outW; ox++) {
            const int px = swap ? my[oy] : mx[ox];
            const int py = swap ? mx[ox] : my[oy];
            const int sx = left + px;
            const int sy = top + py;
            const int Y = yp[sy * yRow + sx * yPix];
            const int cidx = (sy >> 1) * uvRow + (sx >> 1) * uvPix;
            const int U = up[cidx] - 128;
            const int V = vp[cidx] - 128;
            const int c = YS * (Y - yOff);
            dst[0] = clamp8((c + RV * V + 128) >> 8);
            dst[1] = clamp8((c - GU * U - GV * V + 128) >> 8);
            dst[2] = clamp8((c + BU * U + 128) >> 8);
            dst[3] = 255;
            dst += 4;
        }
    }
}
