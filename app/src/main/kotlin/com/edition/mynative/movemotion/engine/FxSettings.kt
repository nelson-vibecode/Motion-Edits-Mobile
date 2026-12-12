package com.edition.mynative.movemotion.engine

import android.content.Context

/**
 * Escolha do usuário de quantas threads (núcleos) o motor de efeitos usa.
 * 0 = Automático (o app detecta o processador pelo CpuTopology). 1..8 = manual: pula a detecção.
 */
object FxSettings {
    private const val PREFS = "movemotion_prefs"
    private const val KEY = "fx_threads"

    @Volatile
    var threads: Int = 0
        private set

    private const val KEY_ADAPT = "adaptive_res"

    /** No play, se o aparelho engasgar, o preview desenha com menos pixels e volta ao normal ao pausar. */
    @Volatile
    var adaptiveRes: Boolean = false
        private set

    fun saveAdaptive(ctx: Context, on: Boolean) {
        adaptiveRes = on
        try {
            ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_ADAPT, on).apply()
        } catch (_: Exception) {
        }
    }

    @Volatile
    private var loaded = false

    fun load(ctx: Context) {
        if (loaded) return
        threads = try {
            ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY, 0)
        } catch (_: Exception) {
            0
        }.coerceIn(0, 8)
        adaptiveRes = try {
            ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ADAPT, false)
        } catch (_: Exception) {
            false
        }
        loaded = true
    }

    /** Salva e já aplica: o motor recria as threads na próxima vez que for usado. */
    fun save(ctx: Context, n: Int) {
        threads = n.coerceIn(0, 8)
        loaded = true
        try {
            ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putInt(KEY, threads).apply()
        } catch (_: Exception) {
        }
        EffectsEngine.restart()
    }

    val manual: Boolean get() = threads > 0

    fun effectiveThreads(): Int = if (manual) threads else CpuTopology.info.fxThreads

    /** Manual: o sistema escolhe os núcleos (máscara 0). Automático: os núcleos decididos pela detecção. */
    fun effectiveMask(): Long = if (manual) 0L else CpuTopology.info.fxMask

    fun describe(): String =
        if (manual) "Manual: $threads thread${if (threads > 1) "s" else ""}" else "Automático · " + CpuTopology.describe()
}
