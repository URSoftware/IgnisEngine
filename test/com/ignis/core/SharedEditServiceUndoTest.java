package com.ignis.core;

import com.ignis.editor.fx.UndoManager;
import com.ignis.mcp.IgnisToolRegistry;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class SharedEditServiceUndoTest {

    @TempDir
    Path projectFolder;

    @Test
    void mcpAndGuiServicesRecordReversibleUndoRedoAndMarkProjectDirty() throws Exception {
        Game game = new Game();
        PrefabManager prefabs = new PrefabManager(projectFolder.toFile(), game, null);
        game.setPrefabManager(prefabs);

        GameObject template = new GameObject("Crate", game, 10, 20, 32, 32);
        template.setTag("prop");
        assertTrue(prefabs.savePrefab(template, "Crate"));

        UndoManager undo = new UndoManager();
        AtomicInteger dirtySignals = new AtomicInteger();
        AtomicInteger refreshes = new AtomicInteger();

        IgnisToolRegistry registry = new IgnisToolRegistry(projectFolder.toFile());
        registry.attachLiveEditor(
                game,
                () -> { },
                () -> { },
                refreshes::incrementAndGet,
                () -> ProjectSaveResult.success(null),
                null,
                () -> { },
                undo::push,
                dirtySignals::incrementAndGet);

        String instOut = registry.get("instantiate_prefab").handler.execute(
                new JSONObject().put("prefabName", "Crate").put("x", 100.0).put("y", 200.0));
        assertFalse(IgnisToolRegistry.isFailureResult(instOut), instOut);
        assertEquals(1, game.getEntities().size());
        GameObject crate = game.getEntities().get(0);
        String originalName = crate.getName();

        String renameOut = registry.get("rename_object").handler.execute(
                new JSONObject().put("name", originalName).put("newName", "CrateA"));
        assertFalse(IgnisToolRegistry.isFailureResult(renameOut), renameOut);
        assertEquals("CrateA", crate.getName());

        String txOut = registry.get("set_object_transform").handler.execute(
                new JSONObject().put("name", "CrateA").put("x", 450.0).put("rotation", 90.0));
        assertFalse(IgnisToolRegistry.isFailureResult(txOut), txOut);
        assertEquals(450.0, crate.getX());
        assertTrue(crate.getPrefabLink().isOverridden("rotation"));

        String revertOut = registry.get("revert_prefab_instance").handler.execute(
                new JSONObject().put("objectName", "CrateA"));
        assertFalse(IgnisToolRegistry.isFailureResult(revertOut), revertOut);
        assertEquals(10.0, crate.getX());
        assertFalse(crate.getPrefabLink().isOverridden("rotation"));

        String unpackOut = registry.get("unpack_prefab_instance").handler.execute(
                new JSONObject().put("objectName", "CrateA"));
        assertFalse(IgnisToolRegistry.isFailureResult(unpackOut), unpackOut);
        assertFalse(crate.isPrefabInstance());

        assertTrue(dirtySignals.get() >= 5);
        assertTrue(refreshes.get() >= 5);

        // Desfaz unpack -> restaura vinculo de prefab.
        undo.undo();
        assertTrue(crate.isPrefabInstance());

        // Desfaz revert -> restaura transform 450 e override rotation.
        undo.undo();
        assertEquals(450.0, crate.getX());
        assertEquals(90.0, crate.getRotation());
        assertTrue(crate.getPrefabLink().isOverridden("rotation"));

        // Desfaz transform -> volta a 100 e rotation 0 (sem override de rotation).
        undo.undo();
        assertEquals(100.0, crate.getX());
        assertEquals(0.0, crate.getRotation());
        assertFalse(crate.getPrefabLink().isOverridden("rotation"));

        // Desfaz rename -> volta ao nome original.
        undo.undo();
        assertEquals(originalName, crate.getName());

        // Desfaz instantiate -> remove da cena.
        undo.undo();
        assertTrue(game.getEntities().isEmpty());

        // Redo completo das 5 operacoes restaura tudo na ordem exata.
        undo.redo(); // instantiate
        undo.redo(); // rename
        undo.redo(); // transform
        assertEquals(1, game.getEntities().size());
        assertEquals("CrateA", crate.getName());
        assertEquals(450.0, crate.getX());
        assertTrue(crate.getPrefabLink().isOverridden("rotation"));

        undo.redo(); // revert
        assertEquals(10.0, crate.getX());
        assertFalse(crate.getPrefabLink().isOverridden("rotation"));

        undo.redo(); // unpack
        assertFalse(crate.isPrefabInstance());
    }

    @Test
    void prefabRevertPropertyUndoRestoresComponentStateAndOverrides() {
        Game game = new Game();
        PrefabManager prefabs = new PrefabManager(projectFolder.toFile(), game, null);
        game.setPrefabManager(prefabs);

        GameObject template = new GameObject("Crate", game, 0, 0, 32, 32);
        ColliderComponent tmplCol = new ColliderComponent();
        tmplCol.setFriction(0.2);
        template.addComponent(tmplCol);
        assertTrue(prefabs.savePrefab(template, "Crate"));

        GameObject instance = prefabs.instantiatePrefab("Crate");
        game.addEntity(instance);
        ColliderComponent instCol = instance.getComponent(ColliderComponent.class);
        assertNotNull(instCol);
        instCol.setFriction(0.95);
        String key = PrefabPropertyRegistry.componentKey("ColliderComponent", "friction");
        instance.notifyOverride(key);

        UndoManager undo = new UndoManager();
        PrefabEditService service = new PrefabEditService(game, prefabs, undo::push, () -> { });
        PrefabEditService.OperationResult res = service.revertProperty(instance, key);
        assertTrue(res.ok);
        assertEquals(0.2, instCol.getFriction(), 0.0001);
        assertFalse(instance.getPrefabLink().isOverridden(key));

        undo.undo();
        assertEquals(0.95, instCol.getFriction(), 0.0001,
                "Undo de revertProperty deve restaurar valor do componente");
        assertTrue(instance.getPrefabLink().isOverridden(key));

        undo.redo();
        assertEquals(0.2, instCol.getFriction(), 0.0001);
        assertFalse(instance.getPrefabLink().isOverridden(key));
    }

    @Test
    void deleteObjectUndoRestoresEntityAndOrder() {
        Game game = new Game();
        Square first = new Square("First", game, 0, 0, 32, 32);
        Square second = new Square("Second", game, 40, 0, 32, 32);
        game.addEntity(first);
        game.addEntity(second);

        UndoManager undo = new UndoManager();
        SceneEditService service = new SceneEditService(game, undo::push, () -> { });

        SceneEditService.OperationResult deleted = service.deleteObject("First");
        assertTrue(deleted.ok);
        assertTrue(deleted.message.startsWith("Objeto removido"));
        assertEquals(1, game.getEntities().size());
        assertSame(second, game.getEntities().get(0));

        undo.undo();
        assertEquals(2, game.getEntities().size());
        assertSame(first, game.getEntities().get(0));
        assertSame(second, game.getEntities().get(1));

        undo.redo();
        assertEquals(1, game.getEntities().size());
        assertSame(second, game.getEntities().get(0));
    }
}
