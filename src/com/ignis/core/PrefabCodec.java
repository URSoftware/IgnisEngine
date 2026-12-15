package com.ignis.core;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Serializacao e desserializacao de Prefabs v2.0 (componentes nativos EC, scripts,
 * metadados e subarvore de filhos), preservando leitura de prefabs legados v1.0.
 */
final class PrefabCodec {

    static final String PREFAB_VERSION = "2.0";

    private PrefabCodec() {
    }

    static JSONObject serialize(GameObject object, List<GameObject> allSceneEntities) {
        Set<GameObject> visited = new HashSet<>();
        return serializeNode(object, allSceneEntities, visited);
    }

    private static JSONObject serializeNode(
            GameObject object, List<GameObject> allSceneEntities, Set<GameObject> visited) {
        visited.add(object);
        JSONObject json = new JSONObject();
        json.put("type", object.getType());
        json.put("name", object.getName());
        json.put("tag", object.getTag());
        json.put("layer", object.getLayer());
        json.put("zIndex", object.getZIndex());
        json.put("visible", object.isVisible());

        JSONObject transform = new JSONObject();
        transform.put("x", object.getX());
        transform.put("y", object.getY());
        transform.put("rotation", object.getRotation());
        transform.put("width", object.getWidth());
        transform.put("height", object.getHeight());
        json.put("transform", transform);

        if (object.getSpritePath() != null && !object.getSpritePath().isEmpty()) {
            json.put("spritePath", object.getSpritePath());
        }

        JSONObject customProps = object.saveProperties();
        if (customProps != null && customProps.length() > 0) {
            json.put("properties", customProps);
        }

        serializeComponentsAndScripts(object, json);

        if (allSceneEntities != null && !allSceneEntities.isEmpty()) {
            JSONArray children = new JSONArray();
            for (GameObject candidate : allSceneEntities) {
                if (candidate != null && candidate.getParent() == object && !visited.contains(candidate)) {
                    JSONObject childJson = serializeNode(candidate, allSceneEntities, visited);
                    childJson.put("localOffsetX", candidate.getLocalOffsetX());
                    childJson.put("localOffsetY", candidate.getLocalOffsetY());
                    childJson.put("localRotationOffset", candidate.getLocalRotationOffset());
                    children.put(childJson);
                }
            }
            if (children.length() > 0) {
                json.put("children", children);
            }
        }
        return json;
    }

    private static void serializeComponentsAndScripts(GameObject object, JSONObject json) {
        JSONArray componentsArray = new JSONArray();
        JSONArray legacyScriptsArray = new JSONArray();
        Set<String> serializedScripts = new HashSet<>();

        for (Component comp : object.getComponents()) {
            String compType = comp.getClass().getSimpleName();
            JSONObject compProps = comp.saveProperties();
            JSONObject compEntry = new JSONObject();
            compEntry.put("type", compType);
            compEntry.put("properties", compProps != null ? compProps : new JSONObject());
            componentsArray.put(compEntry);

            if (comp instanceof IgnisScript && !GameObject.isNativeComponent(comp)) {
                serializedScripts.add(compType);
                JSONObject scriptEntry = new JSONObject();
                scriptEntry.put("name", compType);
                if (compProps != null && compProps.length() > 0) {
                    scriptEntry.put("variables", compProps);
                }
                legacyScriptsArray.put(scriptEntry);
            }
        }

        for (String scriptName : object.getScriptNames()) {
            if (serializedScripts.contains(scriptName)) {
                continue;
            }
            JSONObject compEntry = new JSONObject();
            compEntry.put("type", scriptName);
            compEntry.put("properties", new JSONObject());
            componentsArray.put(compEntry);

            JSONObject scriptEntry = new JSONObject();
            scriptEntry.put("name", scriptName);
            legacyScriptsArray.put(scriptEntry);
        }

        if (componentsArray.length() > 0) {
            json.put("components", componentsArray);
        }
        if (legacyScriptsArray.length() > 0) {
            json.put("scripts", legacyScriptsArray);
        }
    }

