package com.edition.mynative.movemotion

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import com.edition.mynative.movemotion.databinding.DialogCustomSizeBinding
import com.edition.mynative.movemotion.databinding.SheetNewProjectBinding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.roundToInt

/**
 * Folha "Novo projeto": nome, formato (lista ao lado de uma pré-visualização que muda de forma),
 * e as opções de resolução, quadros por segundo, duração da camada e fundo em cartões.
 */
class NewProjectSheet : BottomSheetDialogFragment() {

    private data class Ratio(val w: Int, val h: Int, val label: String, val nameRes: Int)

    private val ratios = listOf(
        Ratio(16, 9, "16:9", R.string.np_f_landscape),
        Ratio(9, 16, "9:16", R.string.np_f_vertical),
        Ratio(4, 5, "4:5", R.string.np_f_portrait),
        Ratio(1, 1, "1:1", R.string.np_f_square),
        Ratio(4, 3, "4:3", R.string.np_f_classic)
    )

    // lado menor da composição
    private val resolutions = listOf(
        "360p (SD)" to 360,
        "480p" to 480,
        "720p (HD)" to 720,
        "1080p (FHD)" to 1080,
        "1440p (2K)" to 1440,
        "2160p (4K)" to 2160
    )
    private val fpsOptions = listOf(24, 25, 30, 50, 60)
    private val layerOptions = listOf(1, 2, 3, 5, 10)
    private val backgrounds = listOf(
        "Preto" to 0xFF000000.toInt(),
        "Branco" to 0xFFFFFFFF.toInt(),
        "Cinza" to 0xFF808080.toInt(),
        "Verde" to 0xFF0F5C3A.toInt()
    )

    // estado (padrões: 1:1, 720p, 60 fps, 2s, Preto)
    private var ratioIndex = 3
    private var resIndex = 2
    private var fpsIndex = 4
    private var layerIndex = 1
    private var bgIndex = 0
    private var customSelected = false
    private var customW = 1080
    private var customH = 1920

    private var _binding: SheetNewProjectBinding? = null
    private val binding: SheetNewProjectBinding
        get() = checkNotNull(_binding) { "View has been destroyed" }

    /** Um item por formato da lista; o último é o "Personalizado". */
    private val pills = mutableListOf<TextView>()

    override fun getTheme(): Int = R.style.MoveMotion_BottomSheetDialog

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = SheetNewProjectBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        buildFormats()

        binding.btnClearName.setOnClickListener {
            binding.edtName.text?.clear()
            binding.edtName.requestFocus()
        }
        binding.btnClose.setOnClickListener { dismiss() }

        binding.ddResolution.setOnClickListener { v ->
            showMenu(v, resolutions.map { it.first }) { i ->
                resIndex = i
                customSelected = false
                render()
            }
        }
        binding.ddFps.setOnClickListener { v ->
            showMenu(v, fpsOptions.map { "$it fps" }) { i -> fpsIndex = i; render() }
        }
        binding.ddLayer.setOnClickListener { v ->
            showMenu(v, layerOptions.map { "${it}s" }) { i -> layerIndex = i; render() }
        }
        binding.ddBackground.setOnClickListener { v ->
            showMenu(v, backgrounds.map { it.first }) { i -> bgIndex = i; render() }
        }

        binding.btnCreate.setOnClickListener { createProject() }

