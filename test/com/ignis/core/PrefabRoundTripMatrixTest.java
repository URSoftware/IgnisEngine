package com.ignis.core;

import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Matriz de round-trip, escrita atomica e retrocompatibilidade v1.0/v2.0 de Prefabs.
 */
class PrefabRoundTripMatrixTest {

    @TempDir
    Path projectFolder;

    private static final class BrokenSubclass extends GameObject {
        BrokenSubclass(String name, Game game) {
            super(name, game, 0, 0, 32, 32);
        }

        @Override
        public JSONObject saveProperties() {
            throw new IllegalStateException("falha simulada durante serializacao do prefab");
        }
    }

    @Test
    void roundTripMatrixPreservesMetadataComponentsUiAndHierarchy() {
        Game game = new Game();
        PrefabManager manager = new PrefabManager(projectFolder.toFile(), game, null);

        GameObject root = new GameObject("Hero", game, 40, 50, 48, 64);
        root.setTag("player");
        root.setLayer("Actors");
        root.setZIndex(5);
        root.setVisible(false);
        root.setRotation(15.0);

        ColliderComponent collider = new ColliderComponent();
        collider.setShape("Box");
        collider.setFriction(0.8);
        collider.setBounciness(0.25);
        collider.setTrigger(true);
        root.addComponent(collider);

        CanvasComponent canvas = new CanvasComponent();
        canvas.setSortingOrder(9);
        canvas.addLabel("HP: 100", 12, 16);
        root.addComponent(canvas);

        GameObject child = new GameObject("Sword", game, 60, 55, 16, 16);
        child.setTag("weapon");
        child.setLayer("Foreground");
        child.setParent(root);

        game.addEntity(root);
        game.addEntity(child);

        assertTrue(manager.savePrefab(root, "HeroTree"));

        List<GameObject> spawned = manager.instantiatePrefabTree("HeroTree", 120, 200);
        assertEquals(2, spawned.size());

        GameObject cloneRoot = spawned.get(0);
        GameObject cloneChild = spawned.get(1);

        assertNotEquals(root.getId(), cloneRoot.getId());
        assertNotEquals(child.getId(), cloneChild.getId());
        assertEquals(120.0, cloneRoot.getX());
        assertEquals(200.0, cloneRoot.getY());
        assertEquals("player", cloneRoot.getTag());
        assertEquals("Actors", cloneRoot.getLayer());
        assertEquals(5, cloneRoot.getZIndex());
        assertFalse(cloneRoot.isVisible());

        ColliderComponent cloneCollider = cloneRoot.getComponent(ColliderComponent.class);
        assertNotNull(cloneCollider);
        assertEquals(0.8, cloneCollider.getFriction(), 0.0001);
        assertEquals(0.25, cloneCollider.getBounciness(), 0.0001);
        assertTrue(cloneCollider.isTrigger());

        CanvasComponent cloneCanvas = cloneRoot.getComponent(CanvasComponent.class);
        assertNotNull(cloneCanvas);
        assertEquals(9, cloneCanvas.getSortingOrder());
        assertEquals(1, cloneCanvas.getCanvas().getChildren().size());

        assertSame(cloneRoot, cloneChild.getParent());
        assertEquals("weapon", cloneChild.getTag());
        assertEquals("Foreground", cloneChild.getLayer());
    }

    @Test
    void readsLegacyV1PrefabFormatCleanly() throws Exception {
        Path prefabs = projectFolder.resolve("prefabs");
        Files.createDirectories(prefabs);
        Files.writeString(prefabs.resolve("LegacyBox.prefab.json"), """
                {
                  "prefabName": "LegacyBox",
                  "prefabVersion": "1.0",
                  "type": "Square",
                  "name": "LegacyBox",
                  "spritePath": "textures/legacy.png",
                  "transform": { "x": 12.0, "y": 24.0, "width": 40, "height": 40, "rotation": 45.0 }
                }
                """);

        Game game = new Game();
        PrefabManager manager = new PrefabManager(projectFolder.toFile(), game, null);
        GameObject instance = manager.instantiatePrefab("LegacyBox");

        assertNotNull(instance);
        assertEquals(12.0, instance.getX());
        assertEquals(45.0, instance.getRotation());
        assertEquals("textures/legacy.png", instance.getSpritePath());
    }

    @Test
    void failedAtomicSavePreservesPreviousBytesAndLeavesNoTempFiles() throws Exception {
        Game game = new Game();
        PrefabManager manager = new PrefabManager(projectFolder.toFile(), game, null);

        GameObject valid = new GameObject("Orb", game, 0, 0, 32, 32);
        assertTrue(manager.savePrefab(valid, "Orb"));
        Path target = projectFolder.resolve("prefabs/Orb.prefab.json");
        byte[] previousBytes = Files.readAllBytes(target);

        BrokenSubclass broken = new BrokenSubclass("Orb", game);
        assertFalse(manager.savePrefab(broken, "Orb"));
        assertArrayEquals(previousBytes, Files.readAllBytes(target));

        try (var entries = Files.list(target.getParent())) {
            assertEquals(1, entries.count(), "nao deve sobrar arquivo .tmp apos falha ou sucesso");
        }
    }

    @Test
    void componentPropertyCanBePropagatedAndRevertedSelectively() {
        Game game = new Game();
        PrefabManager manager = newManagerWithGame(game);

        GameObject source = new GameObject("Crate", game, 0, 0, 32, 32);
        ColliderComponent sourceCol = new ColliderComponent();
        sourceCol.setFriction(0.4);
        source.addComponent(sourceCol);
        assertTrue(manager.savePrefab(source, "Crate"));

        GameObject instance = manager.instantiatePrefab("Crate");
        game.addEntity(instance);
        ColliderComponent instCol = instance.getComponent(ColliderComponent.class);
        assertNotNull(instCol);

        // Simula edicao local no componente + registro de override qualificado.
        instCol.setFriction(0.9);
        String frictionKey = PrefabPropertyRegistry.componentKey("ColliderComponent", "friction");
        instance.notifyOverride(frictionKey);

        sourceCol.setFriction(0.2);
        assertTrue(manager.savePrefab(source, "Crate"));
        assertEquals(0.9, instCol.getFriction(), 0.0001, "override local do componente preservado");

        assertTrue(manager.revertProperty(instance, frictionKey));
        assertEquals(0.2, instCol.getFriction(), 0.0001, "reversao restaura campo do componente");
        assertFalse(instance.getPrefabLink().isOverridden(frictionKey));
    }

    @Test
    void instantiatesPrefabAtNegativeWorldCoordinatesAndTracksOverrides() {
        Game game = new Game();
        PrefabManager manager = newManagerWithGame(game);
        GameObject source = new GameObject("Marker", game, 25, 35, 32, 32);
        assertTrue(manager.savePrefab(source, "Marker"));

        GameObject spawned = manager.instantiatePrefab("Marker", -120.0, -45.0);
        assertNotNull(spawned);
        assertEquals(-120.0, spawned.getX());
        assertEquals(-45.0, spawned.getY());
        assertTrue(spawned.getPrefabLink().isOverridden("x"));
        assertTrue(spawned.getPrefabLink().isOverridden("y"));
    }

    private PrefabManager newManagerWithGame(Game game) {
        return new PrefabManager(projectFolder.toFile(), game, null);
    }
}
