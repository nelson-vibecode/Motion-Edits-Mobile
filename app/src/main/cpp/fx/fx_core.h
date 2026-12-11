// Claude FX — núcleo do motor de efeitos do MoveMotion (C++17 puro, sem JNI/Android).
//
// Trabalha em imagens RGBA 8 bits com alfa pré-multiplicado (o formato dos Bitmaps ARGB_8888 do Android).
// Pensado para NÃO travar o editor:
//  - roda numa fila de threads própria, de prioridade baixa (as threads do app e do GL ganham sempre);
//  - cada efeito é dividido em faixas de linhas/colunas processadas em paralelo;
//  - efeitos de cor vizinhos (brilho, contraste, saturação, sépia, inverter, vinheta) viram UMA só passada;
//  - desfoque em O(1) por pixel (3 caixas deslizantes ≈ gaussiana) e, em raios grandes, feito em 1/2 ou 1/4;
//  - buffers de trabalho são reaproveitados entre chamadas (nada de alocar por quadro).
#pragma once

#include <atomic>
#include <condition_variable>
#include <cstddef>
#include <cstdint>
#include <functional>
#include <mutex>
#include <thread>
#include <vector>

namespace mmfx {

// Tipos de efeito (o mesmo número vale no Kotlin: FxEffect). Cada efeito usa kStride floats de parâmetros.
enum FxType : int {
    FX_ADJUST = 1,    // p0 brilho [-1,1], p1 contraste [-1,1], p2 saturação [-1,1]
    FX_SEPIA = 2,     // p0 quantidade [0,1]
    FX_INVERT = 3,    // p0 quantidade [0,1]
    FX_BLUR = 4,      // p0 raio (px)
    FX_PIXELATE = 5,  // p0 tamanho do bloco (px)
    FX_VIGNETTE = 6,  // p0 força [0,1], p1 suavidade [0,1]
    FX_GLOW = 7,      // p0 raio (px), p1 intensidade [0,3], p2 limiar [0,1)
    FX_SHADOW = 8,    // p0 raio (px), p1 dx, p2 dy (px), p3 opacidade [0,1], p4..p6 cor r,g,b [0,1]
    FX_RGBSPLIT = 9   // p0 dx, p1 dy (px)
};
constexpr int kStride = 8;

// Fila de threads para "paralelizar um laço". A thread que chama também trabalha. Uma chamada por vez.
class ThreadPool {
public:
    // totalThreads conta a thread que chama. affinityMask != 0 fixa as threads de trabalho nesses núcleos (bit i = núcleo i).
    explicit ThreadPool(int totalThreads, uint64_t affinityMask = 0);
    ~ThreadPool();
    ThreadPool(const ThreadPool&) = delete;
    ThreadPool& operator=(const ThreadPool&) = delete;

    int size() const { return static_cast<int>(workers_.size()) + 1; }
    // Divide [0,total) em pedaços de [chunk] e chama fn(inicio, fim) em paralelo.
    void parallelFor(int total, int chunk, const std::function<void(int, int)>& fn);

private:
    void workerLoop();
    void runChunks();

    uint64_t affinity_ = 0;
    std::vector<std::thread> workers_;
    std::mutex m_;
    std::condition_variable cv_;
    std::condition_variable done_;
    const std::function<void(int, int)>* fn_ = nullptr;
    int total_ = 0;
    int chunk_ = 1;
    std::atomic<int> next_{0};
    int active_ = 0;
    uint64_t gen_ = 0;
    bool stop_ = false;
};

class Engine {
public:
    explicit Engine(int totalThreads, uint64_t affinityMask = 0);
    int threads() const { return pool_.size(); }

    // src/dst: RGBA8888 pré-multiplicado, w*h, strides em bytes. src e dst NÃO podem se sobrepor.
    // ops[i] é o tipo e params[i*kStride ..] os parâmetros. scale multiplica as medidas em pixels
    // (raio, bloco, deslocamento) — usado quando a imagem foi reduzida para o preview.
    // Retorna 0 se deu certo, 1 se os argumentos são inválidos.
    int apply(const uint8_t* src, int srcStride, uint8_t* dst, int dstStride, int w, int h,
              const int* ops, const float* params, int n, float scale);

    // Libera os buffers de trabalho (chamar quando o editor ficar parado).
    void trim();

private:
    struct Mat {
        float a[12];  // 3 linhas x 4 colunas (a última coluna é o deslocamento)
    };

    uint8_t* buf(int slot, size_t bytes);
    void colorPass(uint8_t* b, int w, int h, const Mat& m, bool vig, float vStrength, float vSoft);
    template <int C>
    void blur(const uint8_t* in, uint8_t* out, int w, int h, float sigma);
    void pixelate(const uint8_t* in, uint8_t* out, int w, int h, int block);
    void glow(uint8_t*& cur, uint8_t*& alt, int w, int h, const float* p, float scale);
    void shadow(uint8_t*& cur, uint8_t*& alt, int w, int h, const float* p, float scale);
    void rgbSplit(uint8_t*& cur, uint8_t*& alt, int w, int h, const float* p, float scale);

    ThreadPool pool_;
    std::mutex mu_;
    std::vector<uint8_t> bufs_[8];
};

}  // namespace mmfx
