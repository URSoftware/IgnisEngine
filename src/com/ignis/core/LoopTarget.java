package com.ignis.core;

/**
 * Contrato minimo de simulacao e render dirigido pelo {@link GameLoop}.
 * Desacopla o loop do ciclo de vida de AWT/Canvas (preparo para simulacao headless).
 */
public interface LoopTarget {

    void tick();

    void render();

    int getFpsCap();
}
