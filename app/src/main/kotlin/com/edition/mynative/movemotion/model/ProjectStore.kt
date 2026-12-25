package com.edition.mynative.movemotion

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Guarda os projetos salvos em um arquivo JSON na pasta interna do app. */
object ProjectStore {
    /** Gravação em segundo plano do arquivo de camadas (Claude Engine). */
    private val writer = com.edition.mynative.movemotion.engine.LatestWinsExecutor()


    private const val FILE_NAME = "projects.json"

    private fun file(ctx: Context) = File(ctx.applicationContext.filesDir, FILE_NAME)

    @Synchronized
    fun all(ctx: Context): List<Project> {
        val f = file(ctx)
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            (0 until arr.length())
                .map { fromJson(arr.getJSONObject(it)) }
                .sortedByDescending { it.updatedAt }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun get(ctx: Context, id: String): Project? = all(ctx).firstOrNull { it.id == id }

    @Synchronized
    fun create(
        ctx: Context,
        name: String,
        width: Int,
        height: Int,
        fps: Int,
        layerSeconds: Int,
        background: Int
    ): Project {
        val now = System.currentTimeMillis()
        val project = Project(
            id = UUID.randomUUID().toString(),
            name = name,
            width = width,
            height = height,
            fps = fps,
            layerSeconds = layerSeconds,
            background = background,
            createdAt = now,
            updatedAt = now
        )
        write(ctx, all(ctx) + project)
        return project
    }

    @Synchronized
    fun rename(ctx: Context, id: String, name: String) {
        val now = System.currentTimeMillis()
        write(ctx, all(ctx).map { if (it.id == id) it.copy(name = name, updatedAt = now) else it })
    }

    @Synchronized
    fun delete(ctx: Context, id: String) {
        write(ctx, all(ctx).filter { it.id != id })
        layersFile(ctx, id).delete()
        marksFile(ctx, id).delete()
    }

    private fun marksFile(ctx: Context, id: String) =
        File(ctx.applicationContext.filesDir, "marks_$id.json")

    fun marksToJson(marks: List<Mark>): JSONArray = JSONArray().also { a ->
        marks.forEach { m ->
            a.put(JSONObject().put("t", m.t.toDouble()).put("c", m.color).put("b", m.beat))
        }
    }

    fun marksFromJson(a: JSONArray?): List<Mark> {
        if (a == null) return emptyList()
        val out = ArrayList<Mark>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            out.add(Mark(o.optDouble("t", 0.0).toFloat(), o.optInt("c", Marks.DEFAULT), o.optBoolean("b", false)))
        }
        out.sortBy { it.t }
        return out
    }

    /** Arquivo pequeno: grava direto, sem passar pela fila de fundo. */
    @Synchronized
    fun saveMarks(ctx: Context, id: String, marks: List<Mark>) {
        try {
            val f = marksFile(ctx, id)
            if (marks.isEmpty()) f.delete() else f.writeText(marksToJson(marks).toString())
        } catch (e: Exception) {
        }
    }

