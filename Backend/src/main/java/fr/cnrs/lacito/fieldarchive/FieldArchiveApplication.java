package fr.cnrs.lacito.fieldarchive;

import fr.cnrs.lacito.fieldarchive.utils.ApplicationConfigurationDirectory;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@SpringBootApplication
public class FieldArchiveApplication {

    public static void main(String[] args) {
        // Checked before Spring starts: without it, no bean can find its files.
        Path projectsDirectory;
        try {
            projectsDirectory = ApplicationConfigurationDirectory.applicationConfigurationDirectoryFromEnvironment().resolve("projects");
        } catch (IllegalStateException environmentVariableMissing) {
            LoggerFactory.getLogger(FieldArchiveApplication.class).error("{}: set it to the directory of the application's data.",
                    environmentVariableMissing.getMessage());
            System.exit(1);
            return;
        }
        try {
            Files.createDirectories(projectsDirectory);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot create projects directory : " + projectsDirectory, e);
        }

        SpringApplication.run(FieldArchiveApplication.class, args);
        LoggerFactory.getLogger(FieldArchiveApplication.class).info("Projects directory: {}", projectsDirectory);
    }

}
