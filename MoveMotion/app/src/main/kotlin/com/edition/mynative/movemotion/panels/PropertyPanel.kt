package com.edition.mynative.movemotion

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

/**
 * Painel que cobre a barra de ferramentas da forma e mostra os controles de UMA propriedade:
 * opacidade, cor, borda ou efeitos. As mudanças aparecem ao vivo no player e são salvas
 * ao soltar o controle ou ao fechar o painel.
 */
class PropertyPanel(
    private val activity: AppCompatActivity,
    private val root: View,
    private val title: TextView,
    closeButton: View,
    private val content: LinearLayout,
    /** Instante atual da timeline (para keyframes). */
    private val currentTime: () -> Float,
    /** Pede um novo quadro ao player (preview ao vivo). */
    private val onChange: () -> Unit,
    /** Salva o projeto (ao soltar o controle / fechar). */
    private val onCommit: () -> Unit,
    /** A estrutura da timeline mudou (ex.: velocidade altera a duração). */
    private val onStructure: () -> Unit,
    private val onOpenChanged: () -> Unit,
    /** A sala de keyframes mudou (Opacidade). */
    private val onRoom: (Track) -> Unit = {}
) {

    var isOpen = false
        private set

    private val density = activity.resources.displayMetrics.density
    private val accent = ContextCompat.getColor(activity, R.color.accent)
    private val secondary = ContextCompat.getColor(activity, R.color.text_secondary)

    private fun dp(v: Int) = (v * density).toInt()

    init {
        closeButton.setOnClickListener { close() }
    }

    // ---- Painéis ----

    fun showOpacity(l: ShapeLayer) {
        open(R.string.tool_opacity)
        content.addView(
            slider(R.string.label_opacity, (l.opacity * 100f).roundToInt(), 100, "%").view(
                onValue = { v ->
                    l.opacity = v / 100f
                    onChange()
                },
                onStop = { commitFor(l) }
            )
        )
        // sala Opacidade: keyframes próprios, sem mexer nos de movimento/rotação/etc.
        onRoom(Track.OPACITY)
        content.addView(buttonRow(activity.getString(R.string.room_opacity_key) to {
            val t = currentTime()
            val name = activity.getString(Track.OPACITY.labelRes)
            if (l.hasKeyframeAt(Track.OPACITY, t)) {
                l.removeKeyframeAt(Track.OPACITY, t)
                Toast.makeText(activity, activity.getString(R.string.room_key_removed, name), Toast.LENGTH_SHORT).show()
            } else {
                l.captureKeyframe(Track.OPACITY, t)
                Toast.makeText(activity, activity.getString(R.string.room_key_added, name), Toast.LENGTH_SHORT).show()
            }
            onChange()
            onCommit()
        }))
    }

    fun showFill(l: ShapeLayer) {
        open(R.string.tool_fill)
        content.addView(colorPicker(l.color) { c ->
            l.color = c
            onChange()
        })
    }

    fun showBorder(l: ShapeLayer) {
        open(R.string.tool_border)
        content.addView(
            slider(R.string.label_border_width, (l.borderWidth * 100f).roundToInt(), 100, "").view(
                onValue = { v ->
                    l.borderWidth = v / 100f
                    onChange()
                }
            )
        )
        content.addView(colorPicker(l.borderColor) { c ->
            l.borderColor = c
            onChange()
        })
    }

    /** Velocidade do clipe (muda a duração na timeline). */
    /** Velocidade de GRUPO: quem abre o painel muda os membros junto (o grupo não tem fonte própria). */
    var onSetSpeed: ((ShapeLayer, Float) -> Unit)? = null

    private fun applySpeed(l: ShapeLayer, s: Float) {
        val h = onSetSpeed
        if (l.kind == LayerKind.GROUP && h != null) h(l, s) else l.setSpeed(s)
    }

    fun showSpeed(l: ShapeLayer) {
        open(R.string.tool_speed)
        val row = slider(R.string.label_speed, (l.speed * 100f).roundToInt().coerceIn(25, 400), 400, "%")
        content.addView(row.view(
            onValue = { },
            onStop = {
                applySpeed(l, row.seek.progress.coerceAtLeast(25) / 100f)
                onCommit()
                onStructure()
                showSpeed(l)
            }
        ))
        fun preset(s: Float) = "${(s * 100).roundToInt()}%" to {
            applySpeed(l, s)
            onCommit()
            onStructure()
            showSpeed(l)
        }
        content.addView(buttonRow(preset(0.5f), preset(1f), preset(2f), preset(4f)))
    }

    /** Troca o desenho da forma. */
    fun showEditShape(l: ShapeLayer) {
        open(R.string.tool_edit_shape)
        ShapeType.values().toList().chunked(6).forEach { items ->
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52))
            }
            items.forEach { type ->
                row.addView(ShapeIconView(activity).apply {
                    shape = type
                    contentDescription = activity.getString(type.label)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                    setOnClickListener {
                        l.changeType(type)
                        onChange()
                        onCommit()
                    }
                })
            }
            content.addView(row)
        }
    }

    /** Grava keyframe nas salas animadas que mudaram (ex.: Opacidade) e salva. */
    private fun commitFor(l: ShapeLayer) {
        l.captureChanged(currentTime())
        onCommit()
    }

    private fun buttonRow(vararg items: Pair<String, () -> Unit>): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46)
            ).apply { topMargin = dp(6) }
        }
        items.forEach { (label, action) ->
            row.addView(TextView(activity).apply {
                text = label
                setTextColor(accent)
                textSize = 13f
                gravity = Gravity.CENTER
                maxLines = 1
                setBackgroundResource(R.drawable.bg_tool_tile)
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins(dp(3), 0, dp(3), 0)
                }
                setOnClickListener { action() }
            })
        }
        return row
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        root.animate().cancel()
        root.visibility = View.GONE
        root.translationY = 0f
        onCommit()
        onOpenChanged()
    }

    private fun open(titleRes: Int) {
        content.removeAllViews()
        title.setText(titleRes)
        if (isOpen) return
        isOpen = true
        root.animate().cancel()
        root.visibility = View.VISIBLE
        root.translationY = (if (root.height > 0) root.height else dp(200)).toFloat()
        root.animate().translationY(0f).setDuration(180).start()
        onOpenChanged()
    }

    // ---- Controles ----

    private class SliderRow(val row: LinearLayout, val seek: SeekBar, val valueText: TextView, val suffix: String) {
        /** Liga o callback (só chamado quando o usuário mexe; mudanças por código não disparam). */
        fun view(onValue: (Int) -> Unit, onStop: () -> Unit = {}): View {
            seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                    valueText.text = "$p$suffix"
                    if (fromUser) onValue(p)
                }

                override fun onStartTrackingTouch(s: SeekBar) = Unit
                override fun onStopTrackingTouch(s: SeekBar) = onStop()
            })
            return row
        }
    }

    private fun slider(
        labelRes: Int,
        value: Int,
        max: Int,
        suffix: String,
        trackColors: IntArray? = null
    ): SliderRow {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44)
            )
        }
        val label = TextView(activity).apply {
            setText(labelRes)
            setTextColor(Color.WHITE)
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val valueText = TextView(activity).apply {
            text = "$value$suffix"
            setTextColor(secondary)
            textSize = 13f
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val seek = SeekBar(activity).apply {
            this.max = max
            progress = value
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            if (trackColors != null) {
                progressDrawable = GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT, trackColors
                ).apply {
                    cornerRadius = dp(5).toFloat()
                    setSize(dp(100), dp(10))
                }
            } else {
                progressTintList = ColorStateList.valueOf(accent)
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(label)
        row.addView(seek)
        row.addView(valueText)
        return SliderRow(row, seek, valueText, suffix)
    }

    /** Paleta + matiz / saturação / brilho. Devolve a cor (opaca) em [onColor]. */
    private fun colorPicker(initial: Int, onColor: (Int) -> Unit): View {
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val hsv = FloatArray(3)
        Color.colorToHSV(initial, hsv)

        fun current() = Color.HSVToColor(hsv)

        val hue = slider(
            R.string.label_hue, hsv[0].roundToInt(), 360, "°",
            intArrayOf(
                0xFFFF0000.toInt(), 0xFFFFFF00.toInt(), 0xFF00FF00.toInt(), 0xFF00FFFF.toInt(),
                0xFF0000FF.toInt(), 0xFFFF00FF.toInt(), 0xFFFF0000.toInt()
            )
        )
        val sat = slider(R.string.label_saturation, (hsv[1] * 100f).roundToInt(), 100, "%")
        val bri = slider(R.string.label_brightness, (hsv[2] * 100f).roundToInt(), 100, "%")

        hue.view({ v -> hsv[0] = v.toFloat().coerceAtMost(359.9f); onColor(current()) }) { onCommit() }
        sat.view({ v -> hsv[1] = v / 100f; onColor(current()) }) { onCommit() }
        bri.view({ v -> hsv[2] = v / 100f; onColor(current()) }) { onCommit() }

        val swatches = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        PALETTE.forEach { c ->
            val dot = View(activity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                    setStroke(dp(1), 0x55FFFFFF)
                }
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply {
                    setMargins(0, dp(4), dp(10), dp(4))
                }
                setOnClickListener {
                    Color.colorToHSV(c, hsv)
                    hue.seek.progress = hsv[0].roundToInt()
                    sat.seek.progress = (hsv[1] * 100f).roundToInt()
                    bri.seek.progress = (hsv[2] * 100f).roundToInt()
                    onColor(c)
                    onCommit()
                }
            }
            swatches.addView(dot)
        }
        val scroll = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(swatches)
        }
        box.addView(scroll)
        box.addView(hue.row)
        box.addView(sat.row)
        box.addView(bri.row)
        return box
    }

    private companion object {
        val PALETTE = intArrayOf(
            0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFF8E8E93.toInt(), 0xFFFF3B30.toInt(),
            0xFFFF9500.toInt(), 0xFFFFCC00.toInt(), 0xFF84F562.toInt(), 0xFF1DE9A0.toInt(),
            0xFF32ADE6.toInt(), 0xFF3A5BFF.toInt(), 0xFFAF52DE.toInt(), 0xFFFF2D92.toInt(),
            0xFF8B5A2B.toInt()
        )
    }
}
