# MoveMotion Lite

<img width="720" height="720" alt="Novo projeto 5  43FD1F0" src="https://github.com/user-attachments/assets/0a0e0bc9-4a28-4738-a736-119245e6c58e" />



Editor de vídeo e motion graphics para Android, feito para rodar direto no celular. Você monta cenas em camadas, anima com keyframes e curvas e exporta em MP4. Tudo funciona no aparelho, sem servidor e sem conta.

> **Info** O projeto está em desenvolvimento ativo. Pode haver bugs e recursos incompletos. Relatos e sugestões são bem-vindos em *Issues*.

---

## O que dá para fazer

### Camadas
- **Formas:** círculo, quadrado, arredondado, triângulo, estrela, hexágono, polígono, flor, anel, mais, seta, seta em bloco, seta em canto, trapézio, balão, pizza e linhas (fina e grossa). Cada forma tem parâmetros próprios editáveis.
- **Imagem, vídeo, texto e áudio** como camadas na linha do tempo.
- **Grupos:** várias camadas viram uma só, com caixa própria, máscara e animação em conjunto. Dá para copiar, duplicar e colar grupos com tudo que está dentro.

### Animação
- **Keyframes por "sala":** mover, escala, rotação, inclinação, opacidade, parâmetros da forma e cor, cada um com sua linha.
- **Curvas de aceleração** editáveis entre os keyframes.
- **Copiar e colar movimentos** entre camadas, de forma relativa (sem distorcer).
- **Pivô livre com dois pontos** (início e fim), com janela flutuante e redimensionável para arrastar com precisão.
- **Dobra (bend)** da camada em qualquer direção.

### Aparência
- **Cor e preenchimento:** cor sólida, degradê (linear e radial) e imagem. Em imagem e vídeo, o preenchimento troca os pixels da própria mídia, por dentro.
- **Borda:** contorna a forma, o recorte da imagem ou as letras, com espessura e cor ajustáveis.
- **Ajustes de imagem:** brilho, contraste, saturação, sépia, inverter, desfoque, pixelizar e vinheta.
- **Opacidade, rotação, inclinação, tamanho e posição** por camada.

### Áudio
- Mixagem de várias faixas, com **controle de volume de 0 a 200%** por camada.
- **Detector de batidas (Beat Maker)** para marcar o ritmo da música na linha do tempo.

### Projeto e exportação
- Vários projetos salvos no aparelho, com proporções de quadro à escolha.
- **Desfazer e refazer.**
- **Preview em tempo real** com resolução ajustável para aliviar celulares fracos.
- **Exportação em MP4** com o mesmo visual do preview, incluindo o áudio mixado.

---

## Como funciona por dentro

| Parte | Tecnologia |
|---|---|
| Interface e lógica | Kotlin, ViewBinding |
| Preview e exportação | OpenGL ES (um único desenhista usado nos dois, para o resultado sair igual) |
| Vídeo e áudio | MediaCodec, decodificação e mixagem próprias |
| Motor de efeitos | C++ (NDK), em desenvolvimento |

Organização do código (`app/src/main/kotlin/.../movemotion`):

```
screens/   telas (projetos, editor, efeitos)
panels/    painéis de ferramentas (cor, borda, transformar, curvas...)
views/     componentes visuais (linha do tempo, gizmos, pad do pivô...)
model/     camadas, keyframes, formas, projeto e gravação
render/    desenho GL, fontes de mídia e exportador MP4
audio/     decodificação, mixagem e detector de batidas
engine/    motor de efeitos e filas de trabalho em segundo plano
```

---

## Como compilar

**Requisitos**
- Android Studio ou AndroidIDE
- JDK 17
- Android SDK 36 e NDK `29.0.14033849`
- Android 5.0 ou superior para rodar (minSdk 21)

**Passos**
1. Clone o repositório.
2. Abra a pasta no Android Studio ou no AndroidIDE.
3. Aguarde o Gradle sincronizar e baixar as dependências.
4. Rode em um aparelho ou emulador, ou use *Build > Build APK*.

---

## Estado atual

- [x] Camadas, keyframes, curvas, grupos, pivô e dobra
- [x] Cor, preenchimento e borda para formas, mídia e texto
- [x] Volume e mixagem de áudio
- [x] Exportação em MP4
- [ ] Efeitos (a tela existe, o conteúdo ainda será construído)
- [ ] Mais ferramentas de edição de vídeo

---

## Contribuindo

Ideias, relatos de bugs e pull requests são bem-vindos. Ao relatar um problema, informe o modelo do aparelho, a versão do Android e os passos para reproduzir.

## Licença

Distribuído sob a licença MIT. Veja o arquivo `LICENSE`.
