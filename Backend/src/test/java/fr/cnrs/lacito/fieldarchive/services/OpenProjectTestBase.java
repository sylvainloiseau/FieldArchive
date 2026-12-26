package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.CreateEntityRequest;
import fr.cnrs.lacito.fieldarchive.dtos.EntityDto;
import fr.cnrs.lacito.fieldarchive.dtos.EntityPropertyDto;
import fr.cnrs.lacito.fieldarchive.dtos.EntityPropertyValueDto;
import fr.cnrs.lacito.fieldarchive.dtos.EntityTypeDto;
import fr.cnrs.lacito.fieldarchive.dtos.ValueKind;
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
public abstract class OpenProjectTestBase {

    protected static final String RICO_PERSON = RdfNamespaces.RICO_NAMESPACE + "Person";
    protected static final String RDFS_LABEL = "http://www.w3.org/2000/01/rdf-schema#label";

    @TempDir protected Path dataDirectory;

    protected ApplicationConfigurationDirectory applicationConfigurationDirectory;
    protected ProjectService projectService;
    protected ImporterRegistry importerRegistry;
    /** Built before projectService, so without it (the @Lazy cycle of the application): no import. */
    protected DataSourceService dataSourceService;
    protected InternalDataBookkeeping internalDataBookkeeping;
    protected OntologyService ontologyService;
    protected RdfEntityService entityService;
    protected final List<Object> events = new ArrayList<>();

    @BeforeEach
    protected void createAndOpenProjectAlpha() throws Exception {
        Path projects = Files.createDirectories(dataDirectory.resolve("projects"));
        applicationConfigurationDirectory = new ApplicationConfigurationDirectory() {
            @Override public Path projectsDirectory() { return projects; }
        };
        importerRegistry = new ImporterRegistry(Files.createDirectories(dataDirectory.resolve("bundled")),
                Files.createDirectories(dataDirectory.resolve("user-plugins")));
        dataSourceService = new DataSourceService(null, importerRegistry, events::add);
        projectService = new ProjectService(new RicoOntologyGraphService(new RicoOntologyModel()), dataSourceService, applicationConfigurationDirectory, events::add);
        internalDataBookkeeping = new InternalDataBookkeeping();
        ontologyService = new OntologyService(new RicoOntologyModel());
        entityService = new RdfEntityService(projectService, dataSourceService, ontologyService, internalDataBookkeeping, events::add);
        projectService.createProject("alpha", null, "http://ex.org/alpha");
    }

    @AfterEach
    protected void closeOpenProject() {
        ProjectContext.closeOpenProject();
    }

    protected static EntityPropertyDto literalProperty(String predicateIri, String value) {
        EntityPropertyValueDto propertyValue = new EntityPropertyValueDto();
        propertyValue.valueKind = ValueKind.LITERAL;
        propertyValue.value = value;
        EntityPropertyDto property = new EntityPropertyDto();
        property.predicateIri = predicateIri;
        property.valueKind = ValueKind.LITERAL;
        property.values = new ArrayList<>(List.of(propertyValue));
        return property;
    }

    protected EntityDto createPersonNamed(String name) {
        CreateEntityRequest request = new CreateEntityRequest();
        EntityTypeDto type = new EntityTypeDto();
        type.iri = RICO_PERSON;
        request.types = List.of(type);
        request.properties = List.of(literalProperty(RDFS_LABEL, name));
        return entityService.createEntity(request);
    }

}
