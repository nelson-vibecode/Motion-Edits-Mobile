package com.edition.mynative.movemotion.debuglog

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/** Janela de logs: abre sozinha depois de um travamento e também por Configurações. Texto selecionável, copiar e exportar. */
class CrashLogActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d + 0.5f).toInt()
        val all = DebugLog.readAll(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0612"))
            setPadding(dp(14), dp(40), dp(14), dp(14))
        }
        root.addView(TextView(this).apply {
            text = if (intent.getBooleanExtra("crashed", false) || all.isNotBlank()) "Registro de travamentos" else "Nenhum travamento registrado"
            setTextColor(Color.WHITE)
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
        })
        val body = TextView(this).apply {
            text = if (all.isBlank()) "Sem logs por enquanto." else all
            setTextColor(Color.parseColor("#E0D8F0"))
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setTextIsSelectable(true)
            setPadding(0, dp(10), 0, dp(10))
        }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun btn(label: String, click: () -> Unit) {
            row.addView(Button(this).apply {
                text = label
                setOnClickListener { click() }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        btn("Copiar") {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("logs", all))
            Toast.makeText(this, "Copiado", Toast.LENGTH_SHORT).show()
        }
        btn("Exportar") {
            val i = DebugLog.exportIntent(this)
            if (i != null) startActivity(i) else Toast.makeText(this, "Sem logs", Toast.LENGTH_SHORT).show()
        }
        btn("Limpar") {
            DebugLog.clear(this)
            body.text = "Sem logs por enquanto."
        }
        btn("Fechar") { finish() }
        root.addView(row)
        setContentView(root)
    }
}
