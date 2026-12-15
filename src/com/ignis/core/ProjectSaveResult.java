package com.ignis.core;

import java.io.File;

/**
 * Resultado tipado de uma operacao sincrona de persistencia do projeto {@code .ignis}.
 */
public final class ProjectSaveResult {

    private final boolean ok;
    private final File savedFile;
    private final long sizeBytes;
    private final long lastModifiedMillis;
    private final String errorMessage;

    private ProjectSaveResult(
            boolean ok,
            File savedFile,
            long sizeBytes,
            long lastModifiedMillis,
            String errorMessage) {
        this.ok = ok;
        this.savedFile = savedFile;
        this.sizeBytes = sizeBytes;
        this.lastModifiedMillis = lastModifiedMillis;
        this.errorMessage = errorMessage;
    }

    public static ProjectSaveResult success(File savedFile) {
        long size = savedFile != null ? savedFile.length() : 0L;
        long stamp = savedFile != null ? savedFile.lastModified() : 0L;
        return new ProjectSaveResult(true, savedFile, size, stamp, null);
    }

    public static ProjectSaveResult failure(String errorMessage) {
        String msg = (errorMessage == null || errorMessage.isBlank())
                ? "Falha desconhecida ao salvar projeto."
                : errorMessage;
        return new ProjectSaveResult(false, null, 0L, 0L, msg);
    }

    public boolean isOk() {
        return ok;
    }

    public File getSavedFile() {
        return savedFile;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public long getLastModifiedMillis() {
        return lastModifiedMillis;
    }

    public String getErrorMessage() {
        return errorMessage;
    }
}
