package com.ignis.mcp;

import javafx.application.Platform;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * IgnisMcpBridge - Ponte de execucao thread-safe para o subsistema MCP.
 * Garante que alteracoes no Scene Graph do JavaFX sejam executadas na UI Thread.
 */
public final class IgnisMcpBridge {

    private static final long FX_QUEUE_TIMEOUT_MILLIS = 10_000;
    private static volatile Runnable afterFxAction;

    private enum DispatchState { QUEUED, RUNNING, CANCELED, COMPLETED }

    private IgnisMcpBridge() {}

    /** Registra callback leve executado na thread FX apos conclusao de acoes MCP. */
    public static void setAfterFxAction(Runnable hook) {
        afterFxAction = hook;
    }

    private static void notifyAfterFxAction() {
        Runnable hook = afterFxAction;
        if (hook != null) hook.run();
    }

    /**
     * Executa uma acao na thread principal do JavaFX e aguarda o resultado.
     * O prazo vale apenas para entrar na fila: apos iniciar, aguarda a conclusao
     * para nao relatar timeout e depois aplicar uma mutacao tardia.
     *
     * @param action Acao a ser executada na thread de UI.
     * @param <T> Tipo de retorno esperado.
     * @return O resultado retornado pela acao.
     * @throws Exception Se ocorrer um erro durante a execucao na thread do JavaFX.
     */
    public static <T> T runOnFxThread(Supplier<T> action) throws Exception {
        return runOnFxThread(action, Platform::isFxApplicationThread,
                Platform::runLater, FX_QUEUE_TIMEOUT_MILLIS);
    }

    static <T> T runOnFxThread(Supplier<T> action, BooleanSupplier onFxThread,
            Consumer<Runnable> schedule, long queueTimeoutMillis) throws Exception {
        if (queueTimeoutMillis <= 0) throw new IllegalArgumentException("queueTimeoutMillis must be positive");
        if (onFxThread.getAsBoolean()) {
            try {
                return action.get();
            } finally {
                notifyAfterFxAction();
            }
        }

        CompletableFuture<T> future = new CompletableFuture<>();
        AtomicReference<DispatchState> state = new AtomicReference<>(DispatchState.QUEUED);
        schedule.accept(() -> {
            if (!state.compareAndSet(DispatchState.QUEUED, DispatchState.RUNNING)) return;
            try {
                future.complete(action.get());
            } catch (Throwable t) {
                future.completeExceptionally(t);
            } finally {
                state.set(DispatchState.COMPLETED);
                notifyAfterFxAction();
            }
        });

        try {
            return future.get(queueTimeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException timeout) {
            if (state.compareAndSet(DispatchState.QUEUED, DispatchState.CANCELED)) {
                throw new TimeoutException("JavaFX did not start the MCP action within "
                        + queueTimeoutMillis + " ms");
            }
            return waitForStartedAction(future);
        } catch (InterruptedException interruption) {
            if (state.compareAndSet(DispatchState.QUEUED, DispatchState.CANCELED)) {
                Thread.currentThread().interrupt();
                throw interruption;
            }
            Thread.currentThread().interrupt();
            return waitForStartedAction(future);
        } catch (ExecutionException failure) {
            throw unwrap(failure);
        }
    }

    private static <T> T waitForStartedAction(CompletableFuture<T> future) throws Exception {
        boolean interrupted = Thread.interrupted();
        try {
            while (true) {
                try {
                    return future.get();
                } catch (InterruptedException interruption) {
                    interrupted = true;
                } catch (ExecutionException failure) {
                    throw unwrap(failure);
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    private static Exception unwrap(ExecutionException failure) {
        Throwable cause = failure.getCause();
        if (cause instanceof Exception exception) return exception;
        return new RuntimeException("Erro na execucao da thread JavaFX", cause);
    }

    /**
     * Executa uma acao na thread principal do JavaFX sem aguardar pelo retorno.
     *
     * @param action Acao a ser executada de forma assincrona na thread de UI.
     */
    public static void runOnFxThreadLater(Runnable action) {
        if (Platform.isFxApplicationThread()) {
            action.run();
        } else {
            Platform.runLater(action);
        }
    }
}
