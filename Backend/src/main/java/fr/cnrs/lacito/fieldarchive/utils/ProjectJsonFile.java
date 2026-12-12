package fr.cnrs.lacito.fieldarchive.utils;

import org.slf4j.LoggerFactory;
import org.slf4j.Logger;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.function.Supplier;

/**
 * A JSON file kept in a project's directory, next to its RDF store (natural-language history,
 * data matching decisions…). Writes are atomic (temporary file then move); an unreadable file
 * is set aside as {@code <name>.corrupt-<millis>} and replaced by an empty value, so a broken
 * file never blocks the feature using it.
 */
public class ProjectJsonFile<T> {

    private static final Logger LOGGER = LoggerFactory.getLogger(ProjectJsonFile.class);

    public static final ObjectMapper JSON_MAPPER = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private final ApplicationConfigurationDirectory applicationConfigurationDirectory;
    private final String fileName;
    private final Class<T> valueClass;
    private final Supplier<T> emptyValueSupplier;
    private volatile String lastUnreadableFileWarning;

    public ProjectJsonFile(ApplicationConfigurationDirectory applicationConfigurationDirectory, String fileName, Class<T> valueClass, Supplier<T> emptyValueSupplier) {
        this.applicationConfigurationDirectory = applicationConfigurationDirectory;
        this.fileName = fileName;
        this.valueClass = valueClass;
        this.emptyValueSupplier = emptyValueSupplier;
    }

    public String fileName() {
        return fileName;
    }

    public Path filePathOf(String projectName) {
        return applicationConfigurationDirectory.projectDirectoryOf(projectName).resolve(fileName);
    }

    public boolean exists(String projectName) {
        return Files.exists(filePathOf(projectName));
    }

    /** The last "file was unreadable and set aside" message, or null. */
    public String lastUnreadableFileWarning() {
        return lastUnreadableFileWarning;
    }

    public synchronized T read(String projectName) {
        Path filePath = filePathOf(projectName);
        if (!Files.exists(filePath)) return emptyValueSupplier.get();
        try {
            T value = JSON_MAPPER.readValue(filePath.toFile(), valueClass);
            return value != null ? value : emptyValueSupplier.get();
        } catch (IOException e) {
            Path setAsidePath = filePath.resolveSibling(fileName + ".corrupt-" + Instant.now().toEpochMilli());
            try {
                Files.move(filePath, setAsidePath);
            } catch (IOException ignored) {
                // nothing more we can do; the next write replaces the filePath
            }
            lastUnreadableFileWarning = "Unreadable " + fileName + " moved to " + setAsidePath.getFileName() + ": " + e.getMessage();
            LOGGER.warn(lastUnreadableFileWarning);
            return emptyValueSupplier.get();
        }
    }

    public synchronized void write(String projectName, T value) {
        Path filePath = filePathOf(projectName);
        try {
            Files.createDirectories(filePath.getParent());
            Path temporaryPath = filePath.resolveSibling(fileName + ".tmp");
            JSON_MAPPER.writeValue(temporaryPath.toFile(), value);
            Files.move(temporaryPath, filePath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot write " + filePath + ": " + e.getMessage(), e);
        }
    }

    /** The file's bytes as stored, or null when there is no file (for backups). */
    public synchronized byte[] rawBytesOrNull(String projectName) throws IOException {
        Path filePath = filePathOf(projectName);
        return Files.exists(filePath) ? Files.readAllBytes(filePath) : null;
    }

    /** Replaces the file with bytes from a backup, atomically (for backups). */
    public synchronized void restoreFromBackup(String projectName, byte[] fileBytes) throws IOException {
        BackedUpProjectFile.writeAtomically(filePathOf(projectName), fileBytes);
    }

    public synchronized void delete(String projectName) {
        try {
            Files.deleteIfExists(filePathOf(projectName));
        } catch (IOException e) {
            throw new IllegalStateException("Cannot delete " + filePathOf(projectName) + ": " + e.getMessage(), e);
        }
    }

}
