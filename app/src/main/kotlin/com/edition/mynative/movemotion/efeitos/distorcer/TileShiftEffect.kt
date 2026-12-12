package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Mudar a peça: desloca blocos da imagem para lados sorteados, como um glitch de vídeo. Taxa é quantas vezes por segundo os blocos mudam.
 * O deslocamento dos pixels roda na GPU (shader do GlDrawer): sem textura extra, sem passada a mais.
 */
object TileShiftEffect : EffectDef {
    override val id = "tile_shift"
    override val timeVarying get() = true

    const val TW = 0
    const val TH = 1
    const val AMOUNT = 2
    const val DENSITY = 3
    const val DIRECTION = 4
    const val DIRRANDOM = 5
    const val RATE = 6
    const val SEED = 7

    override val params = listOf(
        ParamSpec("Largura do bloco", 1f, 100f, 14f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Altura do bloco", 1f, 100f, 8f, 0.1f, 1, "%"),
        ParamSpec("Deslocamento", 0f, 200f, 12f, 0.1f, 1, "%"),
        ParamSpec("Densidade", 0f, 100f, 55f, 0.1f, 1, "%"),
        ParamSpec("Direção", -3600f, 3600f, 0f, 0.1f, 1, "°"),
        ParamSpec("Aleatoriedade da direção", 0f, 100f, 0f, 0.1f, 1, "%"),
        ParamSpec("Taxa", 0f, 60f, 10f, 0.1f, 1, "/s"),
        ParamSpec("Semente aleatória", 0f, 1000f, 1f, 1f, 0)
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun warp(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 13f
        out[1] = max(v[TW] / 100f, 0.005f)
        out[2] = max(v[TH] / 100f, 0.005f)
        out[3] = v[AMOUNT] / 100f
        out[4] = v[SEED]
        out[5] = (v[DENSITY] / 100f).coerceIn(0f, 1f)
        out[6] = if (v[RATE] > 0f) floor(t * v[RATE]) else 0f
        out[7] = -Math.toRadians(v[DIRECTION].toDouble()).toFloat()
        out[8] = (v[DIRRANDOM] / 100f).coerceIn(0f, 1f)
        return true
    }
}
