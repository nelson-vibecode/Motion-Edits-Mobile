package com.edition.mynative.movemotion.engine

/**
 * Escolhe sozinho o tamanho dos quadros de vídeo do preview. Mede o intervalo entre quadros na
 * reprodução: se o aparelho não acompanha a tela, desce um degrau (menos pixels para decodificar);
 * se sobra folga por alguns segundos, sobe de novo. Nunca passa do limite escolhido pelo usuário.
 */
class AdaptiveQuality(refreshRateHz: Float) {

    private val refreshMs: Float = 1000f / (if (refreshRateHz > 20f) refreshRateHz else 60f)
    private var load = 1f // média do intervalo medido / intervalo ideal da tela
    private var level = 0
    private var lastChangeMs = 0L

    fun reset(nowMs: Long) {
        load = 1f
        lastChangeMs = nowMs
    }

    /** Chamar a cada quadro da reprodução com o tempo desde o quadro anterior. */
    fun onFrame(deltaMs: Float, nowMs: Long) {
        if (deltaMs <= 0f || deltaMs > 500f) return // pausa ou salto: não conta
        load = load * 0.9f + (deltaMs / refreshMs) * 0.1f
        if (load > 1.35f && level < SIDES.size - 1 && nowMs - lastChangeMs > 700) {
            level++
            lastChangeMs = nowMs
        } else if (load < 1.12f && level > 0 && nowMs - lastChangeMs > 4000) {
            level--
            lastChangeMs = nowMs
        }
    }

    /** Lado maior (px) a usar nos quadros de vídeo, nunca acima de [userMax]. */
    fun side(userMax: Int): Int = minOf(SIDES[level], userMax, DeviceTier.previewSideCap())

    fun level(): Int = level

    /** Escala do desenho do preview (1 = cheio): desce nos degraus mais baixos para a GPU fraca acompanhar. */
    fun renderScale(): Float = SCALES[level.coerceIn(0, SCALES.size - 1)]

    private companion object {
        val SIDES = intArrayOf(1920, 1280, 960, 640, 480)
        val SCALES = floatArrayOf(1f, 1f, 0.85f, 0.7f, 0.55f)
    }
}
