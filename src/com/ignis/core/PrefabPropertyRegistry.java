package com.ignis.core;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Registro declarativo das propriedades suportadas pelo sistema de Prefabs para
 * propagacao e reversao seletiva (sem duplicar switches espalhados).
 */
final class PrefabPropertyRegistry {

    static final String COMPONENT_PREFIX = "component:";

    private interface PropertyAdapter {
        boolean isPresentIn(JSONObject prefabJson);

        void apply(GameObject target, JSONObject prefabJson);
    }

    private static final Map<String, PropertyAdapter> ROOT_PROPERTIES = buildRootDescriptors();

    private PrefabPropertyRegistry() {
    }

    private static Map<String, PropertyAdapter> buildRootDescriptors() {
        Map<String, PropertyAdapter> map = new LinkedHashMap<>();
        map.put("x", transformDouble("x", GameObject::setX));
        map.put("y", transformDouble("y", GameObject::setY));
        map.put("rotation", transformDouble("rotation", GameObject::setRotation));
        map.put("width", transformInt("width", GameObject::setWidth));
        map.put("height", transformInt("height", GameObject::setHeight));
        map.put("zIndex", new PropertyAdapter() {
            @Override
            public boolean isPresentIn(JSONObject json) {
                return json.has("zIndex");
            }

            @Override
            public void apply(GameObject target, JSONObject json) {
                target.setZIndex(json.getInt("zIndex"));
            }
        });
        map.put("visible", new PropertyAdapter() {
            @Override
            public boolean isPresentIn(JSONObject json) {
                return json.has("visible");
            }

            @Override
            public void apply(GameObject target, JSONObject json) {
                target.setVisible(json.getBoolean("visible"));
            }
        });
        map.put("spritePath", new PropertyAdapter() {
            @Override
            public boolean isPresentIn(JSONObject json) {
                // spritePath e omitido na serializacao quando nulo/vazio, entao ausencia
                // no prefab base significa "sem sprite".
                return true;
            }

            @Override
            public void apply(GameObject target, JSONObject json) {
                String path = json.optString("spritePath", null);
                if (path != null && path.isEmpty()) {
                    path = null;
                }
                target.setSpritePath(path);
            }
        });
        map.put("tag", rootString("tag", GameObject::setTag));
        map.put("layer", rootString("layer", GameObject::setLayer));
        return Collections.unmodifiableMap(map);
    }

    private static PropertyAdapter transformDouble(
            String key, java.util.function.BiConsumer<GameObject, Double> setter) {
        return new PropertyAdapter() {
            @Override
            public boolean isPresentIn(JSONObject json) {
                JSONObject transform = json.optJSONObject("transform");
                return transform != null && transform.has(key);
            }

            @Override
            public void apply(GameObject target, JSONObject json) {
                setter.accept(target, json.getJSONObject("transform").getDouble(key));
            }
        };
    }

    private static PropertyAdapter transformInt(
            String key, java.util.function.ObjIntConsumer<GameObject> setter) {
        return new PropertyAdapter() {
            @Override
            public boolean isPresentIn(JSONObject json) {
                JSONObject transform = json.optJSONObject("transform");
                return transform != null && transform.has(key);
            }

            @Override
            public void apply(GameObject target, JSONObject json) {
                setter.accept(target, json.getJSONObject("transform").getInt(key));
            }
        };
    }

    private static PropertyAdapter rootString(
            String key, java.util.function.BiConsumer<GameObject, String> setter) {
        return new PropertyAdapter() {
            @Override
            public boolean isPresentIn(JSONObject json) {
                return json.has(key);
            }

            @Override
            public void apply(GameObject target, JSONObject json) {
                setter.accept(target, json.getString(key));
            }
        };
    }

    static Set<String> rootPropertyNames() {
        return ROOT_PROPERTIES.keySet();
    }

    static boolean isSupported(String propertyName) {
        if (propertyName == null || propertyName.isBlank()) {
            return false;
        }
        String trimmed = propertyName.trim();
        if (ROOT_PROPERTIES.containsKey(trimmed)) {
            return true;
        }
        return parseComponentKey(trimmed) != null;
    }

    static void applyNonOverriddenRootProperties(GameObject instance, PrefabLink link, JSONObject prefabJson) {
        instance.applyPrefabBaseState(() -> {
            for (Map.Entry<String, PropertyAdapter> entry : ROOT_PROPERTIES.entrySet()) {
                String key = entry.getKey();
                PropertyAdapter adapter = entry.getValue();
                if (!link.isOverridden(key) && adapter.isPresentIn(prefabJson)) {
                    adapter.apply(instance, prefabJson);
                }
            }
        });
    }

    static void applyAllRootProperties(GameObject instance, JSONObject prefabJson) {
        instance.applyPrefabBaseState(() -> {
            for (PropertyAdapter adapter : ROOT_PROPERTIES.values()) {
                if (adapter.isPresentIn(prefabJson)) {
                    adapter.apply(instance, prefabJson);
                }
            }
        });
    }

    static boolean revertSingleProperty(GameObject instance, JSONObject prefabJson, String propertyName) {
        if (propertyName == null) {
            return false;
        }
        String key = propertyName.trim();
        PropertyAdapter adapter = ROOT_PROPERTIES.get(key);
        if (adapter != null) {
            if (!adapter.isPresentIn(prefabJson)) {
                return false;
            }
            instance.applyPrefabBaseState(() -> adapter.apply(instance, prefabJson));
            return true;
        }
        String[] parts = parseComponentKey(key);
        if (parts == null) {
            return false;
        }
        return revertComponentProperty(instance, prefabJson, parts[0], parts[1]);
    }

    static String componentKey(String componentType, String fieldName) {
        return COMPONENT_PREFIX + componentType + "." + fieldName;
    }

    private static String[] parseComponentKey(String key) {
        if (!key.startsWith(COMPONENT_PREFIX)) {
            return null;
        }
        String rest = key.substring(COMPONENT_PREFIX.length());
        int dot = rest.indexOf('.');
        if (dot <= 0 || dot >= rest.length() - 1) {
            return null;
        }
        String type = rest.substring(0, dot).trim();
        String field = rest.substring(dot + 1).trim();
        if (type.isEmpty() || field.isEmpty() || field.indexOf('.') >= 0) {
            return null;
        }
        return new String[] { type, field };
    }

    private static boolean revertComponentProperty(
            GameObject instance, JSONObject prefabJson, String type, String field) {
        JSONArray components = prefabJson.optJSONArray("components");
        if (components == null) {
            return false;
        }
        JSONObject compProps = findComponentPropertiesInJson(components, type);
        if (compProps == null || !compProps.has(field)) {
            return false;
        }
        Component targetComp = findComponentBySimpleName(instance, type);
        if (targetComp == null) {
            return false;
        }
        JSONObject single = new JSONObject();
        single.put(field, compProps.get(field));
        instance.applyPrefabBaseState(() -> targetComp.loadProperties(single, null));
        return true;
    }

    private static JSONObject findComponentPropertiesInJson(JSONArray components, String type) {
        for (int i = 0; i < components.length(); i++) {
            JSONObject entry = components.optJSONObject(i);
            if (entry != null && type.equals(entry.optString("type"))) {
                return entry.optJSONObject("properties");
            }
        }
        return null;
    }

    static Component findComponentBySimpleName(GameObject instance, String simpleName) {
        for (Component comp : instance.getComponents()) {
            if (comp.getClass().getSimpleName().equals(simpleName)) {
                return comp;
            }
        }
        return null;
    }
}
