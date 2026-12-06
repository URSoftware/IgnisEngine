package com.ignis.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class AssetResolverCacheTest {

    @AfterEach
    void cleanup() {
        AssetResolver.clearImageCache();
        AssetResolver.setProjectFolder(null);
    }

    @Test
    void returnsSameCachedInstanceAndRecoversWhenMissingFileAppears(@TempDir Path tempDir) throws Exception {
        AssetResolver.setProjectFolder(tempDir.toFile());
        assertNull(AssetResolver.loadImage("sprites/missing.png"));
        assertNull(AssetResolver.loadImage("sprites/missing.png"));

        File spriteFile = tempDir.resolve("sprites/hero.png").toFile();
        spriteFile.getParentFile().mkdirs();
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        ImageIO.write(img, "png", spriteFile);

        BufferedImage first = AssetResolver.loadImage("sprites/hero.png");
        BufferedImage second = AssetResolver.loadImage("sprites/hero.png");
        assertNotNull(first);
        assertSame(first, second);

        BufferedImage region1 = AssetResolver.loadImageRegion("sprites/hero.png", 0, 0, 8, 8);
        BufferedImage region2 = AssetResolver.loadImageRegion("sprites/hero.png", 0, 0, 8, 8);
        assertNotNull(region1);
        assertSame(region1, region2);
    }
}
