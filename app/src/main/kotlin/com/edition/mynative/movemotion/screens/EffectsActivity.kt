package com.edition.mynative.movemotion

import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Tela de Efeitos: separada do editor (o editor pausa o preview ao sair e volta pronto ao fechar esta tela),
 * então escolher efeitos nunca disputa processamento com o preview tocando. Por enquanto só tem o fundo
 * animado e o título "Efeitos" (os efeitos entram aqui depois). Fecha pelo X ou pelo botão voltar.
 */
class EffectsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        val root = FrameLayout(this)
        root.addView(EffectsBackdropView(this), FrameLayout.LayoutParams(-1, -1))

        val title = TextView(this).apply {
            setText(R.string.tool_effects)
            textSize = 32f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.14f
            setTextColor(0xFFFFFFFF.toInt())
            // brilho neon em volta das letras
            setShadowLayer(dp(14).toFloat(), 0f, 0f, 0xFFC25BFF.toInt())
            gravity = Gravity.CENTER
        }
        val titleLp = FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        titleLp.topMargin = dp(64)
        root.addView(title, titleLp)

        // segurar o título: mede o motor de efeitos (Claude FX) neste aparelho
        title.setOnLongClickListener {
            android.widget.Toast.makeText(this, "Testando o motor de efeitos...", android.widget.Toast.LENGTH_SHORT).show()
            Thread {
                val report = com.edition.mynative.movemotion.engine.EffectsEngine.benchmark()
                runOnUiThread {
                    if (!isFinishing) {
                        androidx.appcompat.app.AlertDialog.Builder(this)
                            .setTitle("Claude FX")
                            .setMessage(report)
                            .setPositiveButton("OK", null)
                            .show()
                    }
                }
            }.start()
            true
        }

        val close = TextView(this).apply {
            text = "✕"
            textSize = 22f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            contentDescription = getString(R.string.close_panel)
            setOnClickListener { finish() }
        }
        val closeLp = FrameLayout.LayoutParams(dp(52), dp(52), Gravity.TOP or Gravity.END)
        closeLp.topMargin = dp(24)
        closeLp.marginEnd = dp(10)
        root.addView(close, closeLp)

        setContentView(root)

        // com a tela de ponta a ponta, empurra o título e o X para baixo da barra de status
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.systemBars()).top
            titleLp.topMargin = dp(64) + top
            closeLp.topMargin = dp(24) + top
            title.layoutParams = titleLp
            close.layoutParams = closeLp
            insets
        }

        // entrada: o título aparece subindo
        title.alpha = 0f
        title.translationY = dp(24).toFloat()
        title.animate().alpha(1f).translationY(0f).setStartDelay(150).setDuration(450).start()
    }
}
