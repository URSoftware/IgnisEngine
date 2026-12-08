# Regra de Assets Pixel Art e UI 2D (IgnisEngine / TensuraGame)

1. NUNCA gerar criaturas, personagens, cenarios, objetos de mapa ou icones de UI como SVGs feios ou desenhos geometricos programaticos (elipses/poligonos crus).
2. Sempre gerar imagens em pixel art 16-bit coerente com o estilo e paleta do jogo usando `image-generator` (ou tool de geracao configurada) e processar com `pixel-art-asset-polish` (fundo transparente sem halo, contorno 1px nitido, nearest-neighbor para escala nativa `32x32`/`64x64`/`96x96`).
3. Interfaces 2D (`DialogBox`, `BattleHud`, `InventoryHud`, `Council`, menus) devem seguir `.agents/skills/ignis-ui-2d-assets/SKILL.md` e ter layout responsivo verificado visualmente sem sobreposicao.
4. Mapas e cutscenes devem usar cenarios expandidos integrados sem paredes invisiveis legadas e aproveitar artes/storyboards de alta qualidade do projeto.
5. Nunca usar emojis em codigo, documentacao ou commits.
