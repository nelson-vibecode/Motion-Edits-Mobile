package com.edition.mynative.movemotion

import android.graphics.Matrix
import android.graphics.Path
import android.graphics.RectF
import androidx.annotation.StringRes
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Formas do painel "Forma". Cada uma é desenhada num quadrado 0..1 e esticada para o retângulo da camada. */
enum class ShapeType(@StringRes val label: Int) {
    CIRCLE(R.string.shape_circle),
    ROUNDED(R.string.shape_rounded),
    PLUS(R.string.shape_plus),
    RING(R.string.shape_ring),
    TRIANGLE(R.string.shape_triangle),
    BUBBLE(R.string.shape_bubble),
    PIE(R.string.shape_pie),
    HEXAGON(R.string.shape_hexagon),
    FLOWER(R.string.shape_flower),
    ARROW(R.string.shape_arrow),
    TRAPEZOID(R.string.shape_trapezoid),
    BLOCK_ARROW(R.string.shape_block_arrow),
    SQUARE(R.string.shape_square),
    STAR(R.string.shape_star),
    LINE(R.string.shape_line),
    THICK_LINE(R.string.shape_thick_line),
    POLYGON(R.string.shape_polygon),
    CORNER_ARROW(R.string.shape_corner_arrow);

    private val unit: Path by lazy(LazyThreadSafetyMode.NONE) { buildUnit() }

    /** Caminho da forma ajustado ao retângulo [bounds]. */
    fun path(bounds: RectF): Path {
        val p = Path(unit)
        val m = Matrix()
        m.setRectToRect(UNIT_RECT, bounds, Matrix.ScaleToFit.FILL)
        p.transform(m)
        return p
    }

    /** Caminho com os parâmetros [sp] (ver [ShapeParams]), ajustado a [bounds]. O Tamanho é aplicado no quadro. */
    fun path(bounds: RectF, sp: FloatArray?): Path {
        if (sp == null) return path(bounds)
        val p = buildParam(sp)
        val m = Matrix()
        m.setRectToRect(UNIT_RECT, bounds, Matrix.ScaleToFit.FILL)
        p.transform(m)
        return p
    }

    private fun rotate(p: Path, deg: Float): Path {
        if (deg != 0f) {
            val m = Matrix()
            m.setRotate(deg, 0.5f, 0.5f)
            p.transform(m)
        }
        return p
    }

