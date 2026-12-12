package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * Fundo animado da janela de Efeitos: base roxa escura, manchas de luz neon que flutuam devagar (somando luz
 * umas nas outras) e poeira brilhante que sobe piscando. Só desenha; roda enquanto a view está na tela.
 */
class EffectsBackdropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private class Blob(
        val color: Int,
        val radius: Float,
        val cx: Float, val cy: Float,
        val ampX: Float, val ampY: Float,
        val speedX: Float, val speedY: Float,
        val phase: Float
    ) {
        var shader: RadialGradient? = null
    }

    private class Dust(
        val x: Float, val y: Float, val size: Float,
        val speed: Float, val twinkle: Float, val phase: Float, val tint: Int
    )

    private val density = resources.displayMetrics.density
    private val basePaint = Paint()
    private val blobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        // luz soma luz: onde duas manchas se cruzam fica mais clara, como num palco
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
    }
    private val dustPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val vignettePaint = Paint()

    private val blobs = ArrayList<Blob>()
    private val dust = ArrayList<Dust>()
    private val t0 = SystemClock.uptimeMillis()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val big = max(w, h).toFloat()
        basePaint.shader = LinearGradient(
            0f, 0f, w * 0.4f, h.toFloat(),
            intArrayOf(0xFF0A0614.toInt(), 0xFF1B0B38.toInt(), 0xFF0B0720.toInt()),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        blobs.clear()
        //            cor (neon)          raio     centro      amplitude    velocidade     fase
        blobs += Blob(0xFFB44CFF.toInt(), 0.62f * big, 0.25f, 0.28f, 0.22f, 0.16f, 0.17f, 0.23f, 0.0f)
        blobs += Blob(0xFFFF3FA4.toInt(), 0.52f * big, 0.78f, 0.35f, 0.20f, 0.20f, 0.21f, 0.15f, 1.7f)
        blobs += Blob(0xFF2F7BFF.toInt(), 0.58f * big, 0.30f, 0.78f, 0.24f, 0.14f, 0.14f, 0.19f, 3.1f)
        blobs += Blob(0xFF19E3D0.toInt(), 0.42f * big, 0.82f, 0.80f, 0.18f, 0.18f, 0.24f, 0.12f, 4.6f)
        blobs += Blob(0xFF7A3CFF.toInt(), 0.50f * big, 0.55f, 0.52f, 0.28f, 0.22f, 0.11f, 0.17f, 2.4f)
        for (b in blobs) {
            b.shader = RadialGradient(
                0f, 0f, b.radius,
                intArrayOf(withAlpha(b.color, 150), withAlpha(b.color, 60), withAlpha(b.color, 0)),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
            )
        }
        val rnd = Random(7)
        dust.clear()
        val tints = intArrayOf(0xFFFFFFFF.toInt(), 0xFFE6C8FF.toInt(), 0xFFB9F3FF.toInt(), 0xFFFFC2E8.toInt())
        repeat(46) {
            dust += Dust(
                x = rnd.nextFloat(), y = rnd.nextFloat(),
                size = (0.8f + rnd.nextFloat() * 2.2f) * density,
                speed = 0.012f + rnd.nextFloat() * 0.035f,
                twinkle = 0.8f + rnd.nextFloat() * 1.8f,
                phase = rnd.nextFloat() * 6.28f,
                tint = tints[rnd.nextInt(tints.size)]
            )
        }
        // bordas escuras para o centro brilhar e o título ficar legível
        vignettePaint.shader = RadialGradient(
            w / 2f, h * 0.45f, big * 0.75f,
            intArrayOf(0x00000000, 0x00000000, 0xAA05030C.toInt()),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
    }

    private fun withAlpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a shl 24)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val t = (SystemClock.uptimeMillis() - t0) / 1000f
        canvas.drawRect(0f, 0f, w, h, basePaint)

        for (b in blobs) {
            val sh = b.shader ?: continue
            val x = w * (b.cx + b.ampX * sin(t * b.speedX * 6.2832f + b.phase))
            val y = h * (b.cy + b.ampY * sin(t * b.speedY * 6.2832f + b.phase * 1.3f))
            canvas.save()
            canvas.translate(x, y)
            blobPaint.shader = sh
            canvas.drawCircle(0f, 0f, b.radius, blobPaint)
            canvas.restore()
        }
        blobPaint.shader = null

        for (d in dust) {
            // sobe devagar e reaparece embaixo; balança de leve para os lados
            var yy = d.y - t * d.speed
            yy -= Math.floor(yy.toDouble()).toFloat()
            val xx = d.x + 0.012f * sin(t * 0.6f + d.phase)
            val tw = 0.25f + 0.75f * abs(sin(t * d.twinkle + d.phase))
            dustPaint.color = withAlpha(d.tint, (tw * 210f).toInt())
            canvas.drawCircle(xx * w, yy * h, d.size, dustPaint)
            dustPaint.color = withAlpha(d.tint, (tw * 50f).toInt())
            canvas.drawCircle(xx * w, yy * h, d.size * 3.2f, dustPaint)
        }

        canvas.drawRect(0f, 0f, w, h, vignettePaint)
        postInvalidateOnAnimation() // anima continuamente enquanto estiver na tela
    }
}
