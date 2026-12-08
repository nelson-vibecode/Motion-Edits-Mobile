package com.edition.mynative.movemotion

import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity

/**
 * Janela de Efeitos: cobre a tela com um fundo animado e o título "Efeitos". Ainda está vazia de propósito
 * (os efeitos vão entrar aqui depois). Fecha pelo X ou pelo botão voltar.
 */
class EffectsWindow(private val activity: AppCompatActivity) {
    private val density = activity.resources.displayMetrics.density
    private val host: ViewGroup = activity.findViewById(android.R.id.content)
    private val root = FrameLayout(activity)
    private val title = TextView(activity)

    val isShown: Boolean get() = root.parent != null

    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = hide()
    }

    private fun dp(v: Int) = (v * density).toInt()

    init {
        root.isClickable = true // não deixa o toque passar para a edição atrás
        root.addView(EffectsBackdropView(activity), FrameLayout.LayoutParams(-1, -1))

        title.apply {
            setText(R.string.tool_effects)
            textSize = 32f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.14f
            setTextColor(0xFFFFFFFF.toInt())
            // brilho neon em volta das letras
            setShadowLayer(dp(14).toFloat(), 0f, 0f, 0xFFC25BFF.toInt())
            gravity = Gravity.CENTER
        }
        root.addView(
            title,
            FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(72) }
        )

        val close = TextView(activity).apply {
            text = "✕"
            textSize = 22f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            contentDescription = activity.getString(R.string.close_panel)
            setOnClickListener { hide() }
        }
        root.addView(
            close,
            FrameLayout.LayoutParams(dp(52), dp(52), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(36)
                marginEnd = dp(10)
            }
        )
        activity.onBackPressedDispatcher.addCallback(activity, backCallback)
    }

    fun show() {
        if (isShown) return
        host.addView(root, FrameLayout.LayoutParams(-1, -1))
        backCallback.isEnabled = true
        // entrada: a janela aparece e o título sobe suave
        root.alpha = 0f
        title.alpha = 0f
        title.translationY = dp(24).toFloat()
        root.animate().alpha(1f).setDuration(260).start()
        title.animate().alpha(1f).translationY(0f).setStartDelay(120).setDuration(420).start()
    }

    fun hide() {
        if (!isShown) return
        backCallback.isEnabled = false
        root.animate().alpha(0f).setDuration(180).withEndAction {
            (root.parent as? ViewGroup)?.removeView(root)
        }.start()
    }
}
