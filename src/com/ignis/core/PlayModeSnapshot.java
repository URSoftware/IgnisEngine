package com.ignis.core;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Fotografa o estado autoral completo da cena antes de iniciar o Play e o
 * restaura integralmente no Stop (entidades, transforms, hierarquia,
 * componentes EC, arvore do {@link CanvasComponent} e overrides de Prefab).
 */
final class PlayModeSnapshot {

    private static final class CapturedEntity {
        final GameObject entity;
        final double x;
        final double y;
        final double rotation;
        final int width;
        final int height;
        final int zIndex;
        final boolean visible;
        final double opacity;
        final boolean flipX;
        final boolean flipY;
        final double scaleX;
        final double scaleY;
        final String spritePath;
        final String tag;
        final String layer;
        final boolean worldCollision;
        final GameObject parent;
        final double localOffsetX;
        final double localOffsetY;
        final double localRotationOffset;
        final String prefabName;
        final Set<String> prefabOverrides;
        final List<String> scriptNames;
        final Map<Component, JSONObject> componentStates;

        CapturedEntity(GameObject entity) {
            this.entity = entity;
            this.x = entity.getX();
            this.y = entity.getY();
            this.rotation = entity.getRotation();
            this.width = entity.getWidth();
            this.height = entity.getHeight();
            this.zIndex = entity.getZIndex();
            this.visible = entity.isVisible();
            this.opacity = entity.getOpacity();
            this.flipX = entity.isFlipX();
            this.flipY = entity.isFlipY();
            this.scaleX = entity.getScaleX();
            this.scaleY = entity.getScaleY();
            this.spritePath = entity.getSpritePath();
            this.tag = entity.getTag();
            this.layer = entity.getLayer();
            this.worldCollision = entity.isWorldCollision();
            this.parent = entity.getParent();
            this.localOffsetX = entity.getLocalOffsetX();
            this.localOffsetY = entity.getLocalOffsetY();
            this.localRotationOffset = entity.getLocalRotationOffset();
            PrefabLink link = entity.getPrefabLink();
            this.prefabName = link != null ? link.getPrefabName() : null;
            this.prefabOverrides = link != null ? new HashSet<>(link.getOverriddenProperties()) : null;
            this.scriptNames = new ArrayList<>(entity.getScriptNames());
            this.componentStates = new IdentityHashMap<>();
            for (Component comp : entity.getComponents()) {
                this.componentStates.put(comp, new JSONObject(comp.saveProperties().toString()));
            }
        }
    }

    private final List<CapturedEntity> capturedEntities = new ArrayList<>();
    private boolean captured;

    void capture(Game game) {
        capturedEntities.clear();
        for (GameObject entity : game.getEntities()) {
            capturedEntities.add(new CapturedEntity(entity));
        }
        captured = true;
    }

    void clear() {
        capturedEntities.clear();
        captured = false;
    }

    boolean isCaptured() {
        return captured;
    }

    void restore(Game game, EntityMutationQueue queue, List<GameObject> runtimeObjects) {
        for (GameObject runtimeObj : new ArrayList<>(runtimeObjects)) {
            queue.remove(runtimeObj, game);
        }
        runtimeObjects.clear();

        if (!captured) {
            return;
        }

        Set<GameObject> authoredSet = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        List<GameObject> restoredList = new ArrayList<>(capturedEntities.size());
        for (CapturedEntity snap : capturedEntities) {
            authoredSet.add(snap.entity);
            restoredList.add(snap.entity);
        }

        // Qualquer objeto extra adicionado em runtime sem passar por runtimeObjects tambem e retirado.
        for (GameObject live : new ArrayList<>(queue.liveList())) {
            if (!authoredSet.contains(live)) {
                queue.retireEntityOnce(live, game);
            }
        }

        queue.replaceAll(restoredList);

        for (CapturedEntity snap : capturedEntities) {
            restoreEntity(snap, game);
        }
        for (CapturedEntity snap : capturedEntities) {
            restoreHierarchy(snap);
        }
    }

    private void restoreEntity(CapturedEntity snap, Game game) {
        GameObject entity = snap.entity;
        entity.setGame(game);
        entity.applyPrefabBaseState(() -> {
            entity.setX(snap.x);
            entity.setY(snap.y);
            entity.setRotation(snap.rotation);
            entity.setWidth(snap.width);
            entity.setHeight(snap.height);
            entity.setZIndex(snap.zIndex);
            entity.setVisible(snap.visible);
            entity.setOpacity(snap.opacity);
            entity.setFlipX(snap.flipX);
            entity.setFlipY(snap.flipY);
            entity.setScaleX(snap.scaleX);
            entity.setScaleY(snap.scaleY);
            entity.setSpritePath(snap.spritePath);
            entity.setTag(snap.tag);
            entity.setLayer(snap.layer);
            entity.setWorldCollision(snap.worldCollision);
        });

        restorePrefabLink(entity, snap);
        restoreComponents(entity, snap, game);
        // Preserva anexos em scriptNames (ex: scripts carregados da cena ainda nao instanciados no capture).
        entity.setScriptNames(snap.scriptNames);
        entity.resetScripts();
        entity.resetAnimator();
        // Garante que resetAnimator() nao alterou overrides do PrefabLink apos restauracao.
        restorePrefabLink(entity, snap);
    }

    private void restorePrefabLink(GameObject entity, CapturedEntity snap) {
        if (snap.prefabName == null) {
            entity.setPrefabLink(null);
            return;
        }
        PrefabLink link = entity.getPrefabLink();
        if (link == null) {
            link = new PrefabLink(snap.prefabName);
            entity.setPrefabLink(link);
        } else {
            link.setPrefabName(snap.prefabName);
        }
        link.replaceOverrides(snap.prefabOverrides);
    }

    private void restoreComponents(GameObject entity, CapturedEntity snap, Game game) {
        ScriptSerializationHelper.GameObjectResolver resolver = name -> {
            if (name == null) {
                return null;
            }
            for (GameObject candidate : game.getEntities()) {
                if (name.equals(candidate.getName())) {
                    return candidate;
                }
            }
            return null;
        };
        // Remove componentes adicionados dinamicamente durante Play para nao vazar para EDITING.
        for (Component existing : new ArrayList<>(entity.getComponents())) {
            if (!snap.componentStates.containsKey(existing)) {
                entity.removeComponent(existing);
            }
        }
        for (Map.Entry<Component, JSONObject> entry : snap.componentStates.entrySet()) {
            Component comp = entry.getKey();
            if (!entity.getComponents().contains(comp)) {
                entity.addComponent(comp);
            }
            comp.loadProperties(new JSONObject(entry.getValue().toString()), resolver);
            if (!(comp instanceof IgnisScript)) {
                // Componentes nativos desanexados em Play (ex: ColliderComponent via onDetach)
                // precisam re-registrar estado de runtime no editor ao retornar a EDITING.
                comp.awake();
            }
        }
    }

    private void restoreHierarchy(CapturedEntity snap) {
        if (snap.parent != null) {
            snap.entity.restoreParentLink(
                    snap.parent, snap.localOffsetX, snap.localOffsetY, snap.localRotationOffset);
        } else {
            snap.entity.clearParent();
        }
    }
}
