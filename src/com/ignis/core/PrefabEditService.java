package com.ignis.core;

import org.json.JSONObject;

import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Servico de casos de uso para operacoes de Prefab compartilhado entre Editor e MCP,
 * garantindo validacao uniforme, notificacao de dirty/refresh e registro de Undo/Redo.
 */
public final class PrefabEditService {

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
    private final PrefabManager prefabManager;
    private final UndoSink undoSink;
    private final Runnable afterEditHook;

    public PrefabEditService(Game game, PrefabManager prefabManager, UndoSink undoSink, Runnable afterEditHook) {
        this.game = game;
        this.prefabManager = prefabManager;
        this.undoSink = undoSink != null ? undoSink : UndoSink.NOOP;
        this.afterEditHook = afterEditHook != null ? afterEditHook : () -> { };
    }

    public OperationResult instantiate(String prefabName, Double x, Double y) {
        if (game == null) {
            return OperationResult.error("Erro: editor nao disponivel.");
        }
        if (prefabManager == null) {
            return OperationResult.error("Erro: PrefabManager indisponivel.");
        }
        if (prefabName == null || prefabName.trim().isEmpty()) {
            return OperationResult.error("Erro: 'prefabName' obrigatorio.");
        }
        if ((x != null) != (y != null)) {
            return OperationResult.error(
                    "Erro: informe 'x' e 'y' juntos, ou nenhum dos dois (para usar a posicao salva no prefab).");
        }
        List<GameObject> tree = prefabManager.instantiatePrefabTree(prefabName.trim(), x, y);
        if (tree.isEmpty()) {
            return OperationResult.error("Erro: nao foi possivel instanciar o prefab: " + prefabName);
        }
        GameObject root = tree.get(0);
        addTree(tree);
        afterEditHook.run();
        undoSink.record(
                "Instanciar " + root.getName(),
                () -> {
                    removeTree(tree);
                    afterEditHook.run();
                },
                () -> {
                    addTree(tree);
                    afterEditHook.run();
                });
        return OperationResult.ok(
                "Prefab instanciado: " + root.getName() + " @ (" + (int) root.getX() + "," + (int) root.getY() + ")",
                root);
    }

    public OperationResult applyOverrides(GameObject instance) {
        if (instance == null) {
            return OperationResult.error("Erro: objeto nao encontrado.");
        }
        if (!instance.isPrefabInstance()) {
            return OperationResult.error("Erro: objeto nao e uma instancia de prefab.");
        }
        if (prefabManager == null) {
            return OperationResult.error("Erro: PrefabManager indisponivel.");
        }
        String prefabName = instance.getPrefabLink().getPrefabName();
        boolean ok = prefabManager.applyOverridesToPrefab(instance);
        if (!ok) {
            return OperationResult.error("Erro ao aplicar overrides.");
        }
        afterEditHook.run();
        return OperationResult.ok("Overrides aplicados ao prefab " + prefabName, instance);
    }

    public OperationResult revertInstance(GameObject instance) {
        if (instance == null) {
            return OperationResult.error("Erro: objeto nao encontrado.");
        }
        if (!instance.isPrefabInstance()) {
            return OperationResult.error("Erro: objeto nao e uma instancia de prefab.");
        }
        if (prefabManager == null) {
            return OperationResult.error("Erro: PrefabManager indisponivel.");
        }
        InstanceStateSnapshot before = InstanceStateSnapshot.capture(instance);
        if (!prefabManager.revertInstanceToPrefab(instance)) {
            return OperationResult.error("Erro ao reverter instancia.");
        }
        InstanceStateSnapshot after = InstanceStateSnapshot.capture(instance);
        afterEditHook.run();
        undoSink.record(
                "Reverter prefab " + instance.getName(),
                () -> {
                    before.restore(instance);
                    afterEditHook.run();
                },
                () -> {
                    after.restore(instance);
                    afterEditHook.run();
                });
        return OperationResult.ok("Instancia revertida ao prefab base.", instance);
    }

    public OperationResult revertProperty(GameObject instance, String propertyName) {
        if (instance == null) {
            return OperationResult.error("Erro: objeto nao encontrado.");
        }
        if (!instance.isPrefabInstance()) {
            return OperationResult.error("Erro: objeto nao e uma instancia de prefab.");
        }
        if (prefabManager == null) {
            return OperationResult.error("Erro: PrefabManager indisponivel.");
        }
        InstanceStateSnapshot before = InstanceStateSnapshot.capture(instance);
        if (!prefabManager.revertProperty(instance, propertyName)) {
            return OperationResult.error("Erro: propriedade nao suportada ou ausente no prefab: " + propertyName);
        }
        InstanceStateSnapshot after = InstanceStateSnapshot.capture(instance);
        afterEditHook.run();
        undoSink.record(
                "Reverter " + propertyName + " em " + instance.getName(),
                () -> {
                    before.restore(instance);
                    afterEditHook.run();
                },
                () -> {
                    after.restore(instance);
                    afterEditHook.run();
                });
        return OperationResult.ok("Propriedade '" + propertyName + "' revertida em " + instance.getName(), instance);
    }

