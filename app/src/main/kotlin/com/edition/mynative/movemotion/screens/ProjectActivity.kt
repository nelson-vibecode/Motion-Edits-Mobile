package com.edition.mynative.movemotion

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.text.InputType
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.PopupMenu
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import com.edition.mynative.movemotion.audio.AudioEngine
import com.edition.mynative.movemotion.databinding.ActivityProjectBinding
import com.edition.mynative.movemotion.databinding.ItemClipBinding
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt
import org.json.JSONArray

/**
 * Tela do projeto: barra superior, preview (na resolução/proporção/cor escolhidas),
 * barra de ferramentas e timeline. O projeto é carregado pelo id salvo.
 */
class ProjectActivity : AppCompatActivity() {

    private var _binding: ActivityProjectBinding? = null
    private val binding: ActivityProjectBinding
        get() = checkNotNull(_binding) { "Activity has been destroyed" }

    private lateinit var project: Project
    private lateinit var addPanel: AddPanel
    private lateinit var props: PropertyPanel
    private lateinit var transform: TransformPanel
    private lateinit var effectsPanel: EffectListPanel
    private lateinit var curve: CurvePanel
    private lateinit var shapeEdit: ShapeEditPanel
    private lateinit var fill: FillPanel
    private var locked = false
    private lateinit var hub: MediaHub
    private lateinit var audio: AudioEngine

    // Desfazer/refazer: instantâneos JSON das camadas
    // mexidas pela thread de salvar (commit) e lidas pela principal: listas seguras para as duas
    private val undoStack = java.util.concurrent.CopyOnWriteArrayList<Snap>()
    private val redoStack = java.util.concurrent.CopyOnWriteArrayList<Snap>()
    @Volatile private var lastSnap = ""
    private val marks = mutableListOf<Mark>()
    /** Resolução do preview: lado menor em px (144, 240...); 0 = FULL. Só vale para o preview. */
    private var previewP = 0

