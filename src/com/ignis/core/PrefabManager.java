package com.ignis.core;

import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Gerencia templates reutilizaveis (.prefab.json) com separacao estrita entre
 * estado herdado e overrides locais, cache por mtime e gravacao atomica.
 */
public class PrefabManager {

    private final File prefabsFolder;
    private final Game game;
    private final ScriptManager scriptManager;

    // Cache de JSON ja parseado para evitar I/O repetido em spawners a 60 Hz.
    private final Map<String, CachedPrefab> prefabCache = new HashMap<>();

    private static final class CachedPrefab {
        final JSONObject json;
        final long lastModified;

        CachedPrefab(JSONObject json, long lastModified) {
            this.json = json;
            this.lastModified = lastModified;
        }
    }

    public PrefabManager(File projectFolder, Game game, ScriptManager scriptManager) {
        this.prefabsFolder = new File(projectFolder, "prefabs");
        this.game = game;
        this.scriptManager = scriptManager;
        if (!prefabsFolder.exists()) {
            prefabsFolder.mkdirs();
        }
    }

    /**
     * Salva um GameObject (e eventual subarvore de filhos na cena) como prefab
     * usando gravacao atomica UTF-8 e propaga as mudancas para instancias vivas.
     */
    public boolean savePrefab(GameObject object, String prefabName) {
        if (object == null || prefabName == null || prefabName.trim().isEmpty()) {
            return false;
        }
        String cleanName = sanitizeName(prefabName);
        try {
            List<GameObject> sceneEntities = game != null ? game.getEntities() : null;
            JSONObject prefabJson = PrefabCodec.serialize(object, sceneEntities);
            prefabJson.put("prefabName", cleanName);
            prefabJson.put("prefabVersion", PrefabCodec.PREFAB_VERSION);

            File prefabFile = prefabFile(cleanName);
            AtomicFiles.writeUtf8Atomically(prefabFile.toPath(), prefabJson.toString(2));
            // Escritas rapidas no mesmo segundo preservam mtime: invalida o cache explicitamente.
            invalidatePrefabCache(cleanName);
            propagateChanges(cleanName);

            IgnisLogger.info("Prefab salvo com sucesso: " + prefabFile.getName());
            return true;
        } catch (Exception e) {
            IgnisLogger.error("Falha ao salvar prefab " + cleanName + ": " + e.getMessage(), e);
            return false;
        }
    }

    public GameObject instantiatePrefab(String prefabName) {
        return instantiatePrefab(prefabName, -1, -1);
    }

    public GameObject instantiatePrefab(String prefabName, double x, double y) {
        List<GameObject> tree = instantiatePrefabTree(prefabName, x, y);
        return tree.isEmpty() ? null : tree.get(0);
    }

    /**
     * Instancia o prefab e toda a sua subarvore de filhos ({@code children}),
     * retornando o objeto raiz na posicao 0 seguido dos descendentes.
     */
    public List<GameObject> instantiatePrefabTree(String prefabName, double x, double y) {
        if (prefabName == null || prefabName.trim().isEmpty()) {
            return PrefabCodec.emptyChildren();
        }
        File prefabFile = prefabFile(prefabName);
        if (!prefabFile.exists()) {
            IgnisLogger.error("Prefab not found: " + prefabName);
            return PrefabCodec.emptyChildren();
        }
        try {
            JSONObject prefabJson = prefabJson(prefabFile);
            List<GameObject> tree = PrefabCodec.deserializeTree(prefabJson, game, scriptManager, x, y);
            if (!tree.isEmpty()) {
                GameObject root = tree.get(0);
                PrefabLink link = new PrefabLink(prefabName);
                if (x >= 0) {
                    link.setOverride("x");
                }
                if (y >= 0) {
                    link.setOverride("y");
                }
                root.setPrefabLink(link);
            }
            return tree;
        } catch (Exception e) {
            IgnisLogger.error("Failed to instantiate prefab: " + e.getMessage(), e);
            return PrefabCodec.emptyChildren();
        }
    }

    /**
     * Propaga alteracoes do prefab base para instancias vivas preservando overrides.
     */
    public void propagateChanges(String prefabName) {
        if (game == null || game.getEntities() == null || prefabName == null) {
            return;
        }
        File prefabFile = prefabFile(prefabName);
        if (!prefabFile.exists()) {
            return;
        }
        try {
            // Propagacao explicita sempre reler do disco mesmo com mtime inalterado.
            invalidatePrefabCache(prefabName);
            JSONObject prefabJson = prefabJson(prefabFile);

            for (GameObject obj : game.getEntities()) {
                if (obj.isPrefabInstance() && prefabName.equals(obj.getPrefabLink().getPrefabName())) {
                    PrefabLink link = obj.getPrefabLink();
                    PrefabPropertyRegistry.applyNonOverriddenRootProperties(obj, link, prefabJson);
                    PrefabCodec.applyComponentsFromPrefab(obj, link, prefabJson, true);
                }
            }
        } catch (Exception e) {
            IgnisLogger.error("Failed to propagate prefab changes: " + e.getMessage(), e);
        }
    }

