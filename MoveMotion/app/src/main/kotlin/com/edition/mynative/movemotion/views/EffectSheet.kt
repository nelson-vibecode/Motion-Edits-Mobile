package com.edition.mynative.movemotion

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Pop-up inferior de um efeito: prévia animada, nome, descrição, etiquetas e a lista de configurações
 * (padrão + predefinições, cada uma com estrela de favorito). Sobe de baixo; fecha pelo X, tocando fora,
 * arrastando para baixo ou pelo botão voltar (a tela chama [hide]).
 */
class EffectSheet(context: Context) : FrameLayout(context) {

    private val d = resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()
    private val prefs = context.getSharedPreferences("effect_prefs", Context.MODE_PRIVATE)

    private val purple = 0xFFC25BFF.toInt()
    private val cyan = 0xFF3CE0FF.toInt()

    private val panelH = (resources.displayMetrics.heightPixels * 0.82f).toInt()
    private var bottomInset = 0

    var showing = false
        private set

    private val scrim = View(context).apply {
        setBackgroundColor(0xCC05030D.toInt())
        alpha = 0f
        setOnClickListener { hide() }
    }

    private val panel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        isClickable = true
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF1F1438.toInt(), 0xFF110A23.toInt())
        ).apply {
            val r = 26f * d
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
    }

    private val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(2), dp(20), dp(24))
    }

    init {
        visibility = GONE
        isClickable = true
        addView(scrim, LayoutParams(-1, -1))
        addView(panel, LayoutParams(-1, panelH, Gravity.BOTTOM))

        // fio neon no topo
        panel.addView(View(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0x00C25BFF, purple, cyan, 0x003CE0FF)
            )
        }, LinearLayout.LayoutParams(-1, dp(1)))

        panel.addView(buildHeader(), LinearLayout.LayoutParams(-1, dp(56)))
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            addView(content, LayoutParams(-1, -2))
        }
        panel.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    /** X para fechar, alça no meio e "Guia" na ponta; arrastar o cabeçalho para baixo fecha o pop-up. */
    private fun buildHeader(): View {
        val h = FrameLayout(context)
        val handle = View(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = 2f * d
                setColor(0x55FFFFFF)
            }
        }
        h.addView(handle, LayoutParams(dp(40), dp(4), Gravity.CENTER_HORIZONTAL or Gravity.TOP).apply { topMargin = dp(8) })
        val close = TextView(context).apply {
            text = "✕"
            textSize = 21f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            contentDescription = context.getString(R.string.close_panel)
            setOnClickListener { hide() }
        }
        h.addView(close, LayoutParams(dp(56), dp(56), Gravity.START or Gravity.BOTTOM))
        val guide = TextView(context).apply {
            text = "Guia"
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(cyan)
            gravity = Gravity.CENTER
            setPadding(dp(14), 0, dp(14), 0)
            background = GradientDrawable().apply {
                cornerRadius = 18f * d
                setStroke(dp(1), 0x883CE0FF.toInt())
            }
            setOnClickListener { Toast.makeText(context, "Guia: em breve", Toast.LENGTH_SHORT).show() }
        }
        h.addView(guide, LayoutParams(-2, dp(34), Gravity.END or Gravity.BOTTOM).apply {
            marginEnd = dp(16)
            bottomMargin = dp(10)
        })

        var downY = 0f
        h.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = e.rawY
                    panel.animate().cancel()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    panel.translationY = max(0f, e.rawY - downY)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (panel.translationY > panelH * 0.22f) hide()
                    else panel.animate().translationY(0f).setDuration(180).setInterpolator(DecelerateInterpolator()).start()
                    true
                }
                else -> false
            }
        }
        return h
    }

    fun setBottomInset(px: Int) {
        bottomInset = px
        content.setPadding(dp(20), dp(2), dp(20), dp(24) + px)
    }

    fun show(item: EffectItem) {
        if (showing) return
        showing = true
        buildContent(item)
        visibility = VISIBLE
        scrim.animate().cancel()
        panel.animate().cancel()
        scrim.alpha = 0f
        panel.translationY = panelH.toFloat()
        scrim.animate().alpha(1f).setDuration(220).start()
        panel.animate().translationY(0f).setDuration(300).setInterpolator(DecelerateInterpolator(1.6f)).start()
    }

    fun hide() {
        if (!showing) return
        showing = false
        scrim.animate().alpha(0f).setDuration(200).start()
        panel.animate().translationY(panelH.toFloat()).setDuration(230).setInterpolator(AccelerateInterpolator())
            .withEndAction {
                if (!showing) {
                    visibility = GONE
                    content.removeAllViews() // solta a animação da prévia
                }
            }.start()
    }

    private fun buildContent(item: EffectItem) {
        content.removeAllViews()

        content.addView(DisplaceDemoView(context), LinearLayout.LayoutParams(-1, dp(150)).apply {
            topMargin = dp(4)
            bottomMargin = dp(18)
        })

        content.addView(TextView(context).apply {
            text = item.title
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(0xFFFFFFFF.toInt())
        }, LinearLayout.LayoutParams(-1, -2))
        content.addView(TextView(context).apply {
            text = item.english
            textSize = 16f
            setTextColor(0xFFB9A8E8.toInt())
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        content.addView(TextView(context).apply {
            text = item.description
            textSize = 15f
            setLineSpacing(0f, 1.1f)
            setTextColor(0xFFDAD3EE.toInt())
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        val chips = ChipFlow(context, dp(8), dp(8))
        item.tags.forEach { tag ->
            chips.addView(TextView(context).apply {
                text = tag
                textSize = 13.5f
                setTextColor(0xFFE6DDFF.toInt())
                setPadding(dp(14), dp(7), dp(14), dp(7))
                background = GradientDrawable().apply {
                    cornerRadius = 20f * d
                    setColor(0x331F1240)
                    setStroke(dp(1), 0x66C25BFF)
                }
            })
        }
        content.addView(chips, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        content.addView(row(item, null, "Configurações padrão", null, "default"), LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(20)
        })
        item.presets.forEach { p ->
            content.addView(row(item, p, p.name, p.tag, p.id), LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(8)
            })
        }
    }

    /** Linha da lista: "+" para usar, nome (com etiqueta pequena em cima) e estrela de favorito. */
    private fun row(item: EffectItem, preset: EffectPreset?, name: String, tag: String?, key: String): View {
        val favKey = item.id + ":" + key
        val bg = GradientDrawable().apply {
            cornerRadius = 14f * d
            setColor(0xFF2A2145.toInt())
        }
        val r = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), bg, null)
            minimumHeight = dp(64)
            setOnClickListener {
                // devolve a escolha ao editor: ele abre o painel de efeitos sobre o preview normal
                (context as? android.app.Activity)?.let { a ->
                    a.setResult(
                        android.app.Activity.RESULT_OK,
                        android.content.Intent()
                            .putExtra("effect_id", item.id)
                            .putExtra("effect_title", item.title)
                            .putExtra("effect_preset", preset?.id ?: "default")
                    )
                    a.finish()
                }
                hide()
            }
        }
        r.addView(TextView(context).apply {
            text = "+"
            textSize = 30f
            setTextColor(if (preset == null) purple else cyan)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(dp(52), -1))

        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }
        if (tag != null) {
            texts.addView(TextView(context).apply {
                text = tag
                textSize = 11f
                letterSpacing = 0.06f
                setTextColor(0xFFB9A8E8.toInt())
            })
        }
        texts.addView(TextView(context).apply {
            text = name
            textSize = 17f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(0xFFFFFFFF.toInt())
        })
        r.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))

        r.addView(View(context).apply { setBackgroundColor(0x33FFFFFF) }, LinearLayout.LayoutParams(dp(1), dp(36)))

        val star = TextView(context).apply {
            textSize = 26f
            gravity = Gravity.CENTER
            contentDescription = "Favoritar"
        }
        fun paint() {
            val fav = prefs.getStringSet(FAV_KEY, emptySet())?.contains(favKey) == true
            star.text = if (fav) "★" else "☆"
            star.setTextColor(if (fav) 0xFFFFD35B.toInt() else 0xFFB9B2D0.toInt())
        }
        paint()
        star.setOnClickListener {
            val set = HashSet(prefs.getStringSet(FAV_KEY, emptySet()) ?: emptySet())
            if (!set.add(favKey)) set.remove(favKey)
            prefs.edit().putStringSet(FAV_KEY, set).apply()
            paint()
        }
        r.addView(star, LinearLayout.LayoutParams(dp(56), -1))
        return r
    }

    private companion object {
        const val FAV_KEY = "favorites"
    }
}