    /** Tela de escolha de efeitos: devolve o efeito/predefinição escolhido para o painel de efeitos do editor. */
    private val pickEffect = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val d = r.data
        if (r.resultCode != RESULT_OK || d == null) return@registerForActivityResult
        val layer = selected
        if (layer == null) {
            android.widget.Toast.makeText(this, "Selecione uma camada para aplicar o efeito", Toast.LENGTH_SHORT).show()
            return@registerForActivityResult
        }
        if (!effectsPanel.isOpen) effectsPanel.open(layer)
        val added = effectsPanel.add(
            layer,
            d.getStringExtra("effect_id") ?: "",
            d.getStringExtra("effect_preset") ?: "default"
        )
        // Dissolver: sem deformação ele não faz nada, então já abre a tela de deformar
        if (added != null && (EffectRegistry.isLiquify(added.id) || EffectRegistry.isRig(added.id))) {
            openMaskEditor(layer, added)
        } else if (added != null && EffectRegistry.hasArea(added.id)) {
            if (added.id == GlowTotalEffect.id) {
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Desenhar onde brilha?")
                    .setMessage("Pinte em cima da imagem os lugares que devem brilhar. Se preferir, o brilho cobre tudo (dá para desenhar depois, no menu ⋮ do efeito).")
                    .setPositiveButton("Desenhar") { _, _ -> openMaskEditor(layer, added) }
                    .setNegativeButton("Imagem toda", null)
                    .show()
                return@registerForActivityResult
            }
            if (EffectRegistry.isFxArea(added.id)) {
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Desenhar o formato da aura?")
                    .setMessage("Desenhe em cima do objeto o contorno de onde a aura nasce (ex.: o personagem num vídeo). O Raio define o tamanho da aura em volta do desenho. Se preferir, a aura segue o objeto inteiro (dá para desenhar depois, no menu ⋮ do efeito).")
                    .setPositiveButton("Desenhar") { _, _ -> openMaskEditor(layer, added) }
                    .setNegativeButton("Objeto inteiro", null)
                    .show()
                return@registerForActivityResult
            }
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Desenhar onde o efeito acontece?")
                .setMessage("Ex.: só nas pontas do cabelo, só na bandeira. Você desenha a área em cima do objeto. Se preferir, o efeito age no objeto inteiro (dá para desenhar depois, no menu ⋮ do efeito).")
                .setPositiveButton("Desenhar") { _, _ -> openMaskEditor(layer, added) }
                .setNegativeButton("Agora não", null)
                .show()
        }
    }

    private var maskTarget: Pair<ShapeLayer, LayerEffect>? = null

    private val rigEditor = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        EffectRegistry.maskEditing = false
        val (l, e) = maskTarget ?: return@registerForActivityResult
        maskTarget = null
        val d = r.data
        if (r.resultCode == RESULT_OK && d != null && l.effects.contains(e)) {
            d.getStringExtra("rig_path")?.let { p -> RigData.readFrom(java.io.File(p))?.let { nr -> nr.bend = e.rig?.bend ?: nr.bend; e.rig?.let { old -> nr.soft = old.soft }; e.rig = nr } }
            d.getFloatArrayExtra("pose")?.let { applyRigPose(l, e, it) }
            commit()
        }
        pushFrame()
        if (::effectsPanel.isInitialized) effectsPanel.refresh()
    }

    /** Grava a pose do Rig neste instante: cada propriedade que mudou (ou já animada) ganha um keyframe aqui. */
    private fun applyRigPose(l: ShapeLayer, e: LayerEffect, pose: FloatArray) {
        val rel = time - l.start
        for (i in pose.indices) {
            if (i >= e.values.size) break
            val v = pose[i]
            if (e.keys[i].isNotEmpty()) {
                val k = e.keyAt(i, rel)
                if (k != null) k.v = v else e.keys[i].add(EffKey(rel, v))
                e.keys[i].sortBy { it.t }
            } else if (kotlin.math.abs(v - e.values[i]) > 0.01f) {
                if (rel <= 0.02f) {
                    e.values[i] = v // no começo da camada: valor fixo
                } else {
                    e.keys[i].add(EffKey(0f, e.values[i])) // antes desta pose, fica como estava
                    e.keys[i].add(EffKey(rel, v))
                    e.keys[i].sortBy { it.t }
                }
            }
        }
    }

    private val fieldEditor = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        EffectRegistry.maskEditing = false
        val (l, e) = maskTarget ?: return@registerForActivityResult
        maskTarget = null
        val d = r.data
        if (r.resultCode == RESULT_OK && d != null && l.effects.contains(e)) {
            if (d.getBooleanExtra("field_clear", false)) {
                e.field = null
            } else {
                d.getStringExtra("field_path")?.let { p -> DispField.readFrom(java.io.File(p))?.let { e.field = it } }
            }
            commit()
        }
        pushFrame()
        if (::effectsPanel.isInitialized) effectsPanel.refresh()
    }

    private val vectorEditor = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val d = r.data
        if (r.resultCode != RESULT_OK || d == null) return@registerForActivityResult
        val path = d.getStringExtra("vec_path") ?: return@registerForActivityResult
        val box = d.getFloatArrayExtra("vec_box") ?: return@registerForActivityResult
        if (box.size >= 4) addVectorObject(path, box)
    }

    private fun openVectorEditor() {
        vectorEditor.launch(
            Intent(this, VectorEditorActivity::class.java)
                .putExtra("comp_w", project.width.toFloat())
                .putExtra("comp_h", project.height.toFloat())
        )
    }

    /** O desenho vetorial vira um objeto de imagem, no mesmo lugar e tamanho em que foi desenhado. */
    private fun addVectorObject(path: String, box: FloatArray) {
        val id = UUID.randomUUID().toString()
        val dir = java.io.File(filesDir, "vectors").apply { mkdirs() }
        val file = java.io.File(dir, "$id.png")
        try {
            java.io.File(path).copyTo(file, overwrite = true)
        } catch (e: java.io.IOException) {
            Toast.makeText(this, "Não deu para salvar o desenho", Toast.LENGTH_SHORT).show()
            return
        }
        java.io.File(path).delete()
        val source = ImageSource(id)
        val uri = Uri.fromFile(file)
        if (!source.load(applicationContext, uri)) {
            Toast.makeText(this, "Não deu para abrir o desenho", Toast.LENGTH_SHORT).show()
            return
        }
        hub.put(id, source)
        val n = layers.count { it.kind == LayerKind.IMAGE } + 1
        addLayer(
            ShapeLayer(
                id = id,
                type = ShapeType.SQUARE,
                name = "Desenho vetorial $n",
                x = box[0],
                y = box[1],
                w = box[2],
                h = box[3],
                color = 0xFFFFA726.toInt(),
                start = time,
                duration = project.layerSeconds.toFloat().coerceAtLeast(1f),
                kind = LayerKind.IMAGE,
                uri = uri.toString()
            )
        )
    }

    private val maskEditor = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        EffectRegistry.maskEditing = false
        val (l, e) = maskTarget ?: return@registerForActivityResult
        maskTarget = null
        val d = r.data
        // Recortar: a área desenhada vira um objeto novo (o efeito é só o "portador" do desenho)
        if (e.id == CutoutEffect.id && !l.effects.contains(e)) {
            val bmp = if (r.resultCode == RESULT_OK) {
                d?.getStringExtra("mask_path")?.let { android.graphics.BitmapFactory.decodeFile(it) }
            } else null
            if (bmp != null) cutToObject(l, bmp, d?.getFloatExtra("mask_soft", 0f) ?: 0f)
            pushFrame()
            return@registerForActivityResult
        }
        if (r.resultCode == RESULT_OK && d != null && l.effects.contains(e)) {
            if (d.getBooleanExtra("mask_clear", false)) {
                e.mask = null
            } else {
                val path = d.getStringExtra("mask_path")
                val bmp = path?.let { android.graphics.BitmapFactory.decodeFile(it) }
                if (bmp != null) {
                    e.mask = if (bmp.config == android.graphics.Bitmap.Config.ARGB_8888) bmp else bmp.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
                    e.maskSoft = d.getFloatExtra("mask_soft", 0.25f)
                }
            }
            commit()
        }
        pushFrame()
        if (::effectsPanel.isInitialized) effectsPanel.refresh()
    }

    /**
     * Guarda só o pedaço desenhado da imagem como um PNG do tamanho do pedaço e troca a camada por ele, no
     * mesmo lugar da tela. O arquivo original não muda; desfazer traz a imagem inteira de volta.
     */
    private fun cutToObject(l: ShapeLayer, mask: android.graphics.Bitmap, soft: Float) {
        val src = hub.get(l)?.bitmap ?: return
        val soften = if (soft > 0.005f) WarpMaskBlur.soften(mask, soft) else mask
        val full = src.copy(android.graphics.Bitmap.Config.ARGB_8888, true) ?: return
        full.setHasAlpha(true)
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        paint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
        android.graphics.Canvas(full).drawBitmap(soften, null, android.graphics.Rect(0, 0, full.width, full.height), paint)
        // caixa do que sobrou visível
        var left = full.width
        var top = full.height
        var right = -1
        var bottom = -1
        val row = IntArray(full.width)
        for (y in 0 until full.height) {
            full.getPixels(row, 0, full.width, 0, y, full.width, 1)
            for (x in row.indices) {
                if ((row[x] ushr 24) <= 8) continue
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                bottom = y
            }
        }
        if (right < left) {
            Toast.makeText(this, "Nada foi selecionado", Toast.LENGTH_SHORT).show()
            return
        }
        val piece = android.graphics.Bitmap.createBitmap(full, left, top, right - left + 1, bottom - top + 1)
        val id = UUID.randomUUID().toString()
        val dir = java.io.File(filesDir, "cuts").apply { mkdirs() }
        val file = java.io.File(dir, "$id.png")
        try {
            java.io.FileOutputStream(file).use { piece.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        } catch (e: java.io.IOException) {
            Toast.makeText(this, "Não deu para salvar o recorte", Toast.LENGTH_SHORT).show()
            return
        }
        val source = ImageSource(id)
        if (!source.load(applicationContext, Uri.fromFile(file))) return

        val fw = piece.width.toFloat() / full.width
        val fh = piece.height.toFloat() / full.height
        // distância do centro do pedaço ao centro da imagem, em fração da caixa
        val ox = (left + piece.width / 2f) / full.width - 0.5f
        val oy = (top + piece.height / 2f) / full.height - 0.5f
        val cw = project.width.toFloat()
        val ch = project.height.toFloat()
        // novo x, y, w, h de uma caixa (a base ou um keyframe), respeitando o giro
        fun box(x: Float, y: Float, w: Float, h: Float, rotation: Float): FloatArray {
            val a = Math.toRadians(rotation.toDouble())
            val c = kotlin.math.cos(a).toFloat()
            val sn = kotlin.math.sin(a).toFloat()
            val dx = ox * w * cw
            val dy = oy * h * ch
            val nx = x + w / 2f + (c * dx - sn * dy) / cw
            val ny = y + h / 2f + (sn * dx + c * dy) / ch
            return floatArrayOf(nx - w * fw / 2f, ny - h * fh / 2f, w * fw, h * fh)
        }
        val index = layers.indexOf(l)
        if (index < 0) return
        val n = l.copy(id)
        n.uri = Uri.fromFile(file).toString()
        n.effects.removeAll { it.id == CutoutEffect.id }
        box(l.x, l.y, l.w, l.h, l.rotation).let { n.x = it[0]; n.y = it[1]; n.w = it[2]; n.h = it[3] }
        for (list in n.tracks) for (i in list.indices) {
            val k = list[i]
            val b = box(k.x, k.y, k.w, k.h, k.rotation)
            list[i] = Keyframe(
                k.t, b[0], b[1], b[2], b[3], k.rotation, k.opacity, k.z, k.rotX, k.rotY,
                k.skewX, k.skewY, k.curve.copyOf(), k.bend
            )
        }
        hub.put(id, source)
        layers[index] = n
        layers.forEach { if (it.parentId == l.id) it.parentId = id }
        binding.composition.layers = scopeLayers()
        select(n)
        refreshClips()
        setTime(time)
        commit()
    }

    /** Botão flutuante "Recortar": só aparece com um objeto visual selecionado e a janela de ferramentas à mostra. */
    private fun setupCutButton() {
        val panels = intArrayOf(
            R.id.propPanel, R.id.effectsPanel, R.id.transformPanel, R.id.curvePanel,
            R.id.shapeEditPanel, R.id.fillPanel, R.id.addPanel
        )
        binding.root.viewTreeObserver.addOnGlobalLayoutListener {
            val b = _binding ?: return@addOnGlobalLayoutListener
            val l = selected
            val show = l != null && !l.isNull && l.kind == LayerKind.IMAGE &&
                b.toolsPanel.root.visibility == View.VISIBLE &&
                panels.none { findViewById<View>(it)?.visibility == View.VISIBLE }
            val vis = if (show) View.VISIBLE else View.GONE
            if (b.btnCut.visibility != vis) b.btnCut.visibility = vis
            if (b.btnParts.visibility != vis) b.btnParts.visibility = vis
        }
        binding.btnParts.setOnClickListener {
            val l = selected ?: return@setOnClickListener
            openPartsEditor(l)
        }
        binding.btnCut.setOnClickListener {
            val l = selected ?: return@setOnClickListener
            val e = EffectRegistry.create(CutoutEffect.id, "default") ?: return@setOnClickListener
            openMaskEditor(l, e)
        }
    }

    /** Mostra o objeto sozinho (sem rotação nem distorção) e abre a tela de desenhar a área do efeito. */
    private fun openMaskEditor(layer: ShapeLayer, e: LayerEffect, rigMode: Int = RigCanvasView.JOINTS) {
        val src = hub.get(layer)
        if (layer.kind != LayerKind.SHAPE && layer.kind != LayerKind.GROUP && src?.bitmap == null) {
            Toast.makeText(this, "A imagem ainda está carregando", Toast.LENGTH_SHORT).show()
            return
        }
        EffectRegistry.maskEditing = true
        val snapOf = { l: ShapeLayer ->
            val s = hub.get(l)
            if (l.isNull) null
            else if (l.kind != LayerKind.SHAPE && s?.bitmap == null) null
            else l.toSnap(s, hub.fillBitmap(l))
        }
        // o objeto desenhado como ele é, mas sem rotação/inclinação/curva e sem efeitos de cópia
        val all: List<ShapeLayer> = if (layer.kind == LayerKind.GROUP) layers else listOf(layer)
        val snaps = buildSnaps(all, visible = { it === layer || it.groupId != null && layerIsInside(it, layer) }, snap = snapOf, parent = layer.groupId)
        val own = snaps.lastOrNull() ?: run {
            EffectRegistry.maskEditing = false
            return
        }
        val flat = own.copy(
            rotation = 0f, rotX = 0f, rotY = 0f, skewX = 0f, skewY = 0f, bend = 0f, z = 0f,
            opacity = 1f, ghost = null, pre = emptyList(), warp = null
        )
        val cw = project.width.toFloat()
        val ch = project.height.toFloat()
        // a caixa do objeto inteira tem de caber no bitmap (um objeto maior que a tela, como uma imagem ampliada,
        // estourava o limite e a área saía deslocada): reduz a escala até a caixa caber em 1536 px
        val boxPx = maxOf(flat.w * cw, flat.h * ch, 1f)
        val s = minOf(1f, 1280f / maxOf(cw, ch), 1536f / boxPx)
        val rw = (cw * s).toInt().coerceAtLeast(16)
        val rh = (ch * s).toInt().coerceAtLeast(16)
        // caixa do objeto em px do quadro de captura (pode passar das bordas da composição)
        val bx = flat.x * rw
        val by = flat.y * rh
        val bw = (flat.w * rw).coerceAtLeast(8f)
        val bh = (flat.h * rh).coerceAtLeast(8f)
        val frame = FrameSnap(0, listOf(flat))
        binding.player.capture(frame, rw, rh) { full ->
            if (full == null) {
                EffectRegistry.maskEditing = false
                Toast.makeText(this, "Não deu para mostrar o objeto", Toast.LENGTH_SHORT).show()
                return@capture
            }
            // recorta a caixa do objeto (o que passa da tela fica transparente)
            val outW = Math.round(bw).coerceIn(8, 4096)
            val outH = Math.round(bh).coerceIn(8, 4096)
            val out = android.graphics.Bitmap.createBitmap(outW, outH, android.graphics.Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(out)
            c.drawBitmap(full, -bx, -by, null)
            full.recycle()
            try {
                val bgFile = java.io.File(cacheDir, "mask_bg.png")
                java.io.FileOutputStream(bgFile).use { out.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                out.recycle()
                if (EffectRegistry.isRig(e.id)) {
                    var rp: String? = null
                    e.rig?.let { rg ->
                        val rf = java.io.File(cacheDir, "rig_in.bin")
                        rg.writeTo(rf)
                        rp = rf.absolutePath
                    }
                    maskTarget = layer to e
                    rigEditor.launch(
                        Intent(this, RigEditorActivity::class.java)
                            .putExtra("bg_path", bgFile.absolutePath)
                            .putExtra("rig_path", rp)
                            .putExtra("template", EffectRegistry.get(e.id)?.rigTemplate ?: 0)
                            .putExtra("pose", e.valuesAt(time - layer.start))
                            .putExtra("mode", rigMode)
                    )
                    return@capture
                }
                if (EffectRegistry.isLiquify(e.id)) {
                    var fp: String? = null
                    e.field?.let { f ->
                        val ff = java.io.File(cacheDir, "field_in.bin")
                        f.writeTo(ff)
                        fp = ff.absolutePath
                    }
                    maskTarget = layer to e
                    fieldEditor.launch(
                        Intent(this, LiquifyEditorActivity::class.java)
                            .putExtra("bg_path", bgFile.absolutePath)
                            .putExtra("field_path", fp)
                    )
                    return@capture
                }
                var inPath: String? = null
                e.mask?.let { m ->
                    val f = java.io.File(cacheDir, "mask_in.png")
                    java.io.FileOutputStream(f).use { m.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                    inPath = f.absolutePath
                }
                maskTarget = layer to e
                maskEditor.launch(
                    Intent(this, MaskEditorActivity::class.java)
                        .putExtra("bg_path", bgFile.absolutePath)
                        .putExtra("mask_path", inPath)
                        .putExtra("mask_soft", e.maskSoft)
                )
            } catch (ex: Exception) {
                EffectRegistry.maskEditing = false
                Toast.makeText(this, "Não deu para abrir o editor", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private var partsTarget: ShapeLayer? = null

    private val partsEditor = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        EffectRegistry.maskEditing = false
        val l = partsTarget
        partsTarget = null
        val d = r.data
        if (l == null || r.resultCode != RESULT_OK || d == null) {
            pushFrame()
            return@registerForActivityResult
        }
        val names = d.getStringArrayExtra("names") ?: return@registerForActivityResult
        val types = d.getStringArrayExtra("types") ?: return@registerForActivityResult
        val paths = d.getStringArrayExtra("paths") ?: return@registerForActivityResult
        val paints = d.getStringArrayExtra("paints")
        var made = 0
        var last: ShapeLayer? = null
        for (i in names.indices) {
            val bmp = android.graphics.BitmapFactory.decodeFile(paths[i]) ?: continue
            val label = if (types[i] == "Parte") names[i] else "${names[i]} (${types[i]})"
            val pb = paints?.getOrNull(i)?.takeIf { it.isNotEmpty() }?.let { android.graphics.BitmapFactory.decodeFile(it) }
            val n = cutPart(l, bmp, label, made, pb) ?: continue
            made++
            last = n
        }
        if (made > 0) {
            // as partes cobrem o objeto original; ele fica escondido (não é apagado) para não aparecer por baixo
            l.hidden = true
            binding.composition.layers = scopeLayers()
            last?.let { select(it) }
            refreshClips()
            setTime(time)
            commit()
            Toast.makeText(this, "$made partes criadas. O objeto original ficou escondido.", Toast.LENGTH_LONG).show()
        }
        pushFrame()
    }

    /** Mostra o objeto sozinho (como no Recortar) e abre a tela "Partes do personagem". */
    private fun openPartsEditor(layer: ShapeLayer) {
        val src = hub.get(layer)
        if (layer.kind != LayerKind.IMAGE || src?.bitmap == null) {
            Toast.makeText(this, "A imagem ainda está carregando", Toast.LENGTH_SHORT).show()
            return
        }
        EffectRegistry.maskEditing = true
        val snapOf = { l: ShapeLayer ->
            val s = hub.get(l)
            if (l.isNull) null
            else if (l.kind != LayerKind.SHAPE && s?.bitmap == null) null
            else l.toSnap(s, hub.fillBitmap(l))
        }
        val snaps = buildSnaps(listOf(layer), visible = { it === layer }, snap = snapOf, parent = layer.groupId)
        val own = snaps.lastOrNull() ?: run {
            EffectRegistry.maskEditing = false
            return
        }
        val flat = own.copy(
            rotation = 0f, rotX = 0f, rotY = 0f, skewX = 0f, skewY = 0f, bend = 0f, z = 0f,
            opacity = 1f, ghost = null, pre = emptyList(), warp = null
        )
        val cw = project.width.toFloat()
        val ch = project.height.toFloat()
        val boxPx = maxOf(flat.w * cw, flat.h * ch, 1f)
        val s = minOf(1f, 1280f / maxOf(cw, ch), 1536f / boxPx)
        val rw = (cw * s).toInt().coerceAtLeast(16)
        val rh = (ch * s).toInt().coerceAtLeast(16)
        val bx = flat.x * rw
        val by = flat.y * rh
        val bw = (flat.w * rw).coerceAtLeast(8f)
        val bh = (flat.h * rh).coerceAtLeast(8f)
        binding.player.capture(FrameSnap(0, listOf(flat)), rw, rh) { full ->
            if (full == null) {
                EffectRegistry.maskEditing = false
                Toast.makeText(this, "Não deu para mostrar o objeto", Toast.LENGTH_SHORT).show()
                return@capture
            }
            val out = android.graphics.Bitmap.createBitmap(
                Math.round(bw).coerceIn(8, 4096), Math.round(bh).coerceIn(8, 4096), android.graphics.Bitmap.Config.ARGB_8888
            )
            android.graphics.Canvas(out).drawBitmap(full, -bx, -by, null)
            full.recycle()
            try {
                val bgFile = java.io.File(cacheDir, "parts_bg.png")
                java.io.FileOutputStream(bgFile).use { out.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                out.recycle()
                partsTarget = layer
                partsEditor.launch(Intent(this, PartesActivity::class.java).putExtra("bg_path", bgFile.absolutePath))
            } catch (ex: Exception) {
                EffectRegistry.maskEditing = false
                Toast.makeText(this, "Não deu para abrir as partes", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * Cria um objeto novo só com a área [mask] do objeto [l] (igual ao Recortar, mas o original continua na lista).
     * A parte entra logo acima de [l], depois das partes anteriores ([offset]).
     */
    private fun cutPart(l: ShapeLayer, mask: android.graphics.Bitmap, label: String, offset: Int, paintBmp: android.graphics.Bitmap? = null): ShapeLayer? {
        val src = hub.get(l)?.bitmap ?: return null
        val full = src.copy(android.graphics.Bitmap.Config.ARGB_8888, true) ?: return null
        full.setHasAlpha(true)
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        paint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
        android.graphics.Canvas(full).drawBitmap(mask, null, android.graphics.Rect(0, 0, full.width, full.height), paint)
        // pintura da parte arrancada: entra por cima, mesmo fora da área recortada
        if (paintBmp != null) {
            android.graphics.Canvas(full).drawBitmap(
                paintBmp, null, android.graphics.Rect(0, 0, full.width, full.height),
                android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
            )
        }
        var left = full.width
        var top = full.height
        var right = -1
        var bottom = -1
        val row = IntArray(full.width)
        for (y in 0 until full.height) {
            full.getPixels(row, 0, full.width, 0, y, full.width, 1)
            for (x in row.indices) {
                if ((row[x] ushr 24) <= 8) continue
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                bottom = y
            }
        }
        if (right < left) return null
        val piece = android.graphics.Bitmap.createBitmap(full, left, top, right - left + 1, bottom - top + 1)
        val id = UUID.randomUUID().toString()
        val dir = java.io.File(filesDir, "cuts").apply { mkdirs() }
        val file = java.io.File(dir, "$id.png")
        try {
            java.io.FileOutputStream(file).use { piece.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        } catch (e: java.io.IOException) {
            return null
        }
        val source = ImageSource(id)
        if (!source.load(applicationContext, Uri.fromFile(file))) return null

        val fw = piece.width.toFloat() / full.width
        val fh = piece.height.toFloat() / full.height
        val ox = (left + piece.width / 2f) / full.width - 0.5f
        val oy = (top + piece.height / 2f) / full.height - 0.5f
        val cw = project.width.toFloat()
        val ch = project.height.toFloat()
        fun box(x: Float, y: Float, w: Float, h: Float, rotation: Float): FloatArray {
            val a = Math.toRadians(rotation.toDouble())
            val c = kotlin.math.cos(a).toFloat()
            val sn = kotlin.math.sin(a).toFloat()
            val dx = ox * w * cw
            val dy = oy * h * ch
            val nx = x + w / 2f + (c * dx - sn * dy) / cw
            val ny = y + h / 2f + (sn * dx + c * dy) / ch
            return floatArrayOf(nx - w * fw / 2f, ny - h * fh / 2f, w * fw, h * fh)
        }
        val index = layers.indexOf(l)
        if (index < 0) return null
        val n = l.copy(id)
        n.name = label
        n.hidden = false
        n.uri = Uri.fromFile(file).toString()
        n.effects.removeAll { it.id == CutoutEffect.id }
        box(l.x, l.y, l.w, l.h, l.rotation).let { n.x = it[0]; n.y = it[1]; n.w = it[2]; n.h = it[3] }
        for (list in n.tracks) for (i in list.indices) {
            val k = list[i]
            val b = box(k.x, k.y, k.w, k.h, k.rotation)
            list[i] = Keyframe(
                k.t, b[0], b[1], b[2], b[3], k.rotation, k.opacity, k.z, k.rotX, k.rotY,
                k.skewX, k.skewY, k.curve.copyOf(), k.bend
            )
        }
        hub.put(id, source)
        layers.add(index + 1 + offset, n)
        return n
    }

    /** [l] está dentro de [group], em qualquer nível. */
    private fun layerIsInside(l: ShapeLayer, group: ShapeLayer): Boolean {
        var id = l.groupId
        var guard = 0
        while (id != null && guard++ < 16) {
            if (id == group.id) return true
            id = layers.firstOrNull { it.id == id }?.groupId
        }
        return false
    }

    private val pickMedia = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importMedia(uri)
    }
    private val pickFillImage = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {
                // sem permissão persistente: ainda funciona nesta sessão
            }
            if (::fill.isInitialized) fill.setImage(uri.toString(), selected)
        }
    }
    private val pickAudio = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importMedia(uri)
    }

    private val layers = mutableListOf<ShapeLayer>()

    /** Camadas marcadas por "Selecionar todas" (vazio = vale só a camada selecionada). */
    private val multi = LinkedHashSet<String>()

    /** Modo seleção: false = barra de ações, true = barra de alinhar. */
    private var alignMode = false

    /** Editar grupo: enquanto não for null, só os membros dele aparecem e podem ser editados. */
    private var editingGroup: ShapeLayer? = null

    /** O painel de borda aberto é o de um grupo: a borda escolhida vale para as formas de dentro. */
    private var groupBorderOpen = false
    private var copiedLayers: List<ShapeLayer> = emptyList()
    private var copiedStyle: ShapeLayer? = null
    private var copiedMotion: ShapeLayer? = null
    private var selected: ShapeLayer? = null

    // Reprodução: tempo atual em segundos e relógio pelo Choreographer (sincronizado com o vsync)
    private var time = 0f
    private var playing = false
    private var lastFrameNanos = 0L
    private val clipBars = mutableListOf<Pair<ShapeLayer, View>>()

    // Claude Engine: na reprodução, baixa sozinho os pixels do vídeo no preview se o aparelho engasgar
    @Suppress("DEPRECATION")
    private val quality by lazy { com.edition.mynative.movemotion.engine.AdaptiveQuality(windowManager.defaultDisplay.refreshRate) }
    private var userSide = 1920

    /** Sala de keyframes atual (a ferramenta aberta decide; o gráfico também pode trocar). */
    private var room = Track.MOVE

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!playing || _binding == null) return
            if (lastFrameNanos != 0L) {
                quality.onFrame((frameTimeNanos - lastFrameNanos) / 1_000_000f, SystemClock.uptimeMillis())
                // aparelho fraco: os efeitos já começam num nível mais alto (sem esperar o controle perceber o engasgo)
                EffectRegistry.qualityLevel = maxOf(quality.level(), com.edition.mynative.movemotion.engine.DeviceTier.baseLevel)
                binding.player.setRenderScale(
                    if (com.edition.mynative.movemotion.engine.FxSettings.adaptiveRes) quality.renderScale() else 1f
                )
                val side = quality.side(userSide)
                if (hub.previewSide != side) hub.previewSide = side
                val dt = ((frameTimeNanos - lastFrameNanos) / 1_000_000_000f).coerceAtMost(0.1f)
                // o relógio mestre é o som que está saindo no alto-falante: o preview acompanha o
                // áudio (sem áudio no projeto, ou se a saída falhar, usa o relógio de vídeo)
                val heard = audio.clockTime()
                var t = if (heard.isNaN()) time + dt else maxOf(heard, time)
                val total = totalDuration()
                if (t >= total) {
                    t %= total // reprodução em loop
                    audio.resync()
                }
                setTime(t)
                audio.update(layers, time, true)
            }
            lastFrameNanos = frameTimeNanos
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    /** Voltar fecha o painel de adicionar; depois tira a seleção da forma; só então sai do projeto. */
    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            when {
                addPanel.isOpen -> addPanel.close()
                multi.isNotEmpty() -> exitSelection()
                curve.isOpen -> curve.close()
                effectsPanel.isOpen -> effectsPanel.close()
                fill.isOpen -> fill.close()
                shapeEdit.isOpen -> shapeEdit.close()
                props.isOpen -> props.close()
                transform.isOpen -> transform.close()
                selected != null -> select(null)
                editingGroup != null -> exitGroupEdit()
            }
        }
    }

    private fun updateBack() {
        backCallback.isEnabled = (::addPanel.isInitialized && addPanel.isOpen) ||
            (::props.isInitialized && props.isOpen) ||
            multi.isNotEmpty() || editingGroup != null ||
            (::effectsPanel.isInitialized && effectsPanel.isOpen) ||
            (::curve.isInitialized && curve.isOpen) ||
            (::shapeEdit.isInitialized && shapeEdit.isOpen) ||
            (::fill.isInitialized && fill.isOpen) ||
            (::transform.isInitialized && transform.isOpen) || selected != null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.edition.mynative.movemotion.engine.FxSettings.load(this)

        val id = intent.getStringExtra(EXTRA_ID)
        val loaded = id?.let { ProjectStore.get(this, it) }
        if (loaded == null) {
            finish()
            return
        }
        project = loaded
        EffectRegistry.aspect = loaded.width.toFloat() / loaded.height.coerceAtLeast(1)
        EffectRegistry.compWidth = loaded.width.toFloat()

        _binding = ActivityProjectBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applyComposition(project.width, project.height, project.background)
        setupTopBar()
        setupCutButton()

        effectsPanel = EffectListPanel(
            activity = this,
            b = binding.effectsPanel,
            currentTime = { time },
            onChange = { pushFrame() },
            onCommit = { commit() },
            onOpenChanged = { updateBack() },
            onAdd = { openEffectPicker() },
            onOpenCurve = { l, e, i, name -> curve.openEffect(l, e, i, name) },
            onEditArea = { l, e -> openMaskEditor(l, e) },
            onPoseRig = { l, e -> openMaskEditor(l, e, RigCanvasView.POSE) },
            onRigUi = { updateRigOverlay() }
        )
        binding.composition.onRigSelect = { effectsPanel.syncRigPart(); effectsPanel.showPartCurve() }
        addPanel = AddPanel(
            activity = this,
            b = binding.addPanel,
            onShapePicked = { type -> addShape(type) },
            onPickMedia = { pickMedia.launch(arrayOf("video/*", "image/*")) },
            onPickAudio = { pickAudio.launch(arrayOf("audio/*")) },
            onAddText = { promptText(null) },
            onAddRig = { t -> addRigElement(t) },
            onAddNull = { addNullObject() },
            onVectorDraw = { openVectorEditor() },
            onOpenChanged = { updateBack() }
        )
        onBackPressedDispatcher.addCallback(this, backCallback)
        binding.btnAddMedia.setOnClickListener { addPanel.open() }
        // segurar o dedo num ícone mostra o nome dele (nenhum botão foi removido)
        listOf(
            binding.btnUndo, binding.btnRedo, binding.btnSkipStart, binding.btnPlayLoop,
            binding.btnSkipEnd, binding.btnAddLayer, binding.btnFit, binding.btnLock,
            binding.btnSettings, binding.btnExport, binding.btnAddMedia
        ).forEach { v -> v.contentDescription?.let { androidx.appcompat.widget.TooltipCompat.setTooltipText(v, it) } }
        listOf(
            binding.toolsPanel.btnToolSpeed, binding.toolsPanel.btnToolSplitLeft,
            binding.toolsPanel.btnToolSplit, binding.toolsPanel.btnToolSplitRight,
            binding.toolsPanel.btnToolStretchA, binding.toolsPanel.btnToolStretchB,
            binding.toolsPanel.btnToolMute
        ).forEach { v -> v.contentDescription?.let { androidx.appcompat.widget.TooltipCompat.setTooltipText(v, it) } }
        // o quadrado com + é o menu de camadas (duplicar, copiar, colar...); o + verde adiciona objetos
        binding.btnAddLayer.setOnClickListener { showLayerMenu(it) }

        // modo seleção (barra verde): agrupar, máscaras, excluir e alinhar
        binding.btnSelClose.setOnClickListener { exitSelection() }
        binding.btnSelGroup.setOnClickListener { groupSelected(0) }
        binding.btnSelMask.setOnClickListener { groupSelected(1) }
        binding.btnSelMaskInv.setOnClickListener { groupSelected(2) }
        binding.btnSelDelete.setOnClickListener { deleteMulti() }
        binding.btnSelNext.setOnClickListener {
            alignMode = true
            updateSelectionUi()
        }
        binding.btnAlignClose.setOnClickListener { exitSelection() }
        binding.btnGroupEditBack.setOnClickListener { exitGroupEdit() }
        binding.btnAlignBack.setOnClickListener {
            alignMode = false
            updateSelectionUi()
        }
        listOf(
            binding.btnAl0, binding.btnAl1, binding.btnAl2, binding.btnAl3,
            binding.btnAl4, binding.btnAl5, binding.btnAl6, binding.btnAl7
        ).forEachIndexed { i, b -> b.setOnClickListener { alignSelected(i) } }

        setupShapes()
    }

    /** Liga o preview, a barra da forma e o painel de ferramentas. */
    private fun setupShapes() {
        hub = MediaHub(
            this,
            onReady = { _binding?.player?.redraw() },
            // a fonte acabou de carregar: o quadro antigo não a inclui, então remonta
            onLoaded = {
                if (_binding != null) {
                    requestVideoFrames()
                    pushFrame()
                }
            }
        )
        audio = AudioEngine(this)

        layers.addAll(ProjectStore.loadLayers(this, project.id))
        marks.addAll(ProjectStore.loadMarks(this, project.id))
        lastSnap = snapshot()
        audio.prepare(layers) // já decodifica o som para o play não esperar
        binding.composition.layers = scopeLayers()
        binding.composition.isVisibleAt = { isVisibleAt(it) }
        binding.composition.onPick = { layer -> select(layer) }
        binding.composition.onChanged = {
            pushFrame()
            if (::transform.isInitialized && transform.isOpen) transform.refresh()
        }
        binding.composition.onCommit = {
            if (multi.isNotEmpty()) layers.filter { it.id in multi }.forEach { it.captureChanged(time) }
            else selected?.captureChanged(time)
            commit()
        }

        binding.btnShapeBack.setOnClickListener { select(null) }
        binding.btnShapeDelete.setOnClickListener { deleteSelected() }
        binding.btnShapeMore.setOnClickListener { showMore(it) }
        binding.btnShapeLink.setOnClickListener { showLinkMenu(it) }

        binding.edtShapeName.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                saveShapeName()
                v.clearFocus()
                hideKeyboard(v)
                true
            } else false
        }

        props = PropertyPanel(
            activity = this,
            root = binding.propPanel,
            title = binding.propTitle,
            closeButton = binding.btnPropClose,
            content = binding.propContent,
            currentTime = { time },
            onChange = {
                selected?.let {
                    if (it.kind == LayerKind.TEXT) hub.refreshText(it)
                    if (groupBorderOpen && it.kind == LayerKind.GROUP) applyGroupBorder(it)
                }
                pushFrame()
            },
            onCommit = {
                selected?.let { if (groupBorderOpen && it.kind == LayerKind.GROUP) applyGroupBorder(it) }
                commit()
                refreshClips()
            },
            onStructure = {
                refreshClips()
                setTime(time)
            },
            onOpenChanged = { updateBack() },
            onRoom = { setRoom(it) }
        )

        transform = TransformPanel(
            activity = this,
            b = binding.transformPanel,
            project = { project },
            previewSize = { Pair(binding.composition.width, binding.composition.height) },
            currentTime = { time },
            onChange = { pushFrame() },
            onCommit = {
                commit()
                refreshClips()
            },
            onOpenChanged = { updateBack() },
            onOpenCurve = {
                val l = selected
                if (l != null) {
                    val r = transform.room
                    transform.close()
                    curve.open(l, r)
                }
            },
            onRoom = { setRoom(it) },
            onPivotEdit = { binding.composition.pivotEdit = it },
            onAnchorEdit = { binding.composition.anchorEdit = it },
            snapTargets = { me -> layers.filter { it.id != me.id && it.shown && isVisibleAt(it) && it.groupId == me.groupId } },
            onGuides = { x, y -> binding.composition.setGuides(x, y) }
        )

        curve = CurvePanel(
            activity = this,
            b = binding.curvePanel,
            currentTime = { time },
            onChange = { pushFrame() },
            onCommit = {
                commit()
                refreshClips()
            },
            onOpenChanged = { updateBack() },
            onRoom = { setRoom(it) }
        )

        shapeEdit = ShapeEditPanel(
            activity = this,
            b = binding.shapeEditPanel,
            currentTime = { time },
            onChange = { pushFrame() },
            onCommit = {
                commit()
                refreshClips()
            },
            onOpenChanged = { updateBack() },
            onOpenCurve = { track ->
                val l = selected
                if (l != null) {
                    shapeEdit.close()
                    curve.open(l, track)
                }
            },
            onRoom = { setRoom(it) },
            onChangeType = {
                val l = selected
                if (l != null) {
                    shapeEdit.close()
                    props.showEditShape(l)
                }
            }
        )

        fill = FillPanel(
            activity = this,
            b = binding.fillPanel,
            currentTime = { time },
            onChange = {
                selected?.let {
                    if (it.kind == LayerKind.TEXT) hub.refreshText(it)
                    if (it.kind == LayerKind.GROUP) applyGroupFill(it)
                }
                pushFrame()
            },
            onCommit = {
                selected?.let { if (it.kind == LayerKind.GROUP) applyGroupFill(it) }
                commit()
                refreshClips()
            },
            onOpenChanged = { updateBack() },
            onPickImage = { pickFillImage.launch(arrayOf("image/*")) },
            onOpenCurve = { track ->
                val l = selected
                if (l != null) {
                    fill.close()
                    curve.open(l, track)
                }
            },
            onRoom = { setRoom(it) },
            onEyedropper = { on -> setLoupe(on) }
        )

        val tools = binding.toolsPanel
        tools.btnToolFill.setOnClickListener {
            val l = selected ?: return@setOnClickListener
            if (l.kind == LayerKind.SHAPE || l.kind == LayerKind.TEXT || l.kind == LayerKind.GROUP ||
                l.kind == LayerKind.IMAGE || l.kind == LayerKind.VIDEO
            ) {
                props.close()
                fill.open(l)
            }
            else soon(R.string.only_shapes_text)
        }
        tools.btnToolBorder.setOnClickListener {
            val l = selected ?: return@setOnClickListener
            if (l.kind != LayerKind.AUDIO) {
                // grupo: a borda escolhida vale para as formas de dentro
                groupBorderOpen = l.kind == LayerKind.GROUP
                props.showBorder(l)
            } else {
                soon(R.string.no_visual)
            }
        }
        tools.btnToolOpacity.setOnClickListener { visualTool { props.showOpacity(it) } }
        tools.btnToolTransform.setOnClickListener {
            visualTool {
                props.close()
                transform.open(it)
            }
        }
        // efeitos do grupo: valem para o grupo inteiro (o grupo é desenhado como uma camada só)
        // Efeitos: tela própria, separada do editor (o preview pausa ao sair); por enquanto só fundo e título
        tools.btnToolEffects.setOnClickListener {
            groupBorderOpen = false
            props.close()
            // para tudo ANTES de sair (play, áudio, quadros): nada do preview roda enquanto a tela de Efeitos está aberta
            pause()
            val sel = selected
            if (sel != null) effectsPanel.open(sel)
            // já tem efeitos: abre direto a lista; a tela de escolha só vem pelo "+ Adicionar efeito" (ou se estiver vazia)
            if (sel == null || sel.effects.isEmpty()) openEffectPicker()
        }
        props.onSetSpeed = { g, v -> setGroupSpeed(g, v) }
        tools.btnToolSpeed.setOnClickListener {
            groupBorderOpen = false
            selected?.let { props.showSpeed(it) }
        }
        tools.btnToolEditShape.setOnClickListener {
            val l = selected ?: return@setOnClickListener
            when (l.kind) {
                LayerKind.SHAPE -> {
                    props.close()
                    shapeEdit.open(l)
                }
                LayerKind.TEXT -> promptText(l)
                LayerKind.GROUP -> enterGroupEdit(l)
                // imagem/vídeo: editor de tamanho (X e Y, régua e keyframes), igual ao das formas
                LayerKind.IMAGE, LayerKind.VIDEO -> {
                    props.close()
                    shapeEdit.open(l)
                }
                else -> soon(R.string.no_visual)
            }
        }
        tools.btnToolMute.setOnClickListener {
            val l = selected ?: return@setOnClickListener
            if (l.kind == LayerKind.VIDEO || l.kind == LayerKind.AUDIO) {
                showVolumeDialog(l)
            } else {
                soon(R.string.no_audio_layer)
            }
        }
        tools.btnToolSplitLeft.setOnClickListener { trimLeft() }
        tools.btnToolSplit.setOnClickListener { splitAtPlayhead() }
        tools.btnToolSplitRight.setOnClickListener { trimRight() }
        // fora do clipe a agulha troca os 3 botões de dividir por 2: o 1º é o mais perto do clipe
        tools.btnToolStretchA.setOnClickListener { if (playheadSide() < 0) moveClipToPlayhead() else stretchRight() }
        tools.btnToolStretchB.setOnClickListener { if (playheadSide() < 0) stretchLeft() else moveClipToPlayhead() }

        // Reprodução e navegação no tempo
        binding.btnPlayLoop.setOnClickListener { if (playing) pause() else play() }
        binding.btnSkipStart.setOnClickListener { pause(); setTime(0f) }
        binding.btnSkipEnd.setOnClickListener { pause(); setTime(totalDuration()) }
        binding.ruler.onScrubStart = { pause() }
        binding.markOverlay.ruler = binding.ruler
        binding.ruler.onViewChanged = { binding.markOverlay.invalidate() }
        binding.ruler.onTap = { x, y -> onRulerTap(x, y) }
        binding.txtTimecode.setOnClickListener { toggleMarkAtPlayhead() }
        binding.txtTimecode.setOnLongClickListener { showMarksMenu(it); true }
        refreshMarks()
        binding.ruler.onScrub = { t -> setTime(t) }

        // Arrastar na horizontal em qualquer ponto da timeline também navega pelo tempo
        binding.clipScroll.onDragStart = { pause() }
        binding.clipScroll.onDrag = { dx -> setTime(time - dx / binding.ruler.pixelsPerSecond) }
        // pinça (dois dedos) na timeline ou na régua: zoom
        binding.clipScroll.onZoom = { f -> zoomTimeline(f) }
        binding.clipScroll.onZoomRows = { f -> zoomRows(f) }
        binding.ruler.onZoom = { f -> zoomTimeline(f) }

        binding.btnUndo.setOnClickListener { undo() }
        binding.btnRedo.setOnClickListener { redo() }
        binding.btnFit.setOnClickListener { fitTimeline() }
        binding.btnFull.setOnClickListener { showPreviewResolutionMenu(it) }
        applyPreviewResolution(
            getSharedPreferences("movemotion_prefs", MODE_PRIVATE).getInt("preview_p", 0), save = false
        )
        updateUndoButtons()

        refreshClips()
        setTime(0f)
    }

    private fun visualTool(action: (ShapeLayer) -> Unit) {
        val l = selected ?: return
        groupBorderOpen = false
        if (l.hasVisual) action(l) else soon(R.string.no_visual)
    }

    // ---- Desfazer / refazer ----

    private fun snapshot(): String = snapshotOf(
        ProjectStore.layersToJson(layers).toString(),
        ProjectStore.marksToJson(marks).toString()
    )

    private fun snapshotOf(layersText: String, marksText: String): String =
        "{\"layers\":" + layersText + ",\"marks\":" + marksText + "}"

    /** Ponto de desfazer: o texto só fica inteiro até ser comprimido em segundo plano (GZIP, ~15x menor). */
    private class Snap(@Volatile var raw: String?) {
        @Volatile var zip: ByteArray? = null

        fun text(): String {
            raw?.let { return it }
            val z = zip ?: return ""
            return try {
                java.util.zip.GZIPInputStream(z.inputStream()).bufferedReader(Charsets.UTF_8).use { it.readText() }
            } catch (e: Throwable) {
                ""
            }
        }
    }

    private val snapPool = java.util.concurrent.Executors.newSingleThreadExecutor()

    private fun snapOf(text: String): Snap {
        val sn = Snap(text)
        snapPool.execute {
            try {
                val bo = java.io.ByteArrayOutputStream()
                java.util.zip.GZIPOutputStream(bo).writer(Charsets.UTF_8).use { it.write(text) }
                sn.zip = bo.toByteArray()
                sn.raw = null
            } catch (e: Throwable) {
                // sem memória para comprimir: mantém o texto como está
            }
        }
        return sn
    }

    private val commitPool = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val commitsPending = java.util.concurrent.atomic.AtomicInteger(0)

    /** Espera os salvamentos/desfazer pendentes terminarem (desfazer, sair da tela e exportar precisam do estado final). */
    private fun settleCommits() {
        try {
            commitPool.submit {}.get(3, java.util.concurrent.TimeUnit.SECONDS)
        } catch (e: Throwable) {
        }
    }

    /**
     * Chamar depois de qualquer mudança concluída: salva e guarda um ponto de desfazer.
     * Na thread principal só se tira uma cópia das camadas (barato); montar o texto, comprimir e gravar
     * roda em segundo plano, para a interface não travar com projetos grandes.
     */
    private fun commit() {
        // se o segundo plano está atrasado, espera um pouco em vez de empilhar cópias na memória
        if (commitsPending.get() >= 3) settleCommits()
        val copy = layers.map { it.copy(it.id) }
        val mk = marks.toList()
        val pid = project.id
        commitsPending.incrementAndGet()
        commitPool.execute {
            try {
                val ls = ProjectStore.layersToJson(copy).toString()
                val s = snapshotOf(ls, ProjectStore.marksToJson(mk).toString())
                if (s != lastSnap) {
                    undoStack.add(snapOf(lastSnap))
                    if (undoStack.size > 60) undoStack.removeAt(0)
                    redoStack.clear()
                    lastSnap = s
                    runOnUiThread { if (_binding != null) updateUndoButtons() }
                }
                ProjectStore.saveLayersText(applicationContext, pid, ls)
                ProjectStore.saveMarks(applicationContext, pid, mk)
            } catch (e: Throwable) {
                // sem memória ou erro ao gravar: o próximo commit tenta de novo
            } finally {
                commitsPending.decrementAndGet()
            }
        }
    }

    private fun openEffectPicker() {
        pause()
        pickEffect.launch(android.content.Intent(this, EffectsActivity::class.java))
    }

    private fun undo() {
        props.close()
        transform.close()
        curve.close()
        shapeEdit.close()
        fill.close()
        settleCommits()
        if (undoStack.isEmpty()) return
        redoStack.add(snapOf(lastSnap))
        lastSnap = undoStack.removeAt(undoStack.lastIndex).text()
        applySnapshot(lastSnap)
    }

    private fun redo() {
        props.close()
        transform.close()
        curve.close()
        shapeEdit.close()
        fill.close()
        settleCommits()
        if (redoStack.isEmpty()) return
        undoStack.add(snapOf(lastSnap))
        lastSnap = redoStack.removeAt(redoStack.lastIndex).text()
        applySnapshot(lastSnap)
    }

    private fun applySnapshot(json: String) {
        val parsed = try {
            if (json.trimStart().startsWith("{")) {
                val o = org.json.JSONObject(json)
                ProjectStore.layersFromJson(o.getJSONArray("layers")) to
                    ProjectStore.marksFromJson(o.optJSONArray("marks"))
            } else {
                ProjectStore.layersFromJson(JSONArray(json)) to marks.toList()
            }
        } catch (e: Exception) {
            return
        }
        val restored = parsed.first
        marks.clear()
        marks.addAll(parsed.second)
        refreshMarks()
        val keepId = selected?.id
        val hadSelection = selected != null
        layers.clear()
        layers.addAll(restored)
        layers.forEach { hub.refreshText(it) }
        binding.composition.layers = scopeLayers()
        selected = layers.firstOrNull { it.id == keepId }
        if (::effectsPanel.isInitialized) effectsPanel.retarget(selected)
        if (selected != null || hadSelection) applySelectionUi()
        saveLayers()
        refreshClips()
        setTime(time)
        updateUndoButtons()
        updateBack()
    }

    private fun updateUndoButtons() {
        val b = _binding ?: return
        b.btnUndo.isEnabled = undoStack.isNotEmpty()
        b.btnUndo.alpha = if (undoStack.isNotEmpty()) 1f else 0.35f
        b.btnRedo.isEnabled = redoStack.isNotEmpty()
        b.btnRedo.alpha = if (redoStack.isNotEmpty()) 1f else 0.35f
    }

    // ---- Importar mídia e texto ----

    private fun displayName(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }

    /** Descobre se é vídeo, imagem ou áudio, lê as dimensões em segundo plano e cria a camada. */
    private fun importMedia(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: Exception) {
        }
        val mime = contentResolver.getType(uri) ?: ""
        val kind = when {
            mime.startsWith("video/") -> LayerKind.VIDEO
            mime.startsWith("image/") -> LayerKind.IMAGE
            mime.startsWith("audio/") -> LayerKind.AUDIO
            else -> {
                soon(R.string.media_unsupported)
                return
            }
        }
        addPanel.close()
        soon(R.string.importing)
        val id = UUID.randomUUID().toString()
        val startAt = time
        val app = applicationContext
        Thread {
            var source: MediaSource? = null
            var aspect = 1f
            var dur = 0f
            var ok: Boolean
            when (kind) {
                LayerKind.IMAGE -> {
                    val s = ImageSource(id)
                    ok = s.load(app, uri)
                    aspect = s.aspect
                    source = s
                }
                LayerKind.VIDEO -> {
                    val s = VideoSource(app, id, uri)
                    ok = s.open()
                    aspect = s.aspect
                    dur = s.durationSec
                    source = s
                }
                else -> {
                    dur = audioDurationSec(app, uri)
                    ok = dur > 0f
                }
            }
            val name = displayName(uri)
            runOnUiThread {
                if (_binding == null || !ok) {
                    source?.release()
                    if (_binding != null) soon(R.string.media_unsupported)
                } else {
                    source?.let { hub.put(id, it) }
                    addMediaLayer(id, uri, kind, aspect, dur, startAt, name)
                }
            }
        }.start()
    }

    private fun compAspect() = project.width.toFloat() / project.height.coerceAtLeast(1)

    private fun addMediaLayer(
        id: String, uri: Uri, kind: LayerKind, aspect: Float, dur: Float, startAt: Float, fileName: String?
    ) {
        val bound = if (kind == LayerKind.VIDEO) 1f else 0.8f
        var h = bound
        var w = h * aspect / compAspect()
        if (w > bound) {
            w = bound
            h = w * compAspect() / aspect
        }
        val n = layers.count { it.kind == kind } + 1
        val fallback = getString(
            when (kind) {
                LayerKind.VIDEO -> R.string.kind_video
                LayerKind.IMAGE -> R.string.kind_image
                else -> R.string.kind_audio
            }
        ) + " $n"
        addLayer(
            ShapeLayer(
                id = id,
                type = ShapeType.SQUARE,
                name = (fileName ?: fallback).take(24),
                x = (1f - w) / 2f,
                y = (1f - h) / 2f,
                w = w,
                h = h,
                color = when (kind) {
                    LayerKind.VIDEO -> 0xFF42A5F5.toInt()
                    LayerKind.IMAGE -> 0xFFFFA726.toInt()
                    else -> 0xFFAB47BC.toInt()
                },
                start = startAt,
                duration = if (dur > 0f) dur else project.layerSeconds.toFloat().coerceAtLeast(1f),
                kind = kind,
                uri = uri.toString()
            )
        )
    }

    /** Diálogo de texto: cria uma camada de texto ou edita a existente. */
    private fun promptText(edit: ShapeLayer?) {
        addPanel.close()
        val input = EditText(this).apply {
            setText(edit?.text ?: "")
            setSelection(text.length)
            hint = getString(R.string.text_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 4
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle(if (edit == null) R.string.add_text else R.string.edit_text)
            .setView(box)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                val txt = input.text.toString().trim()
                if (txt.isNotEmpty()) {
                    if (edit == null) addText(txt) else applyText(edit, txt)
                }
            }
            .show()
    }

    private fun addText(txt: String) {
        val id = UUID.randomUUID().toString()
        val src = TextSource(id)
        src.render(txt, TEXT_COLOR)
        hub.put(id, src)
        val h = 0.18f
        var w = h * src.aspect / compAspect()
        var hh = h
        if (w > 0.9f) {
            w = 0.9f
            hh = w * compAspect() / src.aspect
        }
        addLayer(
            ShapeLayer(
                id = id,
                type = ShapeType.SQUARE,
                name = txt.lineSequence().first().take(18),
                x = (1f - w) / 2f,
                y = (1f - hh) / 2f,
                w = w,
                h = hh,
                color = TEXT_COLOR,
                start = time,
                duration = project.layerSeconds.toFloat().coerceAtLeast(1f),
                kind = LayerKind.TEXT,
                text = txt
            )
        )
    }

    private fun applyText(l: ShapeLayer, txt: String) {
        l.text = txt
        l.name = txt.lineSequence().first().take(18)
        hub.get(l)
        hub.refreshText(l)
        val a = hub.textAspect(l)
        val c = l.x + l.w / 2f
        l.w = (l.h * a / compAspect()).coerceIn(0.02f, 4f)
        l.x = c - l.w / 2f
        binding.edtShapeName.setText(l.name)
        commit()
        refreshClips()
        pushFrame()
    }

    // ---- Timeline: zoom, setas de recorte e segurar-e-arrastar ----

    /** Escala das linhas da timeline (pinça na vertical): menor = cabem mais objetos na tela. */
    private var rowScale = 1f

    private fun zoomRows(factor: Float) {
        val ns = (rowScale * factor).coerceIn(0.4f, 1.6f)
        if (ns == rowScale) return
        rowScale = ns
        for (i in 0 until binding.clipList.childCount) styleRow(binding.clipList.getChildAt(i))
    }

    /** Aplica [rowScale] a uma linha: altura, espaço, ícones e texto. */
    private fun styleRow(row: View) {
        val d = resources.displayMetrics.density
        val sc = rowScale
        (row.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
            lp.height = (32f * d * sc).toInt()
            lp.bottomMargin = (5f * d * sc).toInt().coerceAtLeast((2f * d).toInt())
            row.layoutParams = lp
        }
        row.findViewById<ClipBarView>(R.id.txtClipName)
            ?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, (15f * sc).coerceAtLeast(8f))
        row.findViewById<LinearLayout>(R.id.clipPill)?.let { pill ->
            (pill.getChildAt(0) as? View)?.layoutParams = LinearLayout.LayoutParams(
                (20f * d * sc).toInt(), (20f * d * sc).toInt()
            )
        }
        row.findViewById<View>(R.id.viewClipColor)?.let { v ->
            v.layoutParams = (v.layoutParams as LinearLayout.LayoutParams).apply {
                width = (19f * d * sc).toInt()
                height = (19f * d * sc).toInt()
                marginStart = (7f * d * sc).toInt()
            }
        }
    }

    /** Pinça: aproxima ou afasta a timeline (só redimensiona as barras, sem recriar). */
    private fun zoomTimeline(factor: Float) {
        val d = resources.displayMetrics.density
        val now = binding.ruler.pixelsPerSecond
        val pps = (now * factor).coerceIn(6f * d, 1500f * d)
        if (pps == now) return
        binding.ruler.pixelsPerSecond = pps
        binding.ruler.invalidate()
        val minW = (24 * d).toInt()
        clipBars.forEach { (layer, bar) ->
            bar.layoutParams = bar.layoutParams.apply {
                width = (layer.duration * pps).toInt().coerceAtLeast(minW) + 2 * ClipBarView.insetPx(d)
            }
        }
        updateClipOffsets()
    }

    /** Seta da esquerda recorta/estende o início; a da direita, o fim. [dxPx] vem da tela. */
    private fun trimByHandle(l: ShapeLayer, bar: View, left: Boolean, dxPx: Float) {
        val pps = binding.ruler.pixelsPerSecond
        var dt = dxPx / pps
        val minDur = 0.1f
        val isMedia = l.kind == LayerKind.VIDEO || l.kind == LayerKind.AUDIO
        if (left) {
            dt = dt.coerceAtLeast(-l.start)
            if (isMedia) dt = dt.coerceAtLeast(-l.srcStart / l.speed)
            dt = dt.coerceAtMost(l.duration - minDur)
            if (dt == 0f) return
            if (isMedia) l.srcStart += dt * l.speed
            l.shiftKeyframes(dt)
            l.start += dt
            l.duration -= dt
        } else {
            val nd = (l.duration + dt).coerceAtLeast(minDur)
            if (nd == l.duration) return
            l.duration = nd
        }
        val minW = (24 * resources.displayMetrics.density).toInt()
        bar.layoutParams = bar.layoutParams.apply {
            width = (l.duration * pps).toInt().coerceAtLeast(minW) + 2 * ClipBarView.insetPx(resources.displayMetrics.density)
        }
        updateClipOffsets()
        pushFrame()
    }

    private var moveOrigStart = 0f
    private var moveCumDx = 0f
    private var moveRowH = 0

    /** Início original de cada clipe do grupo (seleção múltipla) quando o arrasto começou. */
    private val moveGroup = LinkedHashMap<String, Float>()

    private fun beginClipMove(l: ShapeLayer, bar: View) {
        moveGroup.clear()
        if (l.id in multi) {
            val ids = HashSet<String>(multi)
            layers.filter { it.id in multi && it.kind == LayerKind.GROUP }.forEach { g ->
                descendants(g).forEach { ids.add(it.id) }
            }
            layers.forEach { if (it.id in ids) moveGroup[it.id] = it.start }
        }
        moveOrigStart = l.start
        moveCumDx = 0f
        moveRowH = ((bar.parent as? View)?.height ?: bar.height).coerceAtLeast(1)
        bar.translationZ = 8f * resources.displayMetrics.density
    }

    /** Move o clipe no tempo (com ímã na agulha, no zero e nas pontas dos outros clipes). */
    private fun moveClipLive(l: ShapeLayer, bar: View, dx: Float, totalDy: Float) {
        val pps = binding.ruler.pixelsPerSecond
        moveCumDx += dx
        var ns = (moveOrigStart + moveCumDx / pps).coerceAtLeast(0f)
        val snapPx = 10f * resources.displayMetrics.density
        val points = mutableListOf(0f, time)
        marks.forEach { points.add(it.t) }
        scopeLayers().forEach { o ->
            if (o.id != l.id && o.id !in moveGroup) { points.add(o.start); points.add(o.start + o.duration) }
        }
        var best = snapPx
        var snapped = ns
        for (c in points) {
            val dl = kotlin.math.abs(ns - c) * pps
            if (dl < best) { best = dl; snapped = c }
            val dr = kotlin.math.abs(ns + l.duration - c) * pps
            if (dr < best) { best = dr; snapped = c - l.duration }
        }
        if (moveGroup.isNotEmpty()) {
            // todos os clipes marcados andam juntos, com o mesmo deslocamento (nenhum passa do zero)
            val delta = (snapped - moveOrigStart).coerceAtLeast(-moveGroup.values.min())
            layers.forEach { o -> moveGroup[o.id]?.let { o.start = it + delta } }
            bar.translationY = 0f
        } else {
            val before = l.start
            l.start = snapped.coerceAtLeast(0f)
            if (l.kind == LayerKind.GROUP) {
                val dt = l.start - before
                descendants(l).forEach { it.start = (it.start + dt).coerceAtLeast(0f) }
            }
            bar.translationY = totalDy
        }
        updateClipOffsets()
    }

    /** Soltou: o deslocamento vertical vira troca de linha (e de ordem de desenho). */
    private fun finishClipMove(l: ShapeLayer, bar: View, totalDy: Float) {
        if (moveGroup.isNotEmpty()) {
            // grupo: só muda o tempo; a ordem das linhas fica como está
            moveGroup.clear()
            bar.translationY = 0f
            afterTimelineEdit()
            return
        }
        val scoped = scopeLayers().toMutableList()
        val n = scoped.size
        val row = n - 1 - scoped.indexOf(l)
        val moved = (totalDy / moveRowH).roundToInt()
        val newRow = (row + moved).coerceIn(0, n - 1)
        if (newRow != row) {
            // a nova ordem ocupa os mesmos lugares da lista (membros de grupo ficam onde estão)
            val ids = scoped.map { it.id }.toSet()
            val slots = layers.indices.filter { layers[it].id in ids }
            scoped.remove(l)
            scoped.add(n - 1 - newRow, l)
            slots.forEachIndexed { k, idx -> layers[idx] = scoped[k] }
            binding.composition.layers = scopeLayers()
        }
        afterTimelineEdit()
    }

    // ---- Editar grupo ----

    /** Tudo o que está dentro de [g], em qualquer nível (grupos dentro de grupos incluídos). */
    private fun descendants(g: ShapeLayer): List<ShapeLayer> {
        val out = ArrayList<ShapeLayer>()
        val seen = HashSet<String>()
        fun walk(id: String) {
            for (m in layers) {
                if (m.groupId == id && seen.add(m.id)) {
                    out.add(m)
                    if (m.kind == LayerKind.GROUP) walk(m.id)
                }
            }
        }
        walk(g.id)
        return out
    }

    private fun parentOf(l: ShapeLayer): ShapeLayer? = l.groupId?.let { id -> layers.firstOrNull { it.id == id } }

    /** Camadas visíveis agora na timeline e no preview: as do grupo em edição, ou as de fora de grupos. */
    private fun scopeLayers(): List<ShapeLayer> {
        val g = editingGroup
        return if (g != null) layers.filter { it.groupId == g.id } else layers.filter { it.groupId == null }
    }

    /**
     * Velocidade do grupo: todos os membros mudam por um mesmo fator, e os começos deles se aproximam ou
     * se afastam do começo do grupo na mesma proporção (o ritmo interno se mantém). O fator é limitado
     * para nenhum membro sair de 0,25x a 4x.
     */
    private fun setGroupSpeed(g: ShapeLayer, target: Float) {
        val ms = descendants(g)
        var f = target.coerceIn(0.25f, 4f) / g.speed
        if (ms.isNotEmpty()) {
            val lo = ms.maxOf { 0.25f / it.speed }
            val hi = ms.minOf { 4f / it.speed }
            if (lo <= hi) f = f.coerceIn(lo, hi)
        }
        if (kotlin.math.abs(f - 1f) < 0.0001f) return
        val g0 = g.start
        g.setSpeed(g.speed * f)
        ms.forEach { m ->
            val rel = m.start - g0
            m.setSpeed(m.speed * f)
            m.start = g0 + rel / f
        }
        g.start = g0
        updateGroupBounds()
    }

    /** Cortar o começo de uma camada na posição da agulha (mantém a direita). */
    private fun trimLayerLeft(l: ShapeLayer) {
        val delta = time - l.start
        l.srcStart += delta * l.speed
        l.shiftKeyframes(delta)
        l.start = time
        l.duration -= delta
    }

    /** Máscara precisa continuar com a forma de cima; se o corte a tirar, não deixa cortar. */
    private fun maskMissing(g: ShapeLayer, ms: List<ShapeLayer>, keepRight: Boolean?): Boolean {
        if (g.maskMode <= 0) return false
        val mk = ms.lastOrNull() ?: return false
        val eps = 0.001f
        val ok = when (keepRight) {
            true -> mk.start + mk.duration > time + eps
            false -> mk.start < time - eps
            null -> mk.start < time - eps && mk.start + mk.duration > time + eps
        }
        if (!ok) soon(R.string.group_mask_outside)
        return !ok
    }

    /** Corta os membros de [g] na agulha, descendo pelos grupos que existem dentro dele. */
    private fun trimInside(g: ShapeLayer, keepRight: Boolean) {
        val eps = 0.001f
        for (m in layers.filter { it.groupId == g.id }) {
            val end = m.start + m.duration
            val drop = if (keepRight) end <= time + eps else m.start >= time - eps
            if (drop) {
                val gone = HashSet<String>()
                gone.add(m.id)
                if (m.kind == LayerKind.GROUP) descendants(m).forEach { gone.add(it.id) }
                layers.removeAll { it.id in gone }
                continue
            }
            if (m.kind == LayerKind.GROUP) trimInside(m, keepRight)
            else if (keepRight) {
                if (m.start < time) trimLayerLeft(m)
            } else if (end > time) {
                m.duration = time - m.start
            }
        }
    }

    /** Corta o grupo: [keepRight] true tira o que vem antes da agulha, false tira o que vem depois. */
    private fun trimGroup(g: ShapeLayer, keepRight: Boolean) {
        val ms = layers.filter { it.groupId == g.id }
        if (maskMissing(g, ms, keepRight)) return
        val eps = 0.001f
        val oldStart = g.start
        val innerStarts = descendants(g).filter { it.kind == LayerKind.GROUP }.associate { it.id to it.start }
        trimInside(g, keepRight)
        updateGroupBounds()
        if (keepRight) {
            g.shiftKeyframes(g.start - oldStart)
            descendants(g).filter { it.kind == LayerKind.GROUP }.forEach { h ->
                innerStarts[h.id]?.let { old -> h.shiftKeyframes(h.start - old) }
            }
        }
        binding.composition.layers = scopeLayers()
        afterTimelineEdit()
    }

    /** Passa para [new] o que vem depois da agulha entre os membros de [old]; grupos cortados se dividem por dentro. */
    private fun splitMembers(old: ShapeLayer, new: ShapeLayer, shifts: MutableList<Pair<ShapeLayer, Float>>) {
        val eps = 0.001f
        for (m in layers.filter { it.groupId == old.id }) {
            val end = m.start + m.duration
            when {
                m.start >= time - eps -> m.groupId = new.id
                end <= time + eps -> {}
                m.kind == LayerKind.GROUP -> {
                    val r = m.copy(UUID.randomUUID().toString())
                    r.groupId = new.id
                    layers.add(layers.indexOf(m) + 1, r)
                    shifts.add(r to m.start)
                    splitMembers(m, r, shifts)
                }
                else -> {
                    val r = m.copy(UUID.randomUUID().toString())
                    val d = time - m.start
                    r.start = time
                    r.duration = end - time
                    r.srcStart = m.srcStart + d * m.speed
                    r.shiftKeyframes(d)
                    r.groupId = new.id
                    m.duration = d
                    layers.add(layers.indexOf(m) + 1, r)
                }
            }
        }
    }

    /** Divide o grupo em dois na agulha: cada membro que a agulha atravessa também é dividido. */
    private fun splitGroup(g: ShapeLayer) {
        val ms = layers.filter { it.groupId == g.id }
        if (maskMissing(g, ms, null)) return
        val oldStart = g.start
        val right = g.copy(UUID.randomUUID().toString())
        right.groupId = g.groupId // a metade nova fica no mesmo nível do grupo
        // cópia nova de cada grupo cortado + o começo que o original tinha (para ajustar os keyframes)
        val shifts = ArrayList<Pair<ShapeLayer, Float>>()
        shifts.add(right to oldStart)
        splitMembers(g, right, shifts)
        layers.add(layers.indexOf(g) + 1, right)
        updateGroupBounds()
        shifts.forEach { (r, old) -> r.shiftKeyframes(r.start - old) }
        binding.composition.layers = scopeLayers()
        afterTimelineEdit()
    }

    private fun updateGroupBar() {
        val g = editingGroup
        binding.groupEditBar.visibility = if (g != null && selected == null) View.VISIBLE else View.GONE
        binding.groupEditTitle.text = if (g != null) getString(R.string.group_edit_title, g.name) else ""
        updateBack()
    }

    /** Abre o grupo numa tela só dele: nada de fora aparece nem pode ser selecionado. */
    private fun enterGroupEdit(g: ShapeLayer) {
        pause()
        props.close()
        select(null)
        clearMulti()
        editingGroup = g
        binding.composition.layers = scopeLayers()
        refreshClips()
        if (!isVisibleAt(g)) setTime(g.start) else setTime(time)
        updateGroupBar()
    }

    private fun exitGroupEdit() {
        val g = editingGroup ?: return
        select(null)
        editingGroup = parentOf(g) // grupo dentro de grupo: volta ao de fora; senão, à timeline
        updateGroupBounds()
        refreshGroupBase(g)
        binding.composition.layers = scopeLayers()
        refreshClips()
        setTime(time)
        updateGroupBar()
        commit()
        select(g)
    }

    /** A borda do grupo vale para as formas de dentro. */
    private fun applyGroupBorder(g: ShapeLayer) {
        descendants(g).filter { it.kind != LayerKind.GROUP && it.kind != LayerKind.AUDIO }
            .forEach { applyStyle(it, g, 2) }
    }

    /**
     * Caixa-base do grupo: o retângulo que os membros ocupam. Ao criar, o grupo parte dela; ao editar por
     * dentro, a base muda e o grupo mantém a escala e o deslocamento que já tinha (se não tiver keyframes).
     */
    private fun refreshGroupBase(g: ShapeLayer) {
        val ms = layers.filter { it.groupId == g.id && it.hasVisual }
        if (ms.isEmpty()) return
        val nx = ms.minOf { it.x }
        val ny = ms.minOf { it.y }
        val nw = (ms.maxOf { it.x + it.w } - nx).coerceAtLeast(0.01f)
        val nh = (ms.maxOf { it.y + it.h } - ny).coerceAtLeast(0.01f)
        val noKeys = g.tracks.all { it.isEmpty() }
        if (noKeys) {
            if (g.baseW > 0f && g.baseH > 0f) {
                val sx = g.w / g.baseW
                val sy = g.h / g.baseH
                val dcx = (g.x + g.w / 2f) - (g.baseX + g.baseW / 2f)
                val dcy = (g.y + g.h / 2f) - (g.baseY + g.baseH / 2f)
                g.w = nw * sx
                g.h = nh * sy
                g.x = nx + nw / 2f + dcx - g.w / 2f
                g.y = ny + nh / 2f + dcy - g.h / 2f
            } else {
                g.x = nx
                g.y = ny
                g.w = nw
                g.h = nh
            }
        }
        g.baseX = nx
        g.baseY = ny
        g.baseW = nw
        g.baseH = nh
    }

    /** Cor e degradê do grupo valem para todos os membros (formas e textos). */
    private fun applyGroupFill(g: ShapeLayer) {
        // imagem e vídeo têm preenchimento próprio (fundo atrás da mídia): o do grupo não passa para eles
        descendants(g).filter {
            it.kind != LayerKind.IMAGE && it.kind != LayerKind.VIDEO &&
                it.kind != LayerKind.GROUP && it.kind != LayerKind.AUDIO
        }.forEach { m ->
            applyStyle(m, g, 1)
            if (m.kind == LayerKind.TEXT) hub.refreshText(m)
        }
    }

    // ---- Modo seleção: agrupar, máscara, excluir e alinhar ----

    private fun updateSelectionUi() {
        val on = multi.isNotEmpty()
        binding.selBar.visibility = if (on && !alignMode) View.VISIBLE else View.GONE
        binding.alignBar.visibility = if (on && alignMode) View.VISIBLE else View.GONE
        binding.selCount.text =
            if (multi.size == 1) getString(R.string.sel_one) else getString(R.string.lm_selected, multi.size)
        updateBack()
    }

    private fun enterSelection(layer: ShapeLayer) {
        select(null)
        multi.clear()
        multi.add(layer.id)
        alignMode = false
        binding.composition.multiIds = multi.toSet()
        updateSelectionUi()
        refreshClips()
    }

    private fun toggleSelection(layer: ShapeLayer) {
        if (!multi.add(layer.id)) multi.remove(layer.id)
        if (multi.isEmpty()) {
            exitSelection()
            return
        }
        binding.composition.multiIds = multi.toSet()
        updateSelectionUi()
        refreshClips()
    }

    private fun exitSelection() {
        clearMulti()
        refreshClips()
    }

    /** O grupo ocupa do começo do primeiro membro ao fim do último. */
    private fun updateGroupBounds() {
        val done = HashSet<String>()
        // os grupos de dentro primeiro: o de fora vale pelo começo e pelo fim deles
        fun fix(g: ShapeLayer, depth: Int) {
            if (depth > MAX_GROUP_DEPTH + 2 || !done.add(g.id)) return
            val ms = layers.filter { it.groupId == g.id }
            if (ms.isEmpty()) return
            ms.forEach { if (it.kind == LayerKind.GROUP) fix(it, depth + 1) }
            val s0 = ms.minOf { it.start }
            val e0 = ms.maxOf { it.start + it.duration }
            g.start = s0
            g.duration = (e0 - s0).coerceAtLeast(0.1f)
        }
        layers.filter { it.kind == LayerKind.GROUP }.forEach { fix(it, 0) }
    }

    /**
     * Ícones 1, 2 e 3 da barra: [mode] 0 só agrupa, 1 a forma de cima recorta (fica o que está dentro),
     * 2 a forma de cima apaga o que está dentro. Grupos não se desfazem: dá para agrupar quantas vezes quiser,
     * inclusive grupos dentro de grupos.
     */
    private fun groupSelected(mode: Int) {
        val sel = layers.filter { it.id in multi }
        // Qualquer camada entra (forma, mídia, áudio, texto e até outros grupos). A seleção é sempre do
        // nível que está aberto: agrupando por dentro de um grupo, o novo grupo nasce dentro dele.
        val scopeId = editingGroup?.id
        val members = sel.filter { it.groupId == scopeId }
        if (members.size < 2) {
            Toast.makeText(this, R.string.sel_need_two, Toast.LENGTH_SHORT).show()
            return
        }
        val n = layers.count { it.kind == LayerKind.GROUP && (it.maskMode > 0) == (mode > 0) } + 1
        val s0 = members.minOf { it.start }
        val e0 = members.maxOf { it.start + it.duration }
        val g = ShapeLayer(
            id = UUID.randomUUID().toString(),
            type = ShapeType.SQUARE,
            name = getString(if (mode > 0) R.string.sel_mask_name else R.string.sel_group_name, n),
            x = 0f, y = 0f, w = 0f, h = 0f, color = 0,
            start = s0, duration = e0 - s0, kind = LayerKind.GROUP
        )
        g.maskMode = mode
        g.groupId = scopeId
        members.forEach { it.groupId = g.id }
        refreshGroupBase(g)
        // o grupo ocupa o lugar da camada de cima (é a ordem em que desenha)
        layers.add(layers.indexOf(members.last()) + 1, g)
        clearMulti()
        select(null)
        refreshAfterLayerEdit()
    }

    private fun deleteMulti() {
        val targets = menuTargets()
        if (targets.isEmpty()) return
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(getString(R.string.sel_delete_title, targets.size))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                val ids = HashSet<String>()
                targets.forEach { t ->
                    ids.add(t.id)
                    if (t.kind == LayerKind.GROUP) descendants(t).forEach { ids.add(it.id) }
                }
                layers.filter { it.id in ids }.forEach { hub.drop(it.id) }
                clearMulti()
                select(null)
                layers.removeAll { it.id in ids }
                refreshAfterLayerEdit()
            }
            .show()
    }

    /**
     * Alinhar (0 esquerda, 1 centro H, 2 direita, 3 topo, 4 centro V, 5 base) e distribuir (6 H, 7 V).
     * Uma camada alinha na tela inteira; várias alinham no retângulo que envolve a seleção.
     */
    private fun alignSelected(op: Int) {
        val ts = menuTargets().filter { it.kind != LayerKind.AUDIO }
        if (ts.isEmpty()) return
        val single = ts.size == 1
        val l0 = if (single) 0f else ts.minOf { it.x }
        val r0 = if (single) 1f else ts.maxOf { it.x + it.w }
        val t0 = if (single) 0f else ts.minOf { it.y }
        val b0 = if (single) 1f else ts.maxOf { it.y + it.h }
        when (op) {
            0 -> ts.forEach { it.x = l0 }
            1 -> ts.forEach { it.x = (l0 + r0) / 2f - it.w / 2f }
            2 -> ts.forEach { it.x = r0 - it.w }
            3 -> ts.forEach { it.y = t0 }
            4 -> ts.forEach { it.y = (t0 + b0) / 2f - it.h / 2f }
            5 -> ts.forEach { it.y = b0 - it.h }
            6, 7 -> {
                if (ts.size < 3) {
                    Toast.makeText(this, R.string.al_need_three, Toast.LENGTH_SHORT).show()
                    return
                }
                if (op == 6) {
                    val sorted = ts.sortedBy { it.x }
                    val gap = (r0 - l0 - sorted.sumOf { it.w.toDouble() }.toFloat()) / (sorted.size - 1)
                    var cur = l0
                    sorted.forEach { it.x = cur; cur += it.w + gap }
                } else {
                    val sorted = ts.sortedBy { it.y }
                    val gap = (b0 - t0 - sorted.sumOf { it.h.toDouble() }.toFloat()) / (sorted.size - 1)
                    var cur = t0
                    sorted.forEach { it.y = cur; cur += it.h + gap }
                }
            }
        }
        // camadas animadas gravam o novo valor no instante atual
        ts.forEach { it.captureChanged(time) }
        refreshAfterLayerEdit()
    }

    // ---- Menu de camadas (quadrado com +) ----

    private fun menuTargets(): List<ShapeLayer> =
        if (multi.isNotEmpty()) layers.filter { it.id in multi } else listOfNotNull(selected)

    /** Quantas camadas "de cima" o colar traz (os membros de um grupo vão dentro do grupo). */
    private fun pasteCount() = copiedLayers.count { l -> copiedLayers.none { it.id == l.groupId } }

    private fun noun(n: Int) = getString(if (n <= 1) R.string.lm_layer_one else R.string.lm_layer_many)

    private fun showLayerMenu(anchor: View) {
        val t = menuTargets()
        val n = t.size
        // a origem do estilo é a camada "de cima" copiada (o grupo, não um membro dele)
        val src = copiedStyle ?: copiedLayers.firstOrNull { l -> copiedLayers.none { it.id == l.groupId } }
        val items = mutableListOf<LmItem>()
        items += LmItem(
            R.drawable.ic_lm_selectall, getString(R.string.lm_select_all), layers.isNotEmpty(),
            onClick = { selectAllLayers() }
        )
        items += LmItem(
            R.drawable.ic_lm_dup, getString(R.string.lm_duplicate, n, noun(n)), n > 0,
            onClick = { duplicateLayers(t) }
        )
        items += LmItem(
            R.drawable.ic_lm_preset, getString(R.string.lm_save_preset), n > 0,
            onClick = { saveLayersPreset(t) }
        )
        items += LmItem(
            R.drawable.ic_lm_copy, getString(R.string.lm_copy, n, noun(n)), n > 0,
            sub = listOf(
                getString(R.string.lm_copy_layers) to { copyLayers(t) },
                getString(R.string.lm_copy_style) to { copyStyle(t) },
                getString(R.string.lm_copy_motion) to { copyMotion(t) }
            )
        )
        items += LmItem(
            R.drawable.ic_lm_paste,
            getString(R.string.lm_paste, pasteCount(), noun(pasteCount())),
            copiedLayers.isNotEmpty(),
            onClick = { insertCopies(copiedLayers) }
        )
        items += LmItem(
            R.drawable.ic_lm_paste_style, getString(R.string.lm_paste_style), src != null && n > 0,
            sub = if (src == null) null else listOf(
                getString(R.string.lm_style_all) to { pasteStyle(t, src, 0) },
                getString(R.string.lm_style_color) to { pasteStyle(t, src, 1) },
                getString(R.string.lm_style_border) to { pasteStyle(t, src, 2) },
                getString(R.string.lm_style_fx) to { pasteStyle(t, src, 3) },
                getString(R.string.lm_style_opacity) to { pasteStyle(t, src, 4) },
                getString(R.string.lm_style_motion) to { pasteStyle(t, src, 5) }
            )
        )
        // movimentos podem vir de "Copiar movimentos" ou de qualquer camada/estilo já copiado
        val motionSrc = copiedMotion ?: src
        items += LmItem(
            R.drawable.ic_tool_transform, getString(R.string.lm_paste_motion),
            motionSrc != null && n > 0,
            onClick = { motionSrc?.let { pasteMotion(t, it) } }
        )
        val presets = loadPresets()
        if (presets.isNotEmpty()) {
            items += LmItem(
                R.drawable.ic_lm_preset, getString(R.string.lm_presets), true,
                sub = presets.map { (name, arr) ->
                    name to { insertCopies(ProjectStore.layersFromJson(arr)) }
                }
            )
        }
        LayerMenuPopup(this).show(anchor, items)
    }

    private fun refreshAfterLayerEdit() {
        binding.composition.layers = scopeLayers()
        refreshClips()
        setTime(time)
        commit()
    }

    private fun clearMulti() {
        multi.clear()
        alignMode = false
        binding.composition.multiIds = emptySet()
        updateSelectionUi()
    }

    private fun selectAllLayers() {
        multi.clear()
        scopeLayers().forEach { multi.add(it.id) }
        binding.composition.multiIds = multi.toSet()
        updateSelectionUi()
        refreshClips()
        Toast.makeText(this, getString(R.string.lm_selected, multi.size), Toast.LENGTH_SHORT).show()
    }

    /** As camadas alvo na ordem da timeline; cada grupo leva os membros dele junto. */
    private fun withMembers(targets: List<ShapeLayer>): List<ShapeLayer> {
        val ids = HashSet<String>()
        targets.forEach { t ->
            ids.add(t.id)
            if (t.kind == LayerKind.GROUP) descendants(t).forEach { ids.add(it.id) }
        }
        return layers.filter { it.id in ids }
    }

    /**
     * Cópias novas de [src] (já com os membros dos grupos). Membros copiados junto com o grupo seguem o grupo
     * NOVO e não se mexem (o grupo é que sai do lugar); o resto anda um pouquinho para aparecer. Um membro
     * copiado sozinho fica no grupo dele se esse grupo ainda existe; senão vira camada solta.
     */
    private fun cloneAll(src: List<ShapeLayer>, shift: Float, nudge: Boolean = true): List<ShapeLayer> {
        val idMap = src.associate { it.id to UUID.randomUUID().toString() }
        return src.map { s ->
            val c = s.copy(idMap.getValue(s.id))
            c.start = (s.start + shift).coerceAtLeast(0f)
            // "Mover com": se o pai também foi copiado, a cópia segue a cópia do pai
            s.parentId?.let { pid -> idMap[pid]?.let { c.parentId = it } }
            val g = s.groupId
            when {
                g != null && idMap.containsKey(g) -> c.groupId = idMap[g]
                else -> {
                    c.groupId = if (g != null && layers.any { it.id == g }) g else null
                    if (nudge) {
                        c.x = (c.x + 0.03f).coerceAtMost(0.9f)
                        c.y = (c.y + 0.03f).coerceAtMost(0.9f)
                    }
                }
            }
            c
        }
    }

    private fun duplicateLayers(targets: List<ShapeLayer>) {
        if (targets.isEmpty()) return
        val src = withMembers(targets)
        val clones = cloneAll(src, 0f)
        // o bloco novo entra logo depois do último original, na mesma ordem (membros antes do grupo)
        layers.addAll(layers.indexOf(src.last()) + 1, clones)
        clearMulti()
        binding.composition.layers = scopeLayers()
        select(clones.lastOrNull { it.groupId == null } ?: clones.last())
        refreshAfterLayerEdit()
    }

    private fun copyLayers(targets: List<ShapeLayer>) {
        copiedLayers = withMembers(targets).map { it.copy(it.id) }
        copiedStyle = null
        Toast.makeText(this, getString(R.string.lm_copied, targets.size), Toast.LENGTH_SHORT).show()
    }

    private fun copyStyle(targets: List<ShapeLayer>) {
        val first = layers.firstOrNull { l -> targets.any { it.id == l.id } } ?: return
        copiedStyle = first.copy(first.id)
        Toast.makeText(this, R.string.lm_style_copied, Toast.LENGTH_SHORT).show()
    }

    /** Salas de movimento: posição, escala, rotação e inclinação (os keyframes de cada uma). */
    private val motionTracks = listOf(Track.MOVE, Track.SCALE, Track.ROTATE, Track.SKEW)

    private fun hasMotion(l: ShapeLayer) = motionTracks.any { l.keys(it).isNotEmpty() }

    private fun copyMotion(targets: List<ShapeLayer>) {
        val first = layers.firstOrNull { l -> targets.any { it.id == l.id } } ?: return
        if (!hasMotion(first)) {
            Toast.makeText(this, R.string.lm_no_motion, Toast.LENGTH_SHORT).show()
            return
        }
        copiedMotion = first.copy(first.id)
        Toast.makeText(this, R.string.lm_motion_copied, Toast.LENGTH_SHORT).show()
    }

    /**
     * Cola o movimento de [s] em [t] de forma RELATIVA: os keyframes guardam valores absolutos (posição, tamanho,
     * ângulo da camada de origem), então copiá-los direto jogava a camada de destino para o lugar da outra e
     * deformava o tamanho. Aqui só a VARIAÇÃO entra: deslocamento do centro, proporção do tamanho (x e y
     * separados), e diferença de ângulos/inclinação em relação ao primeiro keyframe de cada sala; o ponto de
     * partida é o valor do próprio destino. Os tempos são relativos ao início de cada camada, então valem em
     * qualquer ponto da timeline. Só as salas que a origem tem são trocadas; as outras do destino ficam.
     */
    private fun applyMotion(t: ShapeLayer, s: ShapeLayer) {
        if (t.kind == LayerKind.AUDIO) return
        // ponto de partida do destino: o 1º keyframe da sala dele (se já animava) ou o valor atual
        val tm = t.keys(Track.MOVE).firstOrNull()
        val ts = t.keys(Track.SCALE).firstOrNull()
        val tr = t.keys(Track.ROTATE).firstOrNull()
        val tk = t.keys(Track.SKEW).firstOrNull()
        val baseCx = tm?.let { it.x + it.w / 2f } ?: (t.x + t.w / 2f)
        val baseCy = tm?.let { it.y + it.h / 2f } ?: (t.y + t.h / 2f)
        val baseZ = tm?.z ?: t.z
        val baseW = ts?.w ?: t.w
        val baseH = ts?.h ?: t.h
        val baseRot = tr?.rotation ?: t.rotation
        val baseRotX = tr?.rotX ?: t.rotX
        val baseRotY = tr?.rotY ?: t.rotY
        val baseBend = tr?.bend ?: t.bend
        val baseSkX = tk?.skewX ?: t.skewX
        val baseSkY = tk?.skewY ?: t.skewY

        // os campos que a sala não usa ficam com o valor atual do destino
        fun frame(
            k: Keyframe,
            x: Float = t.x, y: Float = t.y, w: Float = t.w, h: Float = t.h,
            rotation: Float = t.rotation, z: Float = t.z, rotX: Float = t.rotX, rotY: Float = t.rotY,
            skewX: Float = t.skewX, skewY: Float = t.skewY, bend: Float = t.bend
        ) = Keyframe(
            k.t, x, y, w, h, rotation, t.opacity, z, rotX, rotY, skewX, skewY, k.curve.copyOf(), bend
        )

        val sm = s.keys(Track.MOVE)
        sm.firstOrNull()?.let { m0 ->
            val c0x = m0.x + m0.w / 2f
            val c0y = m0.y + m0.h / 2f
            val list = t.keys(Track.MOVE)
            list.clear()
            sm.forEach { k ->
                val cx = baseCx + (k.x + k.w / 2f - c0x)
                val cy = baseCy + (k.y + k.h / 2f - c0y)
                list.add(frame(k, x = cx - baseW / 2f, y = cy - baseH / 2f, w = baseW, h = baseH, z = baseZ + (k.z - m0.z)))
            }
        }
        val ss = s.keys(Track.SCALE)
        ss.firstOrNull()?.let { s0 ->
            val list = t.keys(Track.SCALE)
            list.clear()
            ss.forEach { k ->
                val fx = k.w / s0.w.coerceAtLeast(0.0001f)
                val fy = k.h / s0.h.coerceAtLeast(0.0001f)
                list.add(frame(k, w = baseW * fx, h = baseH * fy))
            }
        }
        val sr = s.keys(Track.ROTATE)
        sr.firstOrNull()?.let { r0 ->
            val list = t.keys(Track.ROTATE)
            list.clear()
            sr.forEach { k ->
                list.add(
                    frame(
                        k,
                        rotation = baseRot + (k.rotation - r0.rotation),
                        rotX = baseRotX + (k.rotX - r0.rotX),
                        rotY = baseRotY + (k.rotY - r0.rotY),
                        bend = baseBend + (k.bend - r0.bend)
                    )
                )
            }
        }
        val sk = s.keys(Track.SKEW)
        sk.firstOrNull()?.let { k0 ->
            val list = t.keys(Track.SKEW)
            list.clear()
            sk.forEach { k ->
                list.add(frame(k, skewX = baseSkX + (k.skewX - k0.skewX), skewY = baseSkY + (k.skewY - k0.skewY)))
            }
        }
    }

    private fun pasteMotion(targets: List<ShapeLayer>, src: ShapeLayer) {
        if (!hasMotion(src)) {
            // não apaga o movimento de quem recebe só porque a origem não tem nenhum
            Toast.makeText(this, R.string.lm_no_motion, Toast.LENGTH_SHORT).show()
            return
        }
        targets.forEach { applyMotion(it, src) }
        refreshAfterLayerEdit()
        Toast.makeText(this, R.string.lm_motion_pasted, Toast.LENGTH_SHORT).show()
    }

    /** Cola cópias novas na posição da agulha, no topo, levemente deslocadas; seleciona a última. */
    private fun insertCopies(src: List<ShapeLayer>) {
        if (src.isEmpty()) return
        val shift = time - src.minOf { it.start }
        // colar: cai exatamente na posição de onde foi copiado (sem deslocar), na agulha
        val clones = cloneAll(src, shift, nudge = false)
        layers.addAll(clones)
        clearMulti()
        binding.composition.layers = scopeLayers()
        select(clones.lastOrNull { it.groupId == null } ?: clones.last())
        refreshAfterLayerEdit()
    }

    private fun copyKeys(from: ShapeLayer, to: ShapeLayer, t: Track) {
        val list = to.keys(t)
        list.clear()
        from.keys(t).forEach { list.add(it.at(it.t)) }
    }

    /** what: 0 tudo, 1 cor e preenchimento, 2 borda, 3 efeitos, 4 opacidade, 5 movimentos. */
    private fun applyStyle(t: ShapeLayer, s: ShapeLayer, what: Int) {
        if ((what == 0 || what == 1) &&
            (t.kind == LayerKind.SHAPE || t.kind == LayerKind.TEXT || t.kind == LayerKind.IMAGE || t.kind == LayerKind.VIDEO)
        ) {
            t.color = s.color
            t.fillMode = s.fillMode
            t.gradColor = s.gradColor
            t.gradAngle = s.gradAngle
            t.gradRadial = s.gradRadial
            t.fillUri = s.fillUri
            t.fillFit = s.fillFit
            t.fillAlpha = s.fillAlpha
            copyKeys(s, t, Track.COLOR)
        }
        if (what == 0 || what == 2) {
            t.borderColor = s.borderColor
            t.borderWidth = s.borderWidth
        }
        if (what == 0 || what == 3) {
            for (i in s.fx.indices) if (i < t.fx.size) t.fx[i] = s.fx[i]
            // os efeitos de verdade (lista do painel Efeitos) também vão junto, em cópias novas
            t.effects.clear()
            s.effects.forEach { t.effects.add(it.copy()) }
        }
        if (what == 0 || what == 4) {
            t.opacity = s.opacity
            copyKeys(s, t, Track.OPACITY)
        }
        if (what == 5 || (what == 0 && hasMotion(s))) applyMotion(t, s)
    }

    private fun pasteStyle(targets: List<ShapeLayer>, src: ShapeLayer, what: Int) {
        if (what == 5) {
            pasteMotion(targets, src)
            return
        }
        targets.forEach { applyStyle(it, src, what) }
        refreshAfterLayerEdit()
        Toast.makeText(this, R.string.lm_style_pasted, Toast.LENGTH_SHORT).show()
    }

    // presets: camadas guardadas no aparelho para inserir em qualquer projeto

    private fun loadPresets(): List<Pair<String, org.json.JSONArray>> {
        val raw = getSharedPreferences("movemotion_presets", MODE_PRIVATE).getString("list", null)
            ?: return emptyList()
        return try {
            val a = org.json.JSONArray(raw)
            (0 until a.length()).map {
                val o = a.getJSONObject(it)
                o.getString("name") to o.getJSONArray("layers")
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun saveLayersPreset(targets: List<ShapeLayer>) {
        val ordered = withMembers(targets)
        if (ordered.isEmpty()) return
        val tops = targets.size
        val name = if (tops == 1) targets[0].name else "${targets[0].name} +${tops - 1}"
        val all = org.json.JSONArray()
        loadPresets().takeLast(19).forEach { (n, arr) ->
            all.put(org.json.JSONObject().put("name", n).put("layers", arr))
        }
        all.put(org.json.JSONObject().put("name", name).put("layers", ProjectStore.layersToJson(ordered)))
        getSharedPreferences("movemotion_presets", MODE_PRIVATE).edit()
            .putString("list", all.toString()).apply()
        Toast.makeText(this, getString(R.string.lm_preset_saved, name), Toast.LENGTH_SHORT).show()
    }

    // ---- Menu da camada, qualidade do preview, ajuste da timeline ----

    private fun showMore(anchor: View) {
        val l = selected ?: return
        val pm = PopupMenu(this, anchor)
        pm.menu.add(0, 1, 0, R.string.more_duplicate)
        pm.menu.add(0, 2, 1, R.string.more_front)
        pm.menu.add(0, 3, 2, R.string.more_back)
        if (l.kind == LayerKind.AUDIO) pm.menu.add(0, 4, 3, R.string.beat_maker)
        if (l.kind != LayerKind.AUDIO) pm.menu.add(0, 5, 4, R.string.more_center)
        if (l.kind == LayerKind.SHAPE || l.kind == LayerKind.IMAGE || l.kind == LayerKind.VIDEO) {
            pm.menu.add(0, 6, 5, R.string.more_fill)
        }
        if (l.groupId == null && l.kind != LayerKind.AUDIO && l.kind != LayerKind.GROUP) {
            pm.menu.add(0, 7, 6, R.string.more_mask)
        }
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                5 -> {
                    centerLayer(l)
                    return@setOnMenuItemClickListener true
                }
                6 -> {
                    fillScreen(l)
                    return@setOnMenuItemClickListener true
                }
                7 -> {
                    pickMaskShape(anchor, l)
                    return@setOnMenuItemClickListener true
                }
                1 -> duplicateLayers(listOf(l)) // grupo leva os membros junto
                2 -> {
                    layers.remove(l)
                    layers.add(l)
                }
                3 -> {
                    layers.remove(l)
                    layers.add(0, l)
                }
                4 -> {
                    openBeatMaker(l)
                    return@setOnMenuItemClickListener true
                }
            }
            binding.composition.layers = scopeLayers()
            refreshClips()
            setTime(time)
            commit()
            true
        }
        pm.show()
    }

    /** Põe a camada no centro da tela (mantém o tamanho). */
    private fun centerLayer(l: ShapeLayer) {
        // não mexe em keyframes: com Movimento animado, a posição continua sendo a da animação
        if (l.keys(Track.MOVE).isNotEmpty()) {
            Toast.makeText(this, R.string.more_keys_kept, Toast.LENGTH_SHORT).show()
            return
        }
        l.x = (1f - l.w) / 2f
        l.y = (1f - l.h) / 2f
        refreshAfterLayerEdit()
    }

    /** Cobre a tela inteira. Foto e vídeo mantêm a proporção (cortam o que sobra); formas esticam. */
    private fun fillScreen(l: ShapeLayer) {
        var w = 1f
        var h = 1f
        val bmp = if (l.kind == LayerKind.IMAGE || l.kind == LayerKind.VIDEO) hub.get(l)?.bitmap else null
        if (bmp != null && bmp.width > 0 && bmp.height > 0 && project.height > 0) {
            val comp = project.width.toFloat() / project.height
            val src = bmp.width.toFloat() / bmp.height
            if (src >= comp) w = src / comp else h = comp / src
        }
        // Os keyframes nunca são alterados: só mexe nas partes SEM animação (Escala, Movimento, Rotação)
        val keyedScale = l.keys(Track.SCALE).isNotEmpty()
        val keyedMove = l.keys(Track.MOVE).isNotEmpty()
        val keyedRotate = l.keys(Track.ROTATE).isNotEmpty()
        if (keyedScale && keyedMove && keyedRotate) {
            Toast.makeText(this, R.string.more_keys_kept, Toast.LENGTH_SHORT).show()
            return
        }
        if (!keyedScale) {
            l.w = w
            l.h = h
        }
        if (!keyedMove) {
            l.x = (1f - l.w) / 2f
            l.y = (1f - l.h) / 2f
        }
        if (!keyedRotate) l.rotation = 0f
        if (keyedScale || keyedMove || keyedRotate) {
            Toast.makeText(this, R.string.more_keys_kept, Toast.LENGTH_SHORT).show()
        }
        refreshAfterLayerEdit()
    }

    /**
     * Máscara de recorte: escolhe o objeto que serve de molde; [l] fica só dentro da forma dele.
     * Usa o grupo com máscara que já existe (a camada de cima é o molde).
     */
    private fun pickMaskShape(anchor: View, l: ShapeLayer) {
        val cands = scopeLayers().filter {
            it.id != l.id && it.groupId == null && it.kind != LayerKind.GROUP &&
                it.kind != LayerKind.AUDIO && !it.hidden
        }.asReversed()
        if (cands.isEmpty()) {
            Toast.makeText(this, R.string.more_mask_need_other, Toast.LENGTH_SHORT).show()
            return
        }
        val pm = PopupMenu(this, anchor)
        pm.menu.add(0, 1000, 0, R.string.more_mask_into).isEnabled = false
        cands.forEachIndexed { i, c -> pm.menu.add(0, i, i + 1, c.name) }
        pm.setOnMenuItemClickListener { item ->
            val other = cands.getOrNull(item.itemId) ?: return@setOnMenuItemClickListener true
            // o molde precisa ficar acima do objeto recortado
            if (layers.indexOf(other) < layers.indexOf(l)) {
                layers.remove(other)
                layers.add(layers.indexOf(l) + 1, other)
            }
            multi.clear()
            multi.add(l.id)
            multi.add(other.id)
            groupSelected(1)
            true
        }
        pm.show()
    }

    // ---- Marcações e Beat Maker ----

    private fun refreshMarks() {
        _binding?.markOverlay?.marks = marks.toList()
    }

    /** Toque no tempo (timecode): cria uma marca na agulha; se já há uma ali, remove. */
    private fun toggleMarkAtPlayhead() {
        val tol = maxOf(0.03f, 8f * resources.displayMetrics.density / binding.ruler.pixelsPerSecond)
        val near = marks.indexOfFirst { kotlin.math.abs(it.t - time) <= tol }
        if (near >= 0) {
            marks.removeAt(near)
            Toast.makeText(this, R.string.mark_removed, Toast.LENGTH_SHORT).show()
        } else {
            marks.add(Mark(time, Marks.DEFAULT))
            marks.sortBy { it.t }
            Toast.makeText(this, R.string.mark_added, Toast.LENGTH_SHORT).show()
        }
        refreshMarks()
        commit()
    }

    /** Toque numa bandeira da régua leva a agulha até a marca. */
    private fun onRulerTap(x: Float, y: Float) {
        if (marks.isEmpty()) return
        val d = resources.displayMetrics.density
        val pps = binding.ruler.pixelsPerSecond
        val cx = binding.ruler.width / 2f
        var best: Mark? = null
        var bestDist = 22f * d
        for (m in marks) {
            val mx = cx + (m.t - time) * pps
            // a bandeira se estende para a direita da linha
            val dist = if (x >= mx - 6f * d && x <= mx + 56f * d) 0f else kotlin.math.abs(x - mx)
            if (dist < bestDist) { bestDist = dist; best = m }
        }
        best?.let {
            pause()
            setTime(it.t)
        }
    }

    private fun showMarksMenu(anchor: View) {
        val pm = PopupMenu(this, anchor)
        pm.menu.add(0, 1, 0, R.string.mark_prev)
        pm.menu.add(0, 2, 1, R.string.mark_next)
        pm.menu.add(0, 3, 2, R.string.mark_clear_beats)
        pm.menu.add(0, 4, 3, R.string.mark_clear_all)
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1, 2 -> {
                    val eps = 0.005f
                    val target = if (item.itemId == 1) marks.lastOrNull { it.t < time - eps }
                    else marks.firstOrNull { it.t > time + eps }
                    if (target == null) soon(R.string.mark_none) else {
                        pause()
                        setTime(target.t)
                    }
                }
                3 -> if (marks.removeAll { it.beat }) { refreshMarks(); commit() }
                4 -> if (marks.isNotEmpty()) { marks.clear(); refreshMarks(); commit() }
            }
            true
        }
        pm.show()
    }

    private fun openBeatMaker(l: ShapeLayer) {
        if (l.uri == null) {
            Toast.makeText(this, R.string.beat_error, Toast.LENGTH_SHORT).show()
            return
        }
        // ainda não existe um trecho Início/Fim de preview: a opção aparece desabilitada
        BeatMakerDialog.show(this, hasRange = false) { p -> runBeatMaker(l, p) }
    }

    private fun runBeatMaker(l: ShapeLayer, p: BeatParams) {
        val uri = Uri.parse(l.uri ?: return)
        val from = l.srcStart
        val to = l.srcStart + l.duration * l.speed
        val cancel = java.util.concurrent.atomic.AtomicBoolean(false)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            addView(android.widget.ProgressBar(this@ProjectActivity))
            addView(TextView(this@ProjectActivity).apply {
                setText(R.string.beat_analyzing)
                setPadding(pad, 0, 0, 0)
            })
        }
        val wait = AlertDialog.Builder(this)
            .setView(box)
            .setNegativeButton(R.string.beat_cancel) { _, _ -> cancel.set(true) }
            .setCancelable(false)
            .create()
        wait.show()
        val app = applicationContext
        Thread {
            val res = try {
                BeatDetector.detect(app, uri, from, to, p.band, p.sensitivity, p.minIntervalMs) { cancel.get() }
            } catch (e: Exception) {
                null
            }
            runOnUiThread {
                try { wait.dismiss() } catch (e: Exception) { }
                if (cancel.get() || isFinishing || _binding == null) return@runOnUiThread
                if (res == null) {
                    Toast.makeText(this, R.string.beat_error, Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                // tempo da fonte -> tempo da timeline (considera início, corte e velocidade)
                val times = res.map { l.start + (it - l.srcStart) / l.speed }
                    .filter { it >= l.start - 0.001f && it <= l.start + l.duration + 0.001f }
                if (p.clearPrevious) marks.removeAll { it.beat }
                if (times.isEmpty()) {
                    refreshMarks()
                    commit()
                    Toast.makeText(this, R.string.beat_none, Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                times.forEach { marks.add(Mark(it, p.color, true)) }
                marks.sortBy { it.t }
                refreshMarks()
                commit()
                Toast.makeText(this, getString(R.string.beat_done, times.size), Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    /** Menu da resolução do preview (o botão FULL): 1080p, 720p... 144p ou FULL. */
    private fun showPreviewResolutionMenu(anchor: View) {
        val options = intArrayOf(0, 1080, 720, 480, 360, 240, 144)
        val pm = PopupMenu(this, anchor)
        options.forEachIndexed { i, p ->
            pm.menu.add(0, i, i, if (p == 0) getString(R.string.quality_full) else "${p}p").apply {
                isCheckable = true
                isChecked = p == previewP
            }
        }
        pm.menu.setGroupCheckable(0, true, true)
        pm.setOnMenuItemClickListener { item ->
            applyPreviewResolution(options[item.itemId])
            true
        }
        pm.show()
    }

    /**
     * Resolução SÓ do preview: o player desenha num quadro menor (lado menor = [p] px) e a tela o estica.
     * Não muda o projeto, o tamanho das mídias nem a exportação. Os vídeos do preview também são
     * decodificados menores, na mesma proporção.
     */
    private fun applyPreviewResolution(p: Int, save: Boolean = true) {
        previewP = p
        val shortSide = minOf(project.width, project.height).coerceAtLeast(1)
        val longSide = maxOf(project.width, project.height).coerceAtLeast(1)
        userSide = if (p <= 0) 1920 else minOf(1920, Math.round(p.toFloat() * longSide / shortSide).coerceAtLeast(64))
        hub.previewSide = quality.side(userSide)
        binding.player.setPreviewResolution(p)
        binding.btnFull.text = if (p <= 0) getString(R.string.quality_full) else "${p}p"
        if (save) {
            getSharedPreferences("movemotion_prefs", MODE_PRIVATE).edit().putInt("preview_p", p).apply()
            setTime(time)
        }
    }

    /** Ajusta o zoom da timeline para o projeto inteiro caber na largura. */
    private fun fitTimeline() {
        val w = binding.ruler.width.toFloat()
        if (w <= 0f) return
        val d = resources.displayMetrics.density
        binding.ruler.pixelsPerSecond = (w * 0.8f / totalDuration()).coerceIn(12f * d, 400f * d)
        refreshClips()
        setTime(time)
    }

    /** Janela do volume: barra de 0 a 200% (ao vivo) e botão para silenciar/ativar o som do clipe. */
    private fun showVolumeDialog(l: ShapeLayer) {
        val d = resources.displayMetrics.density
        val label = TextView(this).apply {
            textSize = 22f
            gravity = android.view.Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
        }
        val bar = android.widget.SeekBar(this).apply {
            max = 200
            progress = (l.volume * 100f).toInt().coerceIn(0, 200)
        }
        fun show() {
            label.text = if (l.muted) getString(R.string.muted_on) else "${(l.volume * 100f).toInt()}%"
            label.alpha = if (l.muted) 0.5f else 1f
            bar.alpha = if (l.muted) 0.5f else 1f
        }
        bar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                if (!fromUser) return
                l.volume = p / 100f
                // mexer na barra de um clipe mudo religa o som
                if (l.muted && p > 0) l.muted = false
                show()
                updateMuteTint()
            }

            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) { commit() }
        })
        show()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * d).toInt()
            setPadding(pad, pad, pad, 0)
            addView(label)
            addView(bar)
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.volume_title)
            .setView(box)
            .setNeutralButton(if (l.muted) R.string.volume_unmute else R.string.volume_mute) { _, _ ->
                l.muted = !l.muted
                updateMuteTint()
                commit()
            }
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    private fun updateMuteTint() {
        val b = _binding ?: return
        val on = selected?.let { it.muted || it.volume != 1f } == true
        b.toolsPanel.btnToolMute.imageTintList = ColorStateList.valueOf(
            ContextCompat.getColor(this, if (on) R.color.accent else R.color.white)
        )
    }

    // ---- Configurações do projeto ----

    private fun showSettings() {
        val items = arrayOf(
            getString(R.string.set_background),
            getString(R.string.set_fps, project.fps),
            getString(R.string.set_layer_seconds, project.layerSeconds)
        )
        AlertDialog.Builder(this)
            .setTitle(R.string.settings)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> chooseBackground()
                    1 -> chooseFps()
                    else -> chooseLayerSeconds()
                }
            }
            .show()
    }

    private fun updateProject(p: Project) {
        project = p
        EffectRegistry.aspect = p.width.toFloat() / p.height.coerceAtLeast(1)
        EffectRegistry.compWidth = p.width.toFloat()
        ProjectStore.update(this, p)
        applyComposition(p.width, p.height, p.background)
        pushFrame()
    }

    private fun chooseBackground() {
        val names = arrayOf(
            getString(R.string.bg_black), getString(R.string.bg_white), getString(R.string.bg_gray),
            getString(R.string.bg_blue), getString(R.string.bg_red), getString(R.string.bg_green)
        )
        val colors = intArrayOf(
            0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF2B2B2B.toInt(),
            0xFF0B2A5B.toInt(), 0xFF7A1010.toInt(), 0xFF0E5A2A.toInt()
        )
        AlertDialog.Builder(this)
            .setTitle(R.string.set_background)
            .setItems(names) { _, i -> updateProject(project.copy(background = colors[i])) }
            .show()
    }

    private fun chooseFps() {
        val options = intArrayOf(24, 25, 30, 60)
        AlertDialog.Builder(this)
            .setTitle(R.string.set_fps_title)
            .setItems(options.map { "$it fps" }.toTypedArray()) { _, i ->
                updateProject(project.copy(fps = options[i]))
                setTime(time)
            }
            .show()
    }

    private fun chooseLayerSeconds() {
        val options = intArrayOf(1, 3, 5, 10, 15)
        AlertDialog.Builder(this)
            .setTitle(R.string.set_layer_seconds_title)
            .setItems(options.map { "$it s" }.toTypedArray()) { _, i ->
                updateProject(project.copy(layerSeconds = options[i]))
            }
            .show()
    }

    // ---- Exportar ----

    private var exporting = false

    /** Gera o MP4 numa thread própria, com barra de progresso e botão de cancelar. */
    private fun startExport() {
        if (exporting) return
        if (layers.none { it.hasVisual }) {
            soon(R.string.export_empty)
            return
        }
        pause()
        saveLayers()
        exporting = true
        Mp4Exporter.runWithDialog(this, project, layers.map { it.copy(it.id) }) { exporting = false }
    }

    // ---- Dividir ----

    /** A agulha precisa estar dentro do clipe selecionado (com uma folga de 0,05 s nas pontas). */
    private fun splitTarget(): ShapeLayer? {
        val l = selected ?: return null
        val eps = 0.05f
        if (time <= l.start + eps || time >= l.start + l.duration - eps) {
            soon(R.string.split_out_of_range)
            return null
        }
        return l
    }

    private fun afterTimelineEdit() {
        if (::audio.isInitialized) audio.prepare(layers)
        refreshClips()
        setTime(time)
        commit()
    }

    /** Remove a parte antes da agulha (mantém a direita). */
    private fun trimLeft() {
        val l = splitTarget() ?: return
        if (l.kind == LayerKind.GROUP) {
            trimGroup(l, keepRight = true)
            return
        }
        trimLayerLeft(l)
        afterTimelineEdit()
    }

    /** Remove a parte depois da agulha (mantém a esquerda). */
    private fun trimRight() {
        val l = splitTarget() ?: return
        if (l.kind == LayerKind.GROUP) {
            trimGroup(l, keepRight = false)
            return
        }
        l.duration = time - l.start
        afterTimelineEdit()
    }

    /** -1 agulha antes do clipe selecionado, 1 depois do fim, 0 em cima do clipe (ou nada selecionado). */
    private fun playheadSide(): Int {
        val l = selected ?: return 0
        return when {
            time < l.start - 0.05f -> -1
            time > l.start + l.duration + 0.05f -> 1
            else -> 0
        }
    }

    /** Agulha em cima do clipe: dividir/cortar. Fora dele: esticar ou mover o clipe até a agulha. */
    private fun updateSplitTools() {
        if (_binding == null) return
        val t = binding.toolsPanel
        val side = playheadSide()
        val inside = side == 0
        val v = if (inside) View.VISIBLE else View.GONE
        t.btnToolSplitLeft.visibility = v
        t.btnToolSplit.visibility = v
        t.btnToolSplitRight.visibility = v
        val o = if (inside) View.GONE else View.VISIBLE
        t.btnToolStretchA.visibility = o
        t.btnToolStretchB.visibility = o
        if (inside) return
        if (side < 0) {
            // agulha à esquerda: 1º mover o clipe até ela, 2º esticar o começo
            t.btnToolStretchA.setImageResource(R.drawable.ic_tool_move_left)
            t.btnToolStretchA.contentDescription = getString(R.string.tool_move_left)
            t.btnToolStretchB.setImageResource(R.drawable.ic_tool_stretch_left)
            t.btnToolStretchB.contentDescription = getString(R.string.tool_stretch_left)
        } else {
            // agulha à direita: 1º esticar o fim, 2º mover o clipe até ela
            t.btnToolStretchA.setImageResource(R.drawable.ic_tool_stretch_right)
            t.btnToolStretchA.contentDescription = getString(R.string.tool_stretch_right)
            t.btnToolStretchB.setImageResource(R.drawable.ic_tool_move_right)
            t.btnToolStretchB.contentDescription = getString(R.string.tool_move_right)
        }
    }

    /** Leva o clipe inteiro (com a duração dele) para que a ponta mais perto encoste na agulha. */
    private fun moveClipToPlayhead() {
        val l = selected ?: return
        val side = playheadSide()
        if (side == 0) return
        var dt = if (side < 0) time - l.start else time - (l.start + l.duration)
        if (l.kind == LayerKind.GROUP) {
            val all = descendants(l)
            dt = dt.coerceAtLeast(-(all.minOfOrNull { it.start } ?: 0f))
            if (dt == 0f) return
            all.forEach { it.start += dt }
            updateGroupBounds()
            binding.composition.layers = scopeLayers()
        } else {
            dt = dt.coerceAtLeast(-l.start)
            if (dt == 0f) return
            l.start += dt
        }
        afterTimelineEdit()
    }

    /** Estica o fim do clipe selecionado até a agulha (a agulha precisa estar depois do fim). */
    private fun stretchRight() {
        val l = selected ?: return
        val end = l.start + l.duration
        if (time <= end + 0.05f) {
            soon(R.string.stretch_right_out)
            return
        }
        if (l.kind == LayerKind.GROUP) {
            // os membros que terminam junto com o grupo vão até a agulha
            descendants(l).filter { it.kind != LayerKind.GROUP && it.start + it.duration >= end - 0.001f }
                .forEach { it.duration = time - it.start }
            updateGroupBounds()
            binding.composition.layers = scopeLayers()
        } else {
            l.duration = time - l.start
        }
        afterTimelineEdit()
    }

    /** Estica o começo do clipe selecionado até a agulha (a agulha precisa estar antes do começo). */
    private fun stretchLeft() {
        val l = selected ?: return
        if (time >= l.start - 0.05f) {
            soon(R.string.stretch_left_out)
            return
        }
        fun pull(m: ShapeLayer) {
            var dt = time - m.start
            val media = m.kind == LayerKind.VIDEO || m.kind == LayerKind.AUDIO
            if (media) dt = dt.coerceAtLeast(-m.srcStart / m.speed)
            if (dt >= 0f) return
            if (media) m.srcStart += dt * m.speed
            m.shiftKeyframes(dt)
            m.start += dt
            m.duration -= dt
        }
        if (l.kind == LayerKind.GROUP) {
            val oldStart = l.start
            val innerStarts = descendants(l).filter { it.kind == LayerKind.GROUP }.associate { it.id to it.start }
            descendants(l).filter { it.kind != LayerKind.GROUP && it.start <= oldStart + 0.001f }.forEach { pull(it) }
            updateGroupBounds()
            l.shiftKeyframes(l.start - oldStart)
            descendants(l).filter { it.kind == LayerKind.GROUP }.forEach { h ->
                innerStarts[h.id]?.let { old -> h.shiftKeyframes(h.start - old) }
            }
            binding.composition.layers = scopeLayers()
        } else {
            pull(l)
        }
        afterTimelineEdit()
    }

    /** Corta o clipe em dois na posição da agulha. */
    private fun splitAtPlayhead() {
        val l = splitTarget() ?: return
        if (l.kind == LayerKind.GROUP) {
            splitGroup(l)
            return
        }
        val end = l.start + l.duration
        val delta = time - l.start
        val right = l.copy(UUID.randomUUID().toString())
        right.start = time
        right.duration = end - time
        right.srcStart = l.srcStart + delta * l.speed
        right.shiftKeyframes(delta)
        l.duration = delta
        layers.add(layers.indexOf(l) + 1, right)
        binding.composition.layers = scopeLayers()
        afterTimelineEdit()
    }

    // ---- Tempo e reprodução ----

    private fun totalDuration(): Float {
        val end = layers.maxOfOrNull { it.start + it.duration } ?: project.layerSeconds.toFloat()
        return end.coerceAtLeast(1f)
    }

    private fun isVisibleAt(l: ShapeLayer) = time >= l.start && time <= l.start + l.duration

    private fun formatTimecode(t: Float): String {
        val fps = project.fps.coerceAtLeast(1)
        val frames = (t * fps).toInt()
        val secs = frames / fps
        return String.format(Locale.US, "%02d:%02d:%02d", secs / 60, secs % 60, frames % fps)
    }

    /** Vai para o instante [t]: atualiza régua, timecode, clipes e o quadro do player. */
    private var lastTimecodeFrame = -1

    /** Elemento Rig (aba Objeto/Elemento do "+"): cria um objeto novo na timeline, já com o boneco aplicado. */
    private fun addRigElement(template: Int) {
        val ratio = project.width.toFloat() / project.height.coerceAtLeast(1)
        var w = 0.4f
        var h = w * ratio
        if (h > 0.8f) {
            h = 0.8f
            w = h / ratio
        }
        val name = if (template == 1) "Rig stickman" else "Rig humano (R15)"
        val n = layers.count { it.name.startsWith(name) } + 1
        val layer = ShapeLayer(
            id = UUID.randomUUID().toString(),
            type = ShapeType.ROUNDED,
            name = if (n > 1) "$name $n" else name,
            x = (1f - w) / 2f,
            y = (1f - h) / 2f,
            w = w,
            h = h,
            color = SHAPE_COLOR,
            start = time,
            duration = project.layerSeconds.toFloat().coerceAtLeast(1f)
        )
        EffectRegistry.create(if (template == 1) "rig_stick" else "rig_human", "default")?.let { layer.effects.add(it) }
        addLayer(layer)
        if (::effectsPanel.isInitialized) {
            effectsPanel.open(layer)
            effectsPanel.expandAll(layer)
        }
    }

    /** Objeto Nulo: não desenha nada; fica cinza na timeline e serve de pai ("Mover com") para outros objetos e grupos. */
    private fun addNullObject() {
        val ratio = project.width.toFloat() / project.height.coerceAtLeast(1)
        val w = 0.14f
        val h = w * ratio
        val n = layers.count { it.isNull } + 1
        val layer = ShapeLayer(
            id = UUID.randomUUID().toString(),
            type = ShapeType.ROUNDED,
            name = "Nulo $n",
            x = (1f - w) / 2f,
            y = (1f - h) / 2f,
            w = w,
            h = h,
            color = 0xFF9AA0A6.toInt(),
            start = time,
            duration = project.layerSeconds.toFloat().coerceAtLeast(1f)
        )
        layer.isNull = true
        addLayer(layer)
    }

    /** Liga as alças do boneco no preview quando o painel de efeitos está aberto num efeito de Rig já montado. */
    private fun updateRigOverlay() {
        if (!::effectsPanel.isInitialized) return
        val e = effectsPanel.rigTarget()
        val l = selected
        if (e != null && l != null && l.effects.any { it === e }) {
            binding.composition.setRig(l, e) { time - l.start }
        } else {
            binding.composition.setRig(null, null) { 0f }
        }
    }

    private fun setTime(t: Float) {
        val total = totalDuration()
        // a agulha pode passar do fim do último clipe (espaço livre); só não fica abaixo de 0
        time = t.coerceIn(0f, total + FREE_SPACE_SECONDS)
        for (l in layers) l.applyTime(time)
        LayerLinks.update(layers, compAspect())
        if (::effectsPanel.isInitialized) effectsPanel.refreshTime()
        requestVideoFrames()
        binding.ruler.duration = total
        binding.ruler.time = time
        val tcFrame = (time * project.fps.coerceAtLeast(1)).toInt()
        if (tcFrame != lastTimecodeFrame) {
            lastTimecodeFrame = tcFrame
            binding.txtTimecode.text = formatTimecode(time)
        }
        updateClipOffsets()
        updateSplitTools()
        pushFrame() // já invalida a moldura de seleção (composition)
        if (::transform.isInitialized && transform.isOpen) transform.refresh()
        if (::curve.isInitialized && curve.isOpen) curve.refresh()
        if (::shapeEdit.isInitialized && shapeEdit.isOpen) shapeEdit.refresh()
        if (::fill.isInitialized && fill.isOpen) fill.refresh()
    }

    /** Lupa do conta-gotas: por cima do preview, lê a cor de uma foto do quadro atual. */
    private var loupe: LoupeView? = null

    private fun setLoupe(on: Boolean) {
        val host = binding.composition.parent as? android.view.ViewGroup ?: return
        loupe?.let { host.removeView(it) }
        loupe = null
        if (!on) return
        val frame = try {
            binding.player.bitmap
        } catch (e: Exception) {
            null
        }
        val v = LoupeView(this, frame)
        v.onPick = { c -> fill.pickColor(c) }
        host.addView(
            v, android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        loupe = v
    }

    /** Pede a cada vídeo visível o quadro do instante atual (o preview só usa o mais recente). */
    private fun requestVideoFrames() {
        for (l in layers) {
            if (l.kind != LayerKind.VIDEO || !isVisibleAt(l)) continue
            val v = hub.get(l) as? VideoSource ?: continue
            v.request((l.sourceTime(time) * 1_000_000f).toLong().coerceAtLeast(0L), hub.previewSide)
        }
    }

    private var texturesWarmed = false

    /** Envia ao player EGL as camadas visíveis agora (de baixo para cima). */
    // ---- edição ao vivo: enquanto o valor/movimento muda, o preview parado desenha mais leve e volta ao normal logo depois
    private var interactive = false
    private var restoringQuality = false
    private var programsWarmed = 0
    private val endInteractive = Runnable {
        if (_binding == null || playing) return@Runnable
        interactive = false
        EffectRegistry.qualityLevel = 0
        binding.player.setRenderScale(1f)
        restoringQuality = true
        try {
            pushFrame()
        } finally {
            restoringQuality = false
        }
    }

    private fun beginInteractive() {
        if (playing || restoringQuality || _binding == null) return
        // só vale a pena com efeitos ou grupos (o resto já é leve)
        if (layers.none { it.effects.isNotEmpty() || it.kind == LayerKind.GROUP }) return
        if (!interactive) {
            interactive = true
            val base = com.edition.mynative.movemotion.engine.DeviceTier.baseLevel
            EffectRegistry.qualityLevel = maxOf(1, base)
            if (base >= 2 && com.edition.mynative.movemotion.engine.FxSettings.adaptiveRes) {
                binding.player.setRenderScale(if (base >= 3) 0.5f else 0.7f)
            }
        }
        binding.root.removeCallbacks(endInteractive)
        binding.root.postDelayed(endInteractive, 450)
    }

    /** Compila os shaders de distorção/completo assim que o projeto tem efeitos, em vez de no meio de um arrasto. */
    private fun warmProgramsIfNeeded() {
        if (programsWarmed >= 3) return
        var need = 0
        for (l in layers) for (e in l.effects) {
            need = need or EffectRegistry.shaderKind(e.id)
        }
        need = need and programsWarmed.inv()
        if (need == 0) return
        programsWarmed = programsWarmed or need
        binding.player.warmPrograms(need)
    }

    private fun pushFrame() {
        // "Mover com": o pai pode ter sido mexido (painel, arrasto na tela) sem a agulha andar
        LayerLinks.update(layers, compAspect())
        beginInteractive()
        warmProgramsIfNeeded()
        val snapOf = { l: ShapeLayer ->
            val src = hub.get(l)
            if (l.isNull) null
            else if (l.kind != LayerKind.SHAPE && src?.bitmap == null) null
            else l.toSnap(src, hub.fillBitmap(l))
        }
        val eg = editingGroup
        // editando um grupo: só os membros dele (a máscara aparece como uma forma comum); os grupos que
        // existem dentro dele continuam desenhados como grupos
        val snaps = buildSnaps(layers, visible = { it.shown && isVisibleAt(it) }, snap = snapOf, parent = eg?.id)
        if (!texturesWarmed && eg == null && layers.isNotEmpty()) {
            // primeira vez: cria as texturas de TODAS as camadas (visíveis ou não) antes do primeiro play
            texturesWarmed = true
            binding.player.prewarm(layers.filter { it.kind != LayerKind.GROUP && it.hasVisual }.mapNotNull(snapOf))
        }
        binding.player.setFrame(FrameSnap(project.background, snaps))
        // a moldura de seleção também precisa acompanhar a camada (pad, campos, keyframes)
        binding.composition.invalidate()
    }

    private fun play() {
        if (playing) return
        playing = true
        binding.root.removeCallbacks(endInteractive)
        interactive = false
        lastFrameNanos = 0L
        quality.reset(SystemClock.uptimeMillis())
        audio.update(layers, time, true)
        binding.btnPlayLoop.imageTintList =
            ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent))
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun pause() {
        EffectRegistry.qualityLevel = 0 // parado: desfoque de movimento com qualidade total
        if (_binding != null) binding.player.setRenderScale(1f) // parado: desenho volta ao tamanho escolhido
        if (!playing) return
        playing = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        if (::audio.isInitialized) audio.pause()
        if (::hub.isInitialized && _binding != null && hub.previewSide != userSide) {
            // parado: volta à qualidade escolhida e pede o quadro atual nítido
            hub.previewSide = userSide
            requestVideoFrames()
        }
        _binding?.btnPlayLoop?.imageTintList =
            ColorStateList.valueOf(ContextCompat.getColor(this, R.color.white))
    }

    /** Cada barra de clipe corre com o tempo; só muda translationX (sem novo layout). */
    private val barsInside = HashSet<View>()

    private fun updateClipOffsets() {
        val cx = binding.ruler.width / 2f
        val pps = binding.ruler.pixelsPerSecond
        clipBars.forEach { (layer, bar) ->
            bar.translationX = cx + (layer.start - time) * pps - ClipBarView.insetPx(resources.displayMetrics.density)
            (bar as? ClipBarView)?.setPlayhead(time - layer.start)
        }
    }

    /** Um clipe na timeline para cada forma; fica visível mesmo sem seleção. */
    private fun refreshClips() {
        val list = binding.clipList
        updateGroupBounds()
        list.removeAllViews()
        clipBars.clear()
        barsInside.clear()
        binding.clipScroll.visibility = if (layers.isEmpty()) View.GONE else View.VISIBLE
        binding.txtEmptyHint.visibility = if (layers.isEmpty()) View.VISIBLE else View.GONE
        val pps = binding.ruler.pixelsPerSecond
        val minWidth = (24 * resources.displayMetrics.density).toInt()
        // a forma de cima (a última desenhada) fica na primeira linha
        val scope = scopeLayers().toSet()
        layers.asReversed().forEach { layer ->
            // fora do grupo em edição, ou membro de grupo fora da edição: sem linha
            if (layer !in scope) return@forEach
            val item = ItemClipBinding.inflate(layoutInflater, list, false)
            styleRow(item.root)
            item.txtClipName.text = layer.name
            item.txtClipName.setBackgroundResource(
                when {
                    layer.id in multi -> R.drawable.bg_clip_multi
                    layer.id == selected?.id -> R.drawable.bg_clip
                    else -> R.drawable.bg_clip_idle
                }
            )
            item.txtClipName.layoutParams = item.txtClipName.layoutParams.apply {
                width = (layer.duration * pps).toInt().coerceAtLeast(minWidth) + 2 * ClipBarView.insetPx(resources.displayMetrics.density)
            }
            item.viewClipColor.setBackgroundColor(
                if (layer.kind == LayerKind.SHAPE || layer.kind == LayerKind.TEXT) layer.color else kindColor(layer.kind)
            )
            val pick = View.OnClickListener { select(layer) }
            // setas nas pontas (só no selecionado) e segurar-e-arrastar para mover
            val bar = item.txtClipName
            if (layer.kind == LayerKind.GROUP) bar.background?.mutate()?.setTint(0xFFEF6C5C.toInt())
            if (layer.isNull) bar.background?.mutate()?.setTint(0xFF8A8F9C.toInt())
            bar.showHandles = layer.id == selected?.id && multi.isEmpty() && layer.kind != LayerKind.GROUP
            bar.onTrim = { left, dx -> trimByHandle(layer, bar, left, dx) }
            bar.onTrimEnd = { afterTimelineEdit() }
            bar.onMoveStart = { beginClipMove(layer, bar) }
            bar.onMove = { dx, dy -> moveClipLive(layer, bar, dx, dy) }
            bar.onMoveEnd = { dy -> finishClipMove(layer, bar, dy) }
            item.txtClipName.setOnClickListener(pick)
            if (multi.isNotEmpty()) {
                // modo seleção: o olho vira ✓ e a pílula fica verde nas camadas marcadas
                val on = layer.id in multi
                item.imgClipEye.setImageResource(if (on) R.drawable.ic_sel_on else R.drawable.ic_sel_off)
                item.imgClipEye.alpha = 1f
                item.clipPill.setBackgroundResource(if (on) R.drawable.bg_pill_sel else R.drawable.bg_tool_tile)
            } else {
                item.imgClipEye.setImageResource(if (layer.hidden) R.drawable.ic_eye_off else R.drawable.ic_eye)
                item.imgClipEye.alpha = if (layer.hidden) 0.5f else 1f
            }
            // o bloco inteiro (olho + quadradinho de cor) só mostra/esconde; não seleciona mais
            // segurar o olho entra no modo seleção; já no modo, tocar marca ou desmarca
            item.clipPill.setOnLongClickListener {
                if (multi.isEmpty()) enterSelection(layer) else toggleSelection(layer)
                true
            }
            item.clipPill.setOnClickListener {
                if (multi.isNotEmpty()) {
                    toggleSelection(layer)
                    return@setOnClickListener
                }
                layer.hidden = !layer.hidden
                refreshClips()
                setTime(time)
                commit()
            }
            // losangos de todas as salas: a sala atual forte, as outras transparentes
            item.txtClipName.setKeys(layer.tracks.map { list -> list.map { it.t } }, layer.duration)
            item.txtClipName.setRoom(room.ordinal)
            item.txtClipName.onKeyTap = { r, idx ->
                val tr = Track.ALL[r]
                val list = layer.keys(tr)
                if (layer.hidden || selected?.id != layer.id) {
                    // escolher o objeto só seleciona (abre as ferramentas); os gráficos abrem
                    // quando o losango é tocado com o objeto JÁ selecionado. Oculto: sem gráfico.
                    select(layer)
                } else if (list.size < 2) {
                    Toast.makeText(
                        this, getString(R.string.room_need_two, getString(tr.labelRes)), Toast.LENGTH_SHORT
                    ).show()
                } else {
                    select(layer)
                    props.close()
                    transform.close()
                    setRoom(tr)
                    curve.open(layer, tr, idx.coerceAtMost(list.size - 2))
                }
            }
            list.addView(item.root)
            clipBars.add(layer to item.txtClipName)
        }
        updateClipOffsets()
        list.post { if (_binding != null) updateClipOffsets() }
    }

    /** Muda a sala atual: a timeline destaca os losangos dela. */
    private fun setRoom(r: Track) {
        room = r
        clipBars.forEach { (_, bar) -> (bar as? ClipBarView)?.setRoom(r.ordinal) }
    }

    private fun kindColor(k: LayerKind) = when (k) {
        LayerKind.VIDEO -> 0xFF42A5F5.toInt()
        LayerKind.IMAGE -> 0xFFFFA726.toInt()
        LayerKind.AUDIO -> 0xFFAB47BC.toInt()
        LayerKind.GROUP -> 0xFFEF6C5C.toInt()
        else -> 0xFF84F562.toInt()
    }

    private fun saveLayers() {
        settleCommits()
        ProjectStore.saveLayers(this, project.id, layers)
        ProjectStore.saveMarks(this, project.id, marks)
    }

    /** Cria a forma escolhida no centro da composição e já a deixa selecionada. */
    private fun addShape(type: ShapeType) {

        val ratio = project.width.toFloat() / project.height.coerceAtLeast(1)
        var w = 0.4f
        var h = w * ratio // quadrada em pixels, qualquer que seja a proporção
        if (h > 0.8f) {
            h = 0.8f
            w = h / ratio
        }
        val n = layers.count { it.type == type } + 1
        val layer = ShapeLayer(
            id = UUID.randomUUID().toString(),
            type = type,
            name = "${getString(type.label)} $n",
            x = (1f - w) / 2f,
            y = (1f - h) / 2f,
            w = w,
            h = h,
            color = SHAPE_COLOR,
            start = time,
            duration = project.layerSeconds.toFloat().coerceAtLeast(1f)
        )
        addLayer(layer)
    }

    /** Põe a camada no topo, seleciona e registra o ponto de desfazer. */
    private fun addLayer(layer: ShapeLayer) {
        addPanel.close()
        val eg = editingGroup
        if (eg != null) {
            // novo objeto nasce dentro do grupo; com máscara, entra logo abaixo dela (a de cima)
            layer.groupId = eg.id
            val maskIdx = if (eg.maskMode > 0) layers.indexOfLast { it.groupId == eg.id } else -1
            if (maskIdx >= 0) layers.add(maskIdx, layer) else layers.add(layer)
        } else {
            layers.add(layer)
        }
        binding.composition.layers = scopeLayers()
        select(layer)
        refreshClips()
        setTime(time)
        commit()
    }

    /** Seleciona uma forma (toque no preview ou ao criar) ou limpa a seleção com null. */
    private fun select(layer: ShapeLayer?) {
        groupBorderOpen = false
        if (multi.isNotEmpty()) {
            clearMulti()
            refreshClips()
        }
        if (selected?.id == layer?.id) {
            // sem forma selecionada, o painel de ferramentas não pode ficar na tela
            if (layer == null) finishHideTools()
            return
        }
        if (selected != null) saveShapeName()
        props.close()
        transform.close()
        curve.close()
        shapeEdit.close()
        fill.close()
        selected = layer
        if (::effectsPanel.isInitialized) effectsPanel.retarget(layer)
        applySelectionUi()
        refreshClips()
        updateBack()
    }

    private fun applySelectionUi() {
        val layer = selected
        binding.composition.selectedId = layer?.id
        if (layer != null) {
            if (!isVisibleAt(layer)) setTime(layer.start)
            binding.edtShapeName.setText(layer.name)
            binding.toolsPanel.btnToolEditShape.setText(
                if (layer.kind == LayerKind.GROUP) R.string.tool_edit_group else R.string.tool_edit_shape
            )
            binding.topBar.visibility = View.INVISIBLE
            binding.shapeBar.visibility = View.VISIBLE
            updateMuteTint()
            showTools()
            revealSelectedRow()
        } else {
            restoreClipPadding()
            binding.edtShapeName.clearFocus()
            hideKeyboard(binding.edtShapeName)
            binding.shapeBar.visibility = View.GONE
            binding.topBar.visibility = View.VISIBLE
            hideTools()
        }
        updateGroupBar()
        updateSplitTools()
        updateLinkButton()
    }

    /** O botão do topo ganha uma bolinha verde quando o objeto está ligado a um pai. */
    private fun updateLinkButton() {
        if (_binding == null) return
        val linked = selected?.parentId != null
        binding.btnShapeLink.setImageResource(if (linked) R.drawable.ic_link_parent_on else R.drawable.ic_link_parent)
    }

    /** "Mover com": lista das camadas que podem ser pai do objeto selecionado (ou Nenhum). */
    private fun showLinkMenu(anchor: View) {
        val layer = selected ?: return
        val d = resources.displayMetrics.density
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF23253A.toInt())
                cornerRadius = 10f * d
            }
        }
        val popup = android.widget.PopupWindow(box, (250 * d).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT, true)
        popup.elevation = 8f * d
        fun row(label: String, current: Boolean, icon: android.graphics.drawable.Drawable, onPick: () -> Unit) {
            val r = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding((16 * d).toInt(), 0, (16 * d).toInt(), 0)
                setBackgroundColor(if (current) 0xFF34364F.toInt() else 0x00000000)
                setOnClickListener {
                    popup.dismiss()
                    onPick()
                }
            }
            val ic = android.widget.ImageView(this).apply {
                setImageDrawable(icon)
                layoutParams = android.widget.LinearLayout.LayoutParams((28 * d).toInt(), (28 * d).toInt())
            }
            val tv = TextView(this).apply {
                text = label
                setTextColor(0xFFFFFFFF.toInt())
                textSize = 16f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding((16 * d).toInt(), 0, 0, 0)
            }
            r.addView(ic)
            r.addView(tv)
            box.addView(r, ViewGroup.LayoutParams.MATCH_PARENT, (48 * d).toInt())
        }
        row(getString(R.string.link_none), layer.parentId == null, ContextCompat.getDrawable(this, R.drawable.ic_link_none)!!) {
            LayerLinks.detach(layer)
            afterLinkChange()
        }
        // de cima para baixo, como na timeline
        for (p in LayerLinks.candidates(layer, layers).asReversed()) {
            val swatch = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(if (p.kind == LayerKind.SHAPE || p.kind == LayerKind.TEXT) p.color else kindColor(p.kind))
            }
            row(p.name, layer.parentId == p.id, swatch) {
                LayerLinks.attach(layer, p, layers)
                afterLinkChange()
            }
        }
        val loc = IntArray(2)
        binding.shapeBar.getLocationOnScreen(loc)
        popup.showAtLocation(binding.root, android.view.Gravity.TOP or android.view.Gravity.END, 0, loc[1] + binding.shapeBar.height)
    }

    private fun afterLinkChange() {
        updateLinkButton()
        setTime(time)
        binding.composition.invalidate()
        commit()
    }

    private fun deleteSelected() {
        val layer = selected ?: return
        val gone = HashSet<String>()
        gone.add(layer.id)
        if (layer.kind == LayerKind.GROUP) {
            descendants(layer).forEach { m ->
                gone.add(m.id)
                hub.drop(m.id)
                layers.remove(m)
            }
        }
        layers.remove(layer)
        LayerLinks.orphan(layers, gone)
        hub.drop(layer.id)
        select(null)
        binding.composition.layers = scopeLayers()
        refreshClips()
        setTime(time)
        commit()
    }

    private fun saveShapeName() {
        val layer = selected ?: return
        val typed = binding.edtShapeName.text?.toString()?.trim().orEmpty()
        val name = typed.ifEmpty { layer.name }
        if (typed.isEmpty()) binding.edtShapeName.setText(name)
        if (layer.name != name) {
            layer.name = name
            commit()
        }
        refreshClips()
    }

    /**
     * O painel de ferramentas cobre o pedaço de baixo da timeline. Ao selecionar um objeto, a lista rola
     * sozinha para a linha dele ficar na parte de cima, visível, sem precisar esconder as ferramentas.
     */
    private fun revealSelectedRow() {
        val b = _binding ?: return
        b.clipList.post {
            val bb = _binding ?: return@post
            val sel = selected ?: return@post
            val row = clipBars.firstOrNull { it.first.id == sel.id }?.second?.parent as? View
                ?: return@post
            val d = resources.displayMetrics.density
            val host = bb.guideTools.parent as? View ?: return@post
            val hostLoc = IntArray(2)
            host.getLocationOnScreen(hostLoc)
            val panelH = host.height * 0.25f
            val panelTop = hostLoc[1] + host.height * 0.75f
            // espaço extra embaixo, para as últimas linhas também poderem subir acima das ferramentas
            bb.clipList.setPadding(0, 0, 0, maxOf((76 * d).toInt(), (panelH + 16 * d).toInt()))
            val scrollLoc = IntArray(2)
            bb.clipScroll.getLocationOnScreen(scrollLoc)
            val visH = (panelTop - scrollLoc[1]).toInt()
            if (visH <= 0) return@post
            val margin = (6 * d).toInt()
            val y = bb.clipScroll.scrollY
            when {
                row.bottom + margin > y + visH ->
                    bb.clipScroll.smoothScrollTo(0, (row.bottom + margin - visH).coerceAtLeast(0))
                row.top - margin < y ->
                    bb.clipScroll.smoothScrollTo(0, (row.top - margin).coerceAtLeast(0))
            }
        }
    }

    private fun restoreClipPadding() {
        val b = _binding ?: return
        b.clipList.setPadding(0, 0, 0, (76 * resources.displayMetrics.density).toInt())
    }

    private fun showTools() {
        val v = binding.toolsPanel.root
        v.animate().cancel()
        val wasHidden = v.visibility != View.VISIBLE
        v.visibility = View.VISIBLE
        if (wasHidden) {
            val hidden = if (v.height > 0) v.height else (210 * resources.displayMetrics.density).toInt()
            v.translationY = hidden.toFloat()
        }
        v.animate()
            .translationY(0f)
            .setDuration(200)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun hideTools() {
        val v = binding.toolsPanel.root
        if (v.visibility != View.VISIBLE) return
        v.animate().cancel()
        v.animate()
            .translationY(v.height.toFloat())
            .setDuration(160)
            .withEndAction { finishHideTools() }
            .start()
        // garantia: mesmo que a animação seja interrompida, o painel some
        v.postDelayed({ finishHideTools() }, 260)
    }

    /** Estado final de "sem seleção": painel escondido e na posição original. */
    private fun finishHideTools() {
        val b = _binding ?: return
        if (selected != null) return
        val v = b.toolsPanel.root
        v.visibility = View.GONE
        v.translationY = 0f
    }

    private fun hideKeyboard(v: View) {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(v.windowToken, 0)
    }

    private fun setupTopBar() {
        binding.edtProjectName.setText(project.name)
        binding.edtProjectName.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                saveName()
                v.clearFocus()
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.hideSoftInputFromWindow(v.windowToken, 0)
                true
            } else false
        }

        binding.btnExit.setOnClickListener { finish() }

        binding.btnLock.imageTintList =
            ColorStateList.valueOf(ContextCompat.getColor(this, R.color.white))
        binding.btnLock.setOnClickListener {
            locked = !locked
            binding.composition.editable = !locked
            if (locked) select(null)
            val color = if (locked) R.color.accent else R.color.white
            binding.btnLock.imageTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, color))
        }

        binding.btnSettings.setOnClickListener { showSettings() }
        binding.btnExport.setOnClickListener { startExport() }
    }

    /** Salva o nome editado; se ficar vazio, volta ao nome anterior. */
    private fun saveName() {
        val typed = binding.edtProjectName.text?.toString()?.trim().orEmpty()
        val name = typed.ifEmpty { project.name }
        if (typed.isEmpty()) binding.edtProjectName.setText(name)
        if (name != project.name) {
            ProjectStore.rename(this, project.id, name)
            project = project.copy(name = name)
        }
    }

    private fun soon(resId: Int) =
        Toast.makeText(this, resId, Toast.LENGTH_SHORT).show()

    /** A composição se ajusta a QUALQUER proporção escolhida pelo usuário. */
    private fun applyComposition(width: Int, height: Int, bgColor: Int) {
        val comp = binding.compositionHost
        val lp = comp.layoutParams as ConstraintLayout.LayoutParams
        lp.dimensionRatio = "${width.coerceAtLeast(1)}:${height.coerceAtLeast(1)}"
        comp.layoutParams = lp

        comp.background = GradientDrawable().apply {
            setColor(bgColor)
            // contorno sutil para enxergar os limites quando o fundo é preto
            setStroke((1 * resources.displayMetrics.density).toInt(), 0xFF24143F.toInt())
        }
    }

    override fun onResume() {
        super.onResume()
        if (::addPanel.isInitialized) addPanel.refresh()
        // ao voltar do segundo plano a superfície GL pode ter sido recriada: remonta o quadro
        if (_binding != null && ::hub.isInitialized) {
            // a tela pode ter mudado de tamanho enquanto o app estava em segundo plano: refaz o tamanho do preview
            binding.player.post { binding.player.refreshSize() }
            requestVideoFrames()
            pushFrame()
        }
    }

    override fun onPause() {
        super.onPause()
        pause()
        if (_binding != null) {
            saveName()
            saveShapeName()
            saveLayers()
        }
        ProjectStore.flush() // a gravação roda em segundo plano: espera chegar ao disco antes de sair
    }

    override fun onDestroy() {
        super.onDestroy()
        settleCommits()
        ProjectStore.flush()
        commitPool.shutdown()
        snapPool.shutdown()
        if (::hub.isInitialized) hub.release()
        if (::audio.isInitialized) audio.release()
        _binding = null
    }

    companion object {
        private const val EXTRA_ID = "project_id"
        private const val FREE_SPACE_SECONDS = 30f
        private val SHAPE_COLOR = 0xFF84F562.toInt()
        private val TEXT_COLOR = 0xFFFFFFFF.toInt()

        fun newIntent(context: Context, projectId: String): Intent =
            Intent(context, ProjectActivity::class.java).putExtra(EXTRA_ID, projectId)
    }
}
