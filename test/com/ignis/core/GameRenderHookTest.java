package com.ignis.core;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameRenderHookTest {

    @Test
    void repaintAndMutationsNotifyRenderListenerEvenWhenAwtRepaintIsSuppressed() {
        Game game = new Game();
        game.setSuppressAwtRepaint(true);
        AtomicInteger notifications = new AtomicInteger(0);
        game.setRenderRequestListener(notifications::incrementAndGet);

        long v0 = game.getRenderVersion();
        game.repaint();
        assertTrue(game.getRenderVersion() > v0);
        assertEquals(1, notifications.get());

        Square sq = new Square("Box", game, 0, 0, 32, 32);
        game.addEntity(sq);
        game.setShowGrid(true);
        game.removeEntity(sq);
        assertTrue(notifications.get() >= 4);
    }

    @Test
    void detectsActiveEditorPreviewOnlyWhenVisibleParticleOrAnimationControllerExists() {
        Game game = new Game();
        assertFalse(game.hasActiveEditorPreview());

        Square staticBox = new Square("Static", game, 0, 0, 32, 32);
        AnimationComponent emptyAnim = new AnimationComponent();
        staticBox.addComponent(emptyAnim);
        game.addEntity(staticBox);
        assertFalse(game.hasActiveEditorPreview());

        ParticleEmitter emitter = new ParticleEmitter();
        emitter.setName("Sparks");
        emitter.setGame(game);
        game.addEntity(emitter);
        assertTrue(game.hasActiveEditorPreview());

        emitter.setVisible(false);
        assertFalse(game.hasActiveEditorPreview());
    }
}
