package com.edition.mynative.movemotion

/** Marcador da timeline (bandeira na régua). O nome ("Mark N") vem da posição na lista ordenada. */
class Mark(val t: Float, val color: Int, val beat: Boolean = false)

object Marks {
    /** Amarelo, laranja, rosa, verde, roxo, vermelho. */
    val COLORS = intArrayOf(
        0xFFFFD600.toInt(), 0xFFFF9100.toInt(), 0xFFFF4081.toInt(),
        0xFF00E676.toInt(), 0xFFB388FF.toInt(), 0xFFFF1744.toInt()
    )
    val DEFAULT = COLORS[2]
}
