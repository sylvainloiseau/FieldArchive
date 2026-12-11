package fr.cnrs.lacito.fieldarchive.utils;

import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * The application configuration directory ({@code FIELD_ARCHIVE_DATA}, see the glossary): its
 * {@code projects/} directory, the directory of each project, and {@code settings/}.
 */
@Component
public class ApplicationConfigurationDirectory {

    /** {@code $FIELD_ARCHIVE_DATA/projects}: one directory per project. */
    public Path projectsDirectory() {
        String applicationConfigurationDirectory = System.getenv("FIELD_ARCHIVE_DATA");

        if (applicationConfigurationDirectory == null) {
            throw new IllegalStateException("FIELD_ARCHIVE_DATA is not defined");
        }

        return Paths.get(applicationConfigurationDirectory, "projects");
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
        return projectsDirectory().getParent().resolve("settings");
    }
}