    public OperationResult unpack(GameObject instance) {
        if (instance == null) {
            return OperationResult.error("Erro: objeto nao encontrado.");
        }
        if (!instance.isPrefabInstance()) {
            return OperationResult.error("Erro: objeto nao e uma instancia de prefab.");
        }
        String prefabName = instance.getPrefabLink().getPrefabName();
        Set<String> oldOverrides = new HashSet<>(instance.getPrefabLink().getOverriddenProperties());
        instance.unpackPrefab();
        afterEditHook.run();
        undoSink.record(
                "Desvincular prefab " + instance.getName(),
                () -> {
                    PrefabLink restored = new PrefabLink(prefabName);
                    for (String key : oldOverrides) {
                        restored.setOverride(key);
                    }
                    instance.setPrefabLink(restored);
                    afterEditHook.run();
                },
                () -> {
                    instance.unpackPrefab();
                    afterEditHook.run();
                });
        return OperationResult.ok("Objeto desvinculado do prefab.", instance);
    }

    private void addTree(List<GameObject> tree) {
        for (GameObject node : tree) {
            game.addEntity(node);
            if (node instanceof Camera cam) {
                game.addCamera(cam);
            }
            for (Component comp : node.getComponents()) {
                if (!(comp instanceof IgnisScript)) {
                    // Garante re-registro de componentes nativos (ex: ColliderComponent) no Redo.
                    comp.awake();
                }
            }
        }
    }

    private void removeTree(List<GameObject> tree) {
        for (int i = tree.size() - 1; i >= 0; i--) {
            GameObject node = tree.get(i);
            game.removeEntity(node);
            if (node instanceof Camera cam) {
                game.removeCamera(cam);
            }
        }
    }

    private static final class InstanceStateSnapshot {
        final double x;
        final double y;
        final double rotation;
        final int width;
        final int height;
        final int zIndex;
        final boolean visible;
        final String spritePath;
        final String tag;
        final String layer;
        final String prefabName;
        final Set<String> overrides;
        final Map<Component, JSONObject> componentStates;

        private InstanceStateSnapshot(GameObject go) {
            this.x = go.getX();
            this.y = go.getY();
            this.rotation = go.getRotation();
            this.width = go.getWidth();
            this.height = go.getHeight();
            this.zIndex = go.getZIndex();
            this.visible = go.isVisible();
            this.spritePath = go.getSpritePath();
            this.tag = go.getTag();
            this.layer = go.getLayer();
            PrefabLink link = go.getPrefabLink();
            this.prefabName = link != null ? link.getPrefabName() : null;
            this.overrides = link != null ? new HashSet<>(link.getOverriddenProperties()) : new HashSet<>();
            this.componentStates = new IdentityHashMap<>();
            for (Component comp : go.getComponents()) {
                this.componentStates.put(comp, new JSONObject(comp.saveProperties().toString()));
            }
        }

        static InstanceStateSnapshot capture(GameObject go) {
            return new InstanceStateSnapshot(go);
        }

        void restore(GameObject go) {
            go.applyPrefabBaseState(() -> {
                go.setX(x);
                go.setY(y);
                go.setRotation(rotation);
                go.setWidth(width);
                go.setHeight(height);
                go.setZIndex(zIndex);
                go.setVisible(visible);
                go.setSpritePath(spritePath);
                go.setTag(tag);
                go.setLayer(layer);
                for (Map.Entry<Component, JSONObject> entry : componentStates.entrySet()) {
                    Component comp = entry.getKey();
                    if (!go.getComponents().contains(comp)) {
                        go.addComponent(comp);
                    }
                    comp.loadProperties(new JSONObject(entry.getValue().toString()), null);
                    if (!(comp instanceof IgnisScript)) {
                        comp.awake();
                    }
                }
            });
            if (prefabName != null) {
                PrefabLink link = go.getPrefabLink();
                if (link == null) {
                    link = new PrefabLink(prefabName);
                    go.setPrefabLink(link);
                } else {
                    link.setPrefabName(prefabName);
                }
                link.replaceOverrides(overrides);
            }
        }
    }
}
