package com.ignis.core;

import org.junit.jupiter.api.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class GameLoopLifecycleTest {
    private static final class BlockingGame extends Game {
        private final CountDownLatch enteredTick = new CountDownLatch(1);
        private final CountDownLatch releaseTick = new CountDownLatch(1);
        private final AtomicInteger simultaneousTicks = new AtomicInteger();
        private final AtomicInteger maximumTicks = new AtomicInteger();

        @Override
        public synchronized void tick() {
            int active = simultaneousTicks.incrementAndGet();
            maximumTicks.accumulateAndGet(active, Math::max);
            enteredTick.countDown();
            try {
                assertTrue(releaseTick.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                simultaneousTicks.decrementAndGet();
            }
        }

        @Override
        public synchronized void render() {
        }
    }

    @Test
    void duplicateStartDoesNotCreateAnotherLoopAndStopReleasesGameMonitor() throws Exception {
        BlockingGame game = new BlockingGame();
        GameLoop loop = new GameLoop(game);
        loop.start();
        assertTrue(game.enteredTick.await(3, TimeUnit.SECONDS));
        java.lang.reflect.Field threadField = GameLoop.class.getDeclaredField("thread");
        threadField.setAccessible(true);
        Thread firstThread = (Thread) threadField.get(loop);
        try {
            loop.start();
            assertSame(firstThread, threadField.get(loop));
            assertEquals(1, game.maximumTicks.get());
        } finally {
            game.releaseTick.countDown();
            loop.stop();
        }
        assertFalse(loop.isRunning());
    }

    @Test
    void gameStopSignalsLoopWhileTickStillOwnsGameMonitor() throws Exception {
        BlockingGame game = new BlockingGame();
        java.lang.reflect.Field loopField = Game.class.getDeclaredField("loop");
        loopField.setAccessible(true);
        GameLoop loop = (GameLoop) loopField.get(game);
        game.start();
        assertTrue(game.enteredTick.await(3, TimeUnit.SECONDS));

        Thread stopper = new Thread(game::stop);
        stopper.start();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
        try {
            while (loop.isRunning() && System.nanoTime() < deadline) Thread.onSpinWait();
            assertFalse(loop.isRunning(), "stop precisa sinalizar sem esperar o monitor de Game");
        } finally {
            game.releaseTick.countDown();
            stopper.join(3000);
        }
        assertFalse(stopper.isAlive());
    }
}