    /**
     * Promove o estado da instancia para o arquivo base do prefab e limpa overrides.
     */
    public boolean applyOverridesToPrefab(GameObject instance) {
        if (instance == null || !instance.isPrefabInstance()) {
            return false;
        }
        String prefabName = instance.getPrefabLink().getPrefabName();
        boolean saved = savePrefab(instance, prefabName);
        if (saved) {
            instance.getPrefabLink().clearAllOverrides();
        }
        return saved;
    }

    /**
     * Reverte toda a instancia ao estado base do prefab sem gerar novos overrides.
     */
    public boolean revertInstanceToPrefab(GameObject instance) {
        if (instance == null || !instance.isPrefabInstance()) {
            return false;
        }
        String prefabName = instance.getPrefabLink().getPrefabName();
        File prefabFile = prefabFile(prefabName);
        if (!prefabFile.exists()) {
            return false;
        }
        try {
            invalidatePrefabCache(prefabName);
            JSONObject json = prefabJson(prefabFile);
            PrefabPropertyRegistry.applyAllRootProperties(instance, json);
            PrefabCodec.applyComponentsFromPrefab(instance, null, json, false);
            instance.getPrefabLink().clearAllOverrides();
            return true;
        } catch (Exception e) {
            IgnisLogger.error("Failed to revert prefab instance: " + e.getMessage(), e);
            return false;
        }
    }

    /**
     * Reverte uma propriedade especifica (raiz ou {@code component:<Tipo>.<campo>}).
     * Retorna {@code false} para chave desconhecida ou ausente sem remover overrides.
     */
    public boolean revertProperty(GameObject instance, String propertyName) {
        if (instance == null || !instance.isPrefabInstance()
                || !PrefabPropertyRegistry.isSupported(propertyName)) {
            return false;
        }
        String prefabName = instance.getPrefabLink().getPrefabName();
        File prefabFile = prefabFile(prefabName);
        if (!prefabFile.exists()) {
            return false;
        }
        try {
            invalidatePrefabCache(prefabName);
            JSONObject json = prefabJson(prefabFile);
            boolean applied = PrefabPropertyRegistry.revertSingleProperty(instance, json, propertyName);
            if (!applied) {
                return false;
            }
            instance.getPrefabLink().removeOverride(propertyName);
            return true;
        } catch (Exception e) {
            IgnisLogger.error("Failed to revert property: " + e.getMessage(), e);
            return false;
        }
    }

    public List<String> listPrefabs() {
        List<String> prefabs = new ArrayList<>();
        if (prefabsFolder.exists() && prefabsFolder.isDirectory()) {
            File[] files = prefabsFolder.listFiles((dir, name) -> name.endsWith(".prefab.json"));
            if (files != null) {
                for (File file : files) {
                    prefabs.add(file.getName().replace(".prefab.json", ""));
                }
            }
        }
        return prefabs;
    }

    public boolean deletePrefab(String prefabName) {
        if (prefabName == null || prefabName.trim().isEmpty()) {
            return false;
        }
        File prefabFile = prefabFile(prefabName);
        if (prefabFile.exists()) {
            invalidatePrefabCache(prefabName);
            return prefabFile.delete();
        }
        return false;
    }

    public boolean prefabExists(String prefabName) {
        if (prefabName == null || prefabName.trim().isEmpty()) {
            return false;
        }
        return prefabFile(prefabName).exists();
    }

    public File getPrefabsFolder() {
        return prefabsFolder;
    }

    private JSONObject prefabJson(File prefabFile) throws IOException {
        String key = prefabFile.getPath();
        long stamp = prefabFile.lastModified();
        CachedPrefab cached = prefabCache.get(key);
        if (cached != null && cached.lastModified == stamp) {
            return cached.json;
        }
        JSONObject parsed = new JSONObject(Files.readString(prefabFile.toPath(), StandardCharsets.UTF_8));
        prefabCache.put(key, new CachedPrefab(parsed, stamp));
        return parsed;
    }

    private void invalidatePrefabCache(String prefabName) {
        prefabCache.remove(prefabFile(prefabName).getPath());
    }

    private File prefabFile(String prefabName) {
        return new File(prefabsFolder, sanitizeName(prefabName) + ".prefab.json");
    }

    private static String sanitizeName(String prefabName) {
        return prefabName.trim().replaceAll("[^a-zA-Z0-9_-]", "_");
    }
}
