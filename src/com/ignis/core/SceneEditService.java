package com.ignis.core;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Servico de casos de uso para mutacoes basicas de {@link GameObject} compartilhado
 * entre consumidores (MCP/Editor), unificando validacao, refresh e {@link UndoSink}.
 */
public final class SceneEditService {

    public static final class OperationResult {
        public final boolean ok;
        public final String message;
        public final GameObject target;

        private OperationResult(boolean ok, String message, GameObject target) {
            this.ok = ok;
            this.message = message;
            this.target = target;
        }

        static OperationResult ok(String message, GameObject target) {
            return new OperationResult(true, message, target);
        }

        static OperationResult error(String message) {
            return new OperationResult(false, message, null);
        }
    }

    private final Game game;
    private final UndoSink undoSink;
    private final Runnable afterEditHook;

    public SceneEditService(Game game, UndoSink undoSink, Runnable afterEditHook) {
        this.game = game;
        this.undoSink = undoSink != null ? undoSink : UndoSink.NOOP;
        this.afterEditHook = afterEditHook != null ? afterEditHook : () -> { };
    }

    public OperationResult renameObject(String currentName, String newName) {
        if (game == null) {
            return OperationResult.error("Erro: editor nao disponivel.");
        }
        String cur = currentName == null ? "" : currentName.trim();
        String targetName = newName == null ? "" : newName.trim();
        if (cur.isEmpty()) {
            return OperationResult.error("Erro: 'name' obrigatorio.");
        }
        if (targetName.isEmpty()) {
            return OperationResult.error("Erro: 'newName' obrigatorio e nao pode ser vazio.");
        }
        GameObject go = findByName(cur);
        if (go == null) {
            return OperationResult.error("Erro: objeto nao encontrado: " + cur);
        }
        if (cur.equals(targetName)) {
            return OperationResult.ok("Sem mudanca: objeto ja se chama " + targetName, go);
        }
        GameObject collision = findByName(targetName);
        if (collision != null && collision != go) {
            return OperationResult.error("Erro: ja existe objeto com o nome: " + targetName);
        }
        String id = go.getId();
        go.setName(targetName);
        afterEditHook.run();
        undoSink.record(
                "Renomear " + cur + " -> " + targetName,
                () -> {
                    go.setName(cur);
                    afterEditHook.run();
                },
                () -> {
                    go.setName(targetName);
                    afterEditHook.run();
                });
        return OperationResult.ok(
                "Objeto renomeado: " + cur + " -> " + targetName + " (id preservado: " + id + ")", go);
    }

    public OperationResult setMetadata(String name, String newTag, String newLayer) {
        GameObject go = findByName(name);
        if (go == null) {
            return OperationResult.error("Erro: objeto nao encontrado: " + (name == null ? "" : name));
        }
        if (newTag == null && newLayer == null) {
            return OperationResult.error("Erro: informe ao menos 'tag' ou 'layer'.");
        }
        String oldTag = go.getTag();
        String oldLayer = go.getLayer();
        Set<String> oldOverrides = captureOverrides(go);

        if (newTag != null) {
            go.setTag(newTag.trim());
        }
        if (newLayer != null) {
            go.setLayer(newLayer.trim());
        }
        String appliedTag = go.getTag();
        String appliedLayer = go.getLayer();
        Set<String> newOverrides = captureOverrides(go);
        afterEditHook.run();

        undoSink.record(
                "Metadados de " + go.getName(),
                () -> {
                    go.applyPrefabBaseState(() -> {
                        go.setTag(oldTag);
                        go.setLayer(oldLayer);
                    });
                    restoreOverrides(go, oldOverrides);
                    afterEditHook.run();
                },
                () -> {
                    go.applyPrefabBaseState(() -> {
                        go.setTag(appliedTag);
                        go.setLayer(appliedLayer);
                    });
                    restoreOverrides(go, newOverrides);
                    afterEditHook.run();
                });
        return OperationResult.ok("Metadados atualizados: " + go.getName()
                + " (tag='" + go.getTag() + "', layer='" + go.getLayer() + "')", go);
    }

