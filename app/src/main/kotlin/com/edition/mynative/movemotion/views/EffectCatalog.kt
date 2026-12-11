package com.edition.mynative.movemotion

/** Desenho do ícone de um efeito (cada um é desenhado em código, no estilo neon da tela de efeitos). */
enum class EffectIconKind { RANDOM_OFFSET, SCALE_ASSIST, RASTER_TRANSFORM, OSCILLATE, MOTION_BLUR }

/** Uma predefinição pronta de um efeito (aparece na lista do pop-up, com estrela de favorito). */
class EffectPreset(val id: String, val tag: String, val name: String)

/** Um efeito que aparece dentro de uma categoria da tela de Efeitos. */
class EffectItem(
    val id: String,
    val title: String,
    /** Nome em inglês, mostrado em letras menores sob o título. */
    val english: String,
    val hint: String,
    /** Explicação mostrada no pop-up. */
    val description: String,
    val tags: List<String>,
    val presets: List<EffectPreset>,
    val icon: EffectIconKind
)

/** Quais efeitos existem em cada categoria. Categoria sem efeitos mostra "chegam em breve". */
object EffectCatalog {

    private val byCategory: Map<EffectCategory, List<EffectItem>> = mapOf(
        EffectCategory.MOVE_TRANSFORM to listOf(
            EffectItem(
                id = "random_offset",
                title = "Deslocamento aleatório",
                english = "Random Displacement",
                hint = "Sorteia posições e faz a camada saltar",
                description = "Faz a camada passear sozinha: ela desliza, sem pulos, por posições sorteadas " +
                    "durante todo o clipe.",
                tags = listOf("Agitação", "Posição", "Câmera", "Hierarquia de camadas"),
                presets = listOf(
                    EffectPreset("float", "PREDEFINIÇÃO · SUAVE", "Flutuar"),
                    EffectPreset("handheld", "PREDEFINIÇÃO · CÂMERA", "Mão trêmula"),
                    EffectPreset("chaos", "PREDEFINIÇÃO · INTENSO", "Caos total")
                ),
                icon = EffectIconKind.RANDOM_OFFSET
            ),
            EffectItem(
                id = "scale_assist",
                title = "Assistência de Escala",
                english = "Scale Assist",
                hint = "Escala extra por cima do Mover e Transformar",
                description = "Aplica escala de camada adicional no topo da escala definida em Mover e Transformar.",
                tags = listOf("Ajuste de Propriedade", "Hierarquia de Camadas", "Transformar"),
                presets = emptyList(),
                icon = EffectIconKind.SCALE_ASSIST
            ),
            EffectItem(
                id = "raster_transform",
                title = "Transformação Raster",
                english = "Raster Transform",
                hint = "Move, gira e escala depois dos outros efeitos",
                description = "Dimensiona, gira ou desloca a camada, da mesma forma que Move e Transforma, mas após a " +
                    "rasterização e a aplicação de quaisquer efeitos anteriores, permite que a saída dos efeitos seja transformada.",
                tags = listOf("Raster", "Transformar"),
                presets = emptyList(),
                icon = EffectIconKind.RASTER_TRANSFORM
            ),
            EffectItem(
                id = "oscillate",
                title = "Oscilar",
                english = "Oscillate",
                hint = "Vai e volta sem parar",
                description = "Move a camada para frente e para trás repetidamente.",
                tags = listOf("Agitação", "Ajuste de Propriedade", "Automático"),
                presets = emptyList(),
                icon = EffectIconKind.OSCILLATE
            )
        ),
        EffectCategory.BLUR to listOf(
            EffectItem(
                id = "motion_blur",
                title = "Desfoque de movimento",
                english = "Motion Blur",
                hint = "Borra o rastro de quem se move",
                description = "Suaviza o movimento da camada, borrando o rastro por onde ela passou. " +
                    "Só custa processamento enquanto a camada está se movendo.",
                tags = listOf("Desfoque", "Movimento", "Automático"),
                presets = emptyList(),
                icon = EffectIconKind.MOTION_BLUR
            )
        )
    )

    fun items(cat: EffectCategory): List<EffectItem> = byCategory[cat].orEmpty()
}
