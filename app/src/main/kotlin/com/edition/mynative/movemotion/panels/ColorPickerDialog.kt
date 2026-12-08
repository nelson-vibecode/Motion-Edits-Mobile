package com.edition.mynative.movemotion

import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

/**
 * Seletor de cor em tela cheia (botão de paleta do "Cor e preenchimento"), igual ao modelo:
 * anel de matiz com os graus, cor no meio (toque no "+" para guardar em "Minhas cores"),
 * barras de saturação, brilho e opacidade, grade de cores e ✓. A 2ª aba troca o anel por
 * barras R, G e B. Muda ao vivo; ✓ confirma, voltar desfaz.
 */
class ColorPickerDialog(
    private val activity: AppCompatActivity,
    startColor: Int,
    startAlpha: Float,
    private val swatches: List<Int>,
    private val onLive: (Int, Float) -> Unit,
    private val onDone: (Int, Float) -> Unit,
    private val onCancel: () -> Unit,
    private val onAddMine: (Int) -> Unit
) {
    private val d = activity.resources.displayMetrics.density
    private val accent = ContextCompat.getColor(activity, R.color.accent)
    private val hsv = FloatArray(3)
    private var alpha = startAlpha.coerceIn(0f, 1f)
    private var done = false

    private val dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
    private val ring = HueRingView(activity)
    private val rgbBox = LinearLayout(activity)
    private val satBar = GradientBarView(activity)
    private val briBar = GradientBarView(activity)
    private val alphaBar = GradientBarView(activity)
    private val satTxt = pct()
    private val briTxt = pct()
    private val alphaTxt = pct()
    private val rgbBars = Array(3) { GradientBarView(activity) }
    private val rgbTxt = Array(3) { pct() }
    private val hexTxt = TextView(activity)
    private lateinit var tabRing: ImageButton
    private lateinit var tabSliders: ImageButton

    private fun dp(v: Int) = (v * d).toInt()

    private fun pct() = TextView(activity).apply {
        setTextColor(Color.WHITE)
        textSize = 15f
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(dp(52), ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    init {
        Color.colorToHSV(startColor or (0xFF shl 24), hsv)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF07040D.toInt())
        }

        // topo: anel | barras | ✓
        val top = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64))
        }
        tabRing = iconButton(R.drawable.ic_cp_ring) { showTab(0) }
        tabSliders = iconButton(R.drawable.ic_cp_sliders) { showTab(1) }
        val ok = iconButton(R.drawable.ic_fl_check) { finish() }.apply {
            setBackgroundColor(0xFF1E1E1E.toInt())
            layoutParams = LinearLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.MATCH_PARENT)
        }
        top.addView(tabRing)
        top.addView(tabSliders)
        top.addView(ok)
        root.addView(top)

        // meio: anel (aba 0) ou R G B (aba 1)
        val middle = FrameLayout(activity).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        ring.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        )
        ring.onHue = { h ->
            hsv[0] = h
            changed(fromRgb = false)
        }
        ring.onCenterTap = { onAddMine(color()) }
        middle.addView(ring)

        rgbBox.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        hexTxt.apply {
            setTextColor(Color.WHITE)
            textSize = 22f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(16))
        }
        rgbBox.addView(hexTxt)
        val names = arrayOf("R", "G", "B")
        for (i in 0 until 3) {
            rgbBars[i].onValue = { changed(fromRgb = true) }
            rgbBox.addView(row(names[i], rgbBars[i], rgbTxt[i]))
        }
        middle.addView(rgbBox)
        root.addView(middle)

        // barras: saturação, brilho, opacidade
        satBar.onValue = { v -> hsv[1] = v; changed(fromRgb = false) }
        briBar.onValue = { v -> hsv[2] = v; changed(fromRgb = false) }
        alphaBar.onValue = { v -> alpha = v; changed(fromRgb = false) }
        root.addView(row("◐", satBar, satTxt))
        root.addView(row("☀", briBar, briTxt))
        root.addView(row("▦", alphaBar, alphaTxt))

        // grade de cores
        val grid = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(80), dp(10), dp(80), dp(18))
        }
        swatches.chunked(7).take(2).forEach { line ->
            val r = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42))
            }
            for (c in line) {
                r.addView(View(activity).apply {
                    background = GradientDrawable().apply {
                        cornerRadius = dp(6).toFloat()
                        setColor(c)
                    }
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                        .apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
                    setOnClickListener {
                        Color.colorToHSV(c or (0xFF shl 24), hsv)
                        changed(fromRgb = false)
                    }
                })
            }
            repeat(7 - line.size) {
                r.addView(View(activity).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                })
            }
            grid.addView(r)
        }
        root.addView(grid)

        dialog.setContentView(root)
        dialog.setOnDismissListener { if (!done) onCancel() }
        showTab(0)
        refresh()
    }

    fun show() = dialog.show()

    private fun iconButton(icon: Int, click: () -> Unit) = ImageButton(activity).apply {
        setImageResource(icon)
        setBackgroundColor(Color.TRANSPARENT)
        scaleType = android.widget.ImageView.ScaleType.CENTER
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        setOnClickListener { click() }
    }

    private fun row(label: String, bar: GradientBarView, value: TextView) =
        LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64))
            setPadding(dp(16), 0, dp(8), 0)
            addView(TextView(activity).apply {
                text = label
                setTextColor(0xFFAAAAAA.toInt())
                textSize = 18f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(32), ViewGroup.LayoutParams.WRAP_CONTENT)
            })
            bar.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            addView(bar)
            addView(value)
        }

    private fun showTab(i: Int) {
        ring.visibility = if (i == 0) View.VISIBLE else View.GONE
        rgbBox.visibility = if (i == 1) View.VISIBLE else View.GONE
        tabRing.imageTintList = ColorStateList.valueOf(if (i == 0) accent else 0xFFAAAAAA.toInt())
        tabSliders.imageTintList = ColorStateList.valueOf(if (i == 1) accent else 0xFFAAAAAA.toInt())
    }

    private fun color() = Color.HSVToColor(hsv)

    private fun changed(fromRgb: Boolean) {
        if (fromRgb) {
            val c = Color.rgb(
                (rgbBars[0].value * 255).roundToInt(),
                (rgbBars[1].value * 255).roundToInt(),
                (rgbBars[2].value * 255).roundToInt()
            )
            Color.colorToHSV(c, hsv)
        }
        refresh()
        onLive(color(), alpha)
    }

    private fun refresh() {
        val c = color()
        ring.set(hsv, alpha)
        satBar.colors(Color.HSVToColor(floatArrayOf(hsv[0], 0f, hsv[2])), Color.HSVToColor(floatArrayOf(hsv[0], 1f, hsv[2])))
        satBar.value = hsv[1]
        briBar.colors(Color.BLACK, Color.HSVToColor(floatArrayOf(hsv[0], hsv[1], 1f)))
        briBar.value = hsv[2]
        alphaBar.colors(c and 0xFFFFFF, c or (0xFF shl 24), transparentBg = true)
        alphaBar.value = alpha
        satTxt.text = "${(hsv[1] * 100).roundToInt()}\n%"
        briTxt.text = "${(hsv[2] * 100).roundToInt()}\n%"
        alphaTxt.text = "${(alpha * 100).roundToInt()}\n%"
        val ch = intArrayOf(Color.red(c), Color.green(c), Color.blue(c))
        for (i in 0 until 3) {
            val shift = 16 - i * 8
            val base = c and (0xFF shl shift).inv()
            rgbBars[i].colors(base or (0xFF shl 24), base or (0xFF shl shift) or (0xFF shl 24))
            rgbBars[i].value = ch[i] / 255f
            rgbTxt[i].text = ch[i].toString()
        }
        hexTxt.text = String.format("#%06X (%d%%)", c and 0xFFFFFF, (alpha * 100).roundToInt())
    }

    private fun finish() {
        done = true
        onDone(color(), alpha)
        dialog.dismiss()
    }
}
