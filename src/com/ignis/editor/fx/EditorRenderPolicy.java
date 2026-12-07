package com.ignis.editor.fx;

import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Politica de estabilidade grafica e agendamento sob demanda do viewport JavaFX.
 *
 * <p>Resolve duas causas de travamento no Windows:
 * (1) conflito entre Direct3D do Java2D e Prism D3D9Ex do JavaFX 17
 * (que pode perder o dispositivo e entrar em livelock de {@code nTestCooperativeLevel}
 * e {@code InvokeLaterDispatcher}, congelando a janela e zerando snapshots);
 * (2) {@code AnimationTimer} sempre ativo redesenhando o mundo a 30fps mesmo
 * com o editor ocioso ou minimizado.</p>
 */
public final class EditorRenderPolicy {

    /** Janela de alta responsividade apos interacao no viewport. */
    public static final long INTERACTION_HOLD_NANOS = 300_000_000L;

    /** Intervalo minimo entre frames em Play ou durante interacao (~60 fps). */
    public static final long ACTIVE_FRAME_NANOS = 16_000_000L;

    /** Intervalo entre frames de preview (particulas/animacoes) em edicao ociosa (~15 fps). */
    public static final long PREVIEW_FRAME_NANOS = 66_000_000L;

    /** Tempo sem atividade antes de pausar o AnimationTimer e zerar pulsos em repouso. */
    public static final long IDLE_STOP_NANOS = 400_000_000L;

    /** Intervalo maximo entre updates do Inspector/Camera labels. */
    public static final long UI_REFRESH_NANOS = 100_000_000L;

    private EditorRenderPolicy() {}

    /** Decisao calculada a cada pulso do viewport para evitar trabalho redundante. */
    public static final class PulseDecision {
        private final boolean renderNow;
        private final boolean advanceEditorPreview;
        private final boolean refreshCollab;
        private final boolean keepTimerRunning;

        PulseDecision(boolean renderNow, boolean advanceEditorPreview,
                boolean refreshCollab, boolean keepTimerRunning) {
            this.renderNow = renderNow;
            this.advanceEditorPreview = advanceEditorPreview;
            this.refreshCollab = refreshCollab;
            this.keepTimerRunning = keepTimerRunning;
        }

        public boolean shouldRenderNow() { return renderNow; }
        public boolean shouldAdvanceEditorPreview() { return advanceEditorPreview; }
        public boolean shouldRefreshCollab() { return refreshCollab; }
        public boolean shouldKeepTimerRunning() { return keepTimerRunning; }
    }

    /**
     * Configura defaults graficos estaveis no Windows antes do {@code Application.launch},
     * respeitando overrides explicitos passados via {@code -Dprism.order} ou {@code -Dsun.java2d.d3d}.
     */
    public static void configureStableGraphicsDefaults() {
        configureStableGraphicsDefaults(
                System.getProperty("os.name", ""),
                System::getProperty,
                System::setProperty);
    }

    static void configureStableGraphicsDefaults(String osName,
            Function<String, String> getter, BiConsumer<String, String> setter) {
        if (osName == null || !osName.toLowerCase().contains("win")) {
            return;
        }
        if (getter.apply("sun.java2d.d3d") == null) {
            setter.accept("sun.java2d.d3d", "false");
        }
        if (getter.apply("prism.order") == null) {
            setter.accept("prism.order", "sw");
        }
    }

    /**
     * Decide o que o pulso atual deve executar e se o {@code AnimationTimer}
     * precisa permanecer ativo.
     */
    public static PulseDecision evaluatePulse(
            boolean windowShowing,
            boolean windowIconified,
            int canvasWidth,
            int canvasHeight,
            boolean playing,
            boolean dirty,
            boolean hasEditorPreview,
            boolean collabActive,
            long nowNanos,
            long lastRenderNanos,
            long lastInteractionNanos,
            long lastActivityNanos) {
        if (!windowShowing || windowIconified || canvasWidth <= 0 || canvasHeight <= 0) {
            return new PulseDecision(false, false, false, false);
        }

        boolean interacting = (nowNanos - lastInteractionNanos) < INTERACTION_HOLD_NANOS;
        boolean previewDue = !playing && hasEditorPreview
                && (lastRenderNanos == 0L || (nowNanos - lastRenderNanos) >= PREVIEW_FRAME_NANOS);

        if (dirty) {
            return new PulseDecision(true, previewDue, collabActive, true);
        }

        if (playing || interacting) {
            boolean frameDue = lastRenderNanos == 0L
                    || (nowNanos - lastRenderNanos) >= ACTIVE_FRAME_NANOS;
            return new PulseDecision(frameDue, false, frameDue && collabActive, true);
        }

        if (hasEditorPreview) {
            return new PulseDecision(previewDue, previewDue, previewDue && collabActive, true);
        }

        if (collabActive) {
            boolean tickDue = lastRenderNanos == 0L
                    || (nowNanos - lastRenderNanos) >= PREVIEW_FRAME_NANOS;
            return new PulseDecision(false, false, tickDue, true);
        }

        boolean stayAwake = (nowNanos - lastActivityNanos) < IDLE_STOP_NANOS;
        return new PulseDecision(false, false, false, stayAwake);
    }
}
