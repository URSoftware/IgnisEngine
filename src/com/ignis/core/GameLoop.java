package com.ignis.core;

/**
 * Loop do jogo em thread propria com passo fixo de simulacao e render desacoplado.
 *
 * <p>Garante {@link #start()} idempotente/seguro contra reinicio imediato e
 * {@link #stop()} com {@code join} fora de monitores para evitar deadlock com
 * o {@code tick()} do {@link LoopTarget}.</p>
 */
final class GameLoop implements Runnable {

    private static final int MAX_CATCHUP_TICKS = 5;
    private static final long DEFAULT_STOP_JOIN_TIMEOUT_MS = 2_000L;

    private final LoopTarget target;
    private final double ticksPerSecond;
    private final long stopJoinTimeoutMs;
    private Thread thread;
    private volatile boolean running;

    GameLoop(LoopTarget target) {
        this(target, Game.TICKS_PER_SECOND, DEFAULT_STOP_JOIN_TIMEOUT_MS);
    }

    GameLoop(LoopTarget target, double ticksPerSecond, long stopJoinTimeoutMs) {
        if (target == null) {
            throw new IllegalArgumentException("LoopTarget cannot be null");
        }
        if (ticksPerSecond <= 0) {
            throw new IllegalArgumentException("ticksPerSecond must be positive");
        }
        if (stopJoinTimeoutMs <= 0) {
            throw new IllegalArgumentException("stopJoinTimeoutMs must be positive");
        }
        this.target = target;
        this.ticksPerSecond = ticksPerSecond;
        this.stopJoinTimeoutMs = stopJoinTimeoutMs;
    }

    synchronized void start() {
        if (thread != null && thread.isAlive()) {
            if (running) {
                return;
            }
            awaitPreviousThreadTermination();
        }
        running = true;
        thread = new Thread(this, "IgnisGameLoop");
        thread.start();
    }

    private void awaitPreviousThreadTermination() {
        long deadlineNanos = System.nanoTime() + stopJoinTimeoutMs * 1_000_000L;
        while (thread != null && thread.isAlive()) {
            long remainingMs = (deadlineNanos - System.nanoTime()) / 1_000_000L;
            if (remainingMs <= 0) {
                throw new IllegalStateException("Previous game loop is still stopping");
            }
            try {
                wait(Math.min(remainingMs, 50L));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting for previous game loop to stop", interrupted);
            }
        }
    }

    void stop() {
        Thread stoppingThread;
        synchronized (this) {
            running = false;
            stoppingThread = thread;
            notifyAll();
        }
        // Joining from the loop thread itself would deadlock (self-join).
        if (stoppingThread == null || stoppingThread == Thread.currentThread()) {
            return;
        }
        try {
            stoppingThread.join(stopJoinTimeoutMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (!stoppingThread.isAlive()) {
            synchronized (this) {
                if (thread == stoppingThread) {
                    thread = null;
                    notifyAll();
                }
            }
        }
    }

    boolean isRunning() {
        return running;
    }

    Thread activeThread() {
        synchronized (this) {
            return thread;
        }
    }

    @Override
    public void run() {
        try {
            runLoop();
        } finally {
            synchronized (this) {
                running = false;
                if (thread == Thread.currentThread()) {
                    thread = null;
                }
                notifyAll();
            }
        }
    }

    private void runLoop() {
        long lastTime = System.nanoTime();
        final double ns = 1_000_000_000.0 / ticksPerSecond;
        double delta = 0;
        long lastRenderNanos = 0L;

        while (running && !Thread.currentThread().isInterrupted()) {
            try {
                long now = System.nanoTime();
                delta += (now - lastTime) / ns;
                lastTime = now;

                int ticks = 0;
                while (running && delta >= 1 && ticks < MAX_CATCHUP_TICKS) {
                    target.tick();
                    delta--;
                    ticks++;
                }
                if (delta > MAX_CATCHUP_TICKS) {
                    delta = 0;
                }

                if (!running || Thread.currentThread().isInterrupted()) {
                    break;
                }

                // Render: independente do tick, limitado pelo fpsCap (0 = sem limite).
                // Evita adquirir o lock de Game 60x/s quando o alvo nao esta displayable no editor JavaFX.
                int cap = target.getFpsCap();
                boolean renderDue = cap <= 0
                        || (now - lastRenderNanos) >= (1_000_000_000L / cap);
                if (renderDue && target.isRenderReady()) {
                    target.render();
                    lastRenderNanos = now;
                } else {
                    Thread.sleep(1);
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            } catch (Throwable t) {
                IgnisLogger.error("Erro na thread do loop do jogo: " + t.getMessage(), t);
                try {
                    Thread.sleep(100);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
    }
}
