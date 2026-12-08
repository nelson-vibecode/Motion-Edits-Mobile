package com.edition.mynative.movemotion

/**
 * Monta os desenhos do quadro, de baixo para cima. Membros de grupo não desenham sozinhos: o grupo
 * desenha por eles, fora da tela, e entra como UMA camada com a transformação e a opacidade do grupo.
 * Em grupo com máscara (modo 1 ou 2), a camada de CIMA é a máscara e as de baixo são o conteúdo.
 *
 * [visible] diz se a camada aparece agora; [snap] devolve o desenho dela (null = ainda sem fonte).
 */
fun buildSnaps(
    layers: List<ShapeLayer>,
    visible: (ShapeLayer) -> Boolean,
    snap: (ShapeLayer) -> LayerSnap?
): List<LayerSnap> {
    val out = ArrayList<LayerSnap>()
    for (l in layers) {
        if (l.groupId != null) continue
        if (l.kind != LayerKind.GROUP) {
            if (visible(l)) snap(l)?.let { out.add(it) }
            continue
        }
        if (!visible(l)) continue
        val members = layers.filter { it.groupId == l.id }
        if (members.isEmpty() || l.baseW <= 0f || l.baseH <= 0f) continue
        val maskLayer = if (l.maskMode > 0) members.last() else null
        val contentLayers = if (maskLayer != null) members.dropLast(1) else members
        val content = contentLayers.mapNotNull { m -> if (visible(m)) snap(m) else null }
        if (content.isEmpty()) continue
        val mask = maskLayer?.let { m -> if (visible(m)) snap(m) else null }
        // recorte sem a forma no ar não mostra nada; "apagar" sem a forma deixa tudo como está
        if (l.maskMode == 1 && mask == null) continue
        val mode = if (mask == null) 0 else l.maskMode
        val gs = GroupSnap(content, mask, mode, l.baseX, l.baseY, l.baseW, l.baseH)
        out.add(l.toSnap(null, null, gs))
    }
    return out
}
