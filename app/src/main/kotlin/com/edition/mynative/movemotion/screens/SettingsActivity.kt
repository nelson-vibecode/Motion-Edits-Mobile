package com.edition.mynative.movemotion

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.edition.mynative.movemotion.engine.CpuTopology
import com.edition.mynative.movemotion.engine.FxSettings

/**
 * Configurações do app (aberta pela engrenagem da tela inicial).
 * Por enquanto: quantas threads de CPU o motor de efeitos usa. "Automático" detecta o processador;
 * escolher um número pula a detecção.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var info: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FxSettings.load(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0612"))
        }

        // barra superior: voltar + título
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0B0614"))
            setPadding(dp(6), 0, dp(12), 0)
        }
        val back = ImageButton(this).apply {
            setImageResource(R.drawable.ic_back)
            setBackgroundResource(android.R.color.transparent)
            contentDescription = "Voltar"
            setOnClickListener { finish() }
        }
        bar.addView(back, LinearLayout.LayoutParams(dp(44), dp(48)))
        bar.addView(TextView(this).apply {
            text = getString(R.string.settings)
            setTextColor(Color.WHITE)
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
        })
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }

        body.addView(TextView(this).apply {
            text = "Processamento dos efeitos (CPU)"
            setTextColor(Color.WHITE)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
        })
        body.addView(TextView(this).apply {
            text = "Quantas threads (núcleos) o motor de efeitos usa. Em \"Automático\" o app detecta o " +
                "processador e decide sozinho. Escolhendo um número você pula a detecção."
            setTextColor(Color.parseColor("#B0FFFFFF"))
            textSize = 13f
            setPadding(0, dp(4), 0, dp(10))
        })

        val max = CpuTopology.info.cores.coerceIn(1, 8)
        val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val ids = HashMap<Int, Int>()

        fun addOption(label: String, value: Int) {
            val rb = RadioButton(this).apply {
                id = View.generateViewId()
                text = label
                setTextColor(Color.WHITE)
                textSize = 15f
                buttonTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#B366F0"))
                setPadding(dp(8), dp(10), dp(8), dp(10))
            }
            ids[rb.id] = value
            group.addView(rb, RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            if (FxSettings.threads == value) rb.isChecked = true
        }

        addOption("Automático (recomendado)", 0)
        for (n in 1..max) addOption(if (n == 1) "1 thread" else "$n threads", n)
        body.addView(group)

        info = TextView(this).apply {
            setTextColor(Color.parseColor("#80FFFFFF"))
            textSize = 12f
            setPadding(0, dp(14), 0, 0)
        }
        body.addView(info)
        refreshInfo()

        group.setOnCheckedChangeListener { _, checkedId ->
            val v = ids[checkedId] ?: return@setOnCheckedChangeListener
            if (v != FxSettings.threads) {
                FxSettings.save(this, v)
                refreshInfo()
            }
        }

        // resolução adaptativa no play
        body.addView(TextView(this).apply {
            text = "Preview ao dar play"
            setTextColor(Color.WHITE)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(24), 0, 0)
        })
        body.addView(android.widget.Switch(this).apply {
            text = "Reduzir pixels sozinho se engasgar"
            setTextColor(Color.WHITE)
            textSize = 15f
            isChecked = FxSettings.adaptiveRes
            setPadding(0, dp(10), 0, dp(4))
            setOnCheckedChangeListener { _, on -> FxSettings.saveAdaptive(this@SettingsActivity, on) }
        })
        body.addView(TextView(this).apply {
            text = "Só durante o play: se o aparelho não acompanhar, o preview desenha com menos pixels e " +
                "volta à resolução escolhida ao pausar. Não muda o projeto nem a exportação. Desligado, " +
                "o preview fica sempre na resolução que você escolheu."
            setTextColor(Color.parseColor("#80FFFFFF"))
            textSize = 12f
        })

        body.addView(TextView(this).apply {
            text = "Registro de erros"
            setTextColor(Color.WHITE)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(24), 0, 0)
        })
        body.addView(TextView(this).apply {
            text = "Se o app travar, o erro fica guardado e abre numa janela para você ler e copiar. " +
                "Aqui você vê os registros ou exporta tudo para mandar."
            setTextColor(Color.parseColor("#80FFFFFF"))
            textSize = 12f
            setPadding(0, dp(4), 0, dp(8))
        })
        body.addView(android.widget.Button(this).apply {
            text = "Ver logs"
            setOnClickListener { startActivity(android.content.Intent(this@SettingsActivity, com.edition.mynative.movemotion.debuglog.CrashLogActivity::class.java)) }
        })
        body.addView(android.widget.Button(this).apply {
            text = "Exportar logs"
            setOnClickListener {
                val i = com.edition.mynative.movemotion.debuglog.DebugLog.exportIntent(this@SettingsActivity)
                if (i != null) startActivity(i) else android.widget.Toast.makeText(this@SettingsActivity, "Nenhum travamento registrado", android.widget.Toast.LENGTH_SHORT).show()
            }
        })

        val scroll = ScrollView(this).apply { addView(body) }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun refreshInfo() {
        info.text = "Em uso agora: ${FxSettings.describe()}\n" +
            "Mais threads deixam os efeitos de pixel mais rápidos, mas podem pesar a interface em " +
            "celulares fracos. Se o preview engasgar, tente menos threads."
    }
}