    static List<GameObject> deserializeTree(
            JSONObject json, Game game, ScriptManager scriptManager,
            double overrideX, double overrideY) {
        List<GameObject> created = new ArrayList<>();
        Set<String> reservedNames = collectExistingNames(game);
        deserializeNode(json, game, scriptManager, overrideX, overrideY, null, reservedNames, created);
        return created;
    }

    private static GameObject deserializeNode(
            JSONObject json, Game game, ScriptManager scriptManager,
            double overrideX, double overrideY, GameObject parent,
            Set<String> reservedNames, List<GameObject> created) {
        String type = json.getString("type");
        GameObject object = EntityFactory.create(type);
        object.setGame(game);
        object.setId(UUID.randomUUID().toString());
        String uniqueName = generateUniqueName(json.optString("name", type), reservedNames);
        reservedNames.add(uniqueName);
        object.setName(uniqueName);

        JSONObject transform = json.getJSONObject("transform");
        object.setX(overrideX >= 0 ? overrideX : transform.getDouble("x"));
        object.setY(overrideY >= 0 ? overrideY : transform.getDouble("y"));
        object.setRotation(transform.optDouble("rotation", 0.0));
        object.setWidth(transform.getInt("width"));
        object.setHeight(transform.getInt("height"));
        object.setZIndex(json.optInt("zIndex", 0));
        object.setVisible(json.optBoolean("visible", true));
        if (json.has("tag")) {
            object.setTag(json.getString("tag"));
        }
        if (json.has("layer")) {
            object.setLayer(json.getString("layer"));
        }
        if (json.has("spritePath")) {
            object.setSpritePath(json.getString("spritePath"));
        }

        if (json.has("components")) {
            loadUnifiedComponents(json.getJSONArray("components"), object, game, scriptManager);
        } else if (json.has("scripts")) {
            loadLegacyScripts(json.getJSONArray("scripts"), object, game, scriptManager);
        }

        if (json.has("properties")) {
            object.loadProperties(json.getJSONObject("properties"));
        }

        if (parent != null) {
            object.restoreParentLink(
                    parent,
                    json.optDouble("localOffsetX", 0.0),
                    json.optDouble("localOffsetY", 0.0),
                    json.optDouble("localRotationOffset", 0.0));
            object.syncToParent();
        }
        created.add(object);

        JSONArray children = json.optJSONArray("children");
        if (children != null) {
            for (int i = 0; i < children.length(); i++) {
                JSONObject childJson = children.optJSONObject(i);
                if (childJson != null) {
                    deserializeNode(childJson, game, scriptManager, -1, -1, object, reservedNames, created);
                }
            }
        }
        return object;
    }

    private static void loadUnifiedComponents(
            JSONArray componentsArray, GameObject object, Game game, ScriptManager scriptManager) {
        List<String> scriptNames = new ArrayList<>();
        for (int i = 0; i < componentsArray.length(); i++) {
            JSONObject compJson = componentsArray.optJSONObject(i);
            if (compJson == null) {
                continue;
            }
            String compType = compJson.getString("type");
            JSONObject props = compJson.optJSONObject("properties");
            Component nativeComp = Scene.instantiateNativeComponent(compType);
            if (nativeComp != null) {
                Component embedded = Scene.findExactComponent(object, nativeComp.getClass());
                if (embedded != null) {
                    nativeComp = embedded;
                } else {
                    object.addComponent(nativeComp);
                }
                if (props != null) {
                    nativeComp.loadProperties(props, resolveByName(game));
                }
            } else {
                scriptNames.add(compType);
                attachScriptInstance(object, compType, props, game, scriptManager);
            }
        }
        if (!scriptNames.isEmpty()) {
            object.setScriptNames(scriptNames);
        }
    }

