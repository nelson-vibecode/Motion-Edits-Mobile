package com.edition.mynative.movemotion.engine

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/**
 * Classifica o aparelho UMA vez (pouca memória, poucos núcleos, Android antigo) e devolve o nível-base de
 * qualidade dos efeitos na reprodução. É o mesmo "nível" do controle adaptativo (0 = cheio; maior = menos
 * amostras nos efeitos da GPU e menos cópias no desfoque de movimento), só que o aparelho fraco já COMEÇA
 * num nível mais alto, em vez de engasgar alguns segundos até o controle perceber.
 *
 * Só vale na reprodução do preview: parado e na exportação os efeitos usam a qualidade cheia.
 */
object DeviceTier {

    /** Nível-base na reprodução: 0 aparelho folgado, 1 médio, 2 fraco, 3 muito fraco. */
    @Volatile
    var baseLevel: Int = 0
        private set

    @Volatile
    private var ready = false

    fun init(ctx: Context) {
        if (ready) return
        baseLevel = try {
            classify(ctx.applicationContext)
        } catch (_: Throwable) {
            0
        }
        ready = true
    }

    private fun classify(ctx: Context): Int {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 0
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val ramMb = mi.totalMem / (1024L * 1024L)
        var score = 0
        if (am.isLowRamDevice) score += 3
        score += when {
            ramMb in 1L..2200L -> 2
            ramMb in 1L..3300L -> 1
            else -> 0
        }
        if (CpuTopology.info.cores <= 4) score += 1
        if (Build.VERSION.SDK_INT <= 26) score += 1
        return when {
            score >= 4 -> 3
            score >= 2 -> 2
            score == 1 -> 1
            else -> 0
        }
    }

    /**
     * Chamado com o nome da GPU (GL_RENDERER) assim que o contexto GL existe. GPU fraca sobe o nível-base mesmo que o
     * aparelho tenha bastante memória: é ela que decide quantos pixels por segundo os efeitos aguentam.
     */
    fun noteGpu(renderer: String?) {
        val r = (renderer ?: return).lowercase()
        val lvl = when {
            // muito fraca: Mali-4xx, Adreno 2xx/3xx, PowerVR SGX
            Regex("mali-4\\d\\d|adreno \\(tm\\) ?[23]\\d\\d|powervr sgx").containsMatchIn(r) -> 3
            // fraca: Mali-T6xx/T7xx/T8xx, Mali-G31/G51, Adreno 4xx e 50x/51x, PowerVR GE8xxx / Rogue antigos
            Regex("mali-t[678]\\d\\d|mali-g31|mali-g51|mali-g52 mc[12]\\b|adreno \\(tm\\) ?4\\d\\d|adreno \\(tm\\) ?5[01]\\d|powervr (rogue )?ge8").containsMatchIn(r) -> 2
            // intermediária: Mali-G52/G57/G68, Adreno 52x/53x/61x, Xclipse e afins
            Regex("mali-g5[27]|mali-g68|adreno \\(tm\\) ?(5[2-4]\\d|61\\d)").containsMatchIn(r) -> 1
            else -> 0
        }
        if (lvl > baseLevel) baseLevel = lvl
        gpu = renderer
    }

    /** Lado maior (px) dos quadros de vídeo na REPRODUÇÃO do preview: aparelho fraco decodifica e converte bem menos pixels. */
    fun previewSideCap(): Int = when (baseLevel) {
        0 -> 1920
        1 -> 1280
        2 -> 960
        else -> 640
    }

    @Volatile
    var gpu: String? = null
        private set

    fun describe(): String = when (baseLevel) {
        0 -> "folgado"
        1 -> "médio"
        2 -> "fraco"
        else -> "muito fraco"
    }
}
