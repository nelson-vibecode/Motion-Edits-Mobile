package com.edition.mynative.movemotion

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Atualização pelo GitHub: olha a última versão publicada em Releases e, se for mais nova que a instalada,
 * avisa e abre a página da versão no navegador. Não baixa nem instala nada sozinho.
 */
object UpdateChecker {

    /** "dono/repositório" no GitHub onde as versões são publicadas (Releases). */
    const val REPO = "nelson-vibecode/MoveMotion"

    private const val PREFS = "update_check"
    private const val KEY_LAST = "last"
    private const val EVERY_MS = 60L * 1000

    private class Latest(val tag: String, val url: String, val notes: String)

    /** Verifica ao abrir o app, a cada vez que a tela inicial abre (no mínimo 1 minuto entre uma e outra), e só fala se houver versão nova. */
    fun checkAuto(activity: Activity) {
        val sp = activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - sp.getLong(KEY_LAST, 0L) < EVERY_MS) return
        run(activity, manual = false) { sp.edit().putLong(KEY_LAST, System.currentTimeMillis()).apply() }
    }

    /** Pedido pelo botão: sempre responde (nova versão, já está atualizado ou sem internet). */
    fun checkNow(activity: Activity) = run(activity, manual = true) {}

    private fun run(activity: Activity, manual: Boolean, onChecked: () -> Unit) {
        val main = Handler(Looper.getMainLooper())
        if (manual) Toast.makeText(activity, "Procurando atualização...", Toast.LENGTH_SHORT).show()
        Thread {
            val latest = try {
                fetch()
            } catch (e: Exception) {
                null
            }
            main.post {
                if (activity.isFinishing || activity.isDestroyed) return@post
                if (latest == null) {
                    if (manual) Toast.makeText(activity, "Não consegui verificar agora. Confira a internet.", Toast.LENGTH_LONG).show()
                    return@post
                }
                if (latest.tag.isEmpty()) {
                    if (manual) Toast.makeText(
                        activity, "Ainda não há versão publicada no GitHub (Releases de $REPO).", Toast.LENGTH_LONG
                    ).show()
                    return@post
                }
                onChecked()
                val mine = try {
                    activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: "0"
                } catch (e: Exception) {
                    "0"
                }
                if (isNewer(latest.tag, mine)) show(activity, latest, mine)
                else if (manual) Toast.makeText(activity, "Você já está na versão mais nova ($mine).", Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun fetch(): Latest? {
        val c = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            // 404: nenhum Release publicado (ou o repositório é privado / o nome está errado)
            if (c.responseCode == 404) return Latest("", "", "")
            if (c.responseCode != 200) return null
            val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val tag = j.optString("tag_name", "")
            if (tag.isEmpty()) return null
            return Latest(tag, j.optString("html_url", "https://github.com/$REPO/releases"), j.optString("body", ""))
        } finally {
            c.disconnect()
        }
    }

    /** Compara "v1.2.3" com "1.2" número a número. */
    private fun isNewer(tag: String, mine: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").removePrefix("V").split('.', '-', '_')
            .map { it.takeWhile { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
        val a = parts(tag)
        val b = parts(mine)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun show(activity: Activity, l: Latest, mine: String) {
        val notes = l.notes.trim().let { if (it.length > 600) it.take(600) + "…" else it }
        AlertDialog.Builder(activity)
            .setTitle("Nova versão disponível")
            .setMessage(
                "Versão ${l.tag} (você tem $mine)." + if (notes.isNotEmpty()) "\n\nNovidades:\n$notes" else ""
            )
            .setPositiveButton("Atualizar agora") { _, _ ->
                try {
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(l.url)))
                } catch (e: Exception) {
                    Toast.makeText(activity, l.url, Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Mais tarde", null)
            .show()
    }
}
