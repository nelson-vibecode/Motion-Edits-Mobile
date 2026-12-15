package com.edition.mynative.movemotion

/**
 * Black Flash (Kokusen): raios pretos irregulares com brilho vermelho saindo de um ponto, mais um clarão rápido
 * no centro, no estilo do anime de Jujutsu Kaisen. Desenhado por cima da camada, na GPU (ver GlDrawer).
 * Para "bater" num instante só, ponha keyframes na Intensidade (0 → 100 → 0).
 */
object BlackFlashEffect : EffectDef {
    override val id = "black_flash"
    override val timeVarying get() = true

    const val INTENSITY = 0
    const val BOLTS = 1
    const val THICK = 2
    const val CX = 3
    const val CY = 4
    const val LENGTH = 5
    const val JITTER = 6
    const val GLOW = 7
    const val FLASH = 8
    const val SPEED = 9
    const val SEED = 10

    override val params = listOf(
        ParamSpec("Intensidade", 0f, 100f, 100f, 0.1f, 1, "%"),
        ParamSpec("Raios", 1f, 12f, 6f, 1f, 0),
        ParamSpec("Espessura", 0f, 100f, 40f, 0.1f, 1, "%"),
        ParamSpec("Centro X", -100f, 200f, 50f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Centro Y", -100f, 200f, 50f, 0.1f, 1, "%"),
        ParamSpec("Comprimento", 10f, 300f, 90f, 0.1f, 1, "%"),
        ParamSpec("Tremida", 0f, 100f, 60f, 0.1f, 1, "%"),
        ParamSpec("Brilho vermelho", 0f, 100f, 50f, 0.1f, 1, "%"),
        ParamSpec("Clarão", 0f, 100f, 60f, 0.1f, 1, "%"),
        ParamSpec("Velocidade", 0f, 300f, 100f, 1f, 0, "%"),
        ParamSpec("Semente", 0f, 999f, 7f, 1f, 0)
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 1f
        out[1] = t * v[SPEED] / 100f
        out[2] = (v[INTENSITY] / 100f).coerceAtLeast(0f)
        out[3] = v[BOLTS]
        out[4] = v[THICK] / 100f
        out[5] = v[CX] / 100f
        out[6] = v[CY] / 100f
        out[7] = v[SEED]
        out[8] = v[FLASH] / 100f
        out[9] = v[GLOW] / 100f
        out[10] = v[LENGTH] / 100f
        out[11] = v[JITTER] / 100f
        return true
    }
}
