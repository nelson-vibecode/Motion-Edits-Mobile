package com.edition.mynative.movemotion.engine

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Decodifica adiante: uma thread produz o item de cada índice (0, 1, 2...) enquanto quem consome
 * ainda usa o anterior. Os itens precisam ser consumidos em ordem com [take].
 * Se o produtor falhar num índice, o item vira null (o consumidor decide o que fazer).
 */
class Prefetcher<T : Any>(
    name: String,
    private val total: Int,
    depth: Int,
    private val producer: Producer<T>
) {

    /** Produz o item do quadro [index]; roda na thread do prefetcher. */
    fun interface Producer<T : Any> {
        fun produce(index: Int): T?
    }

    private class Slot<T : Any>(val index: Int, val value: T?)

    private val queue = ArrayBlockingQueue<Slot<T>>(maxOf(1, depth))

    @Volatile
    private var closed = false

    private val thread = Thread({
        var i = 0
        while (i < total && !closed) {
            var value: T? = null
            try {
                value = producer.produce(i)
            } catch (_: Throwable) {
                // item fica null; o consumidor segue com o quadro anterior
            }
            if (!put(Slot(i, value))) return@Thread
            i++
        }
    }, name).apply { isDaemon = true }

    fun start(): Prefetcher<T> {
        thread.start()
        return this
    }

    private fun put(slot: Slot<T>): Boolean {
        while (!closed) {
            try {
                if (queue.offer(slot, 50, TimeUnit.MILLISECONDS)) return true
            } catch (e: InterruptedException) {
                return false
            }
        }
        return false
    }

    /** Espera o item do índice [index]; null se o produtor falhou, acabou ou foi fechado. */
    fun take(index: Int): T? {
        try {
            while (!closed) {
                val slot = queue.poll(50, TimeUnit.MILLISECONDS)
                if (slot == null) {
                    if (!thread.isAlive && queue.isEmpty()) return null
                    continue
                }
                if (slot.index == index) return slot.value
                // índice menor: o consumidor pulou esse item; descarta e segue
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        return null
    }

    fun close() {
        closed = true
        thread.interrupt()
    }

    /** Fecha e espera a thread terminar (para liberar o decodificador com segurança). */
    fun closeAndWait(timeoutMs: Long) {
        close()
        try {
            thread.join(timeoutMs)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
