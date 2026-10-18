# Relatorio Tecnico: Diagnostico de Combate, Interface e Fluxo Narrativo do TensuraGame

Autor: ThyagoToledo
Data: 2026-08-15
Projeto: TensuraGame (IgnisEngine)

---

## 1. Sumario Executivo

Este documento registra formalmente o levantamento de problemas de experiencia de usuario (UX), game feel, disposicao espacial de interface e integridade de transicao de cenas no TensuraGame. O objetivo e catalogar a causa-raiz de cada ponto levantado e estabelecer o plano de acao tecnico para a proxima iteracao de implementacao.

---

## 2. Problemas Diagnosticados

### 2.1. Congelamento da Tela Apos o Combate contra o Lobo Terrivel

#### Sintoma
Ao concluir o combate tatico contra o Lider dos Lobos Terriveis (seja por negociacao/rendicao ou por subjugacao com Predador), a tela aparenta congelar e a continuacao da narrativa (cutscenes de resolucao da alianca e nomeacao de Ranga) nao avanca fluidamente.

#### Causa-Raiz Tecnica
1. **Gate Manual Estrito no Estado RESULT (`BattleDirector.java`):**
   - O `BattleDirector` atinge o estado `Mode.RESULT` e aguarda exclusivamente a tecla `[E]` ou `[ENTER]` (`isKeyJustPressed("E") || isKeyJustPressed("ENTER")`) ou o clique no botao de finalizacao.
   - O texto de instrucao de encerramento no HUD fica pouco destacado visualmente ou sobreposto por outros elementos, fazendo com que o jogador nao perceba que ha um gate manual exigindo confirmacao.
2. **Desacoplamento do Foco de Input (Focus Trap):**
   - Durante a batalha, o canvas `BattleHudCanvas` consome eventos de mouse e teclado. Ao finalizar a batalha, se a liberacao de foco para o `GameFlowController` e `InputAxis` sofrer atraso de um ciclo de tick, o motor mantem o estado de cena pausado sem animacao de transicao visivel.
3. **Ausencia de Transicao Automatica Suave (Auto-Advance Timer):**
   - Nao ha um temporizador de auto-avanco com barra de progresso ou transicao de fade-out apos a apresentacao da vitoria/rendicao, dependendo 100% de input manual em uma tela estatica.

---

### 2.2. Interface de Combate Amontoada (Padding, Margens e Tipografia)

#### Sintoma
Os componentes do HUD de combate (`BattleHudCanvas`) apresentam aparencia densa, colada e sem respiracao visual. Botoes de acao (Atacar, Habilidade, Proteger, Analisar/Grande Sabio), medidores de vida/magiaulas, grade de janelas de reacao (`ReactionWindow`) e mensagens de intencao do chefe estao muito proximos uns dos outros.

#### Causa-Raiz Tecnica
1. **Dimensoes Estritas e Falta de Margens Internas (Safe Area):**
   - Os retangulos autorados no manifesto `battle-dire-wolf-leader-visuals.json` utilizam dimensoes fixas compactas (botoes de comando com 130x34 px alinhados em grade horizontal de 4 colunas em 600 px), sem considerar espacamento lateral de 16 px entre botoes e padding de 12 px em relacao as bordas do painel.
2. **Compressao do Algoritmo `fitToBox`:**
   - O algoritmo de ajuste dinamico de texto reduz drasticamente o tamanho da fonte para acomodar rotulos compostos sem aplicar quebra de linha com altura balanceada (*line-height*), gerando blocos de texto achatados e dificeis de ler.
3. **Sobreposicao da Grade de Reacao:**
   - A barra temporal de defesa (`BattleReactionPanel`) divide o mesmo quadrante vertical que a caixa de mensagem de intencao do lobo, gerando conflito visual durante janelas criticas de contra-ataque.

---

### 2.3. Dinamica do Combate (Game Feel) e Filtro de Interface Escurecido

#### Sintoma
O combate transmite sensacao rigida, sem peso nos impactos e sem clareza no timing de reacoes. Alem disso, o overlay/filtro de fundo escurece excessivamente o cenario da Floresta de Jura, apagando a atmosfera do ambiente.

