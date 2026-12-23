package com.edition.mynative.movemotion

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.UnderlineSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** Sobre o app: apresentação, o que mudou (listas que abrem no "+"), informações, licença e a marca. */
class InfoActivity : AppCompatActivity() {

    private val brandUrl = "https://github.com/nelson-vibecode"
    private val youtubeUrl = "https://www.youtube.com/@nelson-vibecode"

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0612"))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            insets
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0B0614"))
            setPadding(dp(6), 0, dp(8), 0)
        }
        bar.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_back)
            setBackgroundResource(android.R.color.transparent)
            contentDescription = "Voltar"
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(44), dp(48)))
        bar.addView(TextView(this).apply {
            text = "Sobre"
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
        })
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))

        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(24))
        }
        scroll.addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // cartão com título, marca e descrição
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.parseColor("#150B24"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#3B1766"))
            }
            setPadding(dp(18), dp(18), dp(18), dp(8))
        }
        col.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        card.addView(TextView(this).apply {
            text = "MoveMotion"
            setTextColor(Color.parseColor("#E36BFF"))
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "2.1"
        } catch (e: Exception) {
            "2.1"
        }
        card.addView(TextView(this).apply {
            text = "Versão $version"
            setTextColor(Color.parseColor("#A58BC7"))
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, dp(6))
        })
        // a marca: abre o GitHub
        val brandText = SpannableString("por nelson-vibecode")
        brandText.setSpan(UnderlineSpan(), 4, brandText.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        card.addView(TextView(this).apply {
            text = brandText
            setTextColor(Color.parseColor("#8EC5FF"))
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(6), dp(8), dp(10))
            setOnClickListener { openLink(brandUrl) }
        })
        val yt = SpannableString("YouTube: @nelson-vibecode")
        yt.setSpan(UnderlineSpan(), 9, yt.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        card.addView(TextView(this).apply {
            text = yt
            setTextColor(Color.parseColor("#FF8A8A"))
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(8), dp(12))
            setOnClickListener { openLink(youtubeUrl) }
        })
        card.addView(TextView(this).apply {
            text = "Editor de animação e vídeo para Android, feito para criar animações com efeitos, " +
                "curvas e keyframes direto no celular. Efeitos rodam na GPU, e muitos funcionam em objetos, " +
                "imagens, vídeos e grupos."
            setTextColor(Color.parseColor("#E9DDF7"))
            textSize = 15f
            setLineSpacing(0f, 1.15f)
            setPadding(0, dp(2), 0, dp(14))
        })

        // atualização pela internet
        val status = TextView(this).apply {
            text = "Build instalado: ${Updater.currentBuild(this@InfoActivity)}"
            setTextColor(Color.parseColor("#A58BC7"))
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(14))
        }
        val upd = android.widget.Button(this).apply {
            text = "Verificar atualização"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#7C3AED"))
                setStroke(dp(1), Color.parseColor("#D63FF0"))
            }
            stateListAnimator = null
        }
        upd.setOnClickListener { checkUpdate(upd, status) }
        card.addView(upd, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)))
        card.addView(status)

        // listas que abrem com "+"
        section(card, "Sobre o app",
            "O MoveMotion nasceu para fazer animação do jeito que eu queria: controle total das curvas, efeitos " +
                "feitos sob medida e um motor que aguenta cenas pesadas no celular.\n\n" +
                "• Camadas de formas, imagens, vídeos e grupos\n" +
                "• Timeline com keyframes e painel de curvas\n" +
                "• Efeitos em categorias (movimento, distorção, desfoque e outros)\n" +
                "• Motor de efeitos nativo em C++ e desenho em OpenGL ES")
        card.addView(View(this).apply { setBackgroundColor(Color.parseColor("#3B1766")) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        card.addView(TextView(this).apply {
            text = "O que mudou na 2.1"
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(2), dp(15), dp(2), dp(2))
        })
        card.addView(TextView(this).apply {
            text = "Toque no + para ver cada novidade"
            setTextColor(Color.parseColor("#A58BC7"))
            textSize = 12f
            setPadding(dp(2), 0, dp(2), dp(8))
        })
        section(card, "   Efeitos (39 em 7 categorias)",
            "• Movimentar/transformar (4): Deslocamento aleatório, Assistência de Escala, Transformação Raster e Oscilar\n" +
                "• Distorção/empenamento (15): onda, ondulação circular, redemoinho, pinçar/saliências, pitada, apertar, " +
                "pixelate, turbulento, espelhar, caleidoscópio, coordenadas polares, azulejos, mudar/girar a peça e fractal\n" +
                "• Desfoque (5): movimento, gaussiano, radial, rotacional e direcional\n" +
                "• Cor e luz (5), Opacidade (2) e Desenho e Borda (1): brilho de borda\n" +
                "• Outros (7): Black Flash, Impacto, Fumaça, Aura amaldiçoada, Cortes, Dissolver e Esticar ponto", sub = true)
        section(card, "   Dissolver e Esticar ponto",
            "• Dissolver: deforme qualquer parte da imagem com o dedo (empurrar, encolher, inchar, girar e restaurar) " +
                "e anime a Quantidade com keyframes\n" +
                "• Esticar ponto: puxa a imagem como massinha a partir de um ponto e um raio", sub = true)
        section(card, "   Área do efeito",
            "• Desenhe onde uma distorção age (laço, caneta Bézier, pincel, varinha, balde e borracha)\n" +
                "• Ímã que gruda no contorno do desenho\n" +
                "• Disfarce automático dos buracos que a onda abre", sub = true)
        section(card, "   Desempenho em aparelho fraco",
            "• O desenho agora usa três shaders: leve (camadas e vídeos sem efeito), com distorção e completo " +
                "(Aura, Fumaça, Rig). Cada camada paga só o que usa\n" +
                "• O app reconhece a GPU do aparelho e começa os efeitos num nível mais econômico quando ela é fraca\n" +
                "• Resolução adaptativa liga sozinha em aparelho fraco (dá para mudar nas configurações)\n" +
                "• Aura amaldiçoada bem mais leve (de 80–96 para 24–32 leituras por ponto)\n" +
                "• Desfoques sem contas pesadas por amostra; borda de vídeo e área desenhada mais rápidas\n" +
                "• Parado e na exportação os efeitos sempre usam a qualidade cheia", sub = true)
        section(card, "   Editor",
            "• Curvar (Pivot Tail) na rotação\n" +
                "• Copiar e colar curva, e relógio para acertar o tempo dos trechos\n" +
                "• Beat Maker e marcas na timeline\n" +
                "• Agulha fora do clipe: esticar o começo ou o fim até ela, ou mover o clipe até a agulha\n" +
                "• Grupos dentro de grupos (até 6 níveis)\n" +
                "• Cor, preenchimento e borda também em imagens e vídeos\n" +
                "• Efeitos também em grupos\n" +
                "• Atualização pelo próprio app (Sobre > Verificar atualização)", sub = true)
        section(card, "   Correções",
            "• Tela Sobre abrindo preta\n" +
                "• Movimento do grupo ficava parado no vídeo exportado\n" +
                "• Preview ficando pequeno ao voltar do segundo plano\n" +
                "• Zoom estranho ao pausar abaixo de 480p (bug dos grupos)\n" +
                "• Distorções funcionando em grupos\n" +
                "• Página das categorias de efeitos com rolagem", sub = true)
        section(card, "Em breve",
            "• Efeitos de analog horror (chiado, VHS, tela de tubo)\n" +
                "• Ondulação (Curl), mapa de deslocamento e efeitos hexagonais\n" +
                "• Mais desfoques")
        section(card, "Informações",
            "Versão: $version\nPacote: $packageName\nFeito com Kotlin, C++ (NDK) e OpenGL ES\n" +
                "Marca: nelson-vibecode\nGitHub: github.com/nelson-vibecode\nYouTube: @nelson-vibecode")
        section(card, "Licença (MIT)",
            "MIT License\n\nCopyright (c) 2026 nelson-vibecode\n\n" +
                "Permission is hereby granted, free of charge, to any person obtaining a copy of this software and " +
                "associated documentation files (the \"Software\"), to deal in the Software without restriction, " +
                "including without limitation the rights to use, copy, modify, merge, publish, distribute, " +
                "sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is " +
                "furnished to do so, subject to the following conditions:\n\n" +
                "The above copyright notice and this permission notice shall be included in all copies or " +
                "substantial portions of the Software.\n\n" +
                "THE SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING " +
                "BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND " +
                "NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, " +
                "DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, " +
                "OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.\n\n" +
                "O app também usa componentes de código aberto sob a licença Apache 2.0: AndroidX, " +
                "Material Components e Kotlin.", last = true)

        // a tela é montada toda por código: sem isto a janela fica vazia (preta)
        setContentView(root)
    }

    private fun checkUpdate(btn: android.widget.Button, status: TextView) {
        btn.isEnabled = false
        status.text = "Procurando versão nova…"
        Updater.check(this) { info, err ->
            btn.isEnabled = true
            if (info == null) {
                status.text = err ?: "Você já está na versão mais nova (build ${Updater.currentBuild(this)})."
                return@check
            }
            status.text = "Versão nova: build ${info.build}"
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Atualização disponível")
                .setMessage("${info.name}\n\nBaixar e instalar agora?")
                .setPositiveButton("Baixar") { _, _ ->
                    btn.isEnabled = false
                    Updater.download(this, info, { p -> status.text = "Baixando… $p%" }) { f ->
                        btn.isEnabled = true
                        if (f == null) {
                            status.text = "O download falhou. Tente de novo."
                        } else if (Updater.install(this, f)) {
                            status.text = "Toque em Instalar na tela do Android."
                        } else {
                            status.text = "Permita instalar apps deste aplicativo e toque em Verificar de novo."
                        }
                    }
                }
                .setNegativeButton("Depois", null)
                .show()
        }
    }

    private fun openLink(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Toast.makeText(this, url, Toast.LENGTH_LONG).show()
        }
    }

    /** Uma linha que abre com "+" e fecha com "−", separada das outras por uma linha fina. */
    private fun section(
        parent: LinearLayout,
        title: String,
        body: String,
        expandedByDefault: Boolean = false,
        last: Boolean = false,
        sub: Boolean = false
    ) {
        parent.addView(View(this).apply { setBackgroundColor(Color.parseColor(if (sub) "#22FFFFFF" else "#3B1766")) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(15), dp(2), dp(15))
            isClickable = true
        }
        head.addView(TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = if (sub) 15f else 17f
            typeface = if (sub) Typeface.DEFAULT else Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val plus = TextView(this).apply {
            text = if (expandedByDefault) "−" else "+"
            setTextColor(Color.parseColor("#D63FF0"))
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
        }
        head.addView(plus)
        val bodyView = TextView(this).apply {
            text = body
            setTextColor(Color.parseColor("#D8C9EA"))
            textSize = 14f
            setLineSpacing(0f, 1.15f)
            setPadding(dp(2), 0, dp(2), dp(14))
            visibility = if (expandedByDefault) View.VISIBLE else View.GONE
        }
        head.setOnClickListener {
            val open = bodyView.visibility != View.VISIBLE
            bodyView.visibility = if (open) View.VISIBLE else View.GONE
            plus.text = if (open) "−" else "+"
        }
        parent.addView(head, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        parent.addView(bodyView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
}
