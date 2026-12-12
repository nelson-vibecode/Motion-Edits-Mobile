package com.edition.mynative.movemotion

/** Quantos grupos dentro de grupos o desenho aceita (cada nível usa quadros fora da tela próprios). */
const val MAX_GROUP_DEPTH = 6

/**
 * Monta os desenhos do quadro, de baixo para cima. Membros de grupo não desenham sozinhos: o grupo
 * desenha por eles, fora da tela, e entra como UMA camada com a transformação e a opacidade do grupo.
 * Grupos podem ter grupos dentro (em qualquer nível): cada um é desenhado do mesmo jeito, por dentro do de fora.
 * Em grupo com máscara (modo 1 ou 2), a camada de CIMA é a máscara e as de baixo são o conteúdo.
 *
 * [visible] diz se a camada aparece agora; [snap] devolve o desenho dela (null = ainda sem fonte).
 * [parent] é o grupo cujos membros se desenham (null = a timeline principal, só o que está fora de grupos).
 */
fun buildSnaps(
    layers: List<ShapeLayer>,
    visible: (ShapeLayer) -> Boolean,
    snap: (ShapeLayer) -> LayerSnap?,
    parent: String? = null
): List<LayerSnap> {
    // membros por grupo, montados uma vez por quadro (antes cada grupo varria a lista inteira)
    val byGroup = HashMap<String, MutableList<ShapeLayer>>()
    for (x in layers) x.groupId?.let { byGroup.getOrPut(it) { ArrayList() }.add(x) }

    fun one(l: ShapeLayer, depth: Int): LayerSnap? {
        if (l.kind != LayerKind.GROUP) return if (visible(l)) snap(l) else null
        if (depth >= MAX_GROUP_DEPTH || !visible(l)) return null
        val members = byGroup[l.id] ?: return null
        if (members.isEmpty() || l.baseW <= 0f || l.baseH <= 0f) return null
        val maskLayer = if (l.maskMode > 0) members.last() else null
        val contentLayers = if (maskLayer != null) members.dropLast(1) else members
        val content = contentLayers.mapNotNull { one(it, depth + 1) }.flatMap { listOfNotNull(it.ghost) + it.pre + it }
        if (content.isEmpty()) return null
        val mask = maskLayer?.let { one(it, depth + 1) }
        // recorte sem a forma no ar não mostra nada; "apagar" sem a forma deixa tudo como está
        if (l.maskMode == 1 && mask == null) return null
        val mode = if (mask == null) 0 else l.maskMode
        return l.toSnap(null, null, GroupSnap(content, mask, mode, l.baseX, l.baseY, l.baseW, l.baseH))
    }

    val out = ArrayList<LayerSnap>()
    for (l in layers) {
        if (l.groupId != parent) continue
        one(l, 0)?.let { s ->
            s.ghost?.let { g -> out.add(g) }
            out.addAll(s.pre)
            out.add(s)
        }
    }
    return out
}
