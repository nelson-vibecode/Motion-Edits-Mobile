package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Categorias da janela de Efeitos (a ordem é a da grade, da esquerda para a direita). */
enum class EffectCategory(val title: String, val hint: String) {
    COLOR_LIGHT("Cor e luz", "Brilho, contraste, matiz, brilho neon"),
    DRAW_BORDER("Desenho e Borda", "Contornos, traços e sombras"),
    BLUR("Desfoque", "Suavizar, borrar, foco"),
    DISTORT("Distorção/empenamento", "Ondas, dobras e deformações"),
    PROCEDURAL("Procedimento", "Padrões e texturas geradas"),
    THREE_D("3D", "Profundidade e giro em 3D"),
    MOVE_TRANSFORM("Movimentar/transformar", "Deslocar, escalar, espelhar"),
    REPEAT("Repetir", "Cópias, grades e círculos"),
    MATTE("Fosco/máscara/chave", "Recortes, máscaras e chroma key"),
    OPACITY("Opacidade/visibilidade", "Transparência e mistura"),
    TEXT("Texto", "Efeitos para letras"),
    OTHER("Outros", "O que não cabe nas outras")
}

/**
 * Cartão de categoria: miniatura desenhada (original, em estilo neon) com o nome no centro. Encolhe um pouco
 * ao ser pressionado. A miniatura é desenhada uma vez por tamanho, então rolar a lista é leve.
 */
class EffectCategoryCard(context: Context, val category: EffectCategory) : View(context) {

