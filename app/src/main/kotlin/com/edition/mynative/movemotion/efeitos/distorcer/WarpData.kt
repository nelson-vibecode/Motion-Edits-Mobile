package com.edition.mynative.movemotion

import android.graphics.Bitmap

/**
 * Área desenhada de um efeito de distorção: o canal alfa do [bmp] diz onde o efeito age (1 = total, 0 = nada),
 * no espaço da própria camada (canto de cima à esquerda = 0,0). [soft] (0..1) suaviza a borda da área.
 */
class WarpMask(val bmp: Bitmap, val soft: Float)

/** Distorções de uma camada prontas para o shader: [v] = 36 valores (ver EffectRegistry.warpsOf), [masks] = área de cada slot. */
class WarpData(
    val v: FloatArray,
    val masks: Array<WarpMask?>,
    /** Pontos de esticar: [count] grupos de 8 valores (x, y, raio, suavidade, dx, dy, índice da área, reserva). */
    val pts: FloatArray? = null,
    val count: Int = 0,
    /** Deformação pintada (Dissolver) e quanto dela aplicar (1 = como foi pintada). */
    val field: DispField? = null,
    val fieldAmount: Float = 0f,
    /** Efeitos desenhados por cima (Black Flash, Impacto...): [fxCount] slots de 12 valores no mesmo formato de [v]. */
    val fx: FloatArray? = null,
    val fxCount: Int = 0,
    /** Índice da área desenhada de cada slot de [fx] (-1 = nenhuma). */
    val fxm: FloatArray? = null,
    /** Deslocamento/giro/tamanho (4 por slot) e centro (2 por slot) da área desenhada de cada efeito de [fx]. */
    val fxt: FloatArray? = null,
    val fxp: FloatArray? = null,
    /** Rig de boneco: as partes e a pose (valores das propriedades) neste instante. */
    val rig: RigData? = null,
    val rigV: FloatArray? = null
)
