package com.ignis.mcp;

import com.ignis.core.Game;
import com.ignis.core.IgnisProjectIO;
import com.ignis.core.Project;
import com.ignis.core.ProjectSaveResult;
import com.ignis.core.Scene;
import com.ignis.core.Square;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ProjectSaveGuaranteeTest {

    @TempDir
    Path externalWorkspace;

    @Test
    void anchoredExternalProjectSavesInPlaceAndIsImmediatelyReadable() throws Exception {
        Path projectRoot = externalWorkspace.resolve("ExternalGame");
        Files.createDirectories(projectRoot.resolve(IgnisProjectIO.PROJECT_FOLDER_NAME));
        File ignisFile = projectRoot.resolve("ExternalGame.ignis").toFile();

        Project project = new Project("ExternalGame");
        project.clearScenes();
        Scene scene = new Scene("Arena");
        scene.addEntity(new Square("Hero", null, 50, 60, 32, 32));
        project.addScene(scene);

        IgnisProjectIO.save(project, ignisFile);
        assertTrue(ignisFile.isFile());
        assertTrue(ignisFile.length() > 0);

        Project reloaded = IgnisProjectIO.load(ignisFile, new Game());
        assertNotNull(reloaded);
        assertEquals("Arena", reloaded.getScenes().get(0).getSceneName());
        assertNotNull(reloaded.getScenes().get(0).findEntityByName("Hero"));
    }

    @Test
    void saveProjectToolPropagatesFailureAndReportsDiskConfirmationOnSuccess() throws Exception {
        Path projectRoot = externalWorkspace.resolve("McpSavedGame");
        Files.createDirectories(projectRoot.resolve(IgnisProjectIO.PROJECT_FOLDER_NAME));
        File ignisFile = projectRoot.resolve("McpSavedGame.ignis").toFile();

        Project project = new Project("McpSavedGame");
        project.clearScenes();
        Scene scene = new Scene("Intro");
        project.addScene(scene);

        Game game = new Game();
        IgnisToolRegistry registry = new IgnisToolRegistry(projectRoot.resolve(IgnisProjectIO.PROJECT_FOLDER_NAME).toFile());
        registry.attachLiveEditor(
                game,
                () -> { },
                () -> { },
                () -> { },
                () -> {
                    if (game.isWorldRunning()) {
                        return ProjectSaveResult.failure("Pare o Play antes de salvar o projeto.");
                    }
                    try {
                        scene.getEntities().clear();
                        scene.getEntities().addAll(game.getEntities());
                        IgnisProjectIO.save(project, ignisFile);
                        return ProjectSaveResult.success(ignisFile);
                    } catch (Exception ex) {
                        return ProjectSaveResult.failure(ex.getMessage());
                    }
                },
                null,
                () -> { });

        game.playWorldWithPreparedScripts();
        String refused = registry.get("save_project").handler.execute(new org.json.JSONObject());
        assertTrue(IgnisToolRegistry.isFailureResult(refused), refused);
        assertTrue(refused.contains("Play"));

        game.stopWorld();
        game.addEntity(new Square("Boss", game, 10, 20, 48, 48));
        String saved = registry.get("save_project").handler.execute(new org.json.JSONObject());
        assertFalse(IgnisToolRegistry.isFailureResult(saved), saved);
        assertTrue(saved.contains("External") || saved.contains(ignisFile.getName()), saved);

        // Leitura externa imediata apos o retorno de save_project deve enxergar Boss.
        Project reloaded = IgnisProjectIO.load(ignisFile, new Game());
        assertNotNull(reloaded.getScenes().get(0).findEntityByName("Boss"));
    }
}
