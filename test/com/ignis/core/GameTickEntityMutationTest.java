package com.ignis.core;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GameTickEntityMutationTest {

    private static final class CountingObject extends GameObject {
        int ticks;
        Runnable onTick;

        CountingObject(String name, Game game) {
            super(name, game, 0, 0, 16, 16);
        }

        @Override
        public void tick() {
            ticks++;
            if (onTick != null) {
                onTick.run();
            }
        }
    }

    private static final class DetachSpyComponent extends Component {
        final AtomicInteger detachCount = new AtomicInteger();

        @Override
        public void onDetach() {
            detachCount.incrementAndGet();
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
        assertEquals(1, game.getEntities().size());
        game.stopWorld();
    }

    @Test
    void newlyAddedObjectStartsOnTheNextTick() {
        Game game = new Game();
        CountingObject spawner = new CountingObject("spawner", game);
        CountingObject child = new CountingObject("child", game);
        spawner.onTick = () -> {
            if (spawner.ticks == 1) {
                game.addEntity(child);
            }
        };
        game.addEntity(spawner);
        game.playWorldWithPreparedScripts();

        game.tick();
        assertEquals(0, child.ticks);
        game.tick();
        assertEquals(1, child.ticks);
        game.stopWorld();
    }

    @Test
    void destructionCleansComponentsAndEventsOnceAcrossDuplicateRemovals() {
        Game game = new Game();
        CountingObject victim = new CountingObject("victim", game);
        DetachSpyComponent spy = new DetachSpyComponent();
        victim.addComponent(spy);
        AtomicInteger delivered = new AtomicInteger();
        IgnisScript listener = new IgnisScript() {
            @Override
            public void update(float dt) {
            }

            @Override
            public void onDetach() {
                spy.detachCount.incrementAndGet();
            }
        };
        victim.addComponent(listener);
        game.getSignalBus().connectGlobal(listener, "ping", payload -> delivered.incrementAndGet());

        victim.onTick = () -> {
            game.removeEntity(victim);
            game.removeEntity(victim);
        };
        game.addEntity(victim);
        game.playWorldWithPreparedScripts();

        game.tick();
        // Enfileira e drena o sinal ainda em PLAYING (antes de stopWorld) para provar
        // que removeEntity desconectou o listener e nao apenas pulou sinais em EDITING.
        game.getSignalBus().enqueueGlobal("ping", "x");
        game.tick();
        game.stopWorld();

        // 1 detach no DetachSpyComponent + 1 detach no listener = 2 no total (nunca 4).
        assertEquals(2, spy.detachCount.get());
        assertEquals(0, delivered.get());
    }
}
