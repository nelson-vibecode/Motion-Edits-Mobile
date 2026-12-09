package com.edition.mynative.movemotion

/**
 * Encaixe (ímã) de posição: dado o centro "solto" de uma camada, acha o ajuste que a gruda no centro e nas
 * bordas do quadro e no centro/bordas de outras camadas. Usado pelo pad da ferramenta Mover.
 */
object SnapHelper {

    class Result(
        /** Centro já encaixado (px). */
        val cx: Float,
        val cy: Float,
        /** Posição das linhas-guia (px); NaN = sem linha naquele eixo. */
        val guideX: Float,
        val guideY: Float
    ) {
        val snappedX get() = !guideX.isNaN()
        val snappedY get() = !guideY.isNaN()
    }

    private fun straight(rotation: Float): Boolean {
        val r = ((rotation % 180f) + 180f) % 180f
        return r < 0.5f || r > 179.5f
    }

    private fun nearest(refs: FloatArray, targets: List<Float>, thr: Float): Pair<Float, Float>? {
        var bestD = Float.MAX_VALUE
        var bestT = 0f
        for (r in refs) for (t in targets) {
            val d = t - r
            if (kotlin.math.abs(d) < kotlin.math.abs(bestD)) {
                bestD = d
                bestT = t
            }
        }
        return if (kotlin.math.abs(bestD) <= thr) bestD to bestT else null
    }

    fun snap(
        l: ShapeLayer, others: List<ShapeLayer>, rawCx: Float, rawCy: Float, w: Int, h: Int, thr: Float
    ): Result {
        val hw = l.w * w / 2f
        val hh = l.h * h / 2f
        val st = straight(l.rotation)
        val rx = if (st) floatArrayOf(rawCx - hw, rawCx, rawCx + hw) else floatArrayOf(rawCx)
        val ry = if (st) floatArrayOf(rawCy - hh, rawCy, rawCy + hh) else floatArrayOf(rawCy)
        val tx = ArrayList<Float>()
        val ty = ArrayList<Float>()
        tx.add(0f); tx.add(w / 2f); tx.add(w.toFloat())
        ty.add(0f); ty.add(h / 2f); ty.add(h.toFloat())
        for (o in others) {
            val ox = (o.x + o.w / 2f) * w
            val oy = (o.y + o.h / 2f) * h
            tx.add(ox)
            ty.add(oy)
            if (straight(o.rotation)) {
                tx.add(ox - o.w * w / 2f); tx.add(ox + o.w * w / 2f)
                ty.add(oy - o.h * h / 2f); ty.add(oy + o.h * h / 2f)
            }
        }
        val sx = nearest(rx, tx, thr)
        val sy = nearest(ry, ty, thr)
        return Result(
            rawCx + (sx?.first ?: 0f), rawCy + (sy?.first ?: 0f),
            sx?.second ?: Float.NaN, sy?.second ?: Float.NaN
        )
    }
}
