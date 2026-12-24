package com.edition.mynative.movemotion

import android.content.Context
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/** Janela "Exportar": resolução, fps, qualidade, formato, trecho e opções. Lembra as últimas escolhas. */
object ExportDialog {

    fun show(
        a: AppCompatActivity, p: Project, layers: List<ShapeLayer>,
        onCancel: () -> Unit, onStart: (Mp4Exporter.Options) -> Unit
    ) {
        val prefs = a.getSharedPreferences("export", Context.MODE_PRIVATE)
        val end = (layers.maxOfOrNull { it.start + it.duration } ?: p.layerSeconds.toFloat()).coerceAtLeast(1f)
        val pad = (20 * a.resources.displayMetrics.density).toInt()
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }
        fun label(t: String) = TextView(a).also { it.text = t; box.addView(it) }
        fun choice(title: String, key: String, def: Int, items: List<String>) = Spinner(a).also {
            label(title)
            it.adapter = ArrayAdapter(a, android.R.layout.simple_spinner_dropdown_item, items)
            it.setSelection(prefs.getInt(key, def).coerceIn(0, items.size - 1))
            box.addView(it)
        }
        fun number(title: String, value: Float) = EditText(a).also {
            label(title)
            it.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            it.setText(String.format(java.util.Locale.US, "%.2f", value))
            box.addView(it)
        }
        fun check(title: String, key: String, def: Boolean) = CheckBox(a).also {
            it.text = title
            it.isChecked = prefs.getBoolean(key, def)
            box.addView(it)
        }

        val shorts = intArrayOf(0, 360, 480, 720, 1080)
        val rates = intArrayOf(0, 24, 30, 60)
        val format = choice("Formato", "format", 0, listOf("Vídeo MP4", "Quadro PNG (no instante do início)"))
        val res = choice("Resolução", "res", 0, listOf("Do projeto", "360p", "480p", "720p", "1080p"))
        val fps = choice("Quadros por segundo", "fps", 0, listOf("Do projeto (${p.fps})", "24", "30", "60"))
        val quality = choice("Qualidade", "quality", 1, listOf("Leve (arquivo menor)", "Boa", "Máxima"))
        val from = number("Início (segundos)", 0f)
        val to = number("Fim (segundos)", end)
        val background = check("Continuar em segundo plano", "background", true)
        val notify = check("Avisar quando terminar", "notify", true)
        val reuse = check("Reaproveitar quadros parados", "reuse", true)
        val estimate = label("")

        fun value(e: EditText, def: Float) = e.text.toString().replace(',', '.').toFloatOrNull() ?: def
        fun options(): Mp4Exporter.Options {
            val start = value(from, 0f).coerceIn(0f, (end - 0.1f).coerceAtLeast(0f))
            return Mp4Exporter.Options(
                shorts[res.selectedItemPosition], rates[fps.selectedItemPosition], quality.selectedItemPosition,
                start, value(to, end).coerceIn(start + 0.1f, end.coerceAtLeast(start + 0.1f)),
                format.selectedItemPosition == 1, background.isChecked, notify.isChecked, reuse.isChecked
            )
        }
        fun refresh() {
            val o = options()
            val (w, h) = Mp4Exporter.size(p, o.short)
            val rate = Mp4Exporter.bitrate(w, h, if (o.fps > 0) o.fps else p.fps, o.quality)
            val mb = (rate + 128_000) * (o.to - o.from) / 8f / 1_000_000f
            estimate.text = if (o.png) "Imagem ${w}x$h" else "Vídeo ${w}x$h · cerca de %.1f MB".format(mb)
        }
        val picked = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) = refresh()
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        for (s in listOf(format, res, fps, quality)) s.onItemSelectedListener = picked
        val typed = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) = refresh()
        }
        from.addTextChangedListener(typed)
        to.addTextChangedListener(typed)
        refresh()

        AlertDialog.Builder(a)
            .setTitle("Exportar")
            .setView(ScrollView(a).apply { addView(box) })
            .setNegativeButton(R.string.cancel) { _, _ -> onCancel() }
            .setOnCancelListener { onCancel() }
            .setPositiveButton("Exportar") { _, _ ->
                prefs.edit()
                    .putInt("format", format.selectedItemPosition).putInt("res", res.selectedItemPosition)
                    .putInt("fps", fps.selectedItemPosition).putInt("quality", quality.selectedItemPosition)
                    .putBoolean("background", background.isChecked).putBoolean("notify", notify.isChecked)
                    .putBoolean("reuse", reuse.isChecked).apply()
                if (Build.VERSION.SDK_INT >= 33 && (background.isChecked || notify.isChecked)) {
                    a.requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 90)
                }
                onStart(options())
            }
            .show()
    }
}