    private fun regularPoly(n: Int, deg: Float): Path = Path().apply {
        val rot = Math.toRadians(deg.toDouble())
        for (i in 0 until n) {
            val a = -PI / 2 + i * 2 * PI / n + rot
            val x = 0.5f + (0.5 * cos(a)).toFloat()
            val y = 0.5f + (0.5 * sin(a)).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }

    private fun buildParam(sp: FloatArray): Path = when (this) {
        SQUARE, ROUNDED -> Path().apply {
            val r = (sp[0] / 100f).coerceIn(0f, 0.5f)
            addRoundRect(RectF(0f, 0f, 1f, 1f), r, r, Path.Direction.CW)
        }
        PLUS -> {
            val h = (sp[0] / 200f).coerceIn(0.05f, 0.45f)
            poly(
                0.5f - h, 0f, 0.5f + h, 0f, 0.5f + h, 0.5f - h, 1f, 0.5f - h, 1f, 0.5f + h,
                0.5f + h, 0.5f + h, 0.5f + h, 1f, 0.5f - h, 1f, 0.5f - h, 0.5f + h, 0f, 0.5f + h,
                0f, 0.5f - h, 0.5f - h, 0.5f - h
            )
        }
        RING -> {
            val th = (sp[0] / 100f).coerceIn(0.05f, 0.45f)
            val open = sp[1].coerceIn(0f, 330f)
            val outer = RectF(0f, 0f, 1f, 1f)
            val inner = RectF(th, th, 1f - th, 1f - th)
            val p = Path()
            if (open < 1f) {
                p.addOval(outer, Path.Direction.CW)
                p.addOval(inner, Path.Direction.CCW)
            } else {
                val sweep = 360f - open
                p.arcTo(outer, open / 2f, sweep, true)
                p.arcTo(inner, 360f - open / 2f, -sweep, false)
                p.close()
            }
            rotate(p, sp[2])
        }
        TRIANGLE -> poly(sp[0].coerceIn(0f, 100f) / 100f, 0f, 1f, 1f, 0f, 1f)
        BUBBLE -> Path().apply {
            val r = (sp[0] / 100f).coerceIn(0f, 0.4f)
            addRoundRect(RectF(0f, 0f, 1f, 0.78f), r, r, Path.Direction.CW)
            addPath(poly(0.14f, 0.7f, 0.14f, 1f, 0.4f, 0.7f))
        }
        PIE -> Path().apply {
            moveTo(0.5f, 0.5f)
            arcTo(RectF(0f, 0f, 1f, 1f), sp[1], sp[0].coerceIn(1f, 359.9f), false)
            close()
        }
        HEXAGON -> regularPoly(sp[0].roundToInt().coerceIn(3, 12), sp[1])
        FLOWER -> Path().apply {
            val n = sp[0].roundToInt().coerceIn(3, 12)
            val pr = 0.21f * (if (n > 5) 5f / n else 1f)
            val rot = Math.toRadians(sp[1].toDouble())
            for (i in 0 until n) {
                val a = -PI / 2 + i * 2 * PI / n + rot
                val cx = 0.5f + (0.26 * cos(a)).toFloat()
                val cy = 0.5f + (0.26 * sin(a)).toFloat()
                addOval(RectF(cx - pr, cy - pr, cx + pr, cy + pr), Path.Direction.CW)
            }
            addOval(RectF(0.3f, 0.3f, 0.7f, 0.7f), Path.Direction.CW)
        }
        ARROW, BLOCK_ARROW -> {
            val shaft = (sp[0] / 200f).coerceIn(0.01f, 0.4f)
            val head = (sp[1] / 200f).coerceIn(shaft + 0.02f, 0.5f)
            rotatedArrow(shaft, head)
        }
        TRAPEZOID -> {
            val w = (sp[0] / 200f).coerceIn(0.05f, 0.5f)
            poly(0.5f - w, 0.1f, 0.5f + w, 0.1f, 1f, 0.9f, 0f, 0.9f)
        }
        STAR -> Path().apply {
            val n = sp[0].roundToInt().coerceIn(3, 20)
            val ro = 0.5f * sp[1] / 100f
            val ri = 0.5f * sp[2] / 100f
            val rot = Math.toRadians(sp[3].toDouble())
            for (i in 0 until n * 2) {
                val r = if (i % 2 == 0) ro else ri
                val a = -PI / 2 + i * PI / n + rot
                val x = 0.5f + (r * cos(a)).toFloat()
                val y = 0.5f + (r * sin(a)).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        LINE, THICK_LINE -> diagonalBar((sp[0] / 200f).coerceIn(0.005f, 0.2f))
        else -> Path(unit)
    }

    private fun buildUnit(): Path = when (this) {
        CIRCLE -> Path().apply { addOval(RectF(0f, 0f, 1f, 1f), Path.Direction.CW) }
        ROUNDED -> Path().apply { addRoundRect(RectF(0f, 0f, 1f, 1f), 0.18f, 0.18f, Path.Direction.CW) }
        SQUARE -> poly(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
        PLUS -> poly(
            0.33f, 0f, 0.67f, 0f, 0.67f, 0.33f, 1f, 0.33f, 1f, 0.67f, 0.67f, 0.67f,
            0.67f, 1f, 0.33f, 1f, 0.33f, 0.67f, 0f, 0.67f, 0f, 0.33f, 0.33f, 0.33f
        )
        RING -> Path().apply {
            arcTo(RectF(0f, 0f, 1f, 1f), 40f, 280f, true)
            arcTo(RectF(0.2f, 0.2f, 0.8f, 0.8f), 320f, -280f, false)
            close()
        }
        TRIANGLE -> poly(0.5f, 0f, 1f, 1f, 0f, 1f)
        BUBBLE -> Path().apply {
            addRoundRect(RectF(0f, 0f, 1f, 0.78f), 0.12f, 0.12f, Path.Direction.CW)
            addPath(poly(0.14f, 0.7f, 0.14f, 1f, 0.4f, 0.7f))
        }
        PIE -> Path().apply {
            moveTo(0.5f, 0.5f)
            arcTo(RectF(0f, 0f, 1f, 1f), 0f, 300f, false)
            close()
        }
        HEXAGON -> poly(0.5f, 0f, 0.95f, 0.25f, 0.95f, 0.75f, 0.5f, 1f, 0.05f, 0.75f, 0.05f, 0.25f)
        FLOWER -> Path().apply {
            for (i in 0 until 5) {
                val a = -PI / 2 + i * 2 * PI / 5
                val cx = 0.5f + (0.26 * cos(a)).toFloat()
                val cy = 0.5f + (0.26 * sin(a)).toFloat()
                addOval(RectF(cx - 0.21f, cy - 0.21f, cx + 0.21f, cy + 0.21f), Path.Direction.CW)
            }
            addOval(RectF(0.3f, 0.3f, 0.7f, 0.7f), Path.Direction.CW)
        }
        ARROW -> rotatedArrow(0.07f, 0.2f)
        BLOCK_ARROW -> rotatedArrow(0.17f, 0.32f)
        TRAPEZOID -> poly(0.25f, 0.1f, 0.8f, 0.1f, 1f, 0.9f, 0f, 0.9f)
        STAR -> Path().apply {
            for (i in 0 until 10) {
                val r = if (i % 2 == 0) 0.5 else 0.21
                val a = -PI / 2 + i * PI / 5
                val x = 0.5f + (r * cos(a)).toFloat()
                val y = 0.55f + (r * sin(a)).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        LINE -> diagonalBar(0.025f)
        THICK_LINE -> diagonalBar(0.07f)
        POLYGON -> poly(0.1f, 0.05f, 0.6f, 0.05f, 0.6f, 0.5f, 1f, 0.95f, 0.1f, 0.95f)
        CORNER_ARROW -> poly(
            0.05f, 0.95f, 0.05f, 0.25f, 0.72f, 0.25f, 0.72f, 0.05f, 1f, 0.31f,
            0.72f, 0.57f, 0.72f, 0.37f, 0.17f, 0.37f, 0.17f, 0.95f
        )
    }

    private fun poly(vararg p: Float): Path = Path().apply {
        moveTo(p[0], p[1])
        var i = 2
        while (i < p.size) {
            lineTo(p[i], p[i + 1])
            i += 2
        }
        close()
    }

    /** Seta horizontal girada 45° (aponta para cima e para a direita). */
    private fun rotatedArrow(shaft: Float, head: Float): Path {
        val a = poly(
            0f, 0.5f - shaft, 0.6f, 0.5f - shaft, 0.6f, 0.5f - head, 1f, 0.5f,
            0.6f, 0.5f + head, 0.6f, 0.5f + shaft, 0f, 0.5f + shaft
        )
        val m = Matrix()
        m.setRotate(-45f, 0.5f, 0.5f)
        m.postScale(0.72f, 0.72f, 0.5f, 0.5f)
        a.transform(m)
        return a
    }

    /** Barra diagonal (canto inferior esquerdo ao superior direito) com espessura [t]. */
    private fun diagonalBar(t: Float): Path {
        val o = t * 0.7071f
        return poly(
            0.05f - o, 0.95f - o, 0.05f + o, 0.95f + o,
            0.95f + o, 0.05f + o, 0.95f - o, 0.05f - o
        )
    }

    private companion object {
        val UNIT_RECT = RectF(0f, 0f, 1f, 1f)
    }
}
