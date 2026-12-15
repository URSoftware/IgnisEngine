package com.ignis.mcp;

import com.ignis.core.Game;

import java.io.File;

/**
 * McpService - Fachada de alto nivel para o subsistema MCP via HTTP.
 *
 * <p>Concentra o ciclo de vida do {@link McpHttpBridge} e do
 * {@link IgnisToolRegistry} associado ao projeto ativo, para ser usada tanto pela
 * janela de Configuracoes (ligar/desligar, copiar URL) quanto pelo carregamento
 * de projeto do editor (auto-start). Mantem uma referencia ao registry para que
 * uma futura IA agentica embarcada compartilhe exatamente as mesmas ferramentas
 * expostas aos agentes externos.</p>
 */
public final class McpService {

    private static IgnisToolRegistry registry;
    private static File activeProject;

    // Contexto vivo do editor, registrado uma vez no carregamento do projeto.
    private static Game editorGame;
    private static Runnable editorPlay, editorStop, editorRefresh, editorSave, editorDirty;
    private static java.util.function.Supplier<com.ignis.core.ProjectSaveResult> editorSaveResult;
    private static com.ignis.core.UndoSink editorUndoSink = com.ignis.core.UndoSink.NOOP;
    private static SceneHost editorSceneHost;
    // Relanca o processo do editor (ferramenta restart_editor).
    private static Runnable editorRestart;

    // Capturador da janela do editor (snapshot JavaFX -> BufferedImage), injetado
    // pelo IgnisEditorApp. Propagado a cada registry novo criado no start().
    private static java.util.function.Supplier<java.awt.image.BufferedImage> windowCaptureSupplier;

    private McpService() {}

    /** Registra o capturador da janela do editor para a ferramenta capture_editor_window. */
    public static synchronized void setWindowCaptureSupplier(
            java.util.function.Supplier<java.awt.image.BufferedImage> supplier) {
        windowCaptureSupplier = supplier;
        if (registry != null) {
            registry.setWindowCaptureSupplier(supplier);
        }
    }

    /**
     * Registra o editor vivo (chamado pelo IgnisEditorApp ao abrir um projeto),
     * para que o bridge exponha ferramentas de cena e Play. Se o bridge ja estiver
     * ativo, o contexto passa a valer no proximo start.
     */
    public static synchronized void setEditorContext(Game game, Runnable play, Runnable stop,
                                                     Runnable refresh, Runnable save, SceneHost sceneHost,
                                                     Runnable restart) {
        editorGame = game;
        editorPlay = play;
        editorStop = stop;
        editorRefresh = refresh;
        editorSave = save;
        editorSaveResult = save == null ? null : () -> {
            save.run();
            return com.ignis.core.ProjectSaveResult.success(null);
        };
        editorSceneHost = sceneHost;
        editorRestart = restart;
        editorUndoSink = com.ignis.core.UndoSink.NOOP;
        editorDirty = null;
        if (registry != null && game != null) {
            registry.attachLiveEditor(game, play, stop, refresh, save, sceneHost, restart);
        }
    }

    public static synchronized void setEditorContext(
            Game game,
            Runnable play,
            Runnable stop,
            Runnable refresh,
            java.util.function.Supplier<com.ignis.core.ProjectSaveResult> saveResult,
            SceneHost sceneHost,
            Runnable restart) {
        setEditorContext(game, play, stop, refresh, saveResult, sceneHost, restart,
                com.ignis.core.UndoSink.NOOP, null);
    }

    public static synchronized void setEditorContext(
            Game game,
            Runnable play,
            Runnable stop,
            Runnable refresh,
            java.util.function.Supplier<com.ignis.core.ProjectSaveResult> saveResult,
            SceneHost sceneHost,
            Runnable restart,
            com.ignis.core.UndoSink undoSink,
            Runnable dirtyHook) {
        editorGame = game;
        editorPlay = play;
        editorStop = stop;
        editorRefresh = refresh;
        editorSaveResult = saveResult;
        editorSave = saveResult == null ? null : saveResult::get;
        editorSceneHost = sceneHost;
        editorRestart = restart;
        editorUndoSink = undoSink != null ? undoSink : com.ignis.core.UndoSink.NOOP;
        editorDirty = dirtyHook;
        if (registry != null && game != null) {
            registry.attachLiveEditor(game, play, stop, refresh, saveResult, sceneHost, restart,
                    editorUndoSink, editorDirty);
        }
    }

    /**
     * Sobe (ou reinicia) o bridge HTTP do MCP para o projeto informado.
     *
     * @param projectFolder raiz do projeto ativo.
     * @param exposeNetwork {@code true} vincula a 0.0.0.0 (VPN/LAN); caso contrario 127.0.0.1.
     * @param port          porta TCP.
     * @param token         token Bearer opcional (pode ser {@code null}/vazio).
     * @return a URL base do bridge.
     */
    public static synchronized String start(File projectFolder, boolean exposeNetwork, int port, String token)
            throws Exception {
        if (projectFolder == null || !projectFolder.isDirectory()) {
            throw new IllegalStateException("Projeto invalido para iniciar o MCP.");
        }
        activeProject = projectFolder;
        registry = new IgnisToolRegistry(projectFolder);
        if (editorGame != null) {
            java.util.function.Supplier<com.ignis.core.ProjectSaveResult> saveHook = editorSaveResult != null
                    ? editorSaveResult
                    : (editorSave == null ? null : () -> {
                        editorSave.run();
                        return com.ignis.core.ProjectSaveResult.success(null);
                    });
            registry.attachLiveEditor(editorGame, editorPlay, editorStop, editorRefresh, saveHook,
                    editorSceneHost, editorRestart, editorUndoSink, editorDirty);
        }
        if (windowCaptureSupplier != null) {
            registry.setWindowCaptureSupplier(windowCaptureSupplier);
        }
        String host = exposeNetwork ? "0.0.0.0" : "127.0.0.1";
        McpHttpBridge bridge = McpHttpBridge.start(registry, host, port, token);
        return bridge.getUrl();
    }

    public static synchronized void stop() {
        McpHttpBridge.stop();
    }

    public static synchronized boolean isRunning() {
        return McpHttpBridge.isRunning();
    }

    public static synchronized String getUrl() {
        McpHttpBridge b = McpHttpBridge.current();
        return b != null ? b.getUrl() : null;
    }

    /** Registry ativo (compartilhado com a IA agentica embarcada), ou {@code null}. */
    public static synchronized IgnisToolRegistry getRegistry() {
        return registry;
    }

    public static synchronized File getActiveProject() {
        return activeProject;
    }
}
