package com.edition.mynative.movemotion.engine

import java.io.File

/**
 * Descobre, na primeira vez que o app pede, quantos núcleos o processador tem e quais são os mais fortes
 * (celulares têm núcleos "grandes" e "pequenos"). Com isso decide quantas threads o motor de efeitos usa e
 * em quais núcleos elas rodam, deixando os mais fortes livres para a interface e o desenho (GL).
 *
 * Como lê: primeiro a frequência máxima de cada núcleo (/sys/.../cpuinfo_max_freq); se o Android não deixar
 * ler, o modelo do núcleo em /proc/cpuinfo (ex.: Cortex-A73 é mais forte que Cortex-A53). Se nada disso
 * der informação, trata todos como iguais e só limita a quantidade de threads.
 */
object CpuTopology {

    class Info(
        val cores: Int,
        /** Força relativa de cada núcleo (maior = mais forte). Tudo igual = processador uniforme. */
        val score: IntArray
    ) {
        val uniform: Boolean get() = score.all { it == score[0] }
        private val top: Int get() = score.maxOrNull() ?: 0

        /** Núcleos "grandes": os que estão no nível mais alto. */
        val bigCount: Int get() = if (uniform) 0 else score.count { it >= top }

        /** Quantos núcleos ficam livres para a interface e o GL: os mais fortes. */
        val reserved: Int
            get() = when {
                uniform || cores < 4 -> 0
                cores >= 6 -> minOf(2, bigCount.coerceAtLeast(1))
                else -> 1
            }

        /** Quantas threads o motor de efeitos usa (de 1 a 4). */
        val fxThreads: Int get() = (cores - maxOf(reserved, 1)).coerceIn(1, 4)

        /** Máscara dos núcleos onde as threads do motor rodam (0 = deixa o sistema escolher). */
        val fxMask: Long
            get() {
                if (reserved == 0 || cores > 62) return 0L
                // os `reserved` mais fortes ficam de fora
                val strongest = (0 until cores).sortedByDescending { score[it] }.take(reserved).toSet()
                var m = 0L
                for (i in 0 until cores) if (i !in strongest) m = m or (1L shl i)
                return m
            }
    }

    val info: Info by lazy { read() }

    private fun read(): Info {
        val n = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val byFreq = IntArray(n) { readInt("/sys/devices/system/cpu/cpu$it/cpufreq/cpuinfo_max_freq") }
        if (byFreq.all { it > 0 }) return Info(n, smooth(byFreq))
        val byPart = partScores(n)
        if (byPart != null) return Info(n, byPart)
        return Info(n, IntArray(n))
    }

    /** Frequências quase iguais (até 3% de diferença) contam como o mesmo nível. */
    private fun smooth(f: IntArray): IntArray {
        val levels = f.distinct().sortedDescending()
        val rep = ArrayList<Int>()
        for (v in levels) if (rep.none { r -> v >= r * 0.97 }) rep.add(v)
        return IntArray(f.size) { i -> rep.indexOfFirst { r -> f[i] >= r * 0.97 }.let { rep.size - it } }
    }

    private fun readInt(path: String): Int =
        try { File(path).readText().trim().toInt() } catch (_: Exception) { -1 }

    /** Força pelo modelo do núcleo ARM (campo "CPU part" do /proc/cpuinfo). Null se não der para saber. */
    private fun partScores(n: Int): IntArray? {
        return try {
            val parts = ArrayList<Int>()
            File("/proc/cpuinfo").forEachLine { line ->
                if (line.startsWith("CPU part")) parts.add(line.substringAfter(':').trim().removePrefix("0x").toInt(16))
            }
            if (parts.size != n) return null
            val s = IntArray(n) { rank(parts[it]) }
            if (s.all { it == 0 }) null else s
        } catch (_: Exception) {
            null
        }
    }

    /** Ordem de força dos modelos ARM mais comuns (os desconhecidos valem 0). */
    private fun rank(part: Int): Int = when (part) {
        0xd03, 0xd04, 0xd02 -> 1          // A53, A35, A34
        0xd05 -> 2                         // A55
        0xd07 -> 3                         // A57
        0xd46 -> 3                         // A510
        0xd08 -> 4                         // A72
        0xd09 -> 5                         // A73
        0xd0a -> 6                         // A75
        0xd0b -> 7                         // A76
        0xd0d, 0xd41 -> 8                  // A77, A78
        0xd47, 0xd4d -> 9                  // A710, A715
        0xd44, 0xd48, 0xd4e, 0xd4f -> 10   // X1, X2, X3, X4
        else -> 0
    }

    fun describe(): String {
        val i = info
        return "CPU: ${i.cores} núcleos" +
            (if (i.uniform) " (iguais)" else ", ${i.bigCount} fortes") +
            " · motor usa ${i.fxThreads} threads" +
            (if (i.fxMask != 0L) " fora dos ${i.reserved} mais fortes" else "")
    }
}