#### Causa-Raiz Tecnica
1. **Filtro de Fundo Monocromatico Opaco:**
   - O painel base `BattleOverlay` utiliza cor solida escura (`rgba(0, 0, 0, 0.75)`), eliminando o contraste da vegetacao da floresta e dos raios de luar.
2. **Ausencia de Feedback Visual e Tátil de Impacto:**
   - Falta de micro-tremores de camera (*camera shake* direcional de 4 a 6 pixels) ao acertar laminas de agua ou receber investidas do lider lupino.
   - Ausencia de numeros flutuantes de dano e cura (*floating combat text*) com trajetoria parabolica e destaque de cor por tipo de dano (dano fisico em vermelho/laranja, magico em ciano, mitigado em cinza).
   - Ausencia de efeito de pausa momentanea (*hit-stop* de 2 a 3 frames) em acertos criticos para dar sensacao de colisao real.
3. **Indicador de Janela de Reacao:**
   - O medidor da `ReactionWindow` nao possui pulso sonoro ritmico ou brilho crescente conforme a zona ideal (*Perfect Timing*) se aproxima.

---

### 2.4. Integracao de Funcionalidades Gerais do Jogo

#### Sintoma
Necessidade de assegurar que todo o ciclo de jogo (Abertura -> Caverna do Selo -> Pacto com Veldora -> Saida para Jura -> Encontro Goblin -> Duelo dos Lobos -> Nomeacao de Ranga -> Aldeia de Tempest e Conselho) funcione de forma continua, sem necessidade de intervencao manual ou comandos de depuracao.

#### Pontos de Ajuste Arquitetural
1. **Encadeamento Fluido de Cenas:**
   - Garantir que a troca de `JuraForestScene` para `GoblinVillageScene` execute um fade-out/fade-in suave com mensagem de capitulo clara ("Capitulo 2: A Fundacao de Tempest").
2. **Persistencia Transacional Transparente:**
   - Confirmar gravacao atomica do `CampaignSnapshot` a cada marco narrativo concluido, com restauracao visual instantanea ao reiniciar a aplicacao.
3. **Ativacao do Conselho de Tempest:**
   - Habilitar o `TownDirector` sobre o `TownCouncilCanvas` assim que Rimuru interage com o quadro de projetos (`VillageProjectBoard`) ou com o anciao Rigurd.

---

## 3. Plano de Acao e Especificacao Tecnica para Proxima Iteracao

### Fase 1: Polimento da Interface de Batalha (Layout e Filtro)
- [ ] Atualizar `battle-dire-wolf-leader-visuals.json` com margens de seguranca ampliadas:
  - Painel de Comandos: altura expandida para 96 px com espacamento horizontal de 16 px entre botoes.
  - Botoes com cantos arredondados (9-slice), estados de hover mais luminosos e icones representativos de cada habilidade.
- [ ] Substituir o overlay escuro opaco por um gradiente radial suave com vinheta escura nas bordas e clareira iluminada no centro.

### Fase 2: Game Feel e Dinamica de Combate
- [ ] Integrar feedback de tremor de camera acionado em `BattleDirector.presentAction`.
- [ ] Implementar animacao de numeros de dano flutuantes em `BattleHudCanvas`.
- [ ] Adicionar aviso sonoro e visual ritmico na janela de reacao de defesa.

### Fase 3: Resolucao Automatica do Fim de Batalha
- [ ] Implementar transicao automatica com contagem regressiva de 3.0 s no estado `Mode.RESULT`, mantendo `[E]` como avanco instantaneo opcional.
- [ ] Adicionar efeito de dissolucao suave de vitoria com transicao direta para a cutscene de resolucao em `DireWolfResolutionDirector`.

### Fase 4: Validacao e Testes de Integracao
- [ ] Atualizar suites de testes de apresentacao e contratos (`DuelPresentationContractTest`, `DireWolfDuelWalkthroughTest`).
- [ ] Executar validacao de ponta a ponta no editor da IgnisEngine via MCP (porta 8900).
