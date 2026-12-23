package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

/** Cor (matiz 0..360, saturação 0..100) para o slot do shader: escreve em out[8..10]. */
private fun putColor(out: FloatArray, hue: Float, sat: Float) {
    val rgb = android.graphics.Color.HSVToColor(floatArrayOf(((hue % 360f) + 360f) % 360f, (sat / 100f).coerceIn(0f, 1f), 1f))
    out[8] = ((rgb shr 16) and 255) / 255f
    out[9] = ((rgb shr 8) and 255) / 255f
    out[10] = (rgb and 255) / 255f
}

/**
 * Contorno neon (categoria Desenho e Borda): a borda de dentro do objeto brilha como um letreiro de neon e pulsa.
 * Desenhado na GPU (tipo 12 do shader "fxNeon"); a luz fica só por dentro do desenho.
 */
object NeonOutlineEffect : EffectDef {
    override val id = "border_neon"
    override val timeVarying get() = true

    const val THICK = 0
    const val POWER = 1
    const val PULSE = 2
    const val DEPTH = 3
    const val SOFT = 4
    const val HUE = 5
    const val SAT = 6

    override val params = listOf(
        ParamSpec("Espessura", 0f, 50f, 7f, 0.1f, 1, "%"),
        ParamSpec("Intensidade", 0f, 300f, 150f, 0.1f, 1, "%"),
        ParamSpec("Pulsar", 0f, 10f, 1.2f, 0.01f, 2, "Hz"),
        ParamSpec("Força do pulso", 0f, 100f, 45f, 0.1f, 1, "%"),
        ParamSpec("Suavidade", 0f, 100f, 50f, 0.1f, 1, "%"),
        ParamSpec("Cor (matiz)", 0f, 360f, 190f, 0.1f, 1, "°"),
        ParamSpec("Saturação da cor", 0f, 100f, 80f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        val th = v[THICK] / 100f
        if (th <= 0.0001f || v[POWER] <= 0f) return false
        val depth = v[DEPTH] / 100f
        // 1 = brilho cheio; cai até 1 - força do pulso, em seno
        val pulse = 1f - depth * (0.5f - 0.5f * sin(2.0 * PI * v[PULSE] * t).toFloat())
        out[0] = 12f
        out[1] = th
        out[2] = pulse
        out[3] = v[SOFT] / 100f
        out[4] = v[POWER] / 100f
        putColor(out, v[HUE], v[SAT])
        return true
    }
}

/**
 * Luz percorrendo a borda: um trecho brilhante, com rastro, dá voltas no contorno do objeto. A Velocidade negativa
 * gira ao contrário. Desenhado na GPU (tipo 13 do shader "fxRunner").
 */
object BorderRunnerEffect : EffectDef {
    override val id = "border_runner"
    override val timeVarying get() = true

    const val THICK = 0
    const val POWER = 1
    const val SPEED = 2
    const val LEN = 3
    const val TRAIL = 4
    const val BASE = 5
    const val HUE = 6
    const val SAT = 7

    override val params = listOf(
        ParamSpec("Espessura", 0f, 50f, 6f, 0.1f, 1, "%"),
        ParamSpec("Intensidade", 0f, 300f, 200f, 0.1f, 1, "%"),
        ParamSpec("Velocidade", -5f, 5f, 0.5f, 0.01f, 2, "voltas/s"),
        ParamSpec("Comprimento", 2f, 100f, 25f, 0.1f, 1, "%"),
        ParamSpec("Rastro suave", 0f, 100f, 70f, 0.1f, 1, "%"),
        ParamSpec("Luz da borda toda", 0f, 100f, 8f, 0.1f, 1, "%"),
        ParamSpec("Cor (matiz)", 0f, 360f, 50f, 0.1f, 1, "°"),
        ParamSpec("Saturação da cor", 0f, 100f, 40f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        val th = v[THICK] / 100f
        if (th <= 0.0001f || v[POWER] <= 0f) return false
        val pos = v[SPEED] * t
        out[0] = 13f
        out[1] = th
        out[2] = pos - floor(pos) // posição da cabeça na volta (0..1)
        out[3] = v[LEN] / 100f
        out[4] = v[POWER] / 100f
        out[5] = v[TRAIL] / 100f
        out[6] = v[BASE] / 100f
        out[7] = if (v[SPEED] >= 0f) 1f else -1f
        putColor(out, v[HUE], v[SAT])
        return true
    }
}

/**
 * Borda elétrica: raios finos correm pela borda e mudam de forma a cada quadro (como uma descarga). Quadros por
 * segundo, escala e dureza dos raios são ajustáveis. Desenhado na GPU (tipo 14 do shader "fxElectric").
 */
object ElectricEdgeEffect : EffectDef {
    override val id = "border_electric"
    override val timeVarying get() = true

    const val THICK = 0
    const val POWER = 1
    const val SCALE = 2
    const val FPS = 3
    const val HARD = 4
    const val HUE = 5
    const val SAT = 6

