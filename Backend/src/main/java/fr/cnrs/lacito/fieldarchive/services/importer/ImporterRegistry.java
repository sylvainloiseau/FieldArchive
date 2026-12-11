package fr.cnrs.lacito.fieldarchive.services.importer;

import fr.cnrs.lacito.fieldarchive.services.importer.ImporterPluginScanner.PluginDirectory;
import fr.cnrs.lacito.fieldarchive.services.importer.ImporterPluginScanner.PluginScanResult;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Supplier;

/**
 * The importers available to external data sources: "Sync with an RDF file" plus the plugins of
 * the two {@code ricImporterPlugins} directories (bundled with the application, and the user's
 * one in {@code $FIELD_ARCHIVE_DATA}). Scanned at startup and on {@link #rescan()}.
 */
@Service
public class ImporterRegistry {

    private static final Logger LOGGER = LoggerFactory.getLogger(ImporterRegistry.class);

    public static final String PLUGIN_DIRECTORY_NAME = "ricImporterPlugins";

    /** Old {@code app:sourceTool} value meaning "an RDF file", from the former form. */
    private static final String LEGACY_RDF_FILE_VALUE = "other";

    public enum ImporterResolutionStatus { RDF_FILE, PLUGIN, MISSING }

    /** How a stored {@code app:sourceTool} value resolves; {@code importer} is null when MISSING. */
    public record ImporterResolution(ImporterResolutionStatus status, Importer importer, String storedImporterValue) {
        /** The id to store and show: the importer's, or the unknown raw value. */
        public String importerIdToShow() {
            return importer != null ? importer.id() : storedImporterValue;
        }
    }

    /** One immutable state of the registry. */
    public record ImporterCatalog(List<Importer> importers, List<PluginProblem> pluginProblems, Path bundledPluginDirectory,
                                  Path userPluginDirectory) {
    }

    private final RdfFileImporter rdfFileImporter = new RdfFileImporter();
    private final Path bundledPluginDirectory;
    private final Path userPluginDirectory;
    /** Imports hold the read lock, so that a rescan never closes a class loader in use. */
    private final ReadWriteLock pluginClassLoaderLock = new ReentrantReadWriteLock();

    private volatile ImporterCatalog importerCatalog;
    private List<URLClassLoader> pluginClassLoaders = List.of();

    @Autowired
    public ImporterRegistry(@Value("${fieldarchive.importers.bundled-dir:}") String bundledPluginDirectoryProperty,
                            @Value("${fieldarchive.importers.user-dir:}") String userPluginDirectoryProperty) {
        this(bundledPluginDirectoryProperty.isBlank() ? defaultBundledPluginDirectory() : Path.of(bundledPluginDirectoryProperty),
                userPluginDirectoryProperty.isBlank() ? defaultUserPluginDirectory() : Path.of(userPluginDirectoryProperty));
    }

    public ImporterRegistry(Path bundledPluginDirectory, Path userPluginDirectory) {
        this.bundledPluginDirectory = bundledPluginDirectory;
        this.userPluginDirectory = userPluginDirectory;
        if (userPluginDirectory != null) {
            try {
                Files.createDirectories(userPluginDirectory);
            } catch (IOException e) {
                LOGGER.warn("Cannot create the importer plugin directory {}: {}", userPluginDirectory, e.getMessage());
            }
        }
        rescan();
    }

    /** {@code $FIELD_ARCHIVE_DATA/ricImporterPlugins}, or null without FIELD_ARCHIVE_DATA. */
    static Path defaultUserPluginDirectory() {
        String applicationConfigurationDirectory = System.getenv("FIELD_ARCHIVE_DATA");
        return applicationConfigurationDirectory == null || applicationConfigurationDirectory.isBlank() ? null : Path.of(applicationConfigurationDirectory, PLUGIN_DIRECTORY_NAME);
    }

    /**
     * The {@code ricImporterPlugins} directory next to the running jar ({@code java -jar}), or
     * next to {@code target/classes} ({@code mvn spring-boot:run}, tests): the first class path
     * entry that has one.
     */
    static Path defaultBundledPluginDirectory() {
        for (String entry : System.getProperty("java.class.path", "").split(File.pathSeparator)) {
            if (entry.isBlank()) continue;
            Path parent = Path.of(entry).toAbsolutePath().getParent();
            if (parent == null) continue;
            Path candidate = parent.resolve(PLUGIN_DIRECTORY_NAME);
            if (Files.isDirectory(candidate)) return candidate;
        }
        return null;
    }

