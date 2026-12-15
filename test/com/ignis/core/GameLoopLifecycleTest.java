package com.ignis.core;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class GameLoopLifecycleTest {

    private static final class BlockingGame extends Game {
        final CountDownLatch enteredTick = new CountDownLatch(1);
        final CountDownLatch releaseTick = new CountDownLatch(1);
        final AtomicInteger simultaneousTicks = new AtomicInteger();
        final AtomicInteger maximumTicks = new AtomicInteger();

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
    void duplicateStartIsIdempotentAndRunsSingleLoop() throws Exception {
        BlockingGame game = new BlockingGame();
        GameLoop loop = new GameLoop(game);
        loop.start();
        assertTrue(game.enteredTick.await(3, TimeUnit.SECONDS));

        Thread firstThread = loop.activeThread();
        assertNotNull(firstThread);
        try {
            loop.start();
            assertSame(firstThread, loop.activeThread());
            assertEquals(1, game.maximumTicks.get());
        } finally {
            game.releaseTick.countDown();
            loop.stop();
        }
        assertFalse(loop.isRunning());
    }

    @Test
    void stopSignalsLoopWhileTickOwnsGameMonitor() throws Exception {
        BlockingGame game = new BlockingGame();
        game.start();
        assertTrue(game.enteredTick.await(3, TimeUnit.SECONDS));

        Thread stopper = new Thread(game::stop, "test-stopper");
        stopper.start();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        try {
            // Game.stop() precisa sinalizar o loop mesmo com Game.tick() segurando o monitor.
            while (game.isLoopRunning() && System.nanoTime() < deadline) {
                Thread.onSpinWait();
            }
            assertFalse(game.isLoopRunning(), "stop deve sinalizar loop sem aguardar monitor de Game");
        } finally {
            game.releaseTick.countDown();
            stopper.join(3000);
        }
        assertFalse(stopper.isAlive());
    }

    @Test
    void immediateRestartWaitsForStoppingThreadBeforeStartingNewThread() throws Exception {
        CountDownLatch enteredFirstTick = new CountDownLatch(1);
        CountDownLatch releaseFirstTick = new CountDownLatch(1);
        CountDownLatch enteredSecondRun = new CountDownLatch(1);
        AtomicInteger tickCount = new AtomicInteger();

        LoopTarget target = new LoopTarget() {
            @Override
            public void tick() {
                int current = tickCount.incrementAndGet();
                if (current == 1) {
                    enteredFirstTick.countDown();
                    try {
                        releaseFirstTick.await(3, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                } else {
                    enteredSecondRun.countDown();
                }
            }

            @Override
            public void render() {
            }

            @Override
            public int getFpsCap() {
                return 60;
            }
        };

        GameLoop loop = new GameLoop(target, 60.0, 2_000L);
        loop.start();
        assertTrue(enteredFirstTick.await(3, TimeUnit.SECONDS));
        Thread firstThread = loop.activeThread();

        // Inicia parada em outra thread sem bloquear o caller e pede start logo apos.
        Thread stopper = new Thread(loop::stop, "async-stopper");
        stopper.start();

        CountDownLatch restarterEntered = new CountDownLatch(1);
        AtomicReference<Thread> restartedThread = new AtomicReference<>();
        Thread restarter = new Thread(() -> {
            restarterEntered.countDown();
            loop.start();
            restartedThread.set(loop.activeThread());
        }, "async-restarter");

        long waitStart = System.nanoTime();
        while (loop.isRunning() && (System.nanoTime() - waitStart) < TimeUnit.SECONDS.toNanos(2)) {
            Thread.onSpinWait();
        }
        assertFalse(loop.isRunning());
        restarter.start();
        assertTrue(restarterEntered.await(3, TimeUnit.SECONDS));

        // Aguarda restarter entrar em espera dentro de loop.start() antes de liberar firstThread.
        long blockDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (restarter.getState() != Thread.State.WAITING
                && restarter.getState() != Thread.State.TIMED_WAITING
                && restarter.getState() != Thread.State.BLOCKED
                && System.nanoTime() < blockDeadline) {
            Thread.onSpinWait();
        }
        assertEquals(1, enteredSecondRun.getCount(),
                "segunda execucao nao pode comecar enquanto a primeira thread ainda nao terminou");

        releaseFirstTick.countDown();
        stopper.join(3000);
        restarter.join(3000);

        try {
            assertFalse(stopper.isAlive());
            assertFalse(restarter.isAlive());
            assertTrue(enteredSecondRun.await(3, TimeUnit.SECONDS));
            assertNotNull(restartedThread.get());
            assertNotSame(firstThread, restartedThread.get());
            assertTrue(loop.isRunning());
        } finally {
            loop.stop();
        }
        assertFalse(loop.isRunning());
    }

    @Test
    void interruptingLoopThreadUpdatesIsRunningToFalse() throws Exception {
        CountDownLatch enteredTick = new CountDownLatch(1);
        AtomicBoolean sawInterrupt = new AtomicBoolean(false);
        LoopTarget target = new LoopTarget() {
            @Override
            public void tick() {
                enteredTick.countDown();
            }

            @Override
            public void render() {
            }

            @Override
            public int getFpsCap() {
                return 60;
            }
        };

        GameLoop loop = new GameLoop(target, 60.0, 2_000L);
        loop.start();
        assertTrue(enteredTick.await(3, TimeUnit.SECONDS));

        Thread loopThread = loop.activeThread();
        assertNotNull(loopThread);
        loopThread.interrupt();
        loopThread.join(3000);

        sawInterrupt.set(!loopThread.isAlive());
        assertTrue(sawInterrupt.get());
        assertFalse(loop.isRunning());
    }
}
