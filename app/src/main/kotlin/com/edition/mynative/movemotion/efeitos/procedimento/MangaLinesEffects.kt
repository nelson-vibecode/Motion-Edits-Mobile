package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.floor

/** Semente que troca N vezes por segundo (0 = parada, sempre a mesma). */
internal fun stepSeed(t: Float, fps: Float): Float =
    if (fps >= 1f) (floor((t * fps).toDouble()).toFloat() % 997f) + 1f else 1f

/**
 * Linhas de velocidade: riscos retos que passam correndo, finos numa ponta e grossos na outra, como nos quadros de corrida
 * e de golpe do mangá. Ficam atrás do objeto (ou por cima). A cada quadro as linhas trocam de lugar. Tipo 22 do shader.
 */
object SpeedLinesEffect : EffectDef {
    override val id = "speed_lines"
    override val timeVarying get() = true

    const val COUNT = 0
    const val ANGLE = 1
    const val LEN = 2
    const val THICK = 3
    const val COVER = 4
    const val FPS = 5
    const val POWER = 6
    const val OVER = 7
    const val HUE = 8
    const val SAT = 9
    const val VAL = 10

    override val params = listOf(
        ParamSpec("Quantidade", 4f, 120f, 36f, 1f, 0),
        ParamSpec("Direção", 0f, 360f, 0f, 0.1f, 1, "°"),
        ParamSpec("Comprimento", 10f, 200f, 70f, 0.1f, 1, "%"),
        ParamSpec("Espessura", 5f, 100f, 45f, 0.1f, 1, "%"),
        ParamSpec("Cobertura", 10f, 100f, 60f, 0.1f, 1, "%"),
        ParamSpec("Troca de quadro (0 = parada)", 0f, 24f, 12f, 1f, 0, "fps"),
        ParamSpec("Intensidade", 0f, 100f, 100f, 0.1f, 1, "%"),
        ParamSpec("Por cima do objeto", 0f, 1f, 0f, 1f, 0, toggle = true),
        ParamSpec("Cor (matiz)", 0f, 360f, 0f, 0.1f, 1, "°"),
        ParamSpec("Cor (saturação)", 0f, 100f, 0f, 0.1f, 1, "%"),
        ParamSpec("Cor (brilho)", 0f, 100f, 100f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        if (v[POWER] <= 0f) return false
        out[0] = 22f
        out[1] = v[COUNT]
        out[2] = Math.toRadians(v[ANGLE].toDouble()).toFloat()
        out[3] = v[LEN] / 100f
        out[4] = v[THICK] / 100f
        out[5] = v[POWER] / 100f
        out[6] = stepSeed(t, v[FPS])
        out[7] = if (v[OVER] >= 0.5f) 1f else 0f
        putInk(out, v[HUE], v[SAT], v[VAL])
        out[11] = v[COVER] / 100f
        return true
    }
}

/**
 * Linhas de foco: raios que saem em volta de um ponto (o personagem), deixando o centro livre. Ficam mais grossos
 * para fora. Mostram surpresa, concentração e golpes. Tipo 23 do shader.
 */
object FocusLinesEffect : EffectDef {
    override val id = "focus_lines"
    override val timeVarying get() = true

    const val COUNT = 0
    const val INNER = 1
    const val THICK = 2
    const val CX = 3
    const val CY = 4
    const val FPS = 5
    const val POWER = 6
    const val OVER = 7
    const val HUE = 8
    const val SAT = 9
    const val VAL = 10