    override val params = listOf(
        ParamSpec("Espessura", 0f, 50f, 9f, 0.1f, 1, "%"),
        ParamSpec("Intensidade", 0f, 300f, 130f, 0.1f, 1, "%"),
        ParamSpec("Escala dos raios", 2f, 60f, 18f, 0.1f, 1),
        ParamSpec("Troca de quadro", 1f, 30f, 12f, 1f, 0, "fps"),
        ParamSpec("Dureza", 0f, 100f, 60f, 0.1f, 1, "%"),
        ParamSpec("Cor (matiz)", 0f, 360f, 215f, 0.1f, 1, "°"),
        ParamSpec("Saturação da cor", 0f, 100f, 55f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        val th = v[THICK] / 100f
        if (th <= 0.0001f || v[POWER] <= 0f) return false
        val seed = floor((t * v[FPS]).toDouble()).toFloat()
        // cada quadro pisca um pouco diferente
        val h = (sin(seed.toDouble() * 12.9898) * 43758.5453)
        val flick = 0.75f + 0.25f * (h - floor(h)).toFloat()
        out[0] = 14f
        out[1] = th
        out[2] = (seed % 997f) // a semente cabe no float do shader
        out[3] = flick
        out[4] = v[SCALE]
        out[5] = v[HARD] / 100f
        out[6] = v[POWER] / 100f
        putColor(out, v[HUE], v[SAT])
        return true
    }
}

/**
 * Borda arco-íris (holográfica): as cores do arco-íris correm em volta do contorno. Repetições = quantos arcos cabem
 * numa volta. Desenhado na GPU (tipo 15 do shader "fxHolo").
 */
object HoloEdgeEffect : EffectDef {
    override val id = "border_holo"
    override val timeVarying get() = true

    const val THICK = 0
    const val POWER = 1
    const val SPEED = 2
    const val REPS = 3
    const val SAT = 4
    const val SOFT = 5

    override val params = listOf(
        ParamSpec("Espessura", 0f, 50f, 6f, 0.1f, 1, "%"),
        ParamSpec("Intensidade", 0f, 300f, 150f, 0.1f, 1, "%"),
        ParamSpec("Velocidade", -3f, 3f, 0.4f, 0.01f, 2, "voltas/s"),
        ParamSpec("Repetições do arco-íris", 0.5f, 6f, 1.5f, 0.1f, 1),
        ParamSpec("Saturação", 0f, 100f, 85f, 0.1f, 1, "%"),
        ParamSpec("Suavidade", 0f, 100f, 50f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        val th = v[THICK] / 100f
        if (th <= 0.0001f || v[POWER] <= 0f) return false
        val ph = v[SPEED] * t
        out[0] = 15f
        out[1] = th
        out[2] = ph - floor(ph)
        out[3] = v[SOFT] / 100f
        out[4] = v[POWER] / 100f
        out[5] = v[REPS]
        out[6] = v[SAT] / 100f
        return true
    }
}

/**
 * Contorno de tinta: uma linha de caneta segue a silhueta e os detalhes do desenho, mais grossa de um lado (o da sombra)
 * e fina do outro, como um traço de mangá. Pode tremer a cada quadro. Desenhado na GPU (tipo 21 do shader "fxInkLine").
 */
object InkLineEffect : EffectDef {
    override val id = "ink_line"
    override val timeVarying get() = true

    const val THICK = 0
    const val SENS = 1
    const val VARY = 2
    const val LIGHT = 3
    const val INNER = 4
    const val FPS = 5
    const val ONLY = 6
    const val HUE = 7
    const val SAT = 8
    const val VAL = 9

    override val params = listOf(
        ParamSpec("Espessura", 0.1f, 4f, 0.8f, 0.01f, 2, "%"),
        ParamSpec("Sensibilidade", 10f, 400f, 150f, 1f, 0, "%"),
        ParamSpec("Grosso e fino", 0f, 100f, 50f, 0.1f, 1, "%"),
        ParamSpec("Ângulo da luz", 0f, 360f, 45f, 0.1f, 1, "°"),
        ParamSpec("Linhas internas", 0f, 100f, 30f, 0.1f, 1, "%"),
        ParamSpec("Tremida (0 = parada)", 0f, 24f, 8f, 1f, 0, "fps"),
        ParamSpec("Só as linhas", 0f, 1f, 0f, 1f, 0, toggle = true),
        ParamSpec("Tinta (matiz)", 0f, 360f, 0f, 0.1f, 1, "°"),
        ParamSpec("Tinta (saturação)", 0f, 100f, 0f, 0.1f, 1, "%"),
        ParamSpec("Tinta (brilho)", 0f, 100f, 6f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 21f
        out[1] = v[THICK] / 100f
        out[2] = v[SENS] / 100f
        out[3] = v[VARY] / 100f
        out[4] = Math.toRadians(v[LIGHT].toDouble()).toFloat()
        out[5] = v[INNER] / 100f
        out[6] = if (v[FPS] >= 1f) (Math.floor((t * v[FPS]).toDouble()).toFloat() % 997f) + 1f else 0f
        out[7] = if (v[ONLY] >= 0.5f) 1f else 0f
        putInk(out, v[HUE], v[SAT], v[VAL])
        return true
    }
}
