package com.edition.mynative.movemotion

import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.OnBackPressedCallback
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Tela de Efeitos: separada do editor (o editor pausa o preview ao sair e volta pronto ao fechar esta tela),
 * então escolher efeitos nunca disputa processamento com o preview tocando. Por enquanto só tem o fundo
 * animado, o título "Efeitos" e as categorias; os efeitos entram aos poucos (veja [EffectCatalog]). Fecha pelo X ou pelo botão voltar.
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
            textSize = 20f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
            setTextColor(0xFFFFFFFF.toInt())
            // brilho neon em volta das letras
            setShadowLayer(dp(8).toFloat(), 0f, 0f, 0xFFC25BFF.toInt())
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }

        // ---- Barra de título fixa no topo: ‹ voltar | título | ✕ fechar ----
        val bar = FrameLayout(this).apply {
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF140B28.toInt(), 0xFF0C0716.toInt())
            )
            elevation = dp(6).toFloat()
        }
        // fio neon na base da barra
        val barLine = android.view.View(this).apply {
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0x00C25BFF, 0xFFC25BFF.toInt(), 0xFF3CE0FF.toInt(), 0x003CE0FF)
            )
        }
        val barLp = FrameLayout.LayoutParams(-1, dp(56), Gravity.TOP)
        val titleLp = FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL)
        titleLp.marginStart = dp(60)
        titleLp.marginEnd = dp(60)
        bar.addView(title, titleLp)
        bar.addView(barLine, FrameLayout.LayoutParams(-1, dp(1), Gravity.BOTTOM))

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
        bar.addView(close, FrameLayout.LayoutParams(dp(52), dp(56), Gravity.END or Gravity.CENTER_VERTICAL).apply {
            marginEnd = dp(4)
        })

        // ---- Lista de categorias: grade de 2 colunas ----
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val cards = ArrayList<EffectCategoryCard>()
        val cats = EffectCategory.values()
        var i = 0
        while (i < cats.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (k in 0..1) {
                val cat = cats.getOrNull(i + k) ?: continue
                val card = EffectCategoryCard(this, cat)
                cards.add(card)
                val lp = LinearLayout.LayoutParams(0, dp(96), 1f)
                lp.setMargins(dp(4), dp(4), dp(4), dp(4))
                row.addView(card, lp)
            }
            list.addView(row, LinearLayout.LayoutParams(-1, -2))
            i += 2
        }
        val scroll = ScrollView(this).apply {
            clipToPadding = true
            isVerticalScrollBarEnabled = false
            overScrollMode = android.view.View.OVER_SCROLL_NEVER
            addView(list, FrameLayout.LayoutParams(-1, -2))
        }
        root.addView(scroll, 1, FrameLayout.LayoutParams(-1, -1))

        val sheet = EffectSheet(this)

        // ---- Página de uma categoria: cabeçalho, descrição e os efeitos dela (ou o aviso) ----
        var swipe: ((Int) -> Unit)? = null
        val detector = android.view.GestureDetector(this, object : android.view.GestureDetector.SimpleOnGestureListener() {
            override fun onFling(
                e1: android.view.MotionEvent?, e2: android.view.MotionEvent, vx: Float, vy: Float
            ): Boolean {
                if (e1 == null) return false
                val dx = e2.x - e1.x
                val dy = e2.y - e1.y
                if (kotlin.math.abs(dx) > dp(70) && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.5f &&
                    kotlin.math.abs(vx) > dp(300)
                ) {
                    // dedo para a esquerda = próxima categoria; para a direita = anterior
                    swipe?.invoke(if (dx < 0) 1 else -1)
                    return true
                }
                return false
            }
        })
        val detail = object : FrameLayout(this) {
            override fun onInterceptTouchEvent(ev: android.view.MotionEvent): Boolean {
                detector.onTouchEvent(ev)
                return false
            }

            override fun onTouchEvent(ev: android.view.MotionEvent): Boolean {
                detector.onTouchEvent(ev)
                return true
            }
        }.apply { visibility = android.view.View.GONE }
        val detailBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        // a página da categoria rola na vertical (categorias com muitos efeitos, como Distorção)
        val detailScroll = ScrollView(this).apply {
            clipToPadding = true
            isVerticalScrollBarEnabled = false
            overScrollMode = android.view.View.OVER_SCROLL_NEVER
            addView(detailBox, FrameLayout.LayoutParams(-1, -2))
        }
        detail.addView(detailScroll, FrameLayout.LayoutParams(-1, -1))
        root.addView(detail, 2, FrameLayout.LayoutParams(-1, -1))

        val back = TextView(this).apply {
            text = "‹"
            textSize = 34f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            visibility = android.view.View.GONE
            contentDescription = getString(R.string.close_panel)
        }
        bar.addView(back, FrameLayout.LayoutParams(dp(52), dp(56), Gravity.START or Gravity.CENTER_VERTICAL).apply {
            marginStart = dp(4)
        })
        // a barra vai por cima da lista (depois dos outros): rolar a lista passa por baixo dela
        root.addView(bar, barLp)
        // pop-up inferior de um efeito: por cima de tudo
        root.addView(sheet, FrameLayout.LayoutParams(-1, -1))

        var inDetail = false
        fun showList() {
            inDetail = false
            detail.visibility = android.view.View.GONE
            back.visibility = android.view.View.GONE
            scroll.visibility = android.view.View.VISIBLE
            title.setText(R.string.tool_effects)
            title.alpha = 0f
            title.translationY = dp(6).toFloat()
            title.animate().alpha(1f).translationY(0f).setDuration(240).start()
        }
        var current = -1
        val dots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }

        /** Monta a página da categoria [cat] (cabeçalho, descrição, aviso e a fileira de pontos). */
        fun populate(cat: EffectCategory) {
            current = cat.ordinal
            detailScroll.scrollTo(0, 0)
            detailBox.removeAllViews()
            val banner = EffectCategoryCard(this, cat)
            detailBox.addView(banner, LinearLayout.LayoutParams(-1, dp(150)).apply { setMargins(dp(4), 0, dp(4), dp(18)) })
            detailBox.addView(TextView(this).apply {
                text = cat.hint
                textSize = 16f
                setTextColor(0xFFE6E0F5.toInt())
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), 0, dp(12), dp(10)) })
            val items = EffectCatalog.items(cat)
            if (items.isEmpty()) {
                detailBox.addView(TextView(this).apply {
                    text = "Os efeitos desta categoria chegam em breve."
                    textSize = 14f
                    setTextColor(0xFF9E96B8.toInt())
                    gravity = Gravity.CENTER
                }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), 0, dp(12), dp(22)) })
            } else {
                // efeitos da categoria: grade de 2 colunas
                var k = 0
                while (k < items.size) {
                    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    for (j in 0..1) {
                        val item = items.getOrNull(k + j)
                        if (item == null) {
                            row.addView(android.view.View(this), LinearLayout.LayoutParams(0, dp(132), 1f))
                            continue
                        }
                        val cell = EffectItemView(this, item)
                        cell.setOnClickListener { sheet.show(item) }
                        row.addView(cell, LinearLayout.LayoutParams(0, dp(132), 1f).apply {
                            setMargins(dp(4), dp(4), dp(4), dp(4))
                        })
                    }
                    detailBox.addView(row, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(4), 0, dp(4), dp(14)) })
                    k += 2
                }
            }
            // pontos: mostram em qual das categorias você está; o ponto atual é uma pílula neon
            dots.removeAllViews()
            for (k in cats.indices) {
                val on = k == current
                val dot = android.view.View(this).apply {
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = dp(4).toFloat()
                        setColor(if (on) 0xFFC25BFF.toInt() else 0x55FFFFFF)
                    }
                }
                dots.addView(dot, LinearLayout.LayoutParams(if (on) dp(20) else dp(8), dp(8)).apply {
                    setMargins(dp(3), 0, dp(3), 0)
                })
            }
            (dots.parent as? android.view.ViewGroup)?.removeView(dots)
            detailBox.addView(dots, LinearLayout.LayoutParams(-1, -2))
            detailBox.addView(TextView(this).apply {
                text = "‹  deslize para os lados para trocar de categoria  ›"
                textSize = 12f
                setTextColor(0xFF8D84AA.toInt())
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(10), dp(12), 0) })
            title.text = cat.title
            title.alpha = 0f
            title.translationY = dp(6).toFloat()
            title.animate().alpha(1f).translationY(0f).setDuration(240).start()
        }

        fun showCategory(cat: EffectCategory) {
            inDetail = true
            detailBox.animate().cancel()
            detailBox.translationX = 0f
            detailBox.alpha = 1f
            populate(cat)
            scroll.visibility = android.view.View.GONE
            detail.visibility = android.view.View.VISIBLE
            back.visibility = android.view.View.VISIBLE
        }

        // deslizar para os lados: a página sai para um lado e a vizinha entra pelo outro
        swipe = { delta ->
            val n = current + delta
            val shift = dp(90).toFloat() * delta
            detailBox.animate().cancel()
            if (n < 0 || n >= cats.size) {
                // fim da fila: um empurrãozinho mostra que não há mais para esse lado
                detailBox.animate().translationX(-shift * 0.3f).setDuration(90).withEndAction {
                    detailBox.animate().translationX(0f).setDuration(140).start()
                }.start()
            } else {
                detailBox.animate().translationX(-shift).alpha(0f).setDuration(110).withEndAction {
                    populate(cats[n])
                    detailBox.translationX = shift
                    detailBox.animate().translationX(0f).alpha(1f).setDuration(170).start()
                    detailBox.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                }.start()
            }
        }
        cards.forEach { c -> c.setOnClickListener { showCategory(c.category) } }
        back.setOnClickListener { showList() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    sheet.showing -> sheet.hide()
                    inDetail -> showList()
                    else -> finish()
                }
            }
        })

        setContentView(root)

        // com a tela de ponta a ponta, empurra o título e o X para baixo da barra de status
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.systemBars()).top
            // a barra cresce para baixo da barra de status; título e botões ficam na parte de baixo dela
            bar.setPadding(0, top, 0, 0)
            barLp.height = dp(56) + top
            bar.layoutParams = barLp
            val bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            sheet.setBottomInset(bottom)
            scroll.setPadding(dp(10), top + dp(56) + dp(12), dp(10), bottom + dp(24))
            detailScroll.setPadding(dp(10), top + dp(56) + dp(12), dp(10), bottom + dp(24))
            insets
        }

        // entrada: o título aparece subindo
        title.alpha = 0f
        title.translationY = dp(8).toFloat()
        title.animate().alpha(1f).translationY(0f).setStartDelay(100).setDuration(350).start()

        // entrada dos cartões: sobem e aparecem um depois do outro
        cards.forEachIndexed { idx, c ->
            c.alpha = 0f
            c.translationY = dp(18).toFloat()
            c.animate().alpha(1f).translationY(0f).setStartDelay(220L + idx * 45L).setDuration(320).start()
        }
    }
}
