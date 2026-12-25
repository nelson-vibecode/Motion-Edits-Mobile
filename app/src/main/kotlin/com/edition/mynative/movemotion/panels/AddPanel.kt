package com.edition.mynative.movemotion

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.edition.mynative.movemotion.databinding.PanelAddBinding

/**
 * Painel que sobe pela parte de baixo ao tocar no "+" da timeline.
 * Abas: Forma, Mídia, Áudio, Objeto/Elemento, Modelo. Mídia pede permissão de acesso.
 * Deve ser criado dentro do onCreate da Activity (registra o pedido de permissão).
 */
class AddPanel(
    private val activity: AppCompatActivity,
    private val b: PanelAddBinding,
    private val onShapePicked: (ShapeType) -> Unit,
    private val onPickMedia: () -> Unit,
    private val onPickAudio: () -> Unit,
    private val onAddText: () -> Unit,
    /** Elemento Rig escolhido na aba Objeto/Elemento (0 = humano R15, 1 = stickman). */
    private val onAddRig: (Int) -> Unit,
    /** Objeto Nulo (sem desenho, serve de pai para outros objetos). */
    private val onAddNull: () -> Unit,
    /** Botão "Desenho vetorial": abre a tela do desenho com mira. */
    private val onVectorDraw: () -> Unit = {},
    private val onOpenChanged: (Boolean) -> Unit
) {

    private enum class Tab { SHAPE, MEDIA, AUDIO, OBJECT, TEMPLATE }

    private class TabViews(val tab: Tab, val root: View, val icon: ImageView, val label: TextView)

    private val tabs = listOf(
        TabViews(Tab.SHAPE, b.tabShape, b.iconShape, b.labelShape),
        TabViews(Tab.MEDIA, b.tabMedia, b.iconMedia, b.labelMedia),
        TabViews(Tab.AUDIO, b.tabAudio, b.iconAudio, b.labelAudio),
        TabViews(Tab.OBJECT, b.tabObject, b.iconObject, b.labelObject),
        TabViews(Tab.TEMPLATE, b.tabTemplate, b.iconTemplate, b.labelTemplate)
    )

    private var current = Tab.SHAPE
    private var denied = false
    var isOpen = false
        private set

    private val density = activity.resources.displayMetrics.density

    private val permissions: Array<String> =
        if (Build.VERSION.SDK_INT >= 33) {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

    private val permissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (!hasMediaAccess()) denied = true
        render()
    }

    init {
        tabs.forEach { t -> t.root.setOnClickListener { select(t.tab) } }

        b.btnAllowAccess.setOnClickListener {
            if (denied && permanentlyDenied()) openAppSettings()
            else permissionLauncher.launch(permissions)
        }

        val soon = View.OnClickListener {
            Toast.makeText(activity, R.string.coming_soon, Toast.LENGTH_SHORT).show()
        }
        b.btnFreeDraw.setOnClickListener(soon)
        b.btnVectorDraw.setOnClickListener {
            close()
            onVectorDraw()
        }
        b.btnTextTool.setOnClickListener { onAddText() }
        b.btnClosePanel.setOnClickListener { close() }

        buildShapeGrid()
        buildObjectList()
        select(Tab.SHAPE)
    }

    /** Grade de formas (6 por linha). Tocar numa forma a adiciona na composição. */
    private fun buildShapeGrid() {
        val grid = b.shapeGrid
        grid.removeAllViews()
        ShapeType.values().toList().chunked(6).forEach { items ->
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            }
            items.forEach { type ->
                val icon = ShapeIconView(activity).apply {
                    shape = type
                    contentDescription = activity.getString(type.label)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                    setOnClickListener { onShapePicked(type) }
                }
                row.addView(icon)
            }
            grid.addView(row)
        }
    }

    /** Aba Objeto/Elemento: por enquanto os Rigs (boneco articulado). */
    private fun buildObjectList() {
        val box = b.objectList
        box.removeAllViews()
        fun dp(v: Int) = (v * density).toInt()
        fun card(title: String, sub: String, onTap: () -> Unit) {
            val c = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(android.graphics.Color.parseColor("#2A1F3D"))
                }
                setOnClickListener { onTap() }
            }
            c.addView(TextView(activity).apply {
                text = title
                setTextColor(android.graphics.Color.WHITE)
                textSize = 15f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            c.addView(TextView(activity).apply {
                text = sub
                setTextColor(android.graphics.Color.parseColor("#B9AECF"))
                textSize = 12f
            })
            box.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        }
        card("Nulo", "Objeto invisível (cinza na timeline). Use \"Mover com\" nos outros objetos e grupos para ligar todos a ele.") { onAddNull() }
        card("Rig humano (R15)", "Boneco articulado de 15 partes, estilo Roblox. Selecione a figura inteira e toque aqui.") { onAddRig(0) }
        card("Rig stickman", "Boneco simples de 10 partes. Selecione a figura inteira e toque aqui.") { onAddRig(1) }
    }

    fun open() {
        if (isOpen) return
        isOpen = true
        val root = b.root
        val hidden = (if (root.height > 0) root.height else (260 * density).toInt()).toFloat()
        root.animate().cancel()
        root.visibility = View.VISIBLE
        root.translationY = hidden
        root.animate()
            .translationY(0f)
            .setDuration(220)
            .setInterpolator(DecelerateInterpolator())
            .start()
        render()
        onOpenChanged(true)
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        val root = b.root
        root.animate().cancel()
        root.animate()
            .translationY(root.height.toFloat())
            .setDuration(180)
            .withEndAction { if (!isOpen) root.visibility = View.GONE }
            .start()
        onOpenChanged(false)
    }

    /** Chamar no onResume: o usuário pode ter liberado o acesso pelas configurações. */
    fun refresh() = render()

    private fun select(tab: Tab) {
        current = tab
        val accent = ContextCompat.getColor(activity, R.color.accent)
        val white = ContextCompat.getColor(activity, R.color.white)
        tabs.forEach {
            val color = if (it.tab == tab) accent else white
            it.icon.imageTintList = ColorStateList.valueOf(color)
            it.label.setTextColor(color)
        }
        render()
    }

    private fun render() {
        b.objectScroll.visibility = if (current == Tab.OBJECT) View.VISIBLE else View.GONE
        if (current == Tab.OBJECT) {
            b.shapeGrid.visibility = View.GONE
            b.permissionGroup.visibility = View.GONE
            b.txtPanelMessage.visibility = View.GONE
            return
        }
        if (current == Tab.SHAPE) {
            b.shapeGrid.visibility = View.VISIBLE
            b.permissionGroup.visibility = View.GONE
            b.txtPanelMessage.visibility = View.GONE
            return
        }
        b.shapeGrid.visibility = View.GONE
        b.permissionGroup.visibility = View.GONE
        b.txtPanelMessage.visibility = View.VISIBLE
        val action: (() -> Unit)? = when (current) {
            Tab.MEDIA -> onPickMedia
            Tab.AUDIO -> onPickAudio
            else -> null
        }
        b.txtPanelMessage.setText(
            when (current) {
                Tab.MEDIA -> R.string.pick_media
                Tab.AUDIO -> R.string.pick_audio
                else -> R.string.coming_soon
            }
        )
        b.txtPanelMessage.setTextColor(
            ContextCompat.getColor(activity, if (action != null) R.color.accent else R.color.text_secondary)
        )
        b.txtPanelMessage.isClickable = action != null
        b.txtPanelMessage.setOnClickListener(if (action != null) View.OnClickListener { action() } else null)
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(activity, permission) == PackageManager.PERMISSION_GRANTED

    private fun hasMediaAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= 33) {
            granted(Manifest.permission.READ_MEDIA_IMAGES) ||
                granted(Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            granted(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

    /** Negado e o sistema não mostra mais o pedido: só pelas configurações do app. */
    private fun permanentlyDenied(): Boolean =
        permissions.none { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }

    private fun openAppSettings() {
        activity.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", activity.packageName, null)
            )
        )
    }
}