    private val d = resources.displayMetrics.density
    private var art: Bitmap? = null
    private val round = 16f * d
    private val clip = Path()
    private val bounds = RectF()
    private val scrim = Paint()
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * d
        color = 0x33FFFFFF
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textSize = 16f * d
        setShadowLayer(6f * d, 0f, 1.5f * d, 0xCC000000.toInt())
    }

    init {
        isClickable = true
        contentDescription = category.title
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        bounds.set(0f, 0f, w.toFloat(), h.toFloat())
        clip.reset()
        clip.addRoundRect(bounds, round, round, Path.Direction.CW)
        scrim.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(), intArrayOf(0x33000000, 0x66000000, 0x99000000.toInt()),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        art?.recycle()
        art = if (w > 0 && h > 0) {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { drawArt(Canvas(it), w.toFloat(), h.toFloat()) }
        } else null
        // o nome encolhe se não couber (ex.: "Movimentar/transformar")
        label.textSize = 16f * d
        val maxW = w - 20f * d
        while (label.measureText(category.title) > maxW && label.textSize > 10f * d) label.textSize -= 0.5f * d
    }

    override fun onDraw(canvas: Canvas) {
        val save = canvas.save()
        canvas.clipPath(clip)
        art?.let { canvas.drawBitmap(it, 0f, 0f, null) }
        canvas.drawRect(bounds, scrim)
        canvas.restoreToCount(save)
        canvas.drawRoundRect(bounds, round, round, edge)
        val y = height / 2f - (label.ascent() + label.descent()) / 2f
        canvas.drawText(category.title, width / 2f, y, label)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        art?.recycle()
        art = null
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                animate().scaleX(1f).scaleY(1f).setDuration(140).start()
        }
        return super.onTouchEvent(e)
    }

    override fun performClick(): Boolean {
        performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        return super.performClick()
    }

    // ---- Miniaturas (todas desenhadas aqui, sem imagens) ----

    private fun drawArt(c: Canvas, w: Float, h: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        fun bg(vararg colors: Int, angle: Float = 20f) {
            val a = Math.toRadians(angle.toDouble())
            val dx = (cos(a) * w).toFloat()
            val dy = (sin(a) * h).toFloat()
            p.shader = LinearGradient(w / 2 - dx / 2, h / 2 - dy / 2, w / 2 + dx / 2, h / 2 + dy / 2, colors, null, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, p)
            p.shader = null
        }
        fun glow(x: Float, y: Float, r: Float, color: Int, alpha: Int = 200) {
            p.shader = RadialGradient(
                x, y, r, intArrayOf((alpha shl 24) or (color and 0xFFFFFF), color and 0xFFFFFF),
                null, Shader.TileMode.CLAMP
            )
            c.drawCircle(x, y, r, p)
            p.shader = null
        }
        when (category) {
            EffectCategory.COLOR_LIGHT -> {
                bg(0xFF1B1140.toInt(), 0xFF5B2A9B.toInt(), 0xFF1E6FD9.toInt(), angle = 25f)
                glow(w * 0.2f, h * 0.3f, h * 0.9f, 0xFFFF4FA8.toInt())
                glow(w * 0.8f, h * 0.75f, h * 0.9f, 0xFF35D6FF.toInt())
                glow(w * 0.55f, h * 0.2f, h * 0.6f, 0xFFFFD36B.toInt(), 150)
            }
            EffectCategory.DRAW_BORDER -> {
                bg(0xFF12121F.toInt(), 0xFF22183A.toInt(), angle = 60f)
                val r = min(w, h) * 0.3f
                val path = Path()
                for (i in 0 until 10) {
                    val ang = Math.toRadians(-90.0 + i * 36.0)
                    val rr = if (i % 2 == 0) r else r * 0.45f
                    val x = (w * 0.5 + cos(ang) * rr).toFloat()
                    val y = (h * 0.5 + sin(ang) * rr).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                p.style = Paint.Style.STROKE
                p.strokeJoin = Paint.Join.ROUND
                p.color = 0x55FF9A3C
                p.strokeWidth = 9f * d
                c.drawPath(path, p)
                p.color = 0xFFFFB347.toInt()
                p.strokeWidth = 3.5f * d
                c.drawPath(path, p)
                p.style = Paint.Style.FILL
            }
            EffectCategory.BLUR -> {
                bg(0xFF2A3F55.toInt(), 0xFF5B4B6E.toInt(), angle = 30f)
                glow(w * 0.22f, h * 0.55f, h * 0.7f, 0xFFE7C7A0.toInt(), 230)
                glow(w * 0.55f, h * 0.35f, h * 0.8f, 0xFFF4D9B5.toInt(), 200)
                glow(w * 0.82f, h * 0.62f, h * 0.65f, 0xFF7FD1C7.toInt(), 210)
            }
            EffectCategory.DISTORT -> {
                bg(0xFF0E2A3A.toInt(), 0xFF123D52.toInt(), angle = 90f)
                p.style = Paint.Style.STROKE
                val colors = intArrayOf(0xFF2FD0D8.toInt(), 0xFF1E7FC4.toInt(), 0xFFEFE3B0.toInt(), 0xFF2FD0D8.toInt())
                for (k in 0 until 7) {
                    val path = Path()
                    var x = 0f
                    while (x <= w) {
                        val y = h * (k + 0.5f) / 7f + (sin((x / w * 2.2f + k * 0.35f) * Math.PI * 2).toFloat()) * h * 0.13f
                        if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
                        x += w / 40f
                    }
                    p.color = colors[k % colors.size]
                    p.strokeWidth = (h * 0.07f)
                    c.drawPath(path, p)
                }
                p.style = Paint.Style.FILL
            }
            EffectCategory.PROCEDURAL -> {
                val cols = 9
                val rows = 4
                val cw = w / cols
                val ch = h / rows
                var seed = 7
                for (i in 0 until cols) for (j in 0 until rows) {
                    seed = seed * 1103515245 + 12345
                    val hue = ((seed ushr 8) % 360).toFloat()
                    p.color = Color.HSVToColor(floatArrayOf(hue, 0.65f, 0.9f - ((seed ushr 3) % 30) / 100f))
                    c.drawRect(i * cw, j * ch, (i + 1) * cw + 1, (j + 1) * ch + 1, p)
                }
            }
            EffectCategory.THREE_D -> {
                bg(0xFF14141E.toInt(), 0xFF22222F.toInt(), angle = 90f)
                val r = h * 0.34f
                val sx = w * 0.3f
                p.shader = RadialGradient(sx - r * 0.3f, h * 0.42f, r * 1.3f, 0xFFEDEDF5.toInt(), 0xFF4A4A5C.toInt(), Shader.TileMode.CLAMP)
                c.drawCircle(sx, h * 0.5f, r, p)
                val tri = Path().apply {
                    moveTo(w * 0.55f, h * 0.2f); lineTo(w * 0.68f, h * 0.78f); lineTo(w * 0.42f, h * 0.78f); close()
                }
                p.shader = LinearGradient(w * 0.42f, 0f, w * 0.68f, 0f, 0xFFF2F2FA.toInt(), 0xFF3C3C4E.toInt(), Shader.TileMode.CLAMP)
                c.drawPath(tri, p)
                p.shader = LinearGradient(w * 0.75f, 0f, w * 0.95f, h, 0xFFD9D9E6.toInt(), 0xFF454558.toInt(), Shader.TileMode.CLAMP)
                c.drawRoundRect(w * 0.76f, h * 0.3f, w * 0.94f, h * 0.7f, 8f * d, 8f * d, p)
                p.shader = null
            }
            EffectCategory.MOVE_TRANSFORM -> {
                bg(0xFF132029.toInt(), 0xFF1C3340.toInt(), angle = 10f)
                val r = h * 0.3f
                for (i in 0 until 5) {
                    p.color = Color.argb(60 + i * 38, 120, 200, 200)
                    c.drawCircle(w * (0.18f + i * 0.16f), h * 0.5f, r * (0.7f + i * 0.08f), p)
                }
            }
            EffectCategory.REPEAT -> {
                bg(0xFF120E1D.toInt(), 0xFF1D1330.toInt(), angle = 45f)
                for (ring in 0 until 3) {
                    val rr = h * (0.18f + ring * 0.14f)
                    val n = 12 + ring * 6
                    p.color = intArrayOf(0xFFD65BFF.toInt(), 0xFFFFC857.toInt(), 0xFF5BE3D6.toInt())[ring]
                    for (i in 0 until n) {
                        val a = i * Math.PI * 2 / n
                        c.drawCircle((w * 0.5 + cos(a) * rr * 1.5).toFloat(), (h * 0.5 + sin(a) * rr).toFloat(), 2.6f * d, p)
                    }
                }
            }
            EffectCategory.MATTE -> {
                bg(0xFF3B2A5C.toInt(), 0xFF8A3F7A.toInt(), angle = 35f)
                glow(w * 0.3f, h * 0.4f, h * 0.8f, 0xFFFFB8A0.toInt(), 160)
                // metade "recortada": mosaico escuro de transparência
                val half = Path().apply { moveTo(w * 0.55f, 0f); lineTo(w, 0f); lineTo(w, h); lineTo(w * 0.4f, h); close() }
                val save = c.save()
                c.clipPath(half)
                p.color = 0xFF1A1A24.toInt()
                c.drawRect(0f, 0f, w, h, p)
                p.color = 0xFF2A2A38.toInt()
                val s = 9f * d
                var yy = 0f
                var row = 0
                while (yy < h) {
                    var xx = if (row % 2 == 0) 0f else s
                    while (xx < w) { c.drawRect(xx, yy, xx + s, yy + s, p); xx += s * 2 }
                    yy += s; row++
                }
                c.restoreToCount(save)
            }
            EffectCategory.OPACITY -> {
                bg(0xFF1A1A24.toInt(), 0xFF2A2A38.toInt(), angle = 0f)
                val s = 9f * d
                p.color = 0xFF3A3A4A.toInt()
                var yy = 0f
                var row = 0
                while (yy < h) {
                    var xx = if (row % 2 == 0) 0f else s
                    while (xx < w) { c.drawRect(xx, yy, xx + s, yy + s, p); xx += s * 2 }
                    yy += s; row++
                }
                p.shader = LinearGradient(0f, 0f, w, 0f, 0xFF7F9CC4.toInt(), 0x007F9CC4, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w, h, p)
                p.shader = null
            }
            EffectCategory.TEXT -> {
                bg(0xFF121722.toInt(), 0xFF1B2433.toInt(), angle = 60f)
                val t = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    color = 0x40FFFFFF
                }
                val save = c.save()
                c.rotate(-18f, w / 2, h / 2)
                t.textSize = h * 0.8f
                c.drawText("Aa", w * 0.05f, h * 0.85f, t)
                t.textSize = h * 0.45f
                t.color = 0x33B88CFF
                c.drawText("Abc", w * 0.5f, h * 0.55f, t)
                c.restoreToCount(save)
            }
            EffectCategory.OTHER -> {
                bg(0xFF181A26.toInt(), 0xFF14151F.toInt(), angle = 90f)
                p.color = 0x55FFFFFF
                for (i in 0 until 3) c.drawCircle(w * (0.38f + i * 0.12f), h * 0.5f, 3.2f * d, p)
            }
        }
    }
}