    private static void loadLegacyScripts(
            JSONArray scriptsArray, GameObject object, Game game, ScriptManager scriptManager) {
        List<String> scriptNames = new ArrayList<>();
        for (int i = 0; i < scriptsArray.length(); i++) {
            Object entry = scriptsArray.get(i);
            String scriptName = null;
            JSONObject variables = null;
            if (entry instanceof String str) {
                scriptName = str;
            } else if (entry instanceof JSONObject scriptData) {
                scriptName = scriptData.getString("name");
                variables = scriptData.optJSONObject("variables");
            }
            if (scriptName != null) {
                scriptNames.add(scriptName);
                attachScriptInstance(object, scriptName, variables, game, scriptManager);
            }
        }
        object.setScriptNames(scriptNames);
    }

    private static void attachScriptInstance(
            GameObject object, String scriptName, JSONObject variables,
            Game game, ScriptManager scriptManager) {
        if (scriptManager == null) {
            return;
        }
        IgnisScript instance = scriptManager.createScriptInstance(scriptName, object, game);
        if (instance == null) {
            return;
        }
        // addComponent garante sincronizacao com components/scripts e Scene.
        object.addComponent(instance);
        if (variables != null) {
            ScriptSerializationHelper.loadScriptVariables(instance, variables, resolveByName(game));
        }
    }

    static void applyComponentsFromPrefab(GameObject instance, PrefabLink link, JSONObject prefabJson, boolean honorOverrides) {
        JSONArray components = prefabJson.optJSONArray("components");
        if (components == null) {
            return;
        }
        instance.applyPrefabBaseState(() -> {
            for (int i = 0; i < components.length(); i++) {
                JSONObject entry = components.optJSONObject(i);
                if (entry == null) {
                    continue;
                }
                String type = entry.optString("type");
                JSONObject props = entry.optJSONObject("properties");
                if (props == null || props.length() == 0) {
                    continue;
                }
                Component targetComp = PrefabPropertyRegistry.findComponentBySimpleName(instance, type);
                if (targetComp == null) {
                    continue;
                }
                if (!honorOverrides || link == null) {
                    targetComp.loadProperties(props, null);
                    continue;
                }
                JSONObject filtered = new JSONObject();
                for (String key : props.keySet()) {
                    // spritePath na instancia controla SpriteComponent.texture: preservar override.
                    if ("SpriteComponent".equals(type) && "texture".equals(key)
                            && link.isOverridden("spritePath")) {
                        continue;
                    }
                    if (!link.isOverridden(PrefabPropertyRegistry.componentKey(type, key))) {
                        filtered.put(key, props.get(key));
                    }
                }
                if (filtered.length() > 0) {
                    targetComp.loadProperties(filtered, null);
                }
            }
        });
    }

    private static ScriptSerializationHelper.GameObjectResolver resolveByName(Game game) {
        return name -> {
            if (game == null || name == null) {
                return null;
            }
            for (GameObject entity : game.getEntities()) {
                if (name.equals(entity.getName())) {
                    return entity;
                }
            }
            return null;
        };
    }

    private static Set<String> collectExistingNames(Game game) {
        if (game == null || game.getEntities() == null) {
            return new HashSet<>();
        }
        Set<String> names = new HashSet<>();
        for (GameObject obj : game.getEntities()) {
            if (obj != null && obj.getName() != null) {
                names.add(obj.getName());
            }
        }
        return names;
    }

    private static String generateUniqueName(String baseName, Set<String> existingNames) {
        String cleaned = baseName.replaceAll("\\s*\\(Clone(?:\\s+\\d+)?\\)$", "");
        cleaned = cleaned.replaceAll("\\s*\\(\\d+\\)$", "");
        String candidate = cleaned + " (Clone)";
        if (!existingNames.contains(candidate)) {
            return candidate;
        }
        int counter = 2;
        while (existingNames.contains(cleaned + " (Clone " + counter + ")")) {
            counter++;
        }
        return cleaned + " (Clone " + counter + ")";
    }

    static List<GameObject> emptyChildren() {
        return Collections.emptyList();
    }
}
