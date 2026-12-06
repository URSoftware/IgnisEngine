package com.ignis.editor;

import com.ignis.editor.fx.EditorPrefs;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EditorPrefsCacheTest {

    private final String originalUserHome = System.getProperty("user.home");

    @AfterEach
    void restoreUserHome() {
        System.setProperty("user.home", originalUserHome);
        EditorPrefs.clearCacheForTest();
    }

    @Test
    void persistsAndCachesPreferencesAtomically(@TempDir Path tempHome) {
        System.setProperty("user.home", tempHome.toString());
        EditorPrefs.clearCacheForTest();

        assertEquals("poolside/laguna-xs-2.1", EditorPrefs.getNvidiaModel());
        EditorPrefs.setNvidiaModel("nvidia/nemotron-3.5-bolt-e4b");
        EditorPrefs.setAiProvider("NVIDIA");
        EditorPrefs.setSnapToGrid(false);

        assertEquals("nvidia/nemotron-3.5-bolt-e4b", EditorPrefs.getNvidiaModel());
        assertEquals("NVIDIA", EditorPrefs.getAiProvider());
        assertFalse(EditorPrefs.getSnapToGrid(true));

        EditorPrefs.clearCacheForTest();
        assertEquals("nvidia/nemotron-3.5-bolt-e4b", EditorPrefs.getNvidiaModel());
        assertTrue(tempHome.resolve(".ignis/editor-prefs.json").toFile().isFile());
    }
}
