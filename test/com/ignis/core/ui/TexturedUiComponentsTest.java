package com.ignis.core.ui;

import com.ignis.core.AssetResolver;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class TexturedUiComponentsTest {

    @TempDir
    Path tempDir;

    @Test
    void panelAndButtonRenderNineSliceTexturesAndRoundTripJson() throws Exception {
        File prevRoot = AssetResolver.getProjectFolder();
        try {
            Path uiDir = tempDir.resolve("assets").resolve("ui");
            Files.createDirectories(uiDir);
            writeSolidPng(uiDir.resolve("panel_bg.png"), 16, 16, new Color(40, 110, 160));
            writeSolidPng(uiDir.resolve("btn_normal.png"), 16, 16, new Color(180, 130, 50));
            writeSolidPng(uiDir.resolve("btn_hover.png"), 16, 16, new Color(230, 190, 80));

            AssetResolver.setProjectFolder(tempDir.toFile());

            UIPanel panel = new UIPanel(0, 0, 80, 60);
            panel.setBackgroundImagePath("assets/ui/panel_bg.png");
            panel.setNineSlice(4, 4, 4, 4);
            panel.setBorderWidth(0);

            BufferedImage panelOut = new BufferedImage(80, 60, BufferedImage.TYPE_INT_ARGB);
            Graphics2D pg = panelOut.createGraphics();
            panel.render(pg);
            pg.dispose();
            Color renderedPanel = new Color(panelOut.getRGB(40, 30), true);
            assertEquals(40, renderedPanel.getRed());
            assertEquals(110, renderedPanel.getGreen());

            JSONObject panelJson = panel.toJSON();
            UIPanel restoredPanel = UIPanel.fromJSON(panelJson);
            assertEquals("assets/ui/panel_bg.png", restoredPanel.getBackgroundImagePath());
            assertEquals(4, restoredPanel.getSliceLeft());

            UIButton button = new UIButton("Teste", 0, 0, 96, 32);
            button.setImageStates(
                    "assets/ui/btn_normal.png",
                    "assets/ui/btn_hover.png",
                    null,
                    null);
            button.setNineSlice(4, 4, 4, 4);
            button.setBorderWidth(0);

            BufferedImage btnOut = new BufferedImage(96, 32, BufferedImage.TYPE_INT_ARGB);
            Graphics2D bg1 = btnOut.createGraphics();
            button.render(bg1);
            bg1.dispose();
            assertEquals(180, new Color(btnOut.getRGB(8, 8), true).getRed());

            button.setFocused(true);
            Graphics2D bg2 = btnOut.createGraphics();
            button.render(bg2);
            bg2.dispose();
            assertEquals(230, new Color(btnOut.getRGB(8, 8), true).getRed());

            JSONObject btnJson = button.toJSON();
            UIButton restoredBtn = UIButton.fromJSON(btnJson);
            assertNotNull(restoredBtn);
            assertEquals("assets/ui/btn_normal.png", restoredBtn.getNormalImagePath());
            assertEquals("assets/ui/btn_hover.png", restoredBtn.getHoverImagePath());
        } finally {
            AssetResolver.setProjectFolder(prevRoot);
        }
    }

    private static void writeSolidPng(Path dest, int w, int h, Color color) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, w, h);
        g.dispose();
        ImageIO.write(img, "PNG", dest.toFile());
    }
}
