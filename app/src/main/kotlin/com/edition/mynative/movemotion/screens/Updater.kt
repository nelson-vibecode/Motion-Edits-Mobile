package com.edition.mynative.movemotion

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Atualização pela internet: olha a última "Release" do GitHub, compara o número do build com o do app instalado,
 * baixa o APK e abre a tela de instalar do Android (o toque em "Instalar" continua sendo seu).
 */
object Updater {
    /** Repositório do GitHub (dono/nome) onde o GitHub Actions publica os APKs. Precisa ser público. */
    const val REPO = "nelson-vibecode/Motion-Edits-Mobile"

    class Info(val build: Int, val name: String, val apkUrl: String, val notes: String)

    fun currentBuild(a: Activity): Int = try {
        @Suppress("DEPRECATION")
        a.packageManager.getPackageInfo(a.packageName, 0).versionCode
    } catch (e: Exception) {
        0
    }

    /** Roda numa thread própria; devolve em [done] (na thread principal): Info se há versão mais nova, null se está em dia. */
    fun check(a: Activity, done: (Info?, String?) -> Unit) {
        Thread {
            var info: Info? = null
            var err: String? = null
            try {
                val c = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
                c.connectTimeout = 10000
                c.readTimeout = 15000
                c.setRequestProperty("Accept", "application/vnd.github+json")
                if (c.responseCode == 404) {
                    err = "Ainda não há versão publicada."
                } else if (c.responseCode != 200) {
                    err = "O GitHub respondeu ${c.responseCode}."
                } else {
                    val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                    val tag = j.optString("tag_name")
                    val build = tag.filter { it.isDigit() }.toIntOrNull() ?: 0
                    val assets = j.optJSONArray("assets")
                    var apk: String? = null
                    if (assets != null) for (i in 0 until assets.length()) {
                        val o = assets.getJSONObject(i)
                        if (o.optString("name").endsWith(".apk")) apk = o.optString("browser_download_url")
                    }
                    if (build > currentBuild(a) && apk != null) {
                        info = Info(build, j.optString("name", tag), apk, j.optString("body", ""))
                    }
                }
                c.disconnect()
            } catch (e: Exception) {
                err = "Sem conexão com o GitHub."
            }
            a.runOnUiThread { done(info, err) }
        }.start()
    }

    /** Baixa o APK (progresso 0..100 em [progress]) e chama [finished] com o arquivo, ou null se falhou. */
    fun download(a: Activity, info: Info, progress: (Int) -> Unit, finished: (File?) -> Unit) {
        Thread {
            var out: File? = null
            try {
                val dir = File(a.cacheDir, "updates").also { it.mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val f = File(dir, "MoveMotion.apk")
                val c = URL(info.apkUrl).openConnection() as HttpURLConnection
                c.connectTimeout = 15000
                c.readTimeout = 30000
                c.instanceFollowRedirects = true
                val total = c.contentLengthLong
                c.inputStream.use { inp ->
                    f.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024)
                        var got = 0L
                        var last = -1
                        while (true) {
                            val n = inp.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                            got += n
                            if (total > 0) {
                                val p = (got * 100 / total).toInt()
                                if (p != last) {
                                    last = p
                                    a.runOnUiThread { progress(p) }
                                }
                            }
                        }
                    }
                }
                c.disconnect()
                out = f
            } catch (e: Exception) {
                out = null
            }
            a.runOnUiThread { finished(out) }
        }.start()
    }

    /** Abre o instalador. Se o Android ainda não deixou este app instalar, abre a tela que pede essa permissão. */
    fun install(a: Activity, apk: File): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= 26 && !a.packageManager.canRequestPackageInstalls()) {
                a.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${a.packageName}"))
                )
                false
            } else {
                val uri = FileProvider.getUriForFile(a, "${a.packageName}.updates", apk)
                a.startActivity(
                    Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                true
            }
        } catch (e: Exception) {
            false
        }
    }
}