    public OperationResult setTransform(
            String name, Double x, Double y, Integer width, Integer height, Double rotation) {
        GameObject go = findByName(name);
        if (go == null) {
            return OperationResult.error("Erro: objeto nao encontrado: " + (name == null ? "" : name));
        }
        double oldX = go.getX();
        double oldY = go.getY();
        int oldW = go.getWidth();
        int oldH = go.getHeight();
        double oldRot = go.getRotation();
        Set<String> oldOverrides = captureOverrides(go);

        if (x != null) {
            go.setX(x);
        }
        if (y != null) {
            go.setY(y);
        }
        if (width != null) {
            go.setWidth(width);
        }
        if (height != null) {
            go.setHeight(height);
        }
        if (rotation != null) {
            go.setRotation(rotation);
        }
        if (game != null) {
            game.syncHierarchyAfterEditorMove(go);
        }
        double newX = go.getX();
        double newY = go.getY();
        int newW = go.getWidth();
        int newH = go.getHeight();
        double newRot = go.getRotation();
        Set<String> newOverrides = captureOverrides(go);
        afterEditHook.run();

        undoSink.record(
                "Transformar " + go.getName(),
                () -> {
                    applyTransform(go, oldX, oldY, oldW, oldH, oldRot, oldOverrides);
                    afterEditHook.run();
                },
                () -> {
                    applyTransform(go, newX, newY, newW, newH, newRot, newOverrides);
                    afterEditHook.run();
                });
        return OperationResult.ok("Transform atualizado: " + go.getName(), go);
    }

    public OperationResult setVisible(String name, boolean visible) {
        GameObject go = findByName(name);
        if (go == null) {
            return OperationResult.error("Erro: objeto nao encontrado: " + (name == null ? "" : name));
        }
        boolean oldVisible = go.isVisible();
        Set<String> oldOverrides = captureOverrides(go);
        go.setVisible(visible);
        Set<String> newOverrides = captureOverrides(go);
        afterEditHook.run();

        undoSink.record(
                (visible ? "Mostrar " : "Esconder ") + go.getName(),
                () -> {
                    go.applyPrefabBaseState(() -> go.setVisible(oldVisible));
                    restoreOverrides(go, oldOverrides);
                    afterEditHook.run();
                },
                () -> {
                    go.applyPrefabBaseState(() -> go.setVisible(visible));
                    restoreOverrides(go, newOverrides);
                    afterEditHook.run();
                });
        return OperationResult.ok((visible ? "Visivel: " : "Escondido: ") + go.getName(), go);
    }

    public OperationResult deleteObject(String name) {
        if (game == null) {
            return OperationResult.error("Erro: editor nao disponivel.");
        }
        String trimmed = name == null ? "" : name.trim();
        GameObject go = findByName(trimmed);
        if (go == null) {
            return OperationResult.error("Erro: objeto nao encontrado: " + trimmed);
        }
        List<GameObject> entities = game.getEntities();
        int originalIndex = entities.indexOf(go);
        boolean wasCamera = go instanceof Camera;

        removeEntityFromGame(go, wasCamera);
        afterEditHook.run();
        undoSink.record(
                "Deletar " + go.getName(),
                () -> {
                    game.addEntity(go);
                    if (originalIndex >= 0 && originalIndex < game.getEntities().size()) {
                        game.moveEntityToIndex(go, originalIndex);
                    }
                    if (wasCamera) {
                        game.addCamera((Camera) go);
                    }
                    for (Component comp : go.getComponents()) {
                        if (!(comp instanceof IgnisScript)) {
                            // Restaura registro de componentes nativos (ex: ColliderComponent) apos onDetach.
                            comp.awake();
                        }
                    }
                    afterEditHook.run();
                },
                () -> {
                    removeEntityFromGame(go, wasCamera);
                    afterEditHook.run();
                });
        return OperationResult.ok("Objeto removido: " + trimmed, go);
    }

    private void applyTransform(
            GameObject go, double x, double y, int width, int height, double rotation, Set<String> overrides) {
        go.applyPrefabBaseState(() -> {
            go.setX(x);
            go.setY(y);
            go.setWidth(width);
            go.setHeight(height);
            go.setRotation(rotation);
        });
        restoreOverrides(go, overrides);
        if (game != null) {
            game.syncHierarchyAfterEditorMove(go);
        }
    }

    private void removeEntityFromGame(GameObject go, boolean wasCamera) {
        game.removeEntity(go);
        if (wasCamera) {
            game.removeCamera((Camera) go);
        }
    }

    private GameObject findByName(String name) {
        if (game == null || name == null) {
            return null;
        }
        for (GameObject entity : game.getEntities()) {
            if (name.equals(entity.getName())) {
                return entity;
            }
        }
        return null;
    }

    private static Set<String> captureOverrides(GameObject go) {
        return go.isPrefabInstance()
                ? new HashSet<>(go.getPrefabLink().getOverriddenProperties())
                : new HashSet<>();
    }

    private static void restoreOverrides(GameObject go, Set<String> overrides) {
        if (go.isPrefabInstance()) {
            go.getPrefabLink().replaceOverrides(overrides);
        }
    }
}
