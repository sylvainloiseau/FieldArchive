package fr.cnrs.lacito.fieldarchive;

import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

@SpringBootApplication
public class FieldArchiveApplication {

    public static void main(String[] args) {
        SpringApplication.run(FieldArchiveApplication.class, args);
        String applicationConfigurationDirectory = System.getenv("FIELD_ARCHIVE_DATA");

        if (applicationConfigurationDirectory == null) {
            throw new IllegalStateException("FIELD_ARCHIVE_DATA is not defined");
        }

        Path projectsDirectory = Paths.get(applicationConfigurationDirectory, "projects");

        try {
            Files.createDirectories(projectsDirectory);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot create projects directory : " + projectsDirectory, e);
        }

        LoggerFactory.getLogger(FieldArchiveApplication.class).info("Projects directory: {}", projectsDirectory);
    }

}
