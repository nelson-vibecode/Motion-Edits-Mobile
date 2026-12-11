package com.edition.mynative.movemotion

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/** Linha com interruptor (ex.: Máscara para Camada). */
class ToggleRowView(context: Context, title: String, checked: Boolean) : LinearLayout(context) {
    var onToggle: (Boolean) -> Unit = {}

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val d = resources.displayMetrics.density
        addView(TextView(context).apply {
            text = title
            textSize = 17f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding((8 * d).toInt(), 0, 0, 0)
        }, LayoutParams(0, -2, 1f))
        val sw = Switch(context).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, v -> onToggle(v) }
        }
        addView(sw, LayoutParams(-2, -2).apply { marginEnd = (10 * d).toInt() })
        layoutParams = LayoutParams(-1, (52 * d).toInt())
    }
}
