package com.edition.mynative.movemotion.engine

import android.os.Process

/**
 * Claude Engine — motor de render e exportação do MoveMotion, feito pelo Claude (Anthropic).
 *
 *  - EglCore: EGL ligado direto na Surface do codec de hardware.
 *  - EncoderPipeline: render, codificação e gravação do MP4 em threads separadas.
 *  - Prefetcher: decodifica os próximos quadros enquanto a GPU desenha o atual.
 *  - LatestWinsExecutor: grava no disco em segundo plano, só a versão mais nova.
 *  - AdaptiveQuality: baixa a qualidade do preview sozinho quando o aparelho engasga.
 */
object ClaudeEngine {

    const val NAME = "Claude Engine"
    const val VERSION = "1.0"
    const val TAG = "ClaudeEngine"

    fun banner(): String = "$NAME $VERSION · feito pelo Claude (Anthropic)"

    /** Muda a prioridade da thread atual (valores de [Process]); ignora se não puder. */
    fun setPriority(androidPriority: Int) {
        try {
            Process.setThreadPriority(androidPriority)
        } catch (_: RuntimeException) {
            // sem permissão para mudar a prioridade: segue com a padrão
        }
    }
}
