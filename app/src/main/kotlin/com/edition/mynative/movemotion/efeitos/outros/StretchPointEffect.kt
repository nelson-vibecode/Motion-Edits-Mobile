package com.edition.mynative.movemotion

/**
 * Esticar ponto: puxa a imagem a partir de um ponto, como massinha. Perto do ponto a imagem anda o máximo;
 * a força some suavemente até a borda do raio. Para vários pontos, adicione o efeito várias vezes (até 24 por camada).
 * Pode ter uma área desenhada para o puxão não vazar para o resto. Roda na GPU (ver GlDrawer).
 */
object StretchPointEffect : EffectDef {
    override val id = "stretch_point"

    const val X = 0
    const val Y = 1
    const val RADIUS = 2
    const val DX = 3
    const val DY = 4
    const val SOFT = 5

    override val params = listOf(
        ParamSpec("Ponto X", -100f, 200f, 50f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Ponto Y", -100f, 200f, 50f, 0.1f, 1, "%"),
        ParamSpec("Raio", 1f, 300f, 30f, 0.1f, 1, "%"),
        ParamSpec("Esticar X", -300f, 300f, 0f, 0.1f, 1, "%", pairedWithNext = true),
        ParamSpec("Esticar Y", -300f, 300f, -30f, 0.1f, 1, "%"),
        ParamSpec("Suavidade", 0f, 100f, 60f, 1f, 0, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    /** out: x, y (0..1 da camada), raio, suavidade (0..1), dx, dy (fração do lado menor), área (-1 = nenhuma), reserva. */
    override fun point(v: FloatArray, t: Float, out: FloatArray): Boolean {
        out[0] = v[X] / 100f
        out[1] = v[Y] / 100f
        out[2] = kotlin.math.max(v[RADIUS] / 100f, 0.001f)
        out[3] = (v[SOFT] / 100f).coerceIn(0f, 1f)
        out[4] = v[DX] / 100f
        out[5] = v[DY] / 100f
        out[6] = -1f
        out[7] = 0f
        return true
    }
}
