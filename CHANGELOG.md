# Changelog

Todas as mudanças importantes do **MoveMotion** ficam neste arquivo.

## [1.0] - Em desenvolvimento (dezembro de 2026)

> A versão continua 1.0 até os efeitos básicos ficarem prontos. Depois disso vem a 1.1.

### Adicionado

#### Efeitos
- Tela de efeitos com categorias e uma folha de cada efeito ("Configurações padrão").
- Painel de efeitos dentro do próprio editor, com propriedades em sliders, keyframes, curvas, olho para ligar e desligar, lixeira e menu ⋮.
- Os efeitos valem para qualquer objeto ou mídia (formas, imagens, vídeos e grupos), menos áudio.
- Pastas separadas por categoria: `efeitos/movimentar`, `efeitos/desfoque`, `efeitos/curvas`, `efeitos/distorcer`.
- **Movimentar:** Deslocamento aleatório.
- **Distorção** (15 efeitos, feitos no shader da GPU, sem perder desempenho):
  - Curvatura da onda
  - Ondulação circular
  - Redemoinho
  - Beliscar / Inchar
  - Beliscar / Inchar (interno)
  - Espremer
  - Pixelizar
  - Deslocamento turbulento
  - Espelho
  - Caleidoscópio
  - Coordenadas polares
  - Rotação de blocos
  - Deslocamento de blocos
  - Blocos
  - Distorção fractal
- Até 3 distorções ao mesmo tempo por camada, funcionando também em grupos.
- **Área do efeito:** ao adicionar uma onda ou distorção, o app pergunta se você quer desenhar onde ela acontece (por exemplo, só nas pontas do cabelo).
  - Editor próprio com objeto à mostra, zoom e mover com dois dedos, desfazer e refazer.
  - Ferramentas: Laço, Caneta Bézier, Pincel, Varinha, Balde e Borracha.
  - Ímã: os pontos grudam no contorno do desenho.
  - Varinha: pega a região de cor parecida, com tolerância ajustável.
  - Suavidade da borda da área.
  - Menu ⋮ do efeito: desenhar, editar ou remover a área.
  - A área é salva no projeto.
- **"Maquiagem" da onda:** nas áreas desenhadas, os buracos que a onda abre são preenchidos com o tom médio da vizinhança (pele, cabelo etc.).

#### Motor e desempenho
- Motor de efeitos nativo em C++ (`libmmfx`), multitarefa, que não trava o editor.
- Configurações (engrenagem na tela inicial):
  - Número de threads da CPU para os efeitos (Automático ou 1 a 8).
  - "Reduzir pixels sozinho se engasgar" (desligado por padrão).
- Otimizações do preview ao dar play:
  - Thread de desenho com prioridade de tela.
  - Timecode só atualiza quando o quadro muda.
  - Menos redesenhos repetidos.
  - Montagem dos grupos mais rápida.
- Menu de resolução do preview (FULL até 144p). Vale só para o preview, nunca para a exportação.

#### Editor
- **Curvar (Pivot Tail):** na aba de rotação, com o ponto da cauda que você arrasta; o ângulo Z vira o ângulo da curva.
- **Painel de curvas:** copiar e colar curva pelo menu ⋮ e relógio rotativo para acertar o tempo do trecho com precisão.
- **Beat Maker** e marcas na timeline.
- Motor de áudio próprio (decodificador, resample e clipes PCM).
- Ferramentas e efeitos valem também para grupos.
- Página das categorias de efeitos com rolagem.

#### Visual
- Novo ícone do app, incluindo ícone adaptativo e redondo.
- Tema roxo neon em todas as telas novas.

### Corrigido
- Zoom estranho ao pausar abaixo de 480p: o problema vinha de um bug nos grupos.
- Distorções não apareciam em grupos.
- Erro de build por recurso `settings` duplicado.
- Preview agora usa o tamanho real da superfície de desenho, sem "pulo" ao trocar a resolução.

### Conhecido / a fazer
- A distorção fica dentro da caixa da camada.
- Máximo de 3 distorções por camada; as extras são ignoradas.
- Ainda não existem: Ondulação (Curl), Mapa de deslocamento (e polar), efeitos de blocos hexagonais, Esticar segmento e Reorientar esfera 360°.
- Transformação Raster: "Máscara para camada" e "Amostragem" ainda não fazem nada.
- Mais desfoques (gaussiano, radial etc.) ainda por fazer.
- Possíveis linhas finas e borradas nas bordas de blocos em imagens grandes.

---

Formato baseado em [Keep a Changelog](https://keepachangelog.com/pt-BR/1.1.0/).
