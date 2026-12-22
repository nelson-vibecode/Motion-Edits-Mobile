# MoveMotion

Editor de vídeo e animação para Android, no estilo do Alight Motion. Feito em Kotlin com um núcleo em C++ (NDK) e desenho na GPU (OpenGL ES).

Versão atual: **2.1**

## O que ele faz

- **Timeline** com camadas (formas, imagens, vídeos, áudio, texto e grupos).
  - Arrastar as setas brancas nas pontas estica ou encurta o clipe.
  - Com a agulha **em cima** do clipe: dividir, manter à esquerda ou manter à direita.
  - Com a agulha **fora** do clipe: esticar o começo ou o fim até a agulha, ou mover o clipe até a agulha.
- **Keyframes** com curvas de animação.
- **Grupos** e máscaras (recortar ou apagar com uma forma).
- **Rig** (boneco humano R15 ou stickman): vira um objeto na timeline, com partes e juntas editáveis direto na tela.
- **Efeitos**, organizados por categoria:
  - Movimentar e transformar
  - Desfoque (gaussiano, radial, rotacional, direcional e de movimento)
  - Distorção (inclusive o **Dissolver**, que deforma com o dedo, e pode ser usado várias vezes na mesma camada)
  - Cor e luz (brilho e contraste, matiz e saturação, inverter, preto e branco, tom)
  - Desenho e borda (**Brilho de borda**, com ângulo de luz como o sol, modo brilho ou sombra)
  - Opacidade (piscar e pulsar)
  - Anime (Black Flash, Impacto, Fumaça, Aura, Cortes)
  - Curvas e outros

## Requisitos

- Android 7.0 (API 24) ou mais novo.
- Para compilar: JDK 17, Android SDK 36 e NDK 29.

## Como compilar

No celular (AndroidIDE) ou no computador, na pasta do projeto:

```
./gradlew assembleRelease
```

O APK sai em `app/build/outputs/apk/`.

## Compilar na nuvem (GitHub Actions)

O arquivo `.github/workflows/build.yml` ("Compilar APK") compila a cada push na branch `main` e publica o APK na aba **Releases** (tags `build-N`).

- Se o segredo `KEYSTORE_BASE64` não existir, o APK é assinado com a chave de debug.
- Um APK assinado na nuvem tem assinatura diferente do compilado no celular: desinstale o app antes de instalar o outro.
- Se a build falhar com `429 Too Many Requests`, é o Maven limitando downloads. Basta rodar de novo (**Re-run all jobs**).

## Estrutura

```
app/src/main/
  kotlin/com/edition/mynative/movemotion/
    screens/    telas (projeto, editores, configurações)
    panels/     painéis (efeitos, formas, propriedades)
    views/      timeline, composição, alças, catálogo de efeitos
    render/     desenho na GPU (GlDrawer e shaders)
    model/      camadas, projeto, salvamento
    efeitos/    um arquivo por efeito, em pastas por categoria
  cpp/          núcleo nativo (C++)
```

## Atualizações dentro do app

O app procura versões novas no repositório `nelson-vibecode/Motion-Edits-Mobile`. Para isso funcionar, o repositório precisa ser **público**.