    /** Scans the directories again; the importers of the previous scan are discarded. */
    public ImporterCatalog rescan() {
        PluginScanResult scanResult = new ImporterPluginScanner(ImporterRegistry.class.getClassLoader()).scan(List.of(
                new PluginDirectory(bundledPluginDirectory, ImporterOrigin.BUNDLED),
                new PluginDirectory(userPluginDirectory, ImporterOrigin.USER)));

        List<Importer> importers = new ArrayList<>(scanResult.plugins());
        importers.sort(Comparator.comparing(importer -> importer.label().toLowerCase(Locale.ROOT)));
        importers.add(rdfFileImporter);
        ImporterCatalog newCatalog = new ImporterCatalog(List.copyOf(importers), scanResult.pluginProblems(), bundledPluginDirectory, userPluginDirectory);

        pluginClassLoaderLock.writeLock().lock();
        try {
            List<URLClassLoader> previousClassLoaders = pluginClassLoaders;
            importerCatalog = newCatalog;
            pluginClassLoaders = scanResult.pluginClassLoaders();
            previousClassLoaders.forEach(ImporterPluginScanner::closeQuietly);
        } finally {
            pluginClassLoaderLock.writeLock().unlock();
        }
        LOGGER.info("Importer plugins: {} loaded {}, {} problem(s); directories {} and {}",
                scanResult.plugins().size(), scanResult.plugins().stream().map(Importer::id).toList(),
                scanResult.pluginProblems().stream().filter(PluginProblem::isError).count(), bundledPluginDirectory, userPluginDirectory);
        scanResult.pluginProblems().forEach(pluginProblem -> LOGGER.warn("Importer plugin {}: {}", pluginProblem.pluginLocation(), pluginProblem.message()));
        return newCatalog;
    }

    public ImporterCatalog importerCatalog() {
        return importerCatalog;
    }

    public RdfFileImporter rdfFileImporter() {
        return rdfFileImporter;
    }

    /** An importer by id, ignoring case. */
    public Optional<Importer> findImporterById(String importerId) {
        if (importerId == null) return Optional.empty();
        String importerIdKey = importerId.trim().toLowerCase(Locale.ROOT);
        return importerCatalog.importers().stream().filter(importer -> importer.id().toLowerCase(Locale.ROOT).equals(importerIdKey)).findFirst();
    }

    /**
     * Reads a stored {@code app:sourceTool} value: nothing, {@code ""} and the former
     * {@code Other} mean an RDF file; a plugin name (any case) that plugin; anything else
     * (Tropy, Gramps, an uninstalled plugin) a missing importer.
     */
    public ImporterResolution resolveStoredImporterValue(String storedImporterValue) {
        String trimmedValue = storedImporterValue == null ? "" : storedImporterValue.trim();
        if (trimmedValue.isEmpty() || trimmedValue.equalsIgnoreCase(LEGACY_RDF_FILE_VALUE) || trimmedValue.equalsIgnoreCase(RdfFileImporter.ID)) {
            return new ImporterResolution(ImporterResolutionStatus.RDF_FILE, rdfFileImporter, trimmedValue);
        }
        return findImporterById(trimmedValue)
                .map(pluginImporter -> new ImporterResolution(ImporterResolutionStatus.PLUGIN, pluginImporter, trimmedValue))
                .orElseGet(() -> new ImporterResolution(ImporterResolutionStatus.MISSING, null, trimmedValue));
    }

    /** Runs {@code importWork} (an import) while no rescan can close the plugins' class loaders. */
    public <T> T runWithPluginsLoaded(Supplier<T> importWork) {
        pluginClassLoaderLock.readLock().lock();
        try {
            return importWork.get();
        } finally {
            pluginClassLoaderLock.readLock().unlock();
        }
    }

    @PreDestroy
    void close() {
        pluginClassLoaderLock.writeLock().lock();
        try {
            pluginClassLoaders.forEach(ImporterPluginScanner::closeQuietly);
            pluginClassLoaders = List.of();
        } finally {
            pluginClassLoaderLock.writeLock().unlock();
        }
    }
}
