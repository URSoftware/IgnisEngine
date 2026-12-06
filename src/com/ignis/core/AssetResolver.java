package com.ignis.core;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;

/**
 * Resolves asset paths stored in scenes and prefabs.
 *
 * Asset paths are saved relative to the project folder (e.g.
 * "assets/sprites/Grama.jpg") so projects stay portable across machines and
 * survive Builder distribution. Absolute paths written by older scenes are
 * still accepted and used as-is.
 *
 * The base folder is set automatically by {@link IgnisProjectIO} whenever a
 * project is saved or loaded.
 */
public final class AssetResolver {

    private static File projectFolder;

    private AssetResolver() {
    }

    /**
     * Sets the project folder (the "project/" directory of the current
     * project) used as base for relative asset paths.
     */
    public static void setProjectFolder(File folder) {
        // Switching projects: drop cached images so memory stays bounded and no
        // stale asset from a previous project lingers.
        if (folder != projectFolder && (folder == null || !folder.equals(projectFolder))) {
            clearImageCache();
        }
        projectFolder = folder;
    }

    public static File getProjectFolder() {
        return projectFolder;
    }

    /**
     * Resolves an asset path to a File. Absolute paths (legacy scenes) are
     * returned as-is; relative paths are resolved against the current project
     * folder.
     */
    public static File resolve(String path) {
        if (path == null || path.isEmpty()) {
            return null;
        }
        File file = new File(path);
        if (file.isAbsolute()) {
            return file;
        }
        if (projectFolder != null) {
            return new File(projectFolder, path);
        }
        return file;
    }

    private static final long STAT_CHECK_INTERVAL_MS = 1000L;

    /** Cached, modification-aware image entry. */
    private static final class CachedImage {
        final long lastModified;
        final long lastCheckedMs;
        final BufferedImage image;

        CachedImage(long lastModified, long lastCheckedMs, BufferedImage image) {
            this.lastModified = lastModified;
            this.lastCheckedMs = lastCheckedMs;
            this.image = image;
        }
    }

    private static final Map<String, CachedImage> IMAGE_CACHE = new ConcurrentHashMap<>();

    // Cache de sub-imagens (regioes de spritesheet/atlas), chaveado por
    // caminho-absoluto + regiao, validado pelo lastModified do arquivo-base.
    // Compartilha a decodificacao do arquivo com o IMAGE_CACHE (loadImage).
    private static final Map<String, CachedImage> REGION_CACHE = new ConcurrentHashMap<>();
    private static final java.util.Set<String> LOGGED_MISSING_PATHS = ConcurrentHashMap.newKeySet();

    /**
     * Loads a sprite image for an asset path, sharing one decoded instance
     * across all entities that reference the same file. The cache is keyed by
     * resolved absolute path and validated against the file's last-modified
     * timestamp, so editing/reimporting a sprite externally refreshes it
     * automatically. Returns null (logging once) when the file is missing or
     * cannot be read. The returned image is read-only — never mutate it.
     */
    public static BufferedImage loadImage(String path) {
        File file = resolve(path);
        if (file == null) {
            return null;
        }
        String key = file.getAbsolutePath();
        long now = System.currentTimeMillis();
        CachedImage cached = IMAGE_CACHE.get(key);
        if (cached != null && (now - cached.lastCheckedMs) < STAT_CHECK_INTERVAL_MS) {
            return cached.image;
        }

        if (!file.exists()) {
            if (LOGGED_MISSING_PATHS.add(key)) {
                IgnisLogger.error("Sprite file not found: " + path);
            }
            IMAGE_CACHE.remove(key);
            return null;
        }

        LOGGED_MISSING_PATHS.remove(key);
        long modified = file.lastModified();
        if (cached != null && cached.lastModified == modified) {
            IMAGE_CACHE.put(key, new CachedImage(modified, now, cached.image));
            return cached.image;
        }

        try {
            BufferedImage image = ImageIO.read(file);
            if (image == null) {
                if (LOGGED_MISSING_PATHS.add(key)) {
                    IgnisLogger.error("Unsupported image format: " + path);
                }
                return null;
            }
            IMAGE_CACHE.put(key, new CachedImage(modified, now, image));
            return image;
        } catch (Exception e) {
            IgnisLogger.error("Failed to load sprite: " + e.getMessage());
            return null;
        }
    }

    /**
     * Loads a rectangular region (sub-image) of a spritesheet/atlas, sharing the
     * decoded base image with {@link #loadImage} and caching the sub-image itself.
     * The region is clamped to the image bounds. Used by {@link Texture2D} when a
     * sprite path carries a region suffix (spritesheet/atlas support, Fase C).
     *
     * @return the sub-image, or null if the base image is missing/unreadable.
     */
    public static BufferedImage loadImageRegion(String basePath, int rx, int ry, int rw, int rh) {
        BufferedImage base = loadImage(basePath);
        if (base == null) {
            return null;
        }
        int x = Math.max(0, Math.min(rx, base.getWidth() - 1));
        int y = Math.max(0, Math.min(ry, base.getHeight() - 1));
        int w = Math.max(1, Math.min(rw, base.getWidth() - x));
        int h = Math.max(1, Math.min(rh, base.getHeight() - y));

        File file = resolve(basePath);
        if (file == null) {
            return base.getSubimage(x, y, w, h);
        }
        String key = file.getAbsolutePath() + "#" + x + "," + y + "," + w + "," + h;
        long now = System.currentTimeMillis();
        CachedImage cached = REGION_CACHE.get(key);
        if (cached != null && (now - cached.lastCheckedMs) < STAT_CHECK_INTERVAL_MS) {
            return cached.image;
        }
        CachedImage baseCached = IMAGE_CACHE.get(file.getAbsolutePath());
        long modified = (baseCached != null) ? baseCached.lastModified : file.lastModified();
        if (cached != null && cached.lastModified == modified) {
            REGION_CACHE.put(key, new CachedImage(modified, now, cached.image));
            return cached.image;
        }
        BufferedImage sub = base.getSubimage(x, y, w, h);
        REGION_CACHE.put(key, new CachedImage(modified, now, sub));
        return sub;
    }

    /** Clears the shared image caches (e.g. when switching projects). */
    public static void clearImageCache() {
        IMAGE_CACHE.clear();
        REGION_CACHE.clear();
        LOGGED_MISSING_PATHS.clear();
    }

    /**
     * Returns the path of the file relative to the current project folder,
     * using forward slashes, or null if the file is outside the project
     * folder (or no project folder is set).
     */
    public static String relativize(File file) {
        if (projectFolder == null || file == null) {
            return null;
        }
        try {
            Path base = projectFolder.getCanonicalFile().toPath();
            Path target = file.getCanonicalFile().toPath();
            if (!target.startsWith(base)) {
                return null;
            }
            return base.relativize(target).toString().replace(File.separatorChar, '/');
        } catch (Exception e) {
            return null;
        }
    }
}
