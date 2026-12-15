package com.ignis.mcp;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class IgnisMcpBridgeTest {

    @Test
    void expiredQueuedActionCannotMutateAfterTimeout() {
        AtomicReference<Runnable> queued = new AtomicReference<>();
        AtomicInteger mutations = new AtomicInteger();

        assertThrows(TimeoutException.class, () -> IgnisMcpBridge.runOnFxThread(
                mutations::incrementAndGet, () -> false, queued::set, 20));
        queued.get().run();
        assertEquals(0, mutations.get());
    }

    @Test
    void startedActionFinishesBeforeRequestReturnsEvenWhenQueueDeadlinePasses() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        FutureTask<Integer> request = new FutureTask<>(() -> IgnisMcpBridge.runOnFxThread(() -> {
            started.countDown();
            try {
                if (!release.await(3, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("not released");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
            return 42;
        }, () -> false, task -> new Thread(task, "fake-fx").start(), 20));

        Thread worker = new Thread(request, "mcp-request");
        worker.start();
        try {
            assertTrue(started.await(3, TimeUnit.SECONDS));
            Thread.sleep(60);
            assertFalse(request.isDone());
        } finally {
            release.countDown();
        }
        assertEquals(42, request.get(3, TimeUnit.SECONDS));
    }

    @Test
    void interruptedQueuedRequestCancelsActionAndKeepsInterruptStatus() throws Exception {
        AtomicReference<Runnable> queued = new AtomicReference<>();
        AtomicInteger mutations = new AtomicInteger();
        CountDownLatch scheduled = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicReference<Boolean> interruptPreserved = new AtomicReference<>();

        Thread worker = new Thread(() -> {
            try {
                IgnisMcpBridge.runOnFxThread(mutations::incrementAndGet, () -> false, task -> {
                    queued.set(task);
                    scheduled.countDown();
                }, 5_000);
            } catch (Throwable error) {
                failure.set(error);
                interruptPreserved.set(Thread.currentThread().isInterrupted());
            }
        });
        worker.start();
        assertTrue(scheduled.await(3, TimeUnit.SECONDS));
        worker.interrupt();
        worker.join(3_000);
        assertFalse(worker.isAlive());
        assertTrue(failure.get() instanceof InterruptedException);
        assertTrue(interruptPreserved.get());
        queued.get().run();
        assertEquals(0, mutations.get());
    }

    @Test
    void interruptedRunningRequestWaitsForResultAndRestoresInterrupt() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<Integer> result = new AtomicReference<>();
        AtomicReference<Boolean> interruptPreserved = new AtomicReference<>();

        Thread worker = new Thread(() -> {
            try {
                result.set(IgnisMcpBridge.runOnFxThread(() -> {
                    started.countDown();
                    try {
                        release.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return 7;
                }, () -> false, task -> new Thread(task, "fake-fx").start(), 20));
                interruptPreserved.set(Thread.currentThread().isInterrupted());
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
        worker.start();
        assertTrue(started.await(3, TimeUnit.SECONDS));
        worker.interrupt();
        long waitDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (worker.getState() != Thread.State.WAITING
                && worker.getState() != Thread.State.TIMED_WAITING
                && System.nanoTime() < waitDeadline) {
            Thread.onSpinWait();
        }
        try {
            assertTrue(worker.isAlive());
        } finally {
            release.countDown();
        }
        worker.join(3_000);
        assertFalse(worker.isAlive());
        assertEquals(7, result.get());
        assertTrue(interruptPreserved.get());
    }
}
