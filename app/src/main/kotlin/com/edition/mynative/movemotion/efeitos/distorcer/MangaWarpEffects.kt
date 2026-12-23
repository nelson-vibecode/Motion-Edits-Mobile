package com.edition.mynative.movemotion

import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max

/**
 * Traço tremido (line boil): a imagem inteira ondula de leve e troca a cada quadro, como um desenho feito à mão em
 * que as linhas "fervem". Pouca intensidade e 8 a 12 fps dão o visual de anime.
 */
object LineBoilEffect : EffectDef {
    override val id = "line_boil"
    override val timeVarying get() = true

    const val POWER = 0
    const val SCALE = 1
    const val FPS = 2
    const val CHAOS = 3

    override val params = listOf(
        ParamSpec("Intensidade", 0f, 5f, 0.6f, 0.01f, 2, "%"),
        ParamSpec("Tamanho das ondas", 1f, 100f, 18f, 0.1f, 1),
        ParamSpec("Quadros por segundo", 1f, 30f, 8f, 1f, 0),
        ParamSpec("Troca total a cada quadro", 0f, 1f, 1f, 1f, 0, toggle = true)
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun warp(v: FloatArray, t: Float, out: FloatArray): Boolean {
        val step = floor((t * v[FPS]).toDouble()).toFloat()
        out[0] = 16f
        out[1] = v[POWER] / 100f
        out[2] = max(v[SCALE], 0.5f) / 10f
        // semente: troca por inteiro (quadro novo = padrão novo); desligado, anda devagar por cima do mesmo padrão
        out[3] = if (v[CHAOS] > 0.5f) (step % 997f) else (step % 997f) * 0.07f
        return true
    }
}

/**
 * Onda de choque: um anel nasce no centro e se espalha, empurrando a imagem (como refração) e acendendo uma luz fina
 * no anel. Vem em ondas repetidas, uma a cada 1/Velocidade segundos. Desenhado na GPU (tipo 17 do shader "fxShock").
 */
object ShockwaveEffect : EffectDef {
    override val id = "shockwave"
    override val timeVarying get() = true

    const val POWER = 0
    const val WIDTH = 1
    const val REACH = 2
    const val SPEED = 3
    const val LIGHT = 4
    const val CX = 5
    const val CY = 6
    const val HUE = 7
    const val SAT = 8

    override val params = listOf(
        ParamSpec("Força", 0f, 100f, 60f, 0.1f, 1, "%"),
        ParamSpec("Largura do anel", 0.5f, 40f, 7f, 0.1f, 1, "%"),
        ParamSpec("Alcance", 10f, 250f, 100f, 0.1f, 1, "%"),
        ParamSpec("Ondas por segundo", 0.05f, 5f, 1f, 0.01f, 2, "Hz"),
        ParamSpec("Brilho do anel", 0f, 200f, 60f, 0.1f, 1, "%"),
        ParamSpec("Centro X", -100f, 200f, 50f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Centro Y", -100f, 200f, 50f, 0.1f, 1, "%"),
        ParamSpec("Cor do anel (matiz)", 0f, 360f, 45f, 0.1f, 1, "°"),
        ParamSpec("Saturação da cor", 0f, 100f, 10f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        if (v[POWER] <= 0f && v[LIGHT] <= 0f) return false
        val c = t * v[SPEED]
        out[0] = 17f
        out[1] = v[POWER] / 100f
        out[2] = c - floor(c) // quanto o anel já andou (0..1)
        out[3] = v[WIDTH] / 100f
        out[4] = v[CX] / 100f
        out[5] = v[CY] / 100f
        out[6] = v[LIGHT] / 100f
        out[7] = v[REACH] / 100f
        val rgb = android.graphics.Color.HSVToColor(floatArrayOf(((v[HUE] % 360f) + 360f) % 360f, (v[SAT] / 100f).coerceIn(0f, 1f), 1f))
        out[8] = ((rgb shr 16) and 255) / 255f
        out[9] = ((rgb shr 8) and 255) / 255f
        out[10] = (rgb and 255) / 255f
        return true
    }
}
