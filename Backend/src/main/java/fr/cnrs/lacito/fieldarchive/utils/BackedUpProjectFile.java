package fr.cnrs.lacito.fieldarchive.utils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * A file of a project's directory, next to its store, that a backup carries as is (the question
 * history, the data matching decisions, the matching configuration). {@code BackupService} writes
 * and restores every such bean without knowing their names.
 */
public interface BackedUpProjectFile {

    /** The file name, in the project directory and under {@code <projectName>/} in the backup zip. */
    String fileName();

    /** The file's bytes, or null when the project has none. */
    byte[] rawBytesOrNull(String projectName) throws IOException;

    /** Replaces the file with the bytes of a backup, atomically, under the file's lock. */
    void restoreFromBackup(String projectName, byte[] fileBytes) throws IOException;

    /** Writes the bytes to a temporary file next to {@code filePath}, then moves it in place. */
    static void writeAtomically(Path filePath, byte[] fileBytes) throws IOException {
        Files.createDirectories(filePath.getParent());
        Path temporaryPath = filePath.resolveSibling(filePath.getFileName() + ".tmp");
        Files.write(temporaryPath, fileBytes);
        Files.move(temporaryPath, filePath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }
}
