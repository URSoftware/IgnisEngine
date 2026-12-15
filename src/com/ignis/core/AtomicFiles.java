package com.ignis.core;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/**
 * Gravacao atomica em UTF-8 com flush fisico ({@code FileChannel.force(true)}) e
 * substituicao resiliente no Windows (tentativa atomica seguida de fallback).
 */
public final class AtomicFiles {

    private static final int MOVE_ATTEMPTS = 5;

    private AtomicFiles() {
    }

    /**
     * Grava {@code content} em UTF-8 no {@code target} sem truncar o arquivo anterior
     * caso ocorra falha antes do rename final.
     */
    public static void writeUtf8Atomically(Path target, String content) throws IOException {
        if (target == null) {
            throw new IllegalArgumentException("target path cannot be null");
        }
        if (content == null) {
            throw new IllegalArgumentException("content cannot be null");
        }
        Path normalized = target.toAbsolutePath().normalize();
        Path parent = normalized.getParent();
        if (parent == null) {
            throw new IllegalArgumentException("target path must have a parent directory: " + target);
        }
        Files.createDirectories(parent);
        Path temporary = Files.createTempFile(parent, ".ignis-", ".tmp");
        try {
            byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
            try (FileChannel channel = FileChannel.open(
                    temporary,
                    StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) {
                    channel.write(buffer);
                }
                // Garante alocacao fisica antes de substituir o arquivo alvo.
                channel.force(true);
            }
            replaceWithRetry(temporary, normalized);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /**
     * Substitui {@code target} por {@code tempFile} tentando {@code ATOMIC_MOVE}
     * e recorrendo a {@code REPLACE_EXISTING} com retentativas curtas no Windows.
     */
    public static void replaceWithRetry(Path tempFile, Path target) throws IOException {
        IOException lastFailure = null;
        for (int attempt = 1; attempt <= MOVE_ATTEMPTS; attempt++) {
            try {
                Files.move(tempFile, target,
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
                return;
            } catch (IOException atomicFailure) {
                lastFailure = atomicFailure;
                // Antivirus/indexadores no Windows podem recusar ATOMIC_MOVE mesmo
                // no mesmo volume; fallback comum antes de aguardar.
                try {
                    Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING);
                    return;
                } catch (IOException regularFailure) {
                    regularFailure.addSuppressed(atomicFailure);
                    lastFailure = regularFailure;
                }
            }

            if (!Files.exists(tempFile) && Files.isRegularFile(target)) {
                return;
            }
            if (attempt < MOVE_ATTEMPTS) {
                try {
                    Thread.sleep(50L * attempt);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Gravacao interrompida ao substituir " + target.getFileName(), interrupted);
                }
            }
        }
        throw new IOException("Falha ao substituir arquivo apos " + MOVE_ATTEMPTS
                + " tentativas: " + target.toAbsolutePath(), lastFailure);
    }
}
