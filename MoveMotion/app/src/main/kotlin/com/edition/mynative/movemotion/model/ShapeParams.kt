package com.edition.mynative.movemotion

/**
 * Um parâmetro editável da forma (uma linha do painel "Editar forma"). Cada linha tem o PRÓPRIO
 * keyframe e a PRÓPRIA curva: a linha usa a sala [track], e o valor mora em ShapeLayer.sp[slot].
 */
class ShapeParam(
    val track: Track,
    val labelRes: Int,
    val min: Float,
    val max: Float,
    val def: Float,
    /** "º" para ângulos; vazio para os demais. */
    val unit: String = "",
    val integer: Boolean = false,
    /** Linha com dois valores (X e Y): Tamanho. O segundo mora em sp[SIZE_Y]. */
    val twin: Boolean = false,
    /** Quanto a régua inteira (~300 dp de arrasto) percorre. */
    val drag: Float = max - min
) {
    val slot: Int get() = ShapeParams.slotOf(track)
}

/** Lista de parâmetros por tipo de forma: o painel é montado a partir dela. */
object ShapeParams {
    const val N = 7
    const val SIZE_X = 5
    const val SIZE_Y = 6

    private val SP = listOf(Track.SP0, Track.SP1, Track.SP2, Track.SP3, Track.SP4)

    fun slotOf(t: Track): Int = when (t) {
        Track.SP0 -> 0
        Track.SP1 -> 1
        Track.SP2 -> 2
        Track.SP3 -> 3
        Track.SP4 -> 4
        Track.SIZE -> SIZE_X
        else -> -1
    }

    private fun p(
        i: Int, label: Int, min: Float, max: Float, def: Float,
        unit: String = "", integer: Boolean = false
    ) = ShapeParam(SP[i], label, min, max, def, unit, integer)

    private val size = ShapeParam(Track.SIZE, R.string.sp_size, 1f, 1000f, 100f, twin = true, drag = 200f)

    fun forType(t: ShapeType): List<ShapeParam> = listOf(size) + when (t) {
        ShapeType.SQUARE -> listOf(p(0, R.string.sp_radius, 0f, 50f, 0f))
        ShapeType.ROUNDED -> listOf(p(0, R.string.sp_radius, 0f, 50f, 18f))
        ShapeType.PLUS -> listOf(p(0, R.string.sp_thickness, 10f, 90f, 34f))
        ShapeType.RING -> listOf(
            p(0, R.string.sp_thickness, 5f, 45f, 20f),
            p(1, R.string.sp_opening, 0f, 300f, 80f, "º"),
            p(2, R.string.sp_angle, -180f, 180f, 0f, "º")
        )
        ShapeType.TRIANGLE -> listOf(p(0, R.string.sp_tip, 0f, 100f, 50f))
        ShapeType.BUBBLE -> listOf(p(0, R.string.sp_radius, 0f, 40f, 12f))
        ShapeType.PIE -> listOf(
            p(0, R.string.sp_arc, 10f, 359f, 300f, "º"),
            p(1, R.string.sp_angle, -180f, 180f, 0f, "º")
        )
        ShapeType.HEXAGON -> listOf(
            p(0, R.string.sp_sides, 3f, 12f, 6f, integer = true),
            p(1, R.string.sp_angle, -180f, 180f, 0f, "º")
        )
        ShapeType.FLOWER -> listOf(
            p(0, R.string.sp_petals, 3f, 12f, 5f, integer = true),
            p(1, R.string.sp_angle, -180f, 180f, 0f, "º")
        )
        ShapeType.ARROW -> listOf(
            p(0, R.string.sp_shaft, 4f, 60f, 14f),
            p(1, R.string.sp_head, 20f, 90f, 40f)
        )
        ShapeType.BLOCK_ARROW -> listOf(
            p(0, R.string.sp_shaft, 4f, 60f, 34f),
            p(1, R.string.sp_head, 20f, 90f, 64f)
        )
        ShapeType.TRAPEZOID -> listOf(p(0, R.string.sp_top, 10f, 100f, 55f))
        ShapeType.STAR -> listOf(
            p(0, R.string.sp_points, 3f, 20f, 5f, integer = true),
            p(1, R.string.sp_outer, 20f, 100f, 100f),
            p(2, R.string.sp_inner, 5f, 100f, 42f),
            p(3, R.string.sp_angle, -180f, 180f, 0f, "º")
        )
        ShapeType.LINE -> listOf(p(0, R.string.sp_thickness, 1f, 30f, 5f))
        ShapeType.THICK_LINE -> listOf(p(0, R.string.sp_thickness, 1f, 30f, 14f))
        else -> emptyList()
    }

    fun defaults(t: ShapeType): FloatArray {
        val a = FloatArray(N)
        a[SIZE_X] = 100f
        a[SIZE_Y] = 100f
        forType(t).forEach { if (!it.twin) a[it.slot] = it.def }
        return a
    }

    /** Nome da linha [track] para a forma [type] (o editor de curva usa nas abas). */
    fun labelFor(type: ShapeType, track: Track): Int =
        forType(type).firstOrNull { it.track == track }?.labelRes ?: track.labelRes
}
