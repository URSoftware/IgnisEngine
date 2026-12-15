package com.ignis.core;

import com.ignis.core.ui.UILabel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class PlayStopRestorationTest {

    @TempDir
    Path projectFolder;

    @Test
    void stopWorldRestoresCanvasComponentAuthoredEntitiesTransformColliderAndPrefabOverrides() {
        Game game = new Game();
        PrefabManager prefabs = new PrefabManager(projectFolder.toFile(), game, null);
        game.setPrefabManager(prefabs);

        GameObject template = new GameObject("Hero", game, 10, 20, 32, 32);
        template.setRotation(15.0);
        template.setTag("hero");
        template.setLayer("Actors");
        assertTrue(prefabs.savePrefab(template, "Hero"));

        GameObject hero = prefabs.instantiatePrefab("Hero", 100, 200);
        hero.setZIndex(3);
        ColliderComponent heroCollider = new ColliderComponent();
        heroCollider.setFriction(0.6);
        hero.addComponent(heroCollider);
        game.addEntity(hero);

        GameObject hudOwner = new GameObject("HUD", game, 0, 0, 100, 100);
        CanvasComponent canvasComp = new CanvasComponent();
        canvasComp.setSortingOrder(4);
        canvasComp.setCanvasVisible(true);
        UILabel label = canvasComp.addLabel("HP: 100", 20, 20);
        hudOwner.addComponent(canvasComp);
        game.addEntity(hudOwner);

        GameObject removableProp = new GameObject("Crate", game, 300, 300, 32, 32);
        ColliderComponent crateCollider = new ColliderComponent();
        removableProp.addComponent(crateCollider);
        game.addEntity(removableProp);

        int collidersBeforePlay = game.getCollisionManager().getColliders().size();
        assertTrue(collidersBeforePlay >= 2);
        assertFalse(hero.getPrefabLink().isOverridden("rotation"));
        assertTrue(hero.getPrefabLink().isOverridden("zIndex"));

        game.playWorldWithPreparedScripts();

        // Simula mutacoes pesadas durante Play: UI alterada, prefab movido/rotacionado,
        // componente transitorio adicionado, objeto autoral removido e spawn de runtime.
        label.setText("HP: 0");
        canvasComp.addButton("Respawn", 40, 80, null);
        canvasComp.setCanvasVisible(false);
        canvasComp.setSortingOrder(99);

        hero.setRotation(270.0);
        hero.setTag("mutant");
        hero.setVisible(false);
        hero.addComponent(new HealthComponent());

        game.removeEntity(removableProp);
        game.instantiatePrefab("Hero", 500, 500);
        game.tick();

        game.stopWorld();

        assertEquals(3, game.getEntities().size());
        assertTrue(game.getEntities().contains(removableProp), "entidade autoral destruida em Play deve voltar no Stop");
        assertEquals(collidersBeforePlay, game.getCollisionManager().getColliders().size());
        assertNull(hero.getComponent(HealthComponent.class),
                "componente adicionado em Play nao deve permanecer em EDITING");

        assertEquals(15.0, hero.getRotation());
        assertEquals("hero", hero.getTag());
        assertTrue(hero.isVisible());
        assertEquals(100.0, hero.getX());
        assertEquals(200.0, hero.getY());
        assertTrue(hero.getPrefabLink().isOverridden("x"));
        assertTrue(hero.getPrefabLink().isOverridden("y"));
        assertTrue(hero.getPrefabLink().isOverridden("zIndex"));
        assertFalse(hero.getPrefabLink().isOverridden("rotation"),
                "mutacoes de Play nao devem contaminar overrides do PrefabLink");
        assertFalse(hero.getPrefabLink().isOverridden("tag"));
        assertFalse(hero.getPrefabLink().isOverridden("visible"));

        assertTrue(canvasComp.isCanvasVisible());
        assertEquals(4, canvasComp.getSortingOrder());
        assertEquals(1, canvasComp.getCanvas().getChildren().size(),
                "widgets temporarios criados no CanvasComponent durante Play devem ser removidos no Stop");
        UILabel restoredLabel = (UILabel) canvasComp.getCanvas().getChildren().get(0);
        assertEquals("HP: 100", restoredLabel.getText());
    }
}
