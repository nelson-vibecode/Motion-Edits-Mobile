package com.edition.mynative.movemotion.engine

/**
 * Executa tarefas em UMA thread de fundo, guardando só a mais nova de cada chave.
 * Serve para gravar o projeto sem travar a tela: se o usuário muda 20 coisas seguidas, só a última
 * versão vai para o disco. [flush] espera terminar (usar ao sair da tela).
 */
class LatestWinsExecutor {

    private val lock = Object()
    private val pending = LinkedHashMap<String, Runnable>()
    private var running = false

    fun submit(key: String, task: Runnable) {
        synchronized(lock) {
            pending[key] = task
            if (running) return
            running = true
        }
        val t = Thread({ drain() }, "Claude-writer")
        t.isDaemon = true
        t.priority = Thread.NORM_PRIORITY - 1
        t.start()
    }

    private fun drain() {
        while (true) {
            val next: Runnable
            synchronized(lock) {
                if (pending.isEmpty()) {
                    running = false
                    lock.notifyAll()
                    return
                }
                val key = pending.keys.first()
                next = pending.remove(key)!!
            }
            try {
                next.run()
            } catch (_: Throwable) {
                // uma gravação que falha não pode derrubar as seguintes
            }
        }
    }

    /** Espera as gravações pendentes (no máximo [timeoutMs]). */
    fun flush(timeoutMs: Long) {
        val end = System.currentTimeMillis() + timeoutMs
        synchronized(lock) {
            while (running || pending.isNotEmpty()) {
                val left = end - System.currentTimeMillis()
                if (left <= 0) return
                try {
                    lock.wait(left)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return
                }
            }
        }
    }
}
