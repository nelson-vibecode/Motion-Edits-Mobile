package com.edition.mynative.movemotion.debuglog

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Registro de travamentos: guarda o erro em arquivo, abre a janela de leitura e permite exportar em Configurações. */
object DebugLog {
    private const val MAX_FILES = 15

    private fun dir(ctx: Context): File = File(ctx.filesDir, "debuglog").also { it.mkdirs() }

    fun files(ctx: Context): List<File> =
        (dir(ctx).listFiles { f -> f.name.startsWith("crash_") }?.toList() ?: emptyList()).sortedByDescending { it.name }

    /** Instala o captador (só no processo principal). */
    fun install(app: Application) {
        val proc = if (Build.VERSION.SDK_INT >= 28) Application.getProcessName() else app.packageName
        if (proc != app.packageName) return
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val vn = try { app.packageManager.getPackageInfo(app.packageName, 0).versionName } catch (_: Throwable) { "?" }
                val txt = "Data: " + Date() + "\nApp: " + vn + "\nAparelho: " + Build.MANUFACTURER + " " + Build.MODEL +
                    " (Android " + Build.VERSION.RELEASE + ")\nThread: " + t.name + "\n\n" +
                    android.util.Log.getStackTraceString(e).take(8000)
                File(dir(app), "crash_$stamp.txt").writeText(txt)
                files(app).drop(MAX_FILES).forEach { it.delete() }
                app.startActivity(
                    Intent(app, CrashLogActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                )
                Thread.sleep(400)
            } catch (_: Throwable) {
                prev?.uncaughtException(t, e)
            }
            android.os.Process.killProcess(android.os.Process.myPid())
            System.exit(10)
        }
    }

    /** Todos os registros juntos, do mais novo para o mais antigo; vazio se não houve travamento. */
    fun readAll(ctx: Context): String =
        files(ctx).joinToString("\n\n==============================\n\n") { f ->
            "[" + f.name + "]\n" + (try { f.readText() } catch (_: Throwable) { "" })
        }

    /** Intent para compartilhar os logs como arquivo de texto; null se não há logs. */
    fun exportIntent(ctx: Context): Intent? {
        val all = readAll(ctx)
        if (all.isBlank()) return null
        val out = File(File(ctx.cacheDir, "logs").also { it.mkdirs() }, "MoveMotion-logs.txt")
        out.writeText(all)
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".updates", out)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Logs do MoveMotion")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "Exportar logs")
    }

    fun clear(ctx: Context) {
        files(ctx).forEach { it.delete() }
    }
}