        render()
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val sheet = (dialog as? BottomSheetDialog)
            ?.findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet)
            ?: return
        BottomSheetBehavior.from(sheet).apply {
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
    }

    /** Monta a lista de formatos (um botão em pílula por proporção + o personalizado). */
    private fun buildFormats() {
        val ctx = requireContext()
        val density = resources.displayMetrics.density
        val list = binding.formatList
        list.removeAllViews()
        pills.clear()

        fun pill(label: String, onClick: () -> Unit): TextView = TextView(ctx).apply {
            this.text = label
            textSize = 13f
            maxLines = 1
            gravity = Gravity.CENTER_VERTICAL
            setPadding((14 * density).toInt(), 0, (10 * density).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (34 * density).toInt()
            ).apply { bottomMargin = (6 * density).toInt() }
            setOnClickListener { onClick() }
        }

        ratios.forEachIndexed { i, r ->
            val p = pill("${r.label}  ·  ${getString(r.nameRes)}") {
                customSelected = false
                ratioIndex = i
                render()
            }
            list.addView(p)
            pills += p
        }
        val custom = pill(getString(R.string.custom)) { showCustomDialog() }
        list.addView(custom)
        pills += custom
    }

    private fun even(v: Int) = (v.coerceIn(64, 4096) / 2) * 2

    private fun currentSize(): Pair<Int, Int> {
        if (customSelected) return customW to customH
        val r = ratios[ratioIndex]
        val res = resolutions[resIndex].second
        return if (r.w >= r.h) {
            (res * r.w.toDouble() / r.h / 2).roundToInt() * 2 to res
        } else {
            res to (res * r.h.toDouble() / r.w / 2).roundToInt() * 2
        }
    }

    private fun render() {
        val ctx = requireContext()
        val white = ContextCompat.getColor(ctx, R.color.white)
        val secondary = ContextCompat.getColor(ctx, R.color.text_secondary)
        val (w, h) = currentSize()

        pills.forEachIndexed { i, p ->
            val isCustomPill = i == ratios.size
            val selected = if (isCustomPill) customSelected else (!customSelected && i == ratioIndex)
            p.setBackgroundResource(if (selected) R.drawable.bg_np_pill_sel else R.drawable.bg_np_pill)
            p.setTextColor(if (selected) white else secondary)
            p.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
            if (isCustomPill) {
                p.text = if (customSelected) {
                    getString(R.string.custom) + "  ·  " + getString(R.string.size_fmt, w, h)
                } else {
                    getString(R.string.custom)
                }
            }
        }

        binding.ddResolution.text =
            if (customSelected) getString(R.string.custom) else resolutions[resIndex].first
        binding.ddFps.text = "${fpsOptions[fpsIndex]} fps"
        binding.ddLayer.text = "${layerOptions[layerIndex]}s"

        val (bgName, bgColor) = backgrounds[bgIndex]
        binding.txtBgName.text = bgName
        (binding.bgSwatch.background.mutate() as GradientDrawable).setColor(bgColor)

        binding.canvasPreview.setCanvas(w, h, bgColor)
    }

    private fun showMenu(anchor: View, items: List<String>, onPick: (Int) -> Unit) {
        PopupMenu(requireContext(), anchor).apply {
            items.forEachIndexed { i, title -> menu.add(0, i, i, title) }
            setOnMenuItemClickListener { onPick(it.itemId); true }
            show()
        }
    }

    private fun showCustomDialog() {
        val dv = DialogCustomSizeBinding.inflate(layoutInflater)
        val (w, h) = currentSize()
        dv.edtWidth.setText(w.toString())
        dv.edtHeight.setText(h.toString())

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.custom_size_title)
            .setView(dv.root)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.apply) { _, _ ->
                customW = even(dv.edtWidth.text.toString().toIntOrNull() ?: w)
                customH = even(dv.edtHeight.text.toString().toIntOrNull() ?: h)
                customSelected = true
                render()
            }
            .show()
    }

    private fun createProject() {
        val (w, h) = currentSize()
        val name = binding.edtName.text?.toString()?.trim().orEmpty()
            .ifEmpty { getString(R.string.new_project) }

        parentFragmentManager.setFragmentResult(
            RESULT_KEY,
            bundleOf(
                "name" to name,
                "width" to w,
                "height" to h,
                "fps" to fpsOptions[fpsIndex],
                "layerSeconds" to layerOptions[layerIndex],
                "background" to backgrounds[bgIndex].second
            )
        )
        dismiss()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        pills.clear()
        _binding = null
    }

    companion object {
        const val TAG = "new_project"
        const val RESULT_KEY = "new_project_result"
    }
}
