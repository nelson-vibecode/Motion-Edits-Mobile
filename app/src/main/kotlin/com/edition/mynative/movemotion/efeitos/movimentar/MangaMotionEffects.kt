package com.edition.mynative.movemotion

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

/** Número pseudo-aleatório estável em -1..1 para o passo [n] e o canal [ch]. */
internal fun mangaRand(n: Float, ch: Float): Float {
    val h = sin((n * 12.9898f + ch * 78.233f + 4.1f).toDouble()) * 43758.5453
    return ((h - floor(h)) * 2.0 - 1.0).toFloat()
}

/**
 * Zoom de impacto (punch): a camada "bate" no tamanho: cresce de repente e volta rápido, como o quadro de um golpe.
 * Batidas por segundo, força, rapidez da queda e, se quiser, uma mola que passa um pouco do ponto e volta.
 */
object PunchZoomEffect : EffectDef {
    override val id = "punch_zoom"
    override val timeVarying get() = true

    const val POWER = 0
    const val RATE = 1
    const val DECAY = 2
    const val SPRING = 3
    const val PHASE = 4

    override val params = listOf(
        ParamSpec("Força", 0f, 200f, 25f, 0.1f, 1, "%"),
        ParamSpec("Batidas por segundo", 0.1f, 10f, 2f, 0.01f, 2, "Hz"),
        ParamSpec("Queda", 1f, 40f, 12f, 0.1f, 1),
        ParamSpec("Mola (vai e volta)", 0f, 1f, 0f, 1f, 0, toggle = true),
        ParamSpec("Fase", -100f, 100f, 0f, 0.01f, 2)
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    override fun scale(v: FloatArray, t: Float, out: FloatArray) {
        val rate = max(v[RATE], 0.01f)
        val cyc = t * rate + v[PHASE]
        val tau = (cyc - floor(cyc)) / rate // segundos desde a última batida
        var k = exp((-v[DECAY] * tau).toDouble()).toFloat()
        if (v[SPRING] > 0.5f) k *= cos((tau * v[DECAY] * 1.6f).toDouble()).toFloat()
        val s = 1f + v[POWER] / 100f * k
        out[0] = s
        out[1] = s
    }
}

/**
 * Tremida de câmera: sacode o objeto como uma câmera na mão, em quadros (o tremor troca a N fps, não é liso).
 * Força em pixels, giro e zoom junto; "Batidas" faz o tremor vir em rajadas que se acalmam.
 */
object CameraShakeEffect : EffectDef {
    override val id = "camera_shake"
    override val timeVarying get() = true

    const val POWER = 0
    const val ROT = 1
    const val ZOOM = 2
    const val FPS = 3
    const val BURST = 4
    const val SMOOTH = 5

    override val params = listOf(
        ParamSpec("Força", 0f, 400f, 30f, 0.5f, 1, "px"),
        ParamSpec("Giro", 0f, 30f, 2f, 0.1f, 1, "°"),
        ParamSpec("Zoom junto", 0f, 40f, 3f, 0.1f, 1, "%"),
        ParamSpec("Quadros por segundo", 1f, 60f, 12f, 1f, 0),
        ParamSpec("Rajadas (0 = contínuo)", 0f, 10f, 0f, 0.01f, 2, "Hz"),
        ParamSpec("Suavidade", 0f, 100f, 0f, 0.1f, 1, "%")
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()

    private fun env(v: FloatArray, t: Float): Float {
        val hz = v[BURST]
        if (hz <= 0.001f) return 1f
        val cyc = t * hz
        val tau = (cyc - floor(cyc)) / hz
        return exp((-9f * tau).toDouble()).toFloat()
    }

    /** Ruído em quadros; com Suavidade, mistura o quadro atual com o seguinte. */
    private fun noise(v: FloatArray, t: Float, ch: Float): Float {
        val f = t * v[FPS]
        val n = floor(f)
        val a = mangaRand(n, ch)
        val s = v[SMOOTH] / 100f
        if (s <= 0.001f) return a
        val b = mangaRand(n + 1f, ch)
        val u = (f - n)
        val k = u * u * (3f - 2f * u)
        return a + (b - a) * k * s
    }

    override fun displacement(v: FloatArray, t: Float, out: FloatArray) {
        val w = max(EffectRegistry.compWidth, 1f)
        val m = v[POWER] / w * 1000f * env(v, t)
        out[0] = noise(v, t, 1f) * m
        out[1] = noise(v, t, 2f) * m
    }

    override fun rotation(v: FloatArray, t: Float): Float = noise(v, t, 3f) * v[ROT] * env(v, t)

    override fun scale(v: FloatArray, t: Float, out: FloatArray) {
        val s = 1f + (noise(v, t, 4f) * 0.5f + 0.5f) * v[ZOOM] / 100f * env(v, t)
        out[0] = s
        out[1] = s
    }
}

/**
 * Movimento em quadros: o objeto (posição, giro, tamanho e keyframes) só muda N vezes por segundo, como animação feita
 * à mão (on twos / on threes). Os outros efeitos continuam lisos. Quem faz o trabalho é [EffectRegistry.steppedTime].
 */
object FrameStepEffect : EffectDef {
    override val id = "frame_step"

    const val FPS = 0

    override val params = listOf(
        ParamSpec("Quadros por segundo", 1f, 60f, 12f, 1f, 0)
    )

    override fun preset(presetId: String): FloatArray = params.map { it.def }.toFloatArray()
}
