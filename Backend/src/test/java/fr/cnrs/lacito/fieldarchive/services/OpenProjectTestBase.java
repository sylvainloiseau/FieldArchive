package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.services.importer.ImporterRegistry;
import fr.cnrs.lacito.fieldarchive.utils.ApplicationConfigurationDirectory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** The services over a temporary data directory, with the project "alpha" created and open. */
abstract class OpenProjectTestBase {

    @TempDir Path dataDirectory;

    ApplicationConfigurationDirectory applicationConfigurationDirectory;
    ProjectService projectService;
    DataSourceService dataSourceService;
    InternalDataBookkeeping internalDataBookkeeping;
    RdfEntityService entityService;
    final List<Object> events = new ArrayList<>();

    @BeforeEach
    void createAndOpenProjectAlpha() throws Exception {
        Path projects = Files.createDirectories(dataDirectory.resolve("projects"));
        applicationConfigurationDirectory = new ApplicationConfigurationDirectory() {
            @Override public Path projectsDirectory() { return projects; }
        };
        ImporterRegistry registry = new ImporterRegistry(Files.createDirectories(dataDirectory.resolve("bundled")),
                Files.createDirectories(dataDirectory.resolve("user-plugins")));
        dataSourceService = new DataSourceService(null, registry, events::add);
        projectService = new ProjectService(new RicoOntologyGraphService(new RicoOntologyModel()), dataSourceService, applicationConfigurationDirectory, events::add);
        internalDataBookkeeping = new InternalDataBookkeeping();
        entityService = new RdfEntityService(projectService, dataSourceService, new OntologyService(new RicoOntologyModel()),
                internalDataBookkeeping, events::add);
        projectService.createProject("alpha", null, "http://ex.org/alpha");
    }

    @AfterEach
    void closeOpenProject() {
        ProjectContext.closeOpenProject();
    }
}
