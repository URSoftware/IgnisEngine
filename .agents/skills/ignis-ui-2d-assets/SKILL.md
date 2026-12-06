---
name: ignis-ui-2d-assets
description: Padrao para criar interfaces 2D em jogos Java no IgnisEngine usando assets PNG dedicados (9-slice, botoes texturizados e icones animados) em vez de SVGs feios ou caixas solidas planas. Usar sempre que projetar, gerar ou refatorar menus, dialogos, HUDs, prompts ou telas de conselho/inventario.
---

# Ignis UI 2D Assets — Interfaces com Arte Dedicada e Java

Consulte a definicao completa em `C:\Users\thyag\.agents\skills\ignis-ui-2d-assets\SKILL.md` ou utilize diretamente os contratos abaixo:

- **Proibido SVG cru ou painel retangular plano** em interfaces jogaveis.
- **Paineis (`UIPanel`)**: usar `setBackgroundImagePath(...)` + `setNineSlice(left, right, top, bottom)` com `backgroundColor` transparente `(0,0,0,0)`.
- **Botoes (`UIButton`)**: usar `setImageStates(normal, hover, pressed, disabled)` + `setNineSlice(...)` com `borderWidth = 0`.
- **Animacoes em Java**: ciclar arrays de `icon_*_01..04.png` no `tick()` por `deltaTime`, destacar aba selecionada e manter previews (`UIImage`) sempre populados com sprites reais.
- **Legibilidade**: ativar `setMultiline(true)` em descricoes, manter `clamp` de tela nos prompts e restaurar baseline em `WidgetState` ao ocultar HUDs persistidos em cena.
