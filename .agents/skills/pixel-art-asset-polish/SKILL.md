---
name: pixel-art-asset-polish
description: Pipeline profissional para gerar, quantizar, limpar alpha e animar emblemas, brasoes, icones e sprites 2D pixel art sem aspecto de IA generica. Usar sempre que gerar ou refatorar artes pixel art para jogos e interfaces.
---

# Pixel Art Asset Polish — Arte Coesa Sem Aspecto de IA

Arte gerada por modelo difusor cru frequentemente sofre de borramento, ruido de brilho, halo branco nas bordas, silhueta generica ou desalinhamento com a paleta do jogo. Esta skill define o fluxo obrigatorio antes e depois de gerar qualquer asset pixel art 2D.

---

## 1. Planejamento Antes de Gerar (Pensar Primeiro)

1. **Inspecionar o jogo real**: abrir ao menos 2-3 sprites e paineis existentes no projeto alvo para extrair resolucao nativa (`32x32`, `64x64`, `96x96`), paleta (ex.: azul-noite, ciano magiculas, ouro envelhecido), espessura de contorno (`1px` escuro) e direcao de luz.
2. **Definir o conceito tematico**: escolher elementos iconicos do universo do jogo (protagonista, selo, runas, cristais, materiais do cenario) e vetar explicitamente cliches genericos fora do tema (ex.: escudo de madeira com folha verde em jogo de caverna/slime).
3. **Montar prompt estruturado** (seguindo `nano-banana-artist`): sujeito central + estilo 16/32-bit pixel art + composicao simetrica + paleta controlada + fundo 100% solido uniforme `#FFFFFF` sem sombra projetada + proibicao de texto e brilho borrado.

---

## 2. Quantizacao e Limpeza Pixel-Perfect

Nunca importar a imagem crua em alta resolucao (`1024x1024` JPG/PNG) diretamente para uma UI de `96x96`:

1. **Detectar a grade nativa**: medir o passo de repeticao de pixels na imagem fonte (ex.: `1024 / 96 = 10.667 px` por pixel logico) e amostrar pela mediana da regiao central de cada celula (eliminando artefatos JPEG e suavizacao).
2. **Recorte RGBA sem halo**: aplicar flood-fill a partir das bordas no fundo branco e remover pixels semiescuros/acinzentados adjacentes a transparencia para preservar contorno `1px` nitido.
3. **Escultura manual em Python/PIL**: corrigir proporcoes e silhuetas que modelos genericos erram (ex.: transformar gota pontiaguda generica na cupula arredondada e olhos caracteristicos do Rimuru Slime), usando sombreamento em degraus discretos (cel-shading pixelado).

---

## 3. Micro-Animacao e Validacao Visual

1. **Gerar ciclo curto (4 quadros)**: produzir variacoes sutis de `1px` (respiracao/squash-stretch, brilho em cristais ou particulas internas) mantendo o quadro 1 (`nome.png`) como base estatica compativel com qualquer tela que nao anime.
2. **Empacotamento**: salvar em PNG RGBA na pasta canonica do projeto e atualizar o pacote `.ignis` (ou equivalente) com `ZIP_STORED`.
3. **Prova visual no jogo**: rodar o projeto, capturar o viewport em execucao e inspecionar a imagem renderizada ao lado dos paineis e botoes reais antes de concluir.
