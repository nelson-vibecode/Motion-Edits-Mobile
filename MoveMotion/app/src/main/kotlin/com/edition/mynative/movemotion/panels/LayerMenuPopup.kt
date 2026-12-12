package com.edition.mynative.movemotion

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.PopupWindow
import android.widget.TextView

/** Item do menu de camadas: ícone, texto, ação ou submenu; desativado fica apagado. */
class LmItem(
    val icon: Int,
    val text: String,
    val enabled: Boolean = true,
    val sub: List<Pair<String, () -> Unit>>? = null,
    val onClick: (() -> Unit)? = null
)

/** Popup escuro com lista de ações (menu do quadrado com +), com submenus marcados com "›". */
class LayerMenuPopup(private val context: Context) {

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    fun show(anchor: View, items: List<LmItem>) {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(0xFF1E1238.toInt())
                cornerRadius = 14f * density
            }
            setPadding(0, dp(6), 0, dp(6))
        }
        val screenW = context.resources.displayMetrics.widthPixels
        val width = minOf(dp(300), screenW - dp(24))
        val popup = PopupWindow(box, width, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            elevation = 14f * density
            isOutsideTouchable = true
        }

        items.forEach { item ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), 0, dp(14), 0)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52))
                alpha = if (item.enabled) 1f else 0.4f
                isEnabled = item.enabled
            }
            row.addView(ImageView(context).apply {
                setImageResource(item.icon)
                layoutParams = LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(14) }
            })
            row.addView(TextView(context).apply {
                text = item.text
                textSize = 16f
                setTextColor(0xFFFFFFFF.toInt())
                maxLines = 2
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (item.sub != null) {
                row.addView(TextView(context).apply {
                    text = "›"
                    textSize = 22f
                    setTextColor(0xFFBBBBBB.toInt())
                })
            }
            if (item.enabled) {
                val ripple = android.util.TypedValue()
                context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
                row.setBackgroundResource(ripple.resourceId)
                row.setOnClickListener {
                    if (item.sub != null) {
                        // submenu abre ao lado da linha; o principal some ao escolher
                        val pm = PopupMenu(context, row, Gravity.END)
                        item.sub.forEachIndexed { i, s -> pm.menu.add(0, i, i, s.first) }
                        pm.setOnMenuItemClickListener { m ->
                            popup.dismiss()
                            item.sub[m.itemId].second()
                            true
                        }
                        pm.show()
                    } else {
                        popup.dismiss()
                        item.onClick?.invoke()
                    }
                }
            }
            box.addView(row)
        }

        // abre logo abaixo do botão, encostado à direita da tela
        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)
        popup.showAtLocation(anchor.rootView, Gravity.TOP or Gravity.END, dp(8), loc[1] + anchor.height)
    }
}