    @Synchronized
    fun loadMarks(ctx: Context, id: String): List<Mark> {
        val f = marksFile(ctx, id)
        if (!f.exists()) return emptyList()
        return try {
            marksFromJson(JSONArray(f.readText()))
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun layersFile(ctx: Context, id: String) =
        File(ctx.applicationContext.filesDir, "layers_$id.json")

    fun layersToJson(layers: List<ShapeLayer>): JSONArray {
        val arr = JSONArray()
        layers.forEach { l ->
            arr.put(JSONObject().apply {
                put("id", l.id)
                put("type", l.type.name)
                put("kind", l.kind.name)
                l.groupId?.let { put("groupId", it) }
                if (l.isNull) put("nulo", true)
                l.parentId?.let { pid ->
                    put("parentId", pid)
                    put("linkRef", JSONArray().apply { l.linkRef.forEach { v -> put(v.toDouble()) } })
                }
                put("maskMode", l.maskMode)
                if (l.kind == LayerKind.GROUP) {
                    put("bx", l.baseX.toDouble())
                    put("by", l.baseY.toDouble())
                    put("bw", l.baseW.toDouble())
                    put("bh", l.baseH.toDouble())
                }
                put("name", l.name)
                put("x", l.x.toDouble())
                put("y", l.y.toDouble())
                put("w", l.w.toDouble())
                put("h", l.h.toDouble())
                put("color", l.color)
                put("start", l.start.toDouble())
                put("duration", l.duration.toDouble())
                put("opacity", l.opacity.toDouble())
                put("borderColor", l.borderColor)
                put("borderWidth", l.borderWidth.toDouble())
                put("rotation", l.rotation.toDouble())
                put("uri", l.uri ?: "")
                put("text", l.text)
                put("speed", l.speed.toDouble())
                put("srcStart", l.srcStart.toDouble())
                put("muted", l.muted)
                put("volume", l.volume.toDouble())
                put("hidden", l.hidden)
                put("easing", l.easing)
                put("z", l.z.toDouble())
                put("rotX", l.rotX.toDouble())
                put("rotY", l.rotY.toDouble())
                put("skewX", l.skewX.toDouble())
                put("skewY", l.skewY.toDouble())
                put("sp", JSONArray().also { a -> l.sp.forEach { a.put(it.toDouble()) } })
                put("fillMode", l.fillMode)
                put("mfill", true) // fillMode já vale também para imagem/vídeo (antes era sempre 1 sem efeito)
                put("gradColor", l.gradColor)
                put("gradAngle", l.gradAngle.toDouble())
                put("gradRadial", l.gradRadial)
                put("fillUri", l.fillUri ?: "")
                put("fillFit", l.fillFit)
                put("fillAlpha", l.fillAlpha.toDouble())
                put("bend", l.bend.toDouble())
                put("pivotOn", l.pivotOn)
                if (l.anchorMoved) {
                    put("ax", l.anchorX.toDouble())
                    put("ay", l.anchorY.toDouble())
                }
                put("pivotX", l.pivotX.toDouble())
                put("pivotY", l.pivotY.toDouble())
                // NaN não existe em JSON: só grava o ponto fim quando foi posto na mão
                if (!l.pivot2X.isNaN() && !l.pivot2Y.isNaN()) {
                    put("pivot2X", l.pivot2X.toDouble())
                    put("pivot2Y", l.pivot2Y.toDouble())
                }
                // curvatura animada: um valor por keyframe da sala Girar (mesma ordem)
                if (l.keys(Track.ROTATE).any { it.bend != 0f }) {
                    put("rotBend", JSONArray().also { a -> l.keys(Track.ROTATE).forEach { a.put(it.bend.toDouble()) } })
                }
                if (l.effects.isNotEmpty()) put("effects", effectsToJson(l.effects))
                put("fx", JSONArray().also { a -> l.fx.forEach { a.put(it.toDouble()) } })
                // uma lista de keyframes por sala: {"MOVE": [...], "ROTATE": [...], ...}
                put("tracks", JSONObject().also { tr ->
                    for (t in Track.ALL) {
                        val list = l.keys(t)
                        if (list.isNotEmpty()) tr.put(t.name, keysToJson(list))
                    }
                })
            })
        }
        return arr
    }

    private fun keysToJson(list: List<Keyframe>) = JSONArray().also { a ->
        list.forEach { k ->
            a.put(JSONArray().apply {
                put(k.t.toDouble()); put(k.x.toDouble()); put(k.y.toDouble())
                put(k.w.toDouble()); put(k.h.toDouble())
                put(k.rotation.toDouble()); put(k.opacity.toDouble())
                put(k.z.toDouble()); put(k.rotX.toDouble()); put(k.rotY.toDouble())
                put(k.skewX.toDouble()); put(k.skewY.toDouble())
                k.curve.forEach { c -> put(c.toDouble()) }
            })
        }
    }

    private fun keysFromJson(a: JSONArray, legacyEasing: Int): List<Keyframe> =
        (0 until a.length()).map { n ->
            val k = a.getJSONArray(n)
            Keyframe(
                k.getDouble(0).toFloat(), k.getDouble(1).toFloat(), k.getDouble(2).toFloat(),
                k.getDouble(3).toFloat(), k.getDouble(4).toFloat(),
                k.getDouble(5).toFloat(), k.getDouble(6).toFloat(),
                k.optDouble(7, 0.0).toFloat(), k.optDouble(8, 0.0).toFloat(),
                k.optDouble(9, 0.0).toFloat(), k.optDouble(10, 0.0).toFloat(),
                k.optDouble(11, 0.0).toFloat(),
                if (k.length() >= 20) {
                    // tipo novo: x1, y1, x2, y2, tipo, a, b, c
                    FloatArray(8) { i -> k.getDouble(12 + i).toFloat() }
                } else if (k.length() >= 16) {
                    floatArrayOf(
                        k.getDouble(12).toFloat(), k.getDouble(13).toFloat(),
                        k.getDouble(14).toFloat(), k.getDouble(15).toFloat()
                    )
                } else Curves.fromLegacy(legacyEasing)
            )
        }

    /**
     * Converte a lista única antiga: cada sala cujos valores variam recebe uma cópia dos
     * keyframes (com as mesmas curvas), então a animação continua idêntica. Se nada varia,
     * os keyframes ficam na sala Movimento.
     */
    private fun splitLegacy(old: List<Keyframe>, tracks: List<MutableList<Keyframe>>) {
        if (old.isEmpty()) return
        fun varies(get: (Keyframe) -> Float): Boolean {
            val v = old.map(get)
            return (v.maxOrNull() ?: 0f) - (v.minOrNull() ?: 0f) > 0.0001f
        }
        val used = mapOf(
            Track.MOVE to (varies { it.x + it.w / 2f } || varies { it.y + it.h / 2f } || varies { it.z }),
            Track.SCALE to (varies { it.w } || varies { it.h }),
            Track.ROTATE to (varies { it.rotation } || varies { it.rotX } || varies { it.rotY }),
            Track.SKEW to (varies { it.skewX } || varies { it.skewY }),
            Track.OPACITY to varies { it.opacity }
        )
        var any = false
        for ((t, on) in used) if (on) {
            tracks[t.ordinal].addAll(old.map { it.at(it.t) })
            any = true
        }
        if (!any) tracks[Track.MOVE.ordinal].addAll(old.map { it.at(it.t) })
    }

    fun layersFromJson(arr: JSONArray): List<ShapeLayer> =
        (0 until arr.length()).mapNotNull { i ->
            try {
                val o = arr.getJSONObject(i)
                val type = try {
                    ShapeType.valueOf(o.getString("type"))
                } catch (e: IllegalArgumentException) {
                    ShapeType.SQUARE
                }
                val kind = try {
                    LayerKind.valueOf(o.optString("kind", "SHAPE"))
                } catch (e: IllegalArgumentException) {
                    LayerKind.SHAPE
                }
                val fx = Fx.defaults()
                o.optJSONArray("fx")?.let { a ->
                    for (n in 0 until minOf(a.length(), fx.size)) fx[n] = a.getDouble(n).toFloat()
                }
                val legacyEasing = o.optInt("easing", if (o.optBoolean("ease", false)) 1 else 0)
                val tracks = emptyTracks()
                val tr = o.optJSONObject("tracks")
                if (tr != null) {
                    for (t in Track.ALL) {
                        tr.optJSONArray(t.name)?.let { tracks[t.ordinal].addAll(keysFromJson(it, legacyEasing)) }
                    }
                } else {
                    // projeto antigo: uma lista só para tudo -> vai para as salas que ela anima
                    o.optJSONArray("keyframes")?.let { a ->
                        splitLegacy(keysFromJson(a, legacyEasing), tracks)
                    }
                }
                ShapeLayer(
                    id = o.getString("id"),
                    type = type,
                    name = o.getString("name"),
                    x = o.getDouble("x").toFloat(),
                    y = o.getDouble("y").toFloat(),
                    w = o.getDouble("w").toFloat(),
                    h = o.getDouble("h").toFloat(),
                    color = o.getInt("color"),
                    start = o.optDouble("start", 0.0).toFloat(),
                    duration = o.optDouble("duration", 5.0).toFloat(),
                    opacity = o.optDouble("opacity", 1.0).toFloat(),
                    borderColor = o.optInt("borderColor", 0xFFFFFFFF.toInt()),
                    borderWidth = o.optDouble("borderWidth", 0.0).toFloat(),
                    kind = kind,
                    rotation = o.optDouble("rotation", 0.0).toFloat(),
                    uri = o.optString("uri", "").ifEmpty { null },
                    text = o.optString("text", ""),
                    speed = o.optDouble("speed", 1.0).toFloat(),
                    srcStart = o.optDouble("srcStart", 0.0).toFloat(),
                    muted = o.optBoolean("muted", false),
                    easing = o.optInt("easing", if (o.optBoolean("ease", false)) 1 else 0),
                    z = o.optDouble("z", 0.0).toFloat(),
                    rotX = o.optDouble("rotX", 0.0).toFloat(),
                    rotY = o.optDouble("rotY", 0.0).toFloat(),
                    skewX = o.optDouble("skewX", 0.0).toFloat(),
                    skewY = o.optDouble("skewY", 0.0).toFloat(),
                    fx = fx,
                    tracks = tracks,
                    // projetos antigos guardavam 1 para imagem/vídeo sem nenhum efeito: aqui viram "sem preenchimento"
                    fillMode = if ((kind == LayerKind.IMAGE || kind == LayerKind.VIDEO) && !o.has("mfill")) 0
                    else o.optInt("fillMode", 1),
                    gradColor = o.optInt("gradColor", 0xFF000000.toInt()),
                    gradAngle = o.optDouble("gradAngle", 0.0).toFloat(),
                    gradRadial = o.optBoolean("gradRadial", false),
                    fillUri = o.optString("fillUri", "").ifEmpty { null },
                    fillFit = o.optInt("fillFit", 0),
                    fillAlpha = o.optDouble("fillAlpha", 1.0).toFloat()
                ).also { layer ->
                    layer.volume = o.optDouble("volume", 1.0).toFloat().coerceIn(0f, 2f)
                    effectsFromJson(o.optJSONArray("effects"), layer.effects)
                    layer.bend = o.optDouble("bend", 0.0).toFloat()
                    layer.pivotOn = o.optBoolean("pivotOn", false)
                    layer.anchorX = o.optDouble("ax", 0.5).toFloat()
                    layer.anchorY = o.optDouble("ay", 0.5).toFloat()
                    layer.pivotX = o.optDouble("pivotX", 0.0).toFloat()
                    layer.pivotY = o.optDouble("pivotY", 0.5).toFloat()
                    if (o.has("pivot2X") && o.has("pivot2Y")) {
                        layer.pivot2X = o.optDouble("pivot2X", 1.0).toFloat()
                        layer.pivot2Y = o.optDouble("pivot2Y", 0.5).toFloat()
                    }
                    o.optJSONArray("rotBend")?.let { a ->
                        val list = layer.keys(Track.ROTATE)
                        if (a.length() == list.size) {
                            val withBend = list.mapIndexed { i, k -> k.withBend(a.optDouble(i, 0.0).toFloat()) }
                            list.clear()
                            list.addAll(withBend)
                        }
                    }
                    layer.hidden = o.optBoolean("hidden", false)
                    layer.groupId = o.optString("groupId", "").ifEmpty { null }
                    layer.parentId = o.optString("parentId", "").ifEmpty { null }
                    layer.isNull = o.optBoolean("nulo", false)
                    o.optJSONArray("linkRef")?.let { a ->
                        for (i in 0 until minOf(5, a.length())) layer.linkRef[i] = a.optDouble(i, 0.0).toFloat()
                    }
                    layer.maskMode = o.optInt("maskMode", 0)
                    layer.baseX = o.optDouble("bx", 0.0).toFloat()
                    layer.baseY = o.optDouble("by", 0.0).toFloat()
                    layer.baseW = o.optDouble("bw", 0.0).toFloat()
                    layer.baseH = o.optDouble("bh", 0.0).toFloat()
                    o.optJSONArray("sp")?.let { a ->
                        for (n in 0 until minOf(a.length(), layer.sp.size)) layer.sp[n] = a.getDouble(n).toFloat()
                    }
                }
            } catch (e: Exception) {
                null
            }
        }

    /** Salva as camadas do projeto (um arquivo por projeto). */
    @Synchronized
    fun saveLayers(ctx: Context, id: String, layers: List<ShapeLayer>) =
        saveLayersText(ctx, id, layersToJson(layers).toString())

    /** Igual a saveLayers, mas com o JSON já pronto (evita montar o projeto duas vezes). */
    @Synchronized
    fun saveLayersText(ctx: Context, id: String, text: String) {
        // a escrita no disco vai para a thread de fundo, e se vierem várias seguidas só a mais nova é gravada
        val target = layersFile(ctx, id)
        writer.submit(id, Runnable {
            val tmp = File(target.parentFile, target.name + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(target)) {
                target.writeText(text)
                tmp.delete()
            }
        })
    }

    /** Espera as gravações pendentes (chamar ao sair da tela do projeto). */
    fun flush() = writer.flush(3000)

    @Synchronized
    fun loadLayers(ctx: Context, id: String): List<ShapeLayer> {
        writer.flush(2000) // garante que a última gravação em segundo plano já chegou ao arquivo
        val f = layersFile(ctx, id)
        if (!f.exists()) return emptyList()
        return try {
            layersFromJson(JSONArray(f.readText()))
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Grava as configurações novas do projeto (cor de fundo, fps, duração padrão...). */
    @Synchronized
    fun update(ctx: Context, p: Project) {
        val now = System.currentTimeMillis()
        write(ctx, all(ctx).map { if (it.id == p.id) p.copy(updatedAt = now) else it })
    }

    private fun write(ctx: Context, list: List<Project>) {
        val arr = JSONArray()
        list.forEach { arr.put(toJson(it)) }
        val target = file(ctx)
        val tmp = File(target.parentFile, "$FILE_NAME.tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(target)) {
            target.writeText(arr.toString())
            tmp.delete()
        }
    }

    private fun toJson(p: Project) = JSONObject().apply {
        put("id", p.id)
        put("name", p.name)
        put("width", p.width)
        put("height", p.height)
        put("fps", p.fps)
        put("layerSeconds", p.layerSeconds)
        put("background", p.background)
        put("createdAt", p.createdAt)
        put("updatedAt", p.updatedAt)
    }

    private fun fromJson(o: JSONObject) = Project(
        id = o.getString("id"),
        name = o.getString("name"),
        width = o.getInt("width"),
        height = o.getInt("height"),
        fps = o.getInt("fps"),
        layerSeconds = o.getInt("layerSeconds"),
        background = o.getInt("background"),
        createdAt = o.getLong("createdAt"),
        updatedAt = o.getLong("updatedAt")
    )

    private fun effectsToJson(list: List<LayerEffect>) = JSONArray().also { arr ->
        for (e in list) arr.put(JSONObject().apply {
            put("id", e.id)
            put("on", e.enabled)
            e.field?.let { f ->
                put("fw", f.w)
                put("fh", f.h)
                put("field", f.toBase64())
            }
            e.rig?.let { r ->
                put("rigT", r.template)
                put("rigW", r.w)
                put("rigH", r.h)
                put("rig", r.labelsBase64())
                put("rigJ", JSONArray().also { ja -> for (x in r.joints) ja.put(x.toDouble()) })
                put("rigS", r.soft.toDouble())
                if (r.bend.any { it != 0f }) put("rigB", JSONArray().also { ja -> for (x in r.bend) ja.put(x.toDouble()) })
            }
            e.mask?.let { m ->
                try {
                    val bos = java.io.ByteArrayOutputStream()
                    m.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, bos)
                    put("mask", android.util.Base64.encodeToString(bos.toByteArray(), android.util.Base64.NO_WRAP))
                    put("maskSoft", e.maskSoft.toDouble())
                } catch (_: Exception) {
                }
            }
            put("v", JSONArray().also { a -> e.values.forEach { a.put(it.toDouble()) } })
            put("k", JSONArray().also { ka ->
                for (kl in e.keys) ka.put(JSONArray().also { a ->
                    for (k in kl) a.put(JSONObject().apply {
                        put("t", k.t.toDouble())
                        put("v", k.v.toDouble())
                        put("c", JSONArray().also { c -> k.curve.forEach { c.put(it.toDouble()) } })
                    })
                })
            })
        })
    }

    private fun effectsFromJson(arr: JSONArray?, out: MutableList<LayerEffect>) {
        if (arr == null) return
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val def = EffectRegistry.get(o.optString("id")) ?: continue
            val vals = def.preset("default")
            o.optJSONArray("v")?.let { v -> for (j in vals.indices) if (j < v.length()) vals[j] = v.optDouble(j, vals[j].toDouble()).toFloat() }
            val e = LayerEffect(def.id, o.optBoolean("on", true), vals)
            o.optString("field", "").takeIf { it.isNotEmpty() }?.let { fs ->
                e.field = DispField.fromBase64(o.optInt("fw", 0), o.optInt("fh", 0), fs)
            }
            o.optString("rig", "").takeIf { it.isNotEmpty() }?.let { rs ->
                val ja = o.optJSONArray("rigJ")
                if (ja != null) {
                    val jf = FloatArray(ja.length()) { q -> ja.optDouble(q, 0.5).toFloat() }
                    e.rig = RigData.fromBase64(o.optInt("rigT", 0), o.optInt("rigW", 0), o.optInt("rigH", 0), rs, jf)
                    e.rig?.soft = o.optDouble("rigS", 0.35).toFloat()
                    o.optJSONArray("rigB")?.let { ba -> e.rig?.bend = FloatArray(ba.length()) { q -> ba.optDouble(q, 0.0).toFloat() } }
                }
            }
            o.optString("mask", "").takeIf { it.isNotEmpty() }?.let { m ->
                try {
                    val raw = android.util.Base64.decode(m, android.util.Base64.NO_WRAP)
                    val bmp = android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.size)
                    if (bmp != null) {
                        e.mask = if (bmp.config == android.graphics.Bitmap.Config.ARGB_8888) bmp
                        else bmp.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
                        e.maskSoft = o.optDouble("maskSoft", 0.25).toFloat()
                    }
                } catch (_: Exception) {
                }
            }
            o.optJSONArray("k")?.let { ka ->
                for (j in e.keys.indices) {
                    val kl = ka.optJSONArray(j) ?: continue
                    for (m in 0 until kl.length()) {
                        val ko = kl.optJSONObject(m) ?: continue
                        val ca = ko.optJSONArray("c")
                        val curve = if (ca != null) FloatArray(ca.length()) { ca.optDouble(it, 0.0).toFloat() } else Curves.fromLegacy(1)
                        e.keys[j].add(EffKey(ko.optDouble("t", 0.0).toFloat(), ko.optDouble("v", 0.0).toFloat(), curve))
                    }
                }
            }
            out.add(e)
        }
    }
}
