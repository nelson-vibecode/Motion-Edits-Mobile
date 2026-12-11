package com.edition.mynative.movemotion

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Assistência de escala: escala extra da camada, multiplicada pela escala de Mover e Transformar
 * (não mexe nela nem nos keyframes dela). Eixo: X, Y, X,Y (os dois) ou X,-Y (um cresce enquanto o
 * outro encolhe: esticar e amassar). Abafamento: quanto do efeito vale (100% = inteiro, 0% = nada).
 */
object ScaleAssistEffect : EffectDef {
    override val id = "scale_assist"

    const val AXIS = 0
    const val SCALE = 1
    const val DAMPING = 2

    override val params = listOf(
        ParamSpec("Eixo", 0f, 3f, 2f, 1f, 0, options = listOf("X", "Y", "X,Y", "X,-Y")),
        ParamSpec("Escala", 0f, 1000f, 100f, 0.1f, 1, "%"),
        ParamSpec("Abafamento", 0f, 100f, 100f, 1f, 0, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun scale(v: FloatArray, t: Float, out: FloatArray) {
        val full = max(v[SCALE] / 100f, 0.01f)
        val s = 1f + (full - 1f) * (v[DAMPING] / 100f).coerceIn(0f, 1f)
        when (v[AXIS].roundToInt()) {
            0 -> { out[0] = s; out[1] = 1f }
            1 -> { out[0] = 1f; out[1] = s }
            3 -> { out[0] = s; out[1] = 1f / max(s, 0.01f) }
            else -> { out[0] = s; out[1] = s }
        }
    }
}
