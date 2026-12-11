package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Oscilar: move a camada para frente e para trás, sem parar.
 * Direção: Ângulo (vai e volta numa reta), Profundidade (aproxima e afasta, como zoom) ou Órbita (gira em círculo).
 * Freqüência em Hz, Magnitude em pixels, Onda (seno suave ou triângulo constante) e Fase (em ciclos, 1 = uma volta).
 */
object OscillateEffect : EffectDef {
    override val id = "oscillate"
    override val timeVarying get() = true

    const val DIRECTION = 0
    const val ANGLE = 1
    const val FREQUENCY = 2
    const val MAGNITUDE = 3
    const val WAVE = 4
    const val PHASE = 5

    private const val DIR_ANGLE = 0
    private const val DIR_DEPTH = 1
    private const val DIR_ORBIT = 2

    override val params = listOf(
        ParamSpec("Direção", 0f, 2f, 0f, 1f, 0, options = listOf("ÂNGULO", "PROFUNDIDADE", "ÓRBITA")),
        ParamSpec("Ângulo", -3600f, 3600f, 45f, 0.1f, 1, "°", showIf = DIRECTION to DIR_ANGLE),
        ParamSpec("Freqüência", 0f, 60f, 2f, 0.01f, 2, "Hz"),
        ParamSpec("Magnitude", 0f, 2000f, 25f, 1f, 0),
        ParamSpec("Onda", 0f, 1f, 0f, 1f, 0, options = listOf("SENO", "TRIÂNGULO")),
        ParamSpec("Fase", -100f, 100f, 0f, 0.01f, 2)
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    /** Onda de -1 a 1 para [cycles] ciclos. */
    private fun wave(kind: Int, cycles: Float): Float {
        val a = 2.0 * PI * (cycles - floor(cycles))
        val s = sin(a).toFloat()
        // triângulo: arco-seno do seno devolve uma subida e descida em linha reta
        return if (kind == 1) (2.0 / PI * asin(s.toDouble())).toFloat() else s
    }

    private fun cycles(v: FloatArray, t: Float) = v[FREQUENCY] * t + v[PHASE]

    override fun displacement(v: FloatArray, t: Float, out: FloatArray) {
        val dir = v[DIRECTION].roundToInt()
        val w = max(EffectRegistry.compWidth, 1f)
        val mag = v[MAGNITUDE] / w * 1000f
        val kind = v[WAVE].roundToInt()
        when (dir) {
            DIR_ANGLE -> {
                val a = Math.toRadians(v[ANGLE].toDouble())
                val s = wave(kind, cycles(v, t)) * mag
                // ângulo no sentido anti-horário, como na matemática (0° = direita, 90° = para cima)
                out[0] = (cos(a) * s).toFloat()
                out[1] = (-sin(a) * s).toFloat()
            }
            DIR_ORBIT -> {
                val c = cycles(v, t)
                out[0] = wave(kind, c + 0.25f) * mag
                out[1] = wave(kind, c) * mag
            }
            else -> { out[0] = 0f; out[1] = 0f }
        }
    }

    override fun scale(v: FloatArray, t: Float, out: FloatArray) {
        if (v[DIRECTION].roundToInt() != DIR_DEPTH) { out[0] = 1f; out[1] = 1f; return }
        // profundidade: aproximar = maior, afastar = menor (Magnitude 100 = 50% para mais e para menos)
        val s = max(1f + wave(v[WAVE].roundToInt(), cycles(v, t)) * v[MAGNITUDE] / 200f, 0.01f)
        out[0] = s
        out[1] = s
    }
}
