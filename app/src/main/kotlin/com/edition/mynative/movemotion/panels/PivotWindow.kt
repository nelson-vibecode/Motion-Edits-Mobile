package com.edition.mynative.movemotion

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.max
import kotlin.math.min

/**
 * Janela flutuante do Pivot Tail: fica por cima de tudo, arrasta-se pelo cabeçalho e muda de tamanho
 * pelo canto de baixo à direita. Dentro tem a [PivotPadView] grande; os botões Início/Fim escolhem a ponta
 * que o dedo move e o X fecha a janela. Tamanho e lugar ficam lembrados enquanto o app estiver aberto.
 */
class PivotWindow(
    private val activity: AppCompatActivity,
    /** Ponto [which] (0 = início, 1 = fim) foi para as frações dadas. */
    private val onMove: (which: Int, fx: Float, fy: Float) -> Unit,
    /** Dedo levantado depois de arrastar um ponto. */
    private val onEnd: () -> Unit,
    /** A janela foi fechada pelo X. */
    private val onClosed: () -> Unit
) {
    private val density = activity.resources.displayMetrics.density
    private val host: ViewGroup = activity.findViewById(android.R.id.content)
    private val pad = PivotPadView(activity)
    private val btnStart = TextView(activity)
    private val btnEnd = TextView(activity)
    private val root = FrameLayout(activity)

    val isShown: Boolean get() = root.parent != null

    private fun dp(v: Int) = (v * density).toInt()

    init {
        root.background = GradientDrawable().apply {
            cornerRadius = 14f * density
            setColor(0xFF1E1238.toInt())
            setStroke(dp(1), 0xFF5A4A80.toInt())
        }
        root.elevation = 24f * density
        root.isClickable = true // não deixa o toque passar para o preview

        val col = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        root.addView(col, FrameLayout.LayoutParams(-1, -1))

        // cabeçalho: arrastar aqui move a janela
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(4), 0)
        }
        col.addView(header, LinearLayout.LayoutParams(-1, dp(44)))

        fun chip(tv: TextView, label: Int, which: Int) {
            tv.setText(label)
            tv.textSize = 12f
            tv.gravity = Gravity.CENTER
            tv.setPadding(dp(12), 0, dp(12), 0)
            tv.setOnClickListener { choose(which) }
            header.addView(tv, LinearLayout.LayoutParams(-2, dp(30)).apply { marginEnd = dp(6) })
        }
        chip(btnStart, R.string.tf_pivot_start, 0)
        chip(btnEnd, R.string.tf_pivot_end, 1)
        header.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
        val close = TextView(activity).apply {
            text = "✕"
            textSize = 18f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            setOnClickListener {
                hide()
                onClosed()
            }
        }
        header.addView(close, LinearLayout.LayoutParams(dp(44), dp(44)))

        col.addView(pad, LinearLayout.LayoutParams(-1, 0, 1f).apply {
            setMargins(dp(8), 0, dp(8), dp(8))
        })

        // canto de baixo à direita: arrastar muda o tamanho
        val grip = TextView(activity).apply {
            text = "◢"
            textSize = 20f
            setTextColor(0xFFB5A8D8.toInt())
            gravity = Gravity.CENTER
        }
        root.addView(grip, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.BOTTOM or Gravity.END))

        var lastX = 0f
        var lastY = 0f
        header.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = e.rawX
                    lastY = e.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    place(posX + (e.rawX - lastX).toInt(), posY + (e.rawY - lastY).toInt(), sizeW, sizeH)
                    lastX = e.rawX
                    lastY = e.rawY
                    true
                }
                else -> true
            }
        }
        grip.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = e.rawX
                    lastY = e.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    place(posX, posY, sizeW + (e.rawX - lastX).toInt(), sizeH + (e.rawY - lastY).toInt())
                    lastX = e.rawX
                    lastY = e.rawY
                    true
                }
                else -> true
            }
        }

        pad.onMove = { which, fx, fy -> onMove(which, fx, fy) }
        pad.onEnd = { onEnd() }
        choose(0)
    }

    private fun choose(which: Int) {
        pad.active = which
        fun style(tv: TextView, on: Boolean, color: Int) {
            tv.background = GradientDrawable().apply {
                cornerRadius = 10f * density
                setColor(if (on) color else 0xFF150C24.toInt())
                setStroke(dp(1), if (on) color else 0xFF5A4A80.toInt())
            }
            tv.setTextColor(0xFFFFFFFF.toInt())
        }
        style(btnStart, which == 0, 0xFF1DA777.toInt())
        style(btnEnd, which == 1, 0xFF0B6B4A.toInt())
    }

    /** Muda posição/tamanho respeitando mínimo e a área da tela. */
    private fun place(x: Int, y: Int, w: Int, h: Int) {
        val maxW = host.width.takeIf { it > 0 } ?: activity.resources.displayMetrics.widthPixels
        val maxH = host.height.takeIf { it > 0 } ?: activity.resources.displayMetrics.heightPixels
        sizeW = w.coerceIn(dp(190), maxW)
        sizeH = h.coerceIn(dp(210), maxH)
        posX = x.coerceIn(0, max(0, maxW - sizeW))
        posY = y.coerceIn(0, max(0, maxH - sizeH))
        val lp = root.layoutParams as? FrameLayout.LayoutParams ?: return
        lp.width = sizeW
        lp.height = sizeH
        lp.gravity = Gravity.TOP or Gravity.START
        lp.leftMargin = posX
        lp.topMargin = posY
        root.layoutParams = lp
    }

    fun show() {
        if (isShown) return
        if (sizeW == 0) {
            // primeira vez: janela grande, no meio de cima da tela
            val dm = activity.resources.displayMetrics
            sizeW = min(dp(300), dm.widthPixels - dp(24))
            sizeH = min(dp(330), dm.heightPixels / 2)
            posX = (dm.widthPixels - sizeW) / 2
            posY = dp(70)
        }
        host.addView(root, FrameLayout.LayoutParams(sizeW, sizeH))
        place(posX, posY, sizeW, sizeH)
    }

    fun hide() {
        (root.parent as? ViewGroup)?.removeView(root)
    }

    fun setState(bw: Float, bh: Float, sx: Float, sy: Float, ex: Float, ey: Float) {
        pad.setState(bw, bh, sx, sy, ex, ey)
    }

    private companion object {
        // lembrados entre aberturas
        var sizeW = 0
        var sizeH = 0
        var posX = 0
        var posY = 0
    }
}
