package com.edition.mynative.movemotion

/**
 * Área de transferência dos efeitos: o efeito copiado (valores, keyframes e curvas) e a curva copiada.
 * A curva é a mesma do editor de curvas das ferramentas, então copiar numa e colar na outra funciona.
 * Fica na memória enquanto o app está aberto.
 */
object EffectClipboard {
    var effect: LayerEffect? = null
    var curve: FloatArray? = null

    fun copyEffect(e: LayerEffect) { effect = e.copy() }

    /** Cópia nova do efeito guardado (null se não há). */
    fun pasteEffect(): LayerEffect? = effect?.copy()
}
