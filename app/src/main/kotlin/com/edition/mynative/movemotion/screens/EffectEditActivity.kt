package com.edition.mynative.movemotion

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Tela de edição de efeito: abre ao escolher "Configurações padrão" ou uma predefinição na tela de Efeitos.
 * Por enquanto é só o layout: preview, controles, timeline e a lista de efeitos (seta, nome, olho, alça) com o
 * botão "Adicionar efeito", que volta para a lista de categorias. Os ajustes e o efeito de verdade vêm depois.
 */
class EffectEditActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_effect_edit)

        // com a tela de ponta a ponta, deixa o conteúdo fora das barras do sistema
        val root = findViewById<View>(R.id.effectEditRoot)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }

        // as setas voltam direto para as ferramentas do editor (fecham esta tela e a de Efeitos);
        // o editor que já estava aberto volta ao primeiro plano, sem abrir outro
        val toTools = View.OnClickListener {
            startActivity(
                android.content.Intent(this, ProjectActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
            finish()
        }
        findViewById<ImageButton>(R.id.btnEeBack).setOnClickListener(toTools)
        findViewById<ImageButton>(R.id.btnEeRailBack).setOnClickListener(toTools)
        // "Adicionar efeito" volta para a lista de categorias de efeitos
        findViewById<TextView>(R.id.btnEeAddEffect).setOnClickListener { finish() }

        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        if (title.isNotEmpty()) addRow(title)
    }

    /** Põe um efeito na lista: seta abre/fecha os ajustes, olho liga/desliga, alça (ordem) vem depois. */
    private fun addRow(name: String) {
        val list = findViewById<LinearLayout>(R.id.effectList)
        val row = LayoutInflater.from(this).inflate(R.layout.item_effect_edit_row, list, false)
        row.findViewById<TextView>(R.id.eeRowName).text = name

        val arrow = row.findViewById<ImageView>(R.id.eeRowArrow)
        val body = row.findViewById<View>(R.id.eeRowBody)
        row.findViewById<View>(R.id.eeRowHeader).setOnClickListener {
            val open = body.visibility != View.VISIBLE
            body.visibility = if (open) View.VISIBLE else View.GONE
            arrow.animate().rotation(if (open) 0f else -90f).setDuration(150).start()
        }

        var on = true
        val eye = row.findViewById<ImageButton>(R.id.eeRowEye)
        eye.setOnClickListener {
            on = !on
            eye.setImageResource(if (on) R.drawable.ic_eye else R.drawable.ic_eye_off)
            row.alpha = if (on) 1f else 0.5f
        }
        list.addView(row)
    }

    companion object {
        const val EXTRA_TITLE = "effect_title"
    }
}
