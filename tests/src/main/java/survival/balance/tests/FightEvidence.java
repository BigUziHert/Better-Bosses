package survival.balance.tests;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/** Owned by one encounter. A recording failure invalidates its result. */
final class FightEvidence {
    private String firstError;
    String error() { return firstError; }

    void append(Path file, String row) {
        if (firstError != null) return;
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, row + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException failure) {
            failed(file, failure);
        }
    }

    void writeReport(Path file, String json) {
        Path staging = null;
        try {
            Files.createDirectories(file.getParent());
            staging = Files.createTempFile(file.getParent(), file.getFileName().toString(), ".tmp");
            Files.writeString(staging, json);
            Files.move(staging, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException failure) {
            failed(file, failure);
        } finally {
            if (staging != null) try {
                Files.deleteIfExists(staging);
            } catch (IOException failure) {
                failed(staging, failure);
            }
        }
    }

    void failed(Path file, Exception failure) {
        if (firstError == null) firstError = file + ": " + failure;
        System.err.println("BBFIGHT_EVIDENCE_ERROR " + file + " " + failure);
    }
}
