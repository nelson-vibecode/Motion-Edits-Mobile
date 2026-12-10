package com.edition.mynative.movemotion

/** Desenho do ícone de um efeito (cada um é desenhado em código, no estilo neon da tela de efeitos). */
enum class EffectIconKind { RANDOM_OFFSET }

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
            )
        )
    )

    fun items(cat: EffectCategory): List<EffectItem> = byCategory[cat].orEmpty()
}
