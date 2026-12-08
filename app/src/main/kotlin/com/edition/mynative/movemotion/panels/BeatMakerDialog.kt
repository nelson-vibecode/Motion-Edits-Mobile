package com.edition.mynative.movemotion

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat

/** Ajustes escolhidos no diálogo do Beat Maker. */
class BeatParams(
    val sensitivity: Float,
    val minIntervalMs: Int,
    val band: BeatBand,
    val color: Int,
    val clearPrevious: Boolean,
    val onlyInsideRange: Boolean
)

object BeatMakerDialog {

    /**
     * @param hasRange há um trecho Início/Fim de preview definido? Sem ele, a opção
     *        "Somente dentro do preview" fica desligada e desabilitada.
     */
    fun show(activity: Activity, hasRange: Boolean, onGenerate: (BeatParams) -> Unit) {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_beat_maker, null)
        val d = activity.resources.displayMetrics.density

        val sens = view.findViewById<SeekBar>(R.id.beatSens)
        val sensValue = view.findViewById<TextView>(R.id.beatSensValue)
        sens.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                sensValue.text = "$p%"
            }

            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {}
        })

        val interval = view.findViewById<EditText>(R.id.beatInterval)

        // faixa de frequência
        var band = BeatBand.ALL
        val bandRow = view.findViewById<LinearLayout>(R.id.beatBands)
        val bandChips = ArrayList<Pair<BeatBand, TextView>>()
        val bandLabels = listOf(
            BeatBand.ALL to R.string.beat_band_all, BeatBand.BASS to R.string.beat_band_bass,
            BeatBand.MID to R.string.beat_band_mid, BeatBand.HIGH to R.string.beat_band_high
        )
        fun styleBands() {
            for ((b, tv) in bandChips) {
                val on = b == band
                tv.background = GradientDrawable().apply {
                    cornerRadius = 10f * d
                    setColor(if (on) 0xFF35195C.toInt() else 0xFF140B22.toInt())
                    if (on) setStroke((1.5f * d).toInt(), 0xFFD63FF0.toInt())
                }
                tv.setTextColor(if (on) Color.WHITE else 0xFFA58BC7.toInt())
            }
        }
        for ((b, res) in bandLabels) {
            val tv = TextView(activity).apply {
                setText(res)
                textSize = 14f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, (40 * d).toInt(), 1f).apply {
                    marginEnd = (6 * d).toInt()
                }
                setOnClickListener {
                    band = b
                    styleBands()
                }
            }
            bandChips.add(b to tv)
            bandRow.addView(tv)
        }
        styleBands()

        // cor da marca
        var color = Marks.DEFAULT
        val colorRow = view.findViewById<LinearLayout>(R.id.beatColors)
        val dots = ArrayList<Pair<Int, View>>()
        fun styleDots() {
            for ((c, v) in dots) {
                v.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                    if (c == color) setStroke((3f * d).toInt(), Color.WHITE)
                }
            }
        }
        for (c in Marks.COLORS) {
            val v = View(activity).apply {
                layoutParams = LinearLayout.LayoutParams((36 * d).toInt(), (36 * d).toInt()).apply {
                    marginEnd = (10 * d).toInt()
                }
                setOnClickListener {
                    color = c
                    styleDots()
                }
            }
            dots.add(c to v)
            colorRow.addView(v)
        }
        styleDots()

        val clear = view.findViewById<SwitchCompat>(R.id.beatClear)
        val inside = view.findViewById<SwitchCompat>(R.id.beatInside)
        inside.isEnabled = hasRange
        inside.isChecked = false
        view.findViewById<TextView>(R.id.beatRangeLabel).alpha = if (hasRange) 1f else 0.4f

        val dialog = AlertDialog.Builder(activity).setView(view).create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        view.findViewById<View>(R.id.beatCancel).setOnClickListener { dialog.dismiss() }
        view.findViewById<View>(R.id.beatGenerate).setOnClickListener {
            val ms = interval.text.toString().toIntOrNull()?.coerceIn(0, 60000) ?: 500
            dialog.dismiss()
            onGenerate(
                BeatParams(
                    sens.progress / 100f, ms, band, color,
                    clear.isChecked, hasRange && inside.isChecked
                )
            )
        }
        dialog.show()
    }
}