    override val params = listOf(
        ParamSpec("Quantidade", 10f, 200f, 70f, 1f, 0),
        ParamSpec("Centro livre", 0f, 100f, 30f, 0.1f, 1, "%"),
        ParamSpec("Espessura", 5f, 100f, 40f, 0.1f, 1, "%"),
        ParamSpec("Centro X", -100f, 200f, 50f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Centro Y", -100f, 200f, 50f, 0.1f, 1, "%"),
        ParamSpec("Troca de quadro (0 = parada)", 0f, 24f, 12f, 1f, 0, "fps"),
        ParamSpec("Intensidade", 0f, 100f, 100f, 0.1f, 1, "%"),
        ParamSpec("Por cima do objeto", 0f, 1f, 0f, 1f, 0, toggle = true),
        ParamSpec("Cor (matiz)", 0f, 360f, 0f, 0.1f, 1, "°"),
        ParamSpec("Cor (saturação)", 0f, 100f, 0f, 0.1f, 1, "%"),
        ParamSpec("Cor (brilho)", 0f, 100f, 100f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        if (v[POWER] <= 0f) return false
        out[0] = 23f
        out[1] = v[COUNT]
        out[2] = v[INNER] / 100f
        out[3] = v[THICK] / 100f
        out[4] = v[POWER] / 100f
        out[5] = stepSeed(t, v[FPS])
        out[6] = if (v[OVER] >= 0.5f) 1f else 0f
        out[7] = v[CX] / 100f
        putInk(out, v[HUE], v[SAT], v[VAL])
        out[11] = v[CY] / 100f
        return true
    }
}

/**
 * Brilho Kira: estrelinhas de 4 pontas que acendem e apagam em lugares que mudam a cada piscada, como nos brilhos de
 * cabelo, olhos e cenas bonitas do mangá. Pode ficar só sobre o desenho. Tipo 24 do shader.
 */
object KiraSparkleEffect : EffectDef {
    override val id = "kira_sparkle"
    override val timeVarying get() = true

    const val COUNT = 0
    const val SIZE = 1
    const val SPEED = 2
    const val POWER = 3
    const val ONLY = 4
    const val SEED = 5
    const val HUE = 6
    const val SAT = 7

    override val params = listOf(
        ParamSpec("Quantidade", 1f, 12f, 6f, 1f, 0),
        ParamSpec("Tamanho", 1f, 30f, 8f, 0.1f, 1, "%"),
        ParamSpec("Velocidade", 0.05f, 5f, 1f, 0.01f, 2, "Hz"),
        ParamSpec("Intensidade", 0f, 200f, 100f, 0.1f, 1, "%"),
        ParamSpec("Só sobre o objeto", 0f, 1f, 1f, 1f, 0, toggle = true),
        ParamSpec("Semente", 0f, 999f, 3f, 1f, 0),
        ParamSpec("Cor (matiz)", 0f, 360f, 50f, 0.1f, 1, "°"),
        ParamSpec("Cor (saturação)", 0f, 100f, 30f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        if (v[POWER] <= 0f) return false
        out[0] = 24f
        out[1] = v[COUNT]
        out[2] = v[SIZE] / 100f
        out[3] = t * v[SPEED]
        out[4] = v[POWER] / 100f
        out[5] = v[SEED]
        out[6] = if (v[ONLY] >= 0.5f) 1f else 0f
        putInk(out, v[HUE], v[SAT], 100f)
        return true
    }
}

/**
 * Marcas de emoção: gotas de suor frio (caem e somem) ou a veia de raiva "💢" (pulsa). Posição, tamanho, quantidade
 * e cor ajustáveis (a cor automática usa azul para o suor e vermelho para a veia). Tipo 25 do shader.
 */
object EmotionMarksEffect : EffectDef {
    override val id = "emotion_marks"
    override val timeVarying get() = true

    const val KIND = 0
    const val X = 1
    const val Y = 2
    const val SIZE = 3
    const val COUNT = 4
    const val PULSE = 5
    const val POWER = 6
    const val AUTO = 7
    const val HUE = 8
    const val SAT = 9

    override val params = listOf(
        ParamSpec("Marca", 0f, 1f, 0f, 1f, 0, options = listOf("Gotas de suor", "Veia de raiva")),
        ParamSpec("Posição X", -50f, 150f, 72f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Posição Y", -50f, 150f, 22f, 0.1f, 1, "%"),
        ParamSpec("Tamanho", 1f, 40f, 7f, 0.1f, 1, "%"),
        ParamSpec("Quantidade de gotas", 1f, 5f, 3f, 1f, 0, showIf = KIND to 0),
        ParamSpec("Velocidade", 0f, 6f, 1.2f, 0.01f, 2, "Hz"),
        ParamSpec("Intensidade", 0f, 100f, 100f, 0.1f, 1, "%"),
        ParamSpec("Cor automática", 0f, 1f, 1f, 1f, 0, toggle = true),
        ParamSpec("Cor (matiz)", 0f, 360f, 200f, 0.1f, 1, "°", showIf = AUTO to 0),
        ParamSpec("Cor (saturação)", 0f, 100f, 30f, 0.1f, 1, "%", showIf = AUTO to 0)
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        if (v[POWER] <= 0f) return false
        val vein = v[KIND] >= 0.5f
        out[0] = 25f
        out[1] = if (vein) 1f else 0f
        out[2] = v[SIZE] / 100f
        out[3] = v[COUNT]
        out[4] = v[X] / 100f
        out[5] = v[Y] / 100f
        val c = t * v[PULSE]
        out[6] = c - floor(c)
        out[7] = v[POWER] / 100f
        if (v[AUTO] >= 0.5f) {
            if (vein) putInk(out, 355f, 85f, 90f) else putInk(out, 200f, 25f, 100f)
        } else {
            putInk(out, v[HUE], v[SAT], 100f)
        }
        return true
    }
}

/**
 * Fundo de ação: preenche o fundo atrás do objeto com um desenho de mangá: explosão de cunhas, espiral, listras ou pontos
 * que crescem. Gira sozinho e pode trocar em quadros. Tipo 26 do shader (só aparece onde o objeto é transparente).
 */
object ActionBackgroundEffect : EffectDef {
    override val id = "action_background"
    override val timeVarying get() = true

    const val KIND = 0
    const val COUNT = 1
    const val SPIN = 2
    const val FPS = 3
    const val CX = 4
    const val CY = 5
    const val SCALE = 6
    const val POWER = 7
    const val HUE = 8
    const val SAT = 9
    const val VAL = 10
    const val BG = 11

    override val params = listOf(
        ParamSpec("Desenho", 0f, 3f, 0f, 1f, 0, options = listOf("Explosão", "Espiral", "Listras", "Pontos")),
        ParamSpec("Quantidade", 4f, 120f, 28f, 1f, 0),
        ParamSpec("Giro", -2f, 2f, 0.1f, 0.01f, 2, "voltas/s"),
        ParamSpec("Troca de quadro (0 = lisa)", 0f, 24f, 12f, 1f, 0, "fps"),
        ParamSpec("Centro X", -100f, 200f, 50f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Centro Y", -100f, 200f, 50f, 0.1f, 1, "%"),
        ParamSpec("Escala", 10f, 300f, 100f, 0.1f, 1, "%"),
        ParamSpec("Intensidade", 0f, 100f, 100f, 0.1f, 1, "%"),
        ParamSpec("Cor (matiz)", 0f, 360f, 0f, 0.1f, 1, "°"),
        ParamSpec("Cor (saturação)", 0f, 100f, 0f, 0.1f, 1, "%"),
        ParamSpec("Cor (brilho)", 0f, 100f, 100f, 0.1f, 1, "%"),
        ParamSpec("Outra cor (0 = preto, 100 = branco)", 0f, 100f, 0f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        if (v[POWER] <= 0f) return false
        val tt = if (v[FPS] >= 1f) floor((t * v[FPS]).toDouble()).toFloat() / v[FPS] else t
        out[0] = 26f
        out[1] = v[KIND].coerceIn(0f, 3f)
        out[2] = v[COUNT]
        out[3] = (tt * v[SPIN] * 2.0 * PI).toFloat()
        out[4] = v[POWER] / 100f
        out[5] = v[CX] / 100f
        out[6] = v[CY] / 100f
        out[7] = v[SCALE] / 100f
        putInk(out, v[HUE], v[SAT], v[VAL])
        out[11] = v[BG] / 100f
        return true
    }
}

/**
 * Poeira e fragmentos: partículas que voam numa direção (poeira suave ou cacos) e somem, para golpes, passos e
 * explosões. Ficam por cima do objeto. Tipo 27 do shader.
 */
object DustFragmentsEffect : EffectDef {
    override val id = "dust_fragments"
    override val timeVarying get() = true

    const val COUNT = 0
    const val KIND = 1
    const val ANGLE = 2
    const val REACH = 3
    const val SIZE = 4
    const val SPEED = 5
    const val SPREAD = 6
    const val POWER = 7
    const val HUE = 8
    const val SAT = 9
    const val VAL = 10

    override val params = listOf(
        ParamSpec("Quantidade", 1f, 24f, 14f, 1f, 0),
        ParamSpec("Tipo", 0f, 1f, 0f, 1f, 0, options = listOf("Poeira", "Fragmentos")),
        ParamSpec("Direção", 0f, 360f, 300f, 0.1f, 1, "°"),
        ParamSpec("Alcance", 10f, 300f, 100f, 0.1f, 1, "%"),
        ParamSpec("Tamanho", 0.3f, 10f, 2.2f, 0.05f, 2, "%"),
        ParamSpec("Velocidade", 0.05f, 4f, 0.6f, 0.01f, 2, "Hz"),
        ParamSpec("Abertura", 0f, 200f, 60f, 0.1f, 1, "%"),
        ParamSpec("Intensidade", 0f, 100f, 90f, 0.1f, 1, "%"),
        ParamSpec("Cor (matiz)", 0f, 360f, 35f, 0.1f, 1, "°"),
        ParamSpec("Cor (saturação)", 0f, 100f, 12f, 0.1f, 1, "%"),
        ParamSpec("Cor (brilho)", 0f, 100f, 90f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        if (v[POWER] <= 0f) return false
        out[0] = 27f
        out[1] = v[COUNT]
        out[2] = Math.toRadians(v[ANGLE].toDouble()).toFloat()
        out[3] = v[REACH] / 100f
        out[4] = v[SIZE] / 100f
        out[5] = v[POWER] / 100f
        out[6] = t * v[SPEED]
        out[7] = if (v[KIND] >= 0.5f) 1f else 0f
        putInk(out, v[HUE], v[SAT], v[VAL])
        out[11] = v[SPREAD] / 100f
        return true
    }
}
