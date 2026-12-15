package com.edition.mynative.movemotion

/**
 * Aura amaldiçoada (energia). Estilo CHAMA: brilho que sai do contorno do objeto e sobe tremulando como chama,
 * com a cor que você escolher. Estilo DOMÍNIO: uma bolha ondulada grande em volta do objeto, com contorno preto de tinta e brilho
 * por dentro, como a Expansão de Domínio do Megumi. Estilo SPLASH: labaredas grossas e translúcidas que sobem, com contorno
 * preto rasgado, como os punhos de energia do Mahito (Subida / ondulação controla o tamanho das labaredas). Só aparece em volta de
 * objetos com transparência (forma, imagem recortada, texto) e fica dentro da caixa da camada. Se você desenhar a área
 * (menu ⋮), o desenho vira o formato da aura: ela nasce em volta do desenho, em qualquer objeto, até vídeo inteiro. Roda na GPU.
 */
object CursedAuraEffect : EffectDef {
    override val id = "cursed_aura"
    override val timeVarying get() = true
    override val fxArea get() = true

    const val INTENSITY = 0
    const val RADIUS = 1
    const val HUE = 2
    const val SAT = 3
    const val FLICKER = 4
    const val RISE = 5
    const val CORE = 6
    const val SPEED = 7
    const val SEED = 8
    const val STYLE = 9
    const val INK = 10
    const val AX = 11
    const val AY = 12
    const val AROT = 13
    const val ASCALE = 14

    override val params = listOf(
        ParamSpec("Intensidade", 0f, 100f, 100f, 0.1f, 1, "%"),
        ParamSpec("Raio", 1f, 100f, 35f, 0.1f, 1, "%"),
        ParamSpec("Cor (matiz)", 0f, 360f, 175f, 1f, 0, "°"),
        ParamSpec("Saturação", 0f, 100f, 85f, 0.1f, 1, "%"),
        ParamSpec("Tremeluzir", 0f, 100f, 50f, 0.1f, 1, "%"),
        ParamSpec("Subida / ondulação", 0f, 100f, 60f, 0.1f, 1, "%"),
        ParamSpec("Brilho interno", 0f, 100f, 40f, 0.1f, 1, "%"),
        ParamSpec("Velocidade", 0f, 300f, 100f, 1f, 0, "%"),
        ParamSpec("Semente", 0f, 999f, 5f, 1f, 0),
        ParamSpec("Estilo", 0f, 2f, 1f, 1f, 0, options = listOf("CHAMA", "DOMÍNIO", "SPLASH")),
        ParamSpec("Contorno preto", 0f, 100f, 60f, 0.1f, 1, "%"),
        ParamSpec("Área: mover X", -100f, 100f, 0f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Área: mover Y", -100f, 100f, 0f, 0.1f, 1, "%"),
        ParamSpec("Área: girar", -360f, 360f, 0f, 0.1f, 1, "°"),
        ParamSpec("Área: tamanho", 10f, 300f, 100f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    /** Mover, girar e mudar o tamanho do desenho da área (só vale com área desenhada; dá para animar com keyframes). */
    override fun areaXform(v: FloatArray, out: FloatArray) {
        out[0] = v[AX] / 100f
        out[1] = v[AY] / 100f
        out[2] = Math.toRadians(v[AROT].toDouble()).toFloat()
        out[3] = (v[ASCALE] / 100f).coerceAtLeast(0.05f)
    }

    override fun fx(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = 4f
        out[1] = t * v[SPEED] / 100f
        out[2] = (v[INTENSITY] / 100f).coerceAtLeast(0f)
        out[3] = v[RADIUS] / 100f * 0.1f
        out[4] = v[HUE] / 360f
        out[5] = v[SAT] / 100f
        out[6] = v[FLICKER] / 100f
        out[7] = v[RISE] / 100f
        out[8] = v[SEED]
        out[9] = v[CORE] / 100f
        out[10] = Math.round(v[STYLE]).coerceIn(0, 2).toFloat()
        out[11] = v[INK] / 100f
        return true
    }
}
