package com.ignis.core;

/**
 * Canal desacoplado de UI para registro de comandos reversiveis (Undo/Redo).
 * Permite que Editor JavaFX e ferramentas MCP compartilhem os mesmos servicos
 * de edicao sem acoplar {@code com.ignis.core} ao JavaFX.
 */
@FunctionalInterface
public interface UndoSink {

    UndoSink NOOP = (label, undoAction, redoAction) -> {
    };

    void record(String label, Runnable undoAction, Runnable redoAction);
}
