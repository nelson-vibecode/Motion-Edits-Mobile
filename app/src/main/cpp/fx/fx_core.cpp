#include "fx_core.h"

#include <algorithm>
#include <cmath>
#include <cstring>

#ifdef __ANDROID__
#include <sched.h>
#include <sys/resource.h>
#include <sys/syscall.h>
#include <unistd.h>
#endif

namespace mmfx {

// ---------------------------------------------------------------------------------------------
// ThreadPool
// ---------------------------------------------------------------------------------------------

ThreadPool::ThreadPool(int totalThreads, uint64_t affinityMask) : affinity_(affinityMask) {
    int extra = std::max(0, totalThreads - 1);
    workers_.reserve(extra);
    for (int i = 0; i < extra; i++) workers_.emplace_back([this] { workerLoop(); });
}

ThreadPool::~ThreadPool() {
    {
        std::lock_guard<std::mutex> l(m_);
        stop_ = true;
    }
    cv_.notify_all();
    for (auto& t : workers_) t.join();
}

void ThreadPool::runChunks() {
    const std::function<void(int, int)>& fn = *fn_;
    for (;;) {
        int b = next_.fetch_add(chunk_);
        if (b >= total_) break;
        fn(b, std::min(total_, b + chunk_));
    }
}

void ThreadPool::workerLoop() {
#ifdef __ANDROID__
    // prioridade baixa: a thread da interface e a do GL do editor ganham sempre
    setpriority(PRIO_PROCESS, static_cast<id_t>(syscall(SYS_gettid)), 8);
    if (affinity_ != 0) {
        // roda só nos núcleos escolhidos, deixando os mais fortes para a interface e o desenho
        cpu_set_t set;
        CPU_ZERO(&set);
        for (int i = 0; i < 64; i++)
            if (affinity_ & (1ULL << i)) CPU_SET(i, &set);
        sched_setaffinity(0, sizeof(set), &set); // se o sistema recusar, segue sem fixar
    }
#endif
    uint64_t seen = 0;
    for (;;) {
        {
            std::unique_lock<std::mutex> l(m_);
            cv_.wait(l, [&] { return stop_ || gen_ != seen; });
            if (stop_) return;
            seen = gen_;
        }
        runChunks();
        {
            std::lock_guard<std::mutex> l(m_);
            if (--active_ == 0) done_.notify_all();
        }
    }
}

void ThreadPool::parallelFor(int total, int chunk, const std::function<void(int, int)>& fn) {
    if (total <= 0) return;
    if (chunk < 1) chunk = 1;
    if (workers_.empty() || total <= chunk) {
        fn(0, total);
        return;
    }
    {
        std::lock_guard<std::mutex> l(m_);
        fn_ = &fn;
        total_ = total;
        chunk_ = chunk;
        next_.store(0);
        active_ = static_cast<int>(workers_.size());
        gen_++;
    }
    cv_.notify_all();
    runChunks();  // a thread que chamou também trabalha
    std::unique_lock<std::mutex> l(m_);
    done_.wait(l, [&] { return active_ == 0; });
    fn_ = nullptr;
}

// ---------------------------------------------------------------------------------------------
// Utilidades
// ---------------------------------------------------------------------------------------------

namespace {

inline float clampf(float v, float lo, float hi) { return v < lo ? lo : (v > hi ? hi : v); }
inline int clampi(int v, int lo, int hi) { return v < lo ? lo : (v > hi ? hi : v); }
inline uint8_t to8(float v) { return static_cast<uint8_t>(clampf(v, 0.f, 255.f) + 0.5f); }

// 1/a para desfazer o alfa pré-multiplicado sem divisão por pixel
struct InvTable {
    float v[256];
    InvTable() {
        v[0] = 0.f;
        for (int i = 1; i < 256; i++) v[i] = 1.0f / static_cast<float>(i);
    }
};
const InvTable kInv;

// ---- caixa deslizante (média) horizontal: fora da imagem conta como transparente (zero) ----
template <int C>
void boxH(ThreadPool& pool, const uint8_t* in, uint8_t* out, int w, int h, int r) {
    if (r <= 0) {
        std::memcpy(out, in, static_cast<size_t>(w) * h * C);
        return;
    }
    const uint32_t inv = 65536u / static_cast<uint32_t>(2 * r + 1);
    pool.parallelFor(h, 8, [&](int y0, int y1) {
        for (int y = y0; y < y1; y++) {
            const uint8_t* s = in + static_cast<size_t>(y) * w * C;
            uint8_t* d = out + static_cast<size_t>(y) * w * C;
            uint32_t acc[C];
            for (int c = 0; c < C; c++) acc[c] = 0;
            const int first = std::min(r, w - 1);
            for (int i = 0; i <= first; i++)
                for (int c = 0; c < C; c++) acc[c] += s[i * C + c];
            for (int x = 0; x < w; x++) {
                for (int c = 0; c < C; c++) d[x * C + c] = static_cast<uint8_t>((acc[c] * inv + 32768u) >> 16);
                const int add = x + r + 1;
                const int sub = x - r;
                if (add < w)
                    for (int c = 0; c < C; c++) acc[c] += s[add * C + c];
                if (sub >= 0)
                    for (int c = 0; c < C; c++) acc[c] -= s[sub * C + c];
            }
        }
    });
}

// ---- caixa deslizante vertical, em faixas de colunas (acesso sempre sequencial na memória) ----
template <int C>
void boxV(ThreadPool& pool, const uint8_t* in, uint8_t* out, int w, int h, int r) {
    if (r <= 0) {
        std::memcpy(out, in, static_cast<size_t>(w) * h * C);
        return;
    }
    const uint32_t inv = 65536u / static_cast<uint32_t>(2 * r + 1);
    constexpr int BAND = 64;
    const int bands = (w + BAND - 1) / BAND;
    pool.parallelFor(bands, 1, [&](int b0, int b1) {
        for (int b = b0; b < b1; b++) {
            const int x0 = b * BAND;
            const int x1 = std::min(w, x0 + BAND);
            const int n = (x1 - x0) * C;
            uint32_t acc[BAND * C];
            for (int i = 0; i < n; i++) acc[i] = 0;
            const size_t stride = static_cast<size_t>(w) * C;
            const int first = std::min(r, h - 1);
            for (int y = 0; y <= first; y++) {
                const uint8_t* row = in + y * stride + static_cast<size_t>(x0) * C;
                for (int i = 0; i < n; i++) acc[i] += row[i];
            }
            for (int y = 0; y < h; y++) {
                uint8_t* o = out + y * stride + static_cast<size_t>(x0) * C;
                for (int i = 0; i < n; i++) o[i] = static_cast<uint8_t>((acc[i] * inv + 32768u) >> 16);
                const int add = y + r + 1;
                const int sub = y - r;
                if (add < h) {
                    const uint8_t* row = in + add * stride + static_cast<size_t>(x0) * C;
                    for (int i = 0; i < n; i++) acc[i] += row[i];
                }
                if (sub >= 0) {
                    const uint8_t* row = in + sub * stride + static_cast<size_t>(x0) * C;
                    for (int i = 0; i < n; i++) acc[i] -= row[i];
                }
            }
        }
    });
}

// Gaussiana aproximada por 3 caixas ("boxes for gauss"). sigma em pixels. Termina escrevendo em [out].
template <int C>
void boxGauss(ThreadPool& pool, const uint8_t* in, uint8_t* out, uint8_t* tmp, int w, int h, float sigma) {
    const float s2 = sigma * sigma;
    const float wIdeal = std::sqrt(4.0f * s2 + 1.0f);  // 12*s²/3 + 1
    int wl = static_cast<int>(std::floor(wIdeal));
    if (wl % 2 == 0) wl--;
    if (wl < 1) wl = 1;
    const int wu = wl + 2;
    const float mIdeal = (12.0f * s2 - 3.0f * wl * wl - 12.0f * wl - 9.0f) / (-4.0f * wl - 4.0f);
    const int m = clampi(static_cast<int>(std::lround(mIdeal)), 0, 3);
    int radii[3];
    for (int i = 0; i < 3; i++) radii[i] = ((i < m ? wl : wu) - 1) / 2;

    boxH<C>(pool, in, tmp, w, h, radii[0]);
    boxV<C>(pool, tmp, out, w, h, radii[0]);
    boxH<C>(pool, out, tmp, w, h, radii[1]);
    boxV<C>(pool, tmp, out, w, h, radii[1]);
    boxH<C>(pool, out, tmp, w, h, radii[2]);
    boxV<C>(pool, tmp, out, w, h, radii[2]);
}

// Reduz por média de blocos f x f (a borda usa o que sobrar do bloco).
template <int C>
void downscale(ThreadPool& pool, const uint8_t* in, int w, int h, int f, uint8_t* out, int ow, int oh) {
    pool.parallelFor(oh, 8, [&](int y0, int y1) {
        for (int oy = y0; oy < y1; oy++) {
            const int ys = oy * f;
            const int ye = std::min(h, ys + f);
            for (int ox = 0; ox < ow; ox++) {
                const int xs = ox * f;
                const int xe = std::min(w, xs + f);
                uint32_t acc[C];
                for (int c = 0; c < C; c++) acc[c] = 0;
                for (int y = ys; y < ye; y++) {
                    const uint8_t* row = in + (static_cast<size_t>(y) * w + xs) * C;
                    for (int x = 0; x < xe - xs; x++)
                        for (int c = 0; c < C; c++) acc[c] += row[x * C + c];
                }
                const uint32_t cnt = static_cast<uint32_t>((ye - ys) * (xe - xs));
                uint8_t* o = out + (static_cast<size_t>(oy) * ow + ox) * C;
                for (int c = 0; c < C; c++) o[c] = static_cast<uint8_t>((acc[c] + cnt / 2) / cnt);
            }
        }
    });
}

// Amplia (bilinear) a imagem reduzida de volta ao tamanho w x h.
template <int C>
void upscale(ThreadPool& pool, const uint8_t* in, int iw, int ih, int f, uint8_t* out, int w, int h) {
    std::vector<int> xi0(w), xi1(w), xw(w);
    for (int x = 0; x < w; x++) {
        const float fx = (x + 0.5f) / f - 0.5f;
        const int x0 = static_cast<int>(std::floor(fx));
        xw[x] = static_cast<int>((fx - x0) * 256.0f);
        xi0[x] = clampi(x0, 0, iw - 1);
        xi1[x] = clampi(x0 + 1, 0, iw - 1);
    }
    pool.parallelFor(h, 8, [&](int y0, int y1) {
        for (int y = y0; y < y1; y++) {
            const float fy = (y + 0.5f) / f - 0.5f;
            const int yy = static_cast<int>(std::floor(fy));
            const int wy = static_cast<int>((fy - yy) * 256.0f);
            const uint8_t* r0 = in + static_cast<size_t>(clampi(yy, 0, ih - 1)) * iw * C;
            const uint8_t* r1 = in + static_cast<size_t>(clampi(yy + 1, 0, ih - 1)) * iw * C;
            uint8_t* o = out + static_cast<size_t>(y) * w * C;
            for (int x = 0; x < w; x++) {
                const int a = xi0[x] * C;
                const int b = xi1[x] * C;
                const int wx = xw[x];
                for (int c = 0; c < C; c++) {
                    const int top = r0[a + c] * (256 - wx) + r0[b + c] * wx;
                    const int bot = r1[a + c] * (256 - wx) + r1[b + c] * wx;
                    o[x * C + c] = static_cast<uint8_t>((top * (256 - wy) + bot * wy + 32768) >> 16);
                }
            }
        }
    });
}

// ---- álgebra de cor: tudo (brilho, contraste, saturação, sépia, inverter) é uma matriz 3x4 ----
struct M34 {
    float a[12];
};

M34 identity() {
    M34 m{};
    m.a[0] = m.a[5] = m.a[10] = 1.f;
    return m;
}

// Aplica B primeiro e depois A:  R = A ∘ B
M34 mul(const M34& A, const M34& B) {
    M34 R{};
    for (int r = 0; r < 3; r++) {
        for (int c = 0; c < 3; c++) {
            float s = 0.f;
            for (int k = 0; k < 3; k++) s += A.a[r * 4 + k] * B.a[k * 4 + c];
            R.a[r * 4 + c] = s;
        }
        float o = A.a[r * 4 + 3];
        for (int k = 0; k < 3; k++) o += A.a[r * 4 + k] * B.a[k * 4 + 3];
        R.a[r * 4 + 3] = o;
    }
    return R;
}

M34 adjustMat(float bright, float contrast, float sat) {
    M34 br = identity();
    br.a[3] = br.a[7] = br.a[11] = bright;
    const float k = contrast >= 0.f ? 1.f + 2.f * contrast : 1.f + contrast;  // 0..3
    M34 ct{};
    ct.a[0] = ct.a[5] = ct.a[10] = k;
    ct.a[3] = ct.a[7] = ct.a[11] = 0.5f * (1.f - k);
    const float S = 1.f + sat;  // 0..2
    static const float lum[3] = {0.2126f, 0.7152f, 0.0722f};
    M34 sa{};
    for (int r = 0; r < 3; r++)
        for (int c = 0; c < 3; c++) sa.a[r * 4 + c] = lum[c] * (1.f - S) + (r == c ? S : 0.f);
    return mul(sa, mul(ct, br));
}

M34 sepiaMat(float t) {
    static const float sep[3][3] = {{0.393f, 0.769f, 0.189f}, {0.349f, 0.686f, 0.168f}, {0.272f, 0.534f, 0.131f}};
    M34 m{};
    for (int r = 0; r < 3; r++)
        for (int c = 0; c < 3; c++) m.a[r * 4 + c] = (1.f - t) * (r == c ? 1.f : 0.f) + t * sep[r][c];
    return m;
}

M34 invertMat(float t) {
    M34 m{};
    m.a[0] = m.a[5] = m.a[10] = 1.f - 2.f * t;
    m.a[3] = m.a[7] = m.a[11] = t;
    return m;
}

bool isIdentity(const M34& m) {
    const M34 id = identity();
    for (int i = 0; i < 12; i++)
        if (std::fabs(m.a[i] - id.a[i]) > 1e-4f) return false;
    return true;
}

}  // namespace

// ---------------------------------------------------------------------------------------------
// Engine
// ---------------------------------------------------------------------------------------------

Engine::Engine(int totalThreads, uint64_t affinityMask) : pool_(std::max(1, totalThreads), affinityMask) {}

uint8_t* Engine::buf(int slot, size_t bytes) {
    std::vector<uint8_t>& v = bufs_[slot];
    if (v.size() < bytes) v.resize(bytes);
    return v.data();
}

void Engine::trim() {
    std::lock_guard<std::mutex> lk(mu_);
    for (auto& b : bufs_) std::vector<uint8_t>().swap(b);
}

// Uma passada só para todos os efeitos de cor seguidos (+ vinheta, que escurece a cor pela distância).
void Engine::colorPass(uint8_t* b, int w, int h, const Mat& mm, bool vig, float vStrength, float vSoft) {
    const float* a = mm.a;
    std::vector<float> cx2;
    float start = 0.f;
    if (vig) {
        cx2.resize(w);
        for (int x = 0; x < w; x++) {
            const float nx = ((x + 0.5f) / w) * 2.f - 1.f;
            cx2[x] = nx * nx;
        }
        start = 1.f - clampf(vSoft, 0.05f, 1.f);
    }
    pool_.parallelFor(h, 16, [&](int y0, int y1) {
        for (int y = y0; y < y1; y++) {
            uint8_t* p = b + static_cast<size_t>(y) * w * 4;
            float ry2 = 0.f;
            if (vig) {
                const float ny = ((y + 0.5f) / h) * 2.f - 1.f;
                ry2 = ny * ny;
            }
            for (int x = 0; x < w; x++) {
                uint8_t* px = p + x * 4;
                const unsigned A = px[3];
                if (A == 0) continue;
                const float ia = kInv.v[A];
                const float r = px[0] * ia, g = px[1] * ia, bl = px[2] * ia;
                float nr = a[0] * r + a[1] * g + a[2] * bl + a[3];
                float ng = a[4] * r + a[5] * g + a[6] * bl + a[7];
                float nb = a[8] * r + a[9] * g + a[10] * bl + a[11];
                if (vig) {
                    const float d = std::sqrt((cx2[x] + ry2) * 0.5f);
                    const float t = clampf((d - start) / (1.f - start), 0.f, 1.f);
                    const float v = 1.f - vStrength * (t * t * (3.f - 2.f * t));
                    nr *= v;
                    ng *= v;
                    nb *= v;
                }
                const float fa = static_cast<float>(A);
                px[0] = to8(clampf(nr, 0.f, 1.f) * fa);
                px[1] = to8(clampf(ng, 0.f, 1.f) * fa);
                px[2] = to8(clampf(nb, 0.f, 1.f) * fa);
            }
        }
    });
}

template <int C>
void Engine::blur(const uint8_t* in, uint8_t* out, int w, int h, float sigma) {
    const size_t full = static_cast<size_t>(w) * h * C;
    if (sigma < 0.35f) {
        std::memcpy(out, in, full);
        return;
    }
    const int f = sigma > 16.f ? 4 : (sigma > 8.f ? 2 : 1);
    if (f == 1) {
        boxGauss<C>(pool_, in, out, buf(6, full), w, h, sigma);
        return;
    }
    // raio grande: desfoca numa versão 1/f (bem mais rápido, o resultado é suave de qualquer jeito)
    const int ow = (w + f - 1) / f;
    const int oh = (h + f - 1) / f;
    const size_t small = static_cast<size_t>(ow) * oh * C;
    uint8_t* sIn = buf(4, small);
    uint8_t* sOut = buf(5, small);
    uint8_t* sTmp = buf(6, small);
    downscale<C>(pool_, in, w, h, f, sIn, ow, oh);
    boxGauss<C>(pool_, sIn, sOut, sTmp, ow, oh, sigma / f);
    upscale<C>(pool_, sOut, ow, oh, f, out, w, h);
}

void Engine::pixelate(const uint8_t* in, uint8_t* out, int w, int h, int block) {
    const int rows = (h + block - 1) / block;
    const int cols = (w + block - 1) / block;
    pool_.parallelFor(rows, std::max(1, 16 / block), [&](int r0, int r1) {
        for (int by = r0; by < r1; by++) {
            const int ys = by * block;
            const int ye = std::min(h, ys + block);
            for (int bx = 0; bx < cols; bx++) {
                const int xs = bx * block;
                const int xe = std::min(w, xs + block);
                uint32_t acc[4] = {0, 0, 0, 0};
                for (int y = ys; y < ye; y++) {
                    const uint8_t* row = in + (static_cast<size_t>(y) * w + xs) * 4;
                    for (int x = 0; x < xe - xs; x++)
                        for (int c = 0; c < 4; c++) acc[c] += row[x * 4 + c];
                }
                const uint32_t cnt = static_cast<uint32_t>((ye - ys) * (xe - xs));
                uint8_t v[4];
                for (int c = 0; c < 4; c++) v[c] = static_cast<uint8_t>((acc[c] + cnt / 2) / cnt);
                for (int y = ys; y < ye; y++) {
                    uint8_t* row = out + (static_cast<size_t>(y) * w + xs) * 4;
                    for (int x = 0; x < xe - xs; x++) std::memcpy(row + x * 4, v, 4);
                }
            }
        }
    });
}

// Brilho: pega só o que passa do limiar, desfoca e soma por cima (aditivo).
void Engine::glow(uint8_t*& cur, uint8_t*& alt, int w, int h, const float* p, float scale) {
    const float sigma = p[0] * 0.5f * scale;
    const float inten = clampf(p[1], 0.f, 3.f);
    const float thr = clampf(p[2], 0.f, 0.99f);
    if (sigma < 0.35f || inten <= 0.f) return;
    const size_t bytes = static_cast<size_t>(w) * h * 4;
    uint8_t* t1 = buf(2, bytes);
    uint8_t* t2 = buf(3, bytes);
    const uint8_t* src = cur;
    if (thr > 0.f) {
        pool_.parallelFor(h, 16, [&](int y0, int y1) {
            for (int y = y0; y < y1; y++) {
                const uint8_t* s = cur + static_cast<size_t>(y) * w * 4;
                uint8_t* d = t1 + static_cast<size_t>(y) * w * 4;
                for (int x = 0; x < w; x++) {
                    const float L = (0.2126f * s[x * 4] + 0.7152f * s[x * 4 + 1] + 0.0722f * s[x * 4 + 2]) / 255.f;
                    const float k = clampf((L - thr) / (1.f - thr), 0.f, 1.f);
                    for (int c = 0; c < 4; c++) d[x * 4 + c] = to8(s[x * 4 + c] * k);
                }
            }
        });
        src = t1;
    }
    blur<4>(src, t2, w, h, sigma);
    pool_.parallelFor(h, 16, [&](int y0, int y1) {
        for (int y = y0; y < y1; y++) {
            const uint8_t* s = cur + static_cast<size_t>(y) * w * 4;
            const uint8_t* g = t2 + static_cast<size_t>(y) * w * 4;
            uint8_t* d = alt + static_cast<size_t>(y) * w * 4;
            for (int x = 0; x < w; x++) {
                const int i = x * 4;
                const uint8_t a = to8(s[i + 3] + g[i + 3] * inten);
                d[i + 3] = a;
                for (int c = 0; c < 3; c++) d[i + c] = std::min<uint8_t>(to8(s[i + c] + g[i + c] * inten), a);
            }
        }
    });
    std::swap(cur, alt);
}

// Sombra: borra o alfa, desloca, pinta com a cor e põe a imagem original por cima.
void Engine::shadow(uint8_t*& cur, uint8_t*& alt, int w, int h, const float* p, float scale) {
    const float sigma = p[0] * 0.5f * scale;
    const int dx = static_cast<int>(std::lround(p[1] * scale));
    const int dy = static_cast<int>(std::lround(p[2] * scale));
    const float op = clampf(p[3], 0.f, 1.f);
    if (op <= 0.f) return;
    const float cr = clampf(p[4], 0.f, 1.f) * 255.f;
    const float cg = clampf(p[5], 0.f, 1.f) * 255.f;
    const float cb = clampf(p[6], 0.f, 1.f) * 255.f;
    const size_t px = static_cast<size_t>(w) * h;
    uint8_t* plane = buf(2, px);
    uint8_t* blurred = buf(3, px);
    pool_.parallelFor(h, 32, [&](int y0, int y1) {
        for (int y = y0; y < y1; y++) {
            const uint8_t* s = cur + static_cast<size_t>(y) * w * 4;
            uint8_t* d = plane + static_cast<size_t>(y) * w;
            for (int x = 0; x < w; x++) d[x] = s[x * 4 + 3];
        }
    });
    blur<1>(plane, blurred, w, h, sigma);
    pool_.parallelFor(h, 16, [&](int y0, int y1) {
        for (int y = y0; y < y1; y++) {
            const uint8_t* s = cur + static_cast<size_t>(y) * w * 4;
            uint8_t* d = alt + static_cast<size_t>(y) * w * 4;
            const int sy = y - dy;
            for (int x = 0; x < w; x++) {
                const int sx = x - dx;
                float sa = 0.f;  // alfa da sombra, 0..255
                if (sx >= 0 && sx < w && sy >= 0 && sy < h) sa = blurred[static_cast<size_t>(sy) * w + sx] * op;
                const int i = x * 4;
                const float k = (255.f - s[i + 3]) / 255.f;  // o que a imagem deixa passar
                const float sc = sa / 255.f * k;
                d[i] = to8(s[i] + cr * sc);
                d[i + 1] = to8(s[i + 1] + cg * sc);
                d[i + 2] = to8(s[i + 2] + cb * sc);
                d[i + 3] = to8(s[i + 3] + sa * k);
            }
        }
    });
    std::swap(cur, alt);
}

// Separar cores: vermelho e azul deslocados em sentidos opostos.
void Engine::rgbSplit(uint8_t*& cur, uint8_t*& alt, int w, int h, const float* p, float scale) {
    const int dx = static_cast<int>(std::lround(p[0] * scale));
    const int dy = static_cast<int>(std::lround(p[1] * scale));
    if (dx == 0 && dy == 0) return;
    pool_.parallelFor(h, 16, [&](int y0, int y1) {
        for (int y = y0; y < y1; y++) {
            uint8_t* d = alt + static_cast<size_t>(y) * w * 4;
            const uint8_t* mid = cur + static_cast<size_t>(y) * w * 4;
            for (int x = 0; x < w; x++) {
                const int rx = x - dx, ry = y - dy;  // de onde vem o vermelho
                const int bx = x + dx, by = y + dy;  // de onde vem o azul
                const bool rin = rx >= 0 && rx < w && ry >= 0 && ry < h;
                const bool bin = bx >= 0 && bx < w && by >= 0 && by < h;
                const uint8_t* rp = rin ? cur + (static_cast<size_t>(ry) * w + rx) * 4 : nullptr;
                const uint8_t* bp = bin ? cur + (static_cast<size_t>(by) * w + bx) * 4 : nullptr;
                const uint8_t* gp = mid + x * 4;
                uint8_t a = gp[3];
                if (rp && rp[3] > a) a = rp[3];
                if (bp && bp[3] > a) a = bp[3];
                const int i = x * 4;
                d[i] = std::min<uint8_t>(rp ? rp[0] : 0, a);
                d[i + 1] = std::min<uint8_t>(gp[1], a);
                d[i + 2] = std::min<uint8_t>(bp ? bp[2] : 0, a);
                d[i + 3] = a;
            }
        }
    });
    std::swap(cur, alt);
}

int Engine::apply(const uint8_t* src, int srcStride, uint8_t* dst, int dstStride, int w, int h,
                  const int* ops, const float* params, int n, float scale) {
    if (!src || !dst || w <= 0 || h <= 0 || n < 0 || (n > 0 && (!ops || !params))) return 1;
    if (srcStride < w * 4 || dstStride < w * 4) return 1;
    if (!(scale > 0.f)) scale = 1.f;
    std::lock_guard<std::mutex> lk(mu_);

    const size_t bytes = static_cast<size_t>(w) * h * 4;
    uint8_t* cur = buf(0, bytes);
    uint8_t* alt = buf(1, bytes);
    pool_.parallelFor(h, 32, [&](int y0, int y1) {
        for (int y = y0; y < y1; y++)
            std::memcpy(cur + static_cast<size_t>(y) * w * 4, src + static_cast<size_t>(y) * srcStride,
                        static_cast<size_t>(w) * 4);
    });

    int i = 0;
    while (i < n) {
        const int t = ops[i];
        const float* p = params + static_cast<size_t>(i) * kStride;
        if (t == FX_ADJUST || t == FX_SEPIA || t == FX_INVERT || t == FX_VIGNETTE) {
            // junta os efeitos de cor seguidos numa matriz só (+ vinheta no fim) e faz UMA passada
            M34 m = identity();
            bool vig = false;
            float vs = 0.f, vsoft = 0.f;
            while (i < n) {
                const int tt = ops[i];
                const float* q = params + static_cast<size_t>(i) * kStride;
                if (tt == FX_ADJUST) {
                    m = mul(adjustMat(clampf(q[0], -1.f, 1.f), clampf(q[1], -1.f, 1.f), clampf(q[2], -1.f, 1.f)), m);
                } else if (tt == FX_SEPIA) {
                    m = mul(sepiaMat(clampf(q[0], 0.f, 1.f)), m);
                } else if (tt == FX_INVERT) {
                    m = mul(invertMat(clampf(q[0], 0.f, 1.f)), m);
                } else if (tt == FX_VIGNETTE) {
                    vs = clampf(q[0], 0.f, 1.f);
                    vsoft = q[1];
                    vig = vs > 0.f;
                    i++;
                    break;  // depois da vinheta começa outro grupo
                } else {
                    break;
                }
                i++;
            }
            if (vig || !isIdentity(m)) {
                Mat mm;
                std::memcpy(mm.a, m.a, sizeof(mm.a));
                colorPass(cur, w, h, mm, vig, vs, vsoft);
            }
            continue;
        }
        switch (t) {
            case FX_BLUR: {
                const float sigma = p[0] * 0.5f * scale;
                if (sigma >= 0.35f) {
                    blur<4>(cur, alt, w, h, sigma);
                    std::swap(cur, alt);
                }
                break;
            }
            case FX_PIXELATE: {
                const int block = static_cast<int>(std::lround(p[0] * scale));
                if (block >= 2) {
                    pixelate(cur, alt, w, h, std::min(block, std::max(w, h)));
                    std::swap(cur, alt);
                }
                break;
            }
            case FX_GLOW:
                glow(cur, alt, w, h, p, scale);
                break;
            case FX_SHADOW:
                shadow(cur, alt, w, h, p, scale);
                break;
            case FX_RGBSPLIT:
                rgbSplit(cur, alt, w, h, p, scale);
                break;
            default:
                break;  // tipo desconhecido: ignora
        }
        i++;
    }

    pool_.parallelFor(h, 32, [&](int y0, int y1) {
        for (int y = y0; y < y1; y++)
            std::memcpy(dst + static_cast<size_t>(y) * dstStride, cur + static_cast<size_t>(y) * w * 4,
                        static_cast<size_t>(w) * 4);
    });
    return 0;
}

}  // namespace mmfx