/** Quebra os filhos em linhas, como texto: etiquetas que não cabem descem para a linha de baixo. */
class ChipFlow(context: Context, private val hGap: Int, private val vGap: Int) : ViewGroup(context) {

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val maxW = MeasureSpec.getSize(widthSpec)
        var x = 0
        var y = 0
        var lineH = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            c.measure(MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            if (x > 0 && x + c.measuredWidth > maxW) {
                x = 0
                y += lineH + vGap
                lineH = 0
            }
            x += c.measuredWidth + hGap
            lineH = max(lineH, c.measuredHeight)
        }
        setMeasuredDimension(maxW, y + lineH)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val maxW = r - l
        var x = 0
        var y = 0
        var lineH = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (x > 0 && x + c.measuredWidth > maxW) {
                x = 0
                y += lineH + vGap
                lineH = 0
            }
            c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
            x += c.measuredWidth + hGap
            lineH = max(lineH, c.measuredHeight)
        }
    }
}

/**
 * Prévia animada do Deslocamento aleatório: a camada (quadrado) passeia sozinha, sem pulos, por posições
 * sorteadas, deixando um rastro; o contorno pontilhado marca de onde ela saiu.
 */
class DisplaceDemoView(context: Context) : View(context) {

    private val d = resources.displayMetrics.density
    private val rnd = Random(11)
    private val ph = FloatArray(4) { rnd.nextFloat() * 6.283f }
    private var time = 0f
    private var last = 0L

