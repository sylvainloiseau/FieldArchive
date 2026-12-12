package fr.cnrs.lacito.fieldarchive.utils;

import org.springframework.stereotype.Component;

import java.nio.file.Path;

/**
 * The application configuration directory ({@code FIELD_ARCHIVE_DATA}, see the glossary): its
 * {@code projects/} directory, the directory of each project, {@code settings/} and the user's
 * importer plugin directory. The only reader of {@code FIELD_ARCHIVE_DATA}.
 */
@Component
public class ApplicationConfigurationDirectory {

    public static final String ENVIRONMENT_VARIABLE = "FIELD_ARCHIVE_DATA";
    /** The name of both importer plugin directories (the bundled one and the user's). */
    public static final String PLUGIN_DIRECTORY_NAME = "ricImporterPlugins";

    /**
     * {@code $FIELD_ARCHIVE_DATA}, checked by {@code FieldArchiveApplication.main} before anything starts.
     *
     * @throws IllegalStateException when the variable is not defined
     */
    public static Path applicationConfigurationDirectoryFromEnvironment() {
        String applicationConfigurationDirectory = System.getenv(ENVIRONMENT_VARIABLE);
        if (applicationConfigurationDirectory == null || applicationConfigurationDirectory.isBlank()) {
            throw new IllegalStateException(ENVIRONMENT_VARIABLE + " is not defined");
        }
        return Path.of(applicationConfigurationDirectory);
    }

    /** {@code $FIELD_ARCHIVE_DATA}. */
    public Path applicationConfigurationDirectory() {
        return applicationConfigurationDirectoryFromEnvironment();
    }

    /** {@code $FIELD_ARCHIVE_DATA/projects}: one directory per project. */
    public Path projectsDirectory() {
        return applicationConfigurationDirectory().resolve("projects");
    }

    /** {@code projects/<projectName>}. */
    public Path projectDirectoryOf(String projectName) {
        return projectsDirectory().resolve(projectName);
    }

    /** {@code projects/<projectName>/store}, the RDF4J native store (a project is a directory with a store). */
    public Path projectStoreDirectoryOf(String projectName) {
        return projectDirectoryOf(projectName).resolve("store");
    }

    /** {@code $FIELD_ARCHIVE_DATA/settings} (the API keys saved from the question dialog). */
    public Path settingsDirectory() {
        return applicationConfigurationDirectory().resolve("settings");
    }

    /** {@code $FIELD_ARCHIVE_DATA/ricImporterPlugins}: the importer plugins the user adds. */
    public Path userPluginDirectory() {
        return applicationConfigurationDirectory().resolve(PLUGIN_DIRECTORY_NAME);
    }
}
