package com.ignis.core;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class GameTickEntityMutationTest {
    private static class CountingObject extends GameObject {
        private int ticks;
        private Runnable onTick;

        CountingObject(String name, Game game) {
            super(name, game, 0, 0, 16, 16);
        }

        @Override
        public void tick() {
            ticks++;
            if (onTick != null) onTick.run();
        }
    }

    @Test
    void removingSelfDuringTickDoesNotSkipTheNextObject() {
        Game game = new Game();
        CountingObject first = new CountingObject("first", game);
        CountingObject second = new CountingObject("second", game);
        first.onTick = () -> game.removeEntity(first);
        game.addEntity(first);
        game.addEntity(second);
        game.playWorldWithPreparedScripts();

        game.tick();

        assertEquals(1, first.ticks);
        assertEquals(1, second.ticks);
        game.stopWorld();
    }

    @Test
    void newlyAddedObjectStartsOnTheNextTick() {
        Game game = new Game();
        CountingObject spawner = new CountingObject("spawner", game);
        CountingObject child = new CountingObject("child", game);
        spawner.onTick = () -> {
            if (spawner.ticks == 1) game.addEntity(child);
        };
        game.addEntity(spawner);
        game.playWorldWithPreparedScripts();

        game.tick();
        assertEquals(0, child.ticks);
        game.tick();
        assertEquals(1, child.ticks);
        game.stopWorld();
    }
}