    private val stage = RectF()
    private val rect = RectF()
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val grid = Paint().apply {
        color = 0x14FFFFFF
        strokeWidth = 1f * d
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    private val trailN = 16
    private val tx = FloatArray(trailN)
    private val ty = FloatArray(trailN)
    private var trailCount = 0
    private var trailHead = 0

    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1000
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            val now = System.nanoTime()
            if (last != 0L) time += ((now - last) / 1_000_000_000f).coerceAtMost(0.05f)
            last = now
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        last = 0L
        if (!anim.isStarted) anim.start()
    }

    override fun onDetachedFromWindow() {
        anim.cancel()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        stage.set(0f, 0f, w.toFloat(), h.toFloat())
        bg.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF1A1030.toInt(), 0xFF0D0720.toInt(), Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        val round = 18f * d
        c.drawRoundRect(stage, round, round, bg)

        // grade discreta
        val step = 24f * d
        var gx = step
        while (gx < width) {
            c.drawLine(gx, 0f, gx, height.toFloat(), grid)
            gx += step
        }
        var gy = step
        while (gy < height) {
            c.drawLine(0f, gy, width.toFloat(), gy, grid)
            gy += step
        }

        val sq = min(width, height) * 0.30f
        val cx0 = width / 2f
        val cy0 = height / 2f
        val ax = (width / 2f - sq * 0.8f) * 0.9f
        val ay = (height / 2f - sq * 0.8f) * 0.9f
        val px = cx0 + ax * (0.62f * sin(0.85f * time + ph[0]) + 0.38f * sin(2.05f * time + ph[1]))
        val py = cy0 + ay * (0.62f * sin(0.70f * time + ph[2]) + 0.38f * sin(1.90f * time + ph[3]))

        // guarda o rastro (um ponto por quadro)
        tx[trailHead] = px
        ty[trailHead] = py
        trailHead = (trailHead + 1) % trailN
        if (trailCount < trailN) trailCount++

        // posição original: contorno pontilhado
        line.pathEffect = DashPathEffect(floatArrayOf(4f * d, 4f * d), 0f)
        line.strokeWidth = 1.2f * d
        line.color = 0x66FFFFFF
        rect.set(cx0 - sq / 2f, cy0 - sq / 2f, cx0 + sq / 2f, cy0 + sq / 2f)
        c.drawRoundRect(rect, sq * 0.22f, sq * 0.22f, line)
        line.pathEffect = null

        // rastro: do mais antigo (pequeno e fraco) ao mais novo
        fill.style = Paint.Style.FILL
        for (k in 0 until trailCount) {
            val idx = (trailHead - trailCount + k + trailN * 2) % trailN
            val f = (k + 1f) / trailCount
            fill.color = (0xFF3CE0FF.toInt() and 0xFFFFFF) or ((120 * f * f).toInt().coerceIn(0, 255) shl 24)
            c.drawCircle(tx[idx], ty[idx], sq * 0.10f * (0.4f + 0.6f * f), fill)
        }

        // a camada
        rect.set(px - sq / 2f, py - sq / 2f, px + sq / 2f, py + sq / 2f)
        fill.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom, 0xFFC25BFF.toInt(), 0xFF3CE0FF.toInt(), Shader.TileMode.CLAMP
        )
        c.drawRoundRect(rect, sq * 0.22f, sq * 0.22f, fill)
        fill.shader = null
        line.strokeWidth = 1.4f * d
        line.color = 0xCCFFFFFF.toInt()
        c.drawRoundRect(rect, sq * 0.22f, sq * 0.22f, line)
    }
}
