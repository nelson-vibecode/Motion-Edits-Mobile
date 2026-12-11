package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/** Linha de propriedade com opções (ex.: Eixo: X | Y | X,Y | X,-Y): um nome e botões lado a lado. */
class ChoiceRowView(context: Context, title: String, private val options: List<String>, selected: Int) :
    LinearLayout(context) {

    var onPick: (Int) -> Unit = {}
    private val d = resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()
    private val buttons = ArrayList<TextView>()

    var index = selected
        set(v) {
            field = v
            paint()
        }

    private fun paint() {
        for ((i, b) in buttons.withIndex()) {
            val on = i == index
            b.setTextColor(if (on) 0xFF3DDC97.toInt() else 0xFFFFFFFF.toInt())
            b.background = GradientDrawable().apply {
                cornerRadius = 10f * d
                setColor(if (on) 0xFF454B72.toInt() else 0xFF343A5C.toInt())
            }
        }
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(TextView(context).apply {
            text = title
            textSize = 14f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), 0, dp(8), 0)
        }, LayoutParams(dp(60), dp(52)))
        for ((i, name) in options.withIndex()) {
            val b = TextView(context).apply {
                text = name
                textSize = 15f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                gravity = Gravity.CENTER
                setOnClickListener {
                    index = i
                    onPick(i)
                }
            }
            buttons.add(b)
            addView(b, LayoutParams(0, dp(48), 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
        }
        paint()
        layoutParams = LayoutParams(-1, dp(56))
    }
}
