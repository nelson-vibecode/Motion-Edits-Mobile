package com.edition.mynative.movemotion

/** Desenho do ícone de um efeito (cada um é desenhado em código, no estilo neon da tela de efeitos). */
enum class EffectIconKind { RANDOM_OFFSET, SCALE_ASSIST, RASTER_TRANSFORM, OSCILLATE, MOTION_BLUR, WARP }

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
            ),
            EffectItem(
                id = "punch_zoom",
                title = "Zoom de impacto",
                english = "Punch Zoom",
                hint = "O objeto bate no tamanho, como um golpe",
                description = "O objeto cresce de repente e volta rápido, como o quadro de um soco de mangá. Ajuste a força, as batidas por segundo e a queda. Com a Mola ligada ele passa do ponto e volta.",
                tags = listOf("Zoom", "Impacto", "Golpe", "Mangá"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "camera_shake",
                title = "Tremida de câmera",
                english = "Camera Shake",
                hint = "Sacode como câmera na mão, em quadros",
                description = "Sacode o objeto em quadros (12 fps dá o visual de anime), com giro e zoom junto. Rajadas faz o tremor vir forte e se acalmar, como numa explosão.",
                tags = listOf("Tremer", "Câmera", "Impacto", "Mangá"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "frame_step",
                title = "Movimento em quadros",
                english = "Step Motion",
                hint = "Animação 'de dois em dois quadros'",
                description = "A posição, o giro, o tamanho e os keyframes do objeto só mudam N vezes por segundo, como animação feita à mão (12 fps ou 8 fps). Os outros efeitos continuam lisos.",
                tags = listOf("Quadros", "Anime", "12 fps", "Mangá"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            )
        ),
        EffectCategory.DISTORT to listOf(
            EffectItem(
                id = "tile_shift",
                title = "Mudar a peça",
                english = "Tile Shift",
                hint = "Desloca blocos, estilo glitch",
                description = "Divide a imagem em blocos e desloca cada um para um lado sorteado, como um defeito de vídeo.",
                tags = listOf("Glitch", "Blocos", "Automático"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "circular_ripple",
                title = "Ondulação circular",
                english = "Circular Ripple",
                hint = "Ondas saindo de um ponto",
                description = "Ondas circulares que se espalham a partir de um ponto, como uma gota caindo na água.",
                tags = listOf("Onda", "Água", "Automático"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "pinch_bulge",
                title = "Pinçar/saliências",
                english = "Pinch/Bulge",
                hint = "Estufa ou aperta como lente",
                description = "Estufa (positivo) ou aperta (negativo) a imagem em volta de um ponto.",
                tags = listOf("Lente", "Deformar"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "inner_pinch_bulge",
                title = "Pitada/Dilatação interna",
                english = "Inner Pinch/Bulge",
                hint = "Lupa redonda dentro do círculo",
                description = "Amplia ou encolhe só o que está dentro de um círculo, como uma lupa.",
                tags = listOf("Lente", "Deformar"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "pixelate",
                title = "Pixelate",
                english = "Pixelate",
                hint = "Vira blocos quadrados",
                description = "Transforma a imagem em blocos quadrados de cor única.",
                tags = listOf("Pixel", "Mosaico"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "swirl",
                title = "Redemoinho",
                english = "Swirl",
                hint = "Torce em espiral",
                description = "Gira a imagem em espiral em volta de um ponto: forte no centro, some na borda do raio.",
                tags = listOf("Espiral", "Giro"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "squeeze",
                title = "Apertar",
                english = "Squeeze",
                hint = "Curva as bordas para dentro",
                description = "Comprime a imagem no meio, curvando as bordas para dentro ou para fora.",
                tags = listOf("Lente", "Deformar"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "tiles",
                title = "Azulejos",
                english = "Tiles",
                hint = "Repete como ladrilhos",
                description = "Repete a imagem inteira em ladrilhos, com tamanho, ângulo e espelhamento.",
                tags = listOf("Repetir", "Padrão"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "kaleidoscope",
                title = "Caleidoscópio",
                english = "Kaleidoscope",
                hint = "Fatias espelhadas em círculo",
                description = "Repete uma fatia da imagem em volta de um ponto, com espelhos, formando um padrão.",
                tags = listOf("Espelho", "Padrão"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "polar_coordinates",
                title = "Coordenadas polares",
                english = "Polar Coordinates",
                hint = "Retângulo vira círculo",
                description = "Converte a imagem de retângulo para círculo, ou o contrário.",
                tags = listOf("Círculo", "Deformar"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "wave_warp",
                title = "Curvatura da onda",
                english = "Wave Warp",
                hint = "Ondula como uma bandeira",
                description = "Ondula a imagem com ondas de seno, triângulo ou dente de serra, em qualquer direção.",
                tags = listOf("Onda", "Automático"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "turbulent_displace",
                title = "Deslocamento turbulento",
                english = "Turbulent Displace",
                hint = "Empurra com ruído, como fumaça",
                description = "Empurra os pixels com um ruído que muda sozinho, como fumaça ou água em movimento.",
                tags = listOf("Ruído", "Automático"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "mirror",
                title = "Espelhar",
                english = "Mirror",
                hint = "Reflete um lado no outro",
                description = "Reflete um lado da imagem sobre o outro, a partir de uma linha com centro e ângulo.",
                tags = listOf("Espelho"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "tile_rotate",
                title = "Girar a peça",
                english = "Tile Rotate",
                hint = "Gira o conteúdo de cada bloco",
                description = "Divide a imagem em blocos e gira o conteúdo de cada um, com ângulos sorteados se quiser.",
                tags = listOf("Blocos", "Giro"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "fractal_warp",
                title = "Curvatura do Fractal",
                english = "Fractal Warp",
                hint = "Dobras cada vez menores",
                description = "Dobra a imagem várias vezes em ondas cada vez menores, formando um desenho orgânico.",
                tags = listOf("Ruído", "Automático"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "line_boil",
                title = "Traço tremido",
                english = "Line Boil",
                hint = "O desenho 'ferve' como feito à mão",
                description = "A imagem ondula de leve e muda a cada quadro, como as linhas de um desenho animado à mão que nunca ficam paradas. Use pouca intensidade e 8 a 12 fps.",
                tags = listOf("Traço", "Tremer", "À mão", "Mangá"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "shockwave",
                title = "Onda de choque",
                english = "Shockwave",
                hint = "Anel de impacto que se espalha",
                description = "Um anel nasce no centro e se espalha, empurrando a imagem e acendendo uma luz fina no anel. Vem em ondas repetidas. Ponha antes dos outros efeitos de cor da lista.",
                tags = listOf("Impacto", "Anel", "Explosão", "Mangá"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "perspective_3d",
                title = "Perspectiva 3D",
                english = "3D Perspective",
                hint = "Inclina a imagem como uma folha no espaço",
                description = "Inclina a imagem como uma folha de papel no espaço, com perspectiva: o lado perto fica maior e o lado longe menor. É só mexer em 'Inclinar' (frente/trás e lados). Anime os ângulos para a imagem virar. Use Zoom se a imagem sair da caixa.",
                tags = listOf("3D", "Perspectiva", "Inclinar", "Giro"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            )
        ),
        EffectCategory.OTHER to listOf(
            EffectItem(
                id = "black_flash",
                title = "Black Flash (Kokusen)",
                english = "Black Flash",
                hint = "Raios pretos com brilho vermelho",
                description = "Raios pretos irregulares com brilho vermelho e um clarão no centro, como o Kokusen de Jujutsu Kaisen. Use keyframes na Intensidade para bater só por alguns quadros.",
                tags = listOf("Anime", "Jujutsu", "Impacto"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "impact_hit",
                title = "Impacto (Hit)",
                english = "Impact",
                hint = "Linhas de velocidade e cores invertidas",
                description = "Linhas de velocidade saindo de um ponto, cores invertidas em preto e branco e clarão, como o quadro de um soco de anime.",
                tags = listOf("Anime", "Jujutsu", "Impacto"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "smoke",
                title = "Fumaça",
                english = "Smoke",
                hint = "Fumaça que sobe e se desmancha",
                description = "Nuvens de fumaça por cima da camada, com cobertura, brilho, vento e peso embaixo ajustáveis.",
                tags = listOf("Anime", "Jujutsu", "Atmosfera"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "cursed_aura",
                title = "Aura amaldiçoada",
                english = "Cursed Aura",
                hint = "Energia que sobe pelo contorno",
                description = "Brilho colorido que sai do contorno do objeto e sobe como chama. Precisa de objeto com transparência e fica dentro da caixa da camada.",
                tags = listOf("Anime", "Jujutsu", "Brilho"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "slash",
                title = "Cortes (Desmantelar)",
                english = "Slash",
                hint = "Riscos finos que piscam",
                description = "Riscos retos, brancos com brilho colorido, que cruzam a camada e piscam a 12 quadros por segundo, como os cortes do Sukuna.",
                tags = listOf("Anime", "Jujutsu", "Corte"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "liquify",
                title = "Dissolver",
                english = "Liquify",
                hint = "Deforme com o dedo, em qualquer parte",
                description = "Passe o dedo na imagem para empurrar, encolher, inchar ou girar qualquer parte, como a Caneta de Dissolver " +
                    "do ibisPaint. A deformação fica guardada e a Quantidade (com keyframes) leva a imagem do normal ao deformado.",
                tags = listOf("Deformar", "Terror", "Manual"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "stretch_point",
                title = "Esticar ponto",
                english = "Stretch Point",
                hint = "Puxa a imagem como massinha",
                description = "Escolha um ponto e um raio e puxe a imagem naquela direção: perto do ponto ela estica o máximo " +
                    "e a força some até a borda. Adicione o efeito várias vezes para vários pontos e anime tudo com keyframes. " +
                    "Dá para desenhar a área em que o puxão age.",
                tags = listOf("Deformar", "Terror", "Manual"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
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
            ),
            EffectItem(
                id = "blur_gaussian",
                title = "Desfoque gaussiano",
                english = "Gaussian Blur",
                hint = "Borra em todas as direções",
                description = "Desfoque suave e uniforme. Anime o Desfoque com keyframes para focar e desfocar.",
                tags = listOf("Desfoque", "Suavizar"),
                presets = emptyList(),
                icon = EffectIconKind.MOTION_BLUR
            ),
            EffectItem(
                id = "blur_radial",
                title = "Desfoque radial (zoom)",
                english = "Radial Blur",
                hint = "Borra do centro para fora",
                description = "Efeito de zoom rápido: a imagem se estica a partir de um ponto. Bom para impacto e velocidade.",
                tags = listOf("Desfoque", "Zoom", "Velocidade"),
                presets = emptyList(),
                icon = EffectIconKind.MOTION_BLUR
            ),
            EffectItem(
                id = "blur_rotational",
                title = "Desfoque rotacional",
                english = "Rotational Blur",
                hint = "Borra girando em volta do centro",
                description = "A imagem borra como se estivesse girando em volta de um ponto.",
                tags = listOf("Desfoque", "Giro"),
                presets = emptyList(),
                icon = EffectIconKind.MOTION_BLUR
            ),
            EffectItem(
                id = "blur_directional",
                title = "Desfoque direcional",
                english = "Directional Blur",
                hint = "Borra em linha reta",
                description = "Borra em uma direção só, no ângulo escolhido. Parece um arrasto de câmera.",
                tags = listOf("Desfoque", "Direção", "Velocidade"),
                presets = emptyList(),
                icon = EffectIconKind.MOTION_BLUR
            )
        ),
        EffectCategory.DRAW_BORDER to listOf(
            EffectItem(
                id = "rim_light",
                title = "Brilho de borda",
                english = "Rim Light",
                hint = "Luz do sol acendendo a borda",
                description = "Uma luz, como o sol, acende só a borda do objeto virada para ela. Mude o Ângulo para trocar de onde vem a luz (ou anime para o sol passar). No modo Sombra a borda escurece.",
                tags = listOf("Borda", "Luz", "Sol", "Sombra"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "border_neon",
                title = "Contorno neon",
                english = "Neon Outline",
                hint = "Borda brilhando e pulsando",
                description = "A borda do objeto acende como um letreiro de neon e pulsa no ritmo que você escolher. Mude a cor, a espessura e a força do pulso, ou anime a Intensidade para piscar no beat.",
                tags = listOf("Borda", "Neon", "Brilho", "Pulsar"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "border_runner",
                title = "Luz percorrendo a borda",
                english = "Border Runner",
                hint = "Um brilho dá voltas no contorno",
                description = "Um trecho de luz, com rastro, corre em volta da borda do objeto. Velocidade negativa gira ao contrário. Bom para revelar personagens ou dar destaque.",
                tags = listOf("Borda", "Luz", "Correr", "Rastro"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "border_electric",
                title = "Borda elétrica",
                english = "Electric Edge",
                hint = "Raios correndo pela borda",
                description = "Raios finos percorrem a borda e mudam de forma a cada quadro, como uma descarga elétrica. Ajuste a escala, a dureza e quantos quadros por segundo eles trocam.",
                tags = listOf("Borda", "Raio", "Elétrico", "Energia"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "border_holo",
                title = "Borda arco-íris",
                english = "Holo Edge",
                hint = "Cores do arco-íris em volta do contorno",
                description = "As cores do arco-íris correm em volta da borda, como um holograma. Escolha a velocidade, o sentido e quantos arcos cabem numa volta.",
                tags = listOf("Borda", "Arco-íris", "Holograma", "Cor"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "ink_line",
                title = "Contorno de tinta",
                english = "Ink Line",
                hint = "Linha de caneta, grossa e fina",
                description = "Uma linha de caneta segue a silhueta e os detalhes do desenho, mais grossa de um lado (o da sombra) e fina do outro. Pode tremer a cada quadro, como um traço feito à mão.",
                tags = listOf("Contorno", "Tinta", "Traço", "Mangá"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            )
        ),
        EffectCategory.COLOR_LIGHT to listOf(
            EffectItem(
                id = "glow_total",
                title = "Brilho total",
                english = "Full Glow",
                hint = "Luz na imagem toda e bordas desfocadas",
                description = "A luz cobre a imagem, as partes claras estouram e as bordas brilham com desfoque. Dá para desenhar onde o brilho aparece e escolher as cores.",
                tags = listOf("Cor", "Luz", "Brilho", "Anime"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "color_bright_contrast",
                title = "Brilho e contraste",
                english = "Brightness & Contrast",
                hint = "Clarear, escurecer, mais contraste",
                description = "Ajusta o brilho e o contraste da camada.",
                tags = listOf("Cor", "Luz"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "color_hue_saturation",
                title = "Matiz e saturação",
                english = "Hue & Saturation",
                hint = "Trocar as cores, mais ou menos vivas",
                description = "Gira as cores (matiz) e deixa mais ou menos vivas (saturação).",
                tags = listOf("Cor"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "color_invert",
                title = "Inverter cores",
                english = "Invert",
                hint = "Cores em negativo",
                description = "Troca cada cor pela oposta, como um negativo de filme.",
                tags = listOf("Cor", "Negativo"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "color_black_white",
                title = "Preto e branco",
                english = "Black & White",
                hint = "Tira a cor",
                description = "Deixa a camada em tons de cinza, com contraste opcional.",
                tags = listOf("Cor", "Cinza"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "color_tint",
                title = "Tom (tint)",
                english = "Tint",
                hint = "Pinta tudo de uma cor",
                description = "Pinta a camada com uma cor só, mantendo luz e sombra. Bom para cenas azuladas, vermelhas ou sépia.",
                tags = listOf("Cor", "Clima"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "chromatic_aberration",
                title = "Aberração cromática",
                english = "Chromatic Aberration",
                hint = "Vermelho e azul se separam",
                description = "O vermelho e o azul se separam do verde, como numa lente ou no golpe de um anime. Em linha (ângulo) ou radial. A Batida faz a separação vir forte e acalmar.",
                tags = listOf("Cor", "Lente", "Impacto", "Mangá"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "manga_bw",
                title = "Preto e branco de mangá",
                english = "Manga B&W",
                hint = "Só tinta e papel, sem cinza",
                description = "Deixa a imagem só em tinta e papel, sem cinza (ou com 3 a 5 níveis para sombras chapadas). O Limiar escolhe o que vira preto. Papel transparente deixa só a tinta.",
                tags = listOf("Preto e branco", "Limiar", "Mangá", "Tinta"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "shade_gradient",
                title = "Sombra em degradê",
                english = "Gradient Shade",
                hint = "Sombra suave dentro do objeto",
                description = "Escurece um lado do objeto com um degradê que some suave para o outro. Gire o Ângulo para trocar o lado, mexa na Posição para empurrar o degradê e no Tamanho para deixá-lo mais suave. A Luz no lado oposto clareia o outro lado. Fica só dentro do desenho.",
                tags = listOf("Sombra", "Degradê", "Luz", "Volume", "Cor"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            )
        ),
        EffectCategory.PROCEDURAL to listOf(
            EffectItem(
                id = "halftone",
                title = "Retícula (screentone)",
                english = "Halftone",
                hint = "Sombras viram pontinhos de mangá",
                description = "As sombras viram pontinhos, como a tinta impressa do mangá: quanto mais escuro, maior o ponto. Escolha o tamanho, o ângulo e a tinta, ou mantenha a cor da imagem nos pontos.",
                tags = listOf("Retícula", "Pontos", "Mangá", "Tinta"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "hatching",
                title = "Hachura",
                english = "Hatching",
                hint = "Sombras feitas de riscos de caneta",
                description = "As sombras viram riscos de caneta, cruzando por camadas: quanto mais escuro, mais camadas. Pode ficar por cima da imagem ou no papel branco, e tremer a cada quadro.",
                tags = listOf("Riscos", "Caneta", "Sombra", "Mangá"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "speed_lines",
                title = "Linhas de velocidade",
                english = "Speed Lines",
                hint = "Riscos retos correndo atrás do objeto",
                description = "Riscos retos, finos numa ponta e grossos na outra, passam correndo como nos quadros de corrida e de golpe do mangá. Trocam de lugar a cada quadro. Ficam atrás do objeto ou por cima.",
                tags = listOf("Velocidade", "Linhas", "Corrida", "Mangá"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "focus_lines",
                title = "Linhas de foco",
                english = "Focus Lines",
                hint = "Raios em volta do personagem",
                description = "Raios saem em volta de um ponto, deixando o centro livre, para mostrar surpresa, foco e golpes. Ficam mais grossos para fora e trocam a cada quadro.",
                tags = listOf("Foco", "Raios", "Surpresa", "Mangá"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "kira_sparkle",
                title = "Brilho Kira",
                english = "Kira Sparkle",
                hint = "Estrelinhas que piscam",
                description = "Estrelinhas de 4 pontas acendem e apagam em lugares que mudam a cada piscada, como os brilhos de cabelo, olhos e cenas bonitas do mangá. Podem ficar só sobre o desenho.",
                tags = listOf("Brilho", "Estrela", "Kira", "Mangá"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "emotion_marks",
                title = "Marcas de emoção",
                english = "Emotion Marks",
                hint = "Gotas de suor e veia de raiva",
                description = "Gotas de suor frio que caem e somem, ou a veia de raiva que pulsa. Escolha a posição, o tamanho, a quantidade e a cor.",
                tags = listOf("Suor", "Raiva", "Emoção", "Mangá"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "action_background",
                title = "Fundo de ação",
                english = "Action Background",
                hint = "Explosão, espiral, listras ou pontos",
                description = "Preenche o fundo atrás do objeto com um desenho de mangá: explosão de cunhas, espiral, listras ou pontos que crescem. Gira sozinho e pode trocar em quadros. Só aparece onde o objeto é transparente.",
                tags = listOf("Fundo", "Explosão", "Espiral", "Mangá"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "dust_fragments",
                title = "Poeira e fragmentos",
                english = "Dust and Debris",
                hint = "Partículas voando e sumindo",
                description = "Partículas voam numa direção (poeira suave ou cacos) e somem, para golpes, passos e explosões. Ficam por cima do objeto.",
                tags = listOf("Poeira", "Cacos", "Partículas", "Mangá"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            )
        ),
        EffectCategory.THREE_D to listOf(
            EffectItem(
                id = "parallax_25d",
                title = "Paralaxe 2.5D",
                english = "Parallax 2.5D",
                hint = "A imagem ganha profundidade",
                description = "A imagem ganha profundidade quando a câmera se mexe. A profundidade vem da luz da imagem: partes claras ficam perto e escuras longe (ou o contrário). Anime a Câmera X/Y ou use o Balanço automático.",
                tags = listOf("2.5D", "Profundidade", "Câmera", "Mangá"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            ),
            EffectItem(
                id = "depth_layer",
                title = "Camada em profundidade",
                english = "Depth Layer",
                hint = "Dá uma distância (Z) a cada camada",
                description = "Dá a esta camada uma distância (Z). Copie o efeito para as outras camadas, anime a mesma câmera em todas e só mude o Z: as de perto andam mais e as de longe andam menos.",
                tags = listOf("2.5D", "Camadas", "Z", "Mangá"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            )
        ),
        EffectCategory.MATTE to listOf(
            EffectItem(
                id = "chroma_key",
                title = "Chroma key (tela verde)",
                english = "Chroma Key",
                hint = "Apaga o fundo verde",
                description = "Deixa transparente a cor escolhida (verde por padrão) para aparecer o que está na camada de baixo.",
                tags = listOf("Chroma", "Tela verde", "Recorte", "Máscara"),
                presets = emptyList(),
                icon = EffectIconKind.WARP
            )
        ),
        EffectCategory.OPACITY to listOf(
            EffectItem(
                id = "opacity_blink",
                title = "Piscar",
                english = "Blink",
                hint = "Liga e desliga",
                description = "A camada aparece e some várias vezes por segundo. Bom para letreiros e terror.",
                tags = listOf("Opacidade", "Piscar"),
                presets = emptyList(),
                icon = EffectIconKind.OSCILLATE
            ),
            EffectItem(
                id = "opacity_pulse",
                title = "Pulsar opacidade",
                english = "Pulse",
                hint = "Sobe e desce suave",
                description = "A opacidade sobe e desce suavemente, como uma respiração.",
                tags = listOf("Opacidade", "Pulsar"),
                presets = emptyList(),
                icon = EffectIconKind.OSCILLATE
            )
        )
    )

    fun items(cat: EffectCategory): List<EffectItem> = byCategory[cat].orEmpty()
}
