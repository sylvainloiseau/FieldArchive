package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.CreateEntityRequest;
import fr.cnrs.lacito.fieldarchive.dtos.EntityDto;
import fr.cnrs.lacito.fieldarchive.dtos.EntityPropertyDto;
import fr.cnrs.lacito.fieldarchive.dtos.EntityPropertyValueDto;
import fr.cnrs.lacito.fieldarchive.dtos.EntityTypeDto;
import fr.cnrs.lacito.fieldarchive.dtos.ReplaceInternalPartOfEntityRequest;
import fr.cnrs.lacito.fieldarchive.dtos.ValueKind;
import fr.cnrs.lacito.fieldarchive.services.importer.ImporterRegistry;
import fr.cnrs.lacito.fieldarchive.utils.ApplicationConfigurationDirectory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Writes and reads of entities in the internal data source. */
class RdfEntityServiceTest {

    static final String RICO_PERSON = RdfNamespaces.RICO_NAMESPACE + "Person";
    static final String RDFS_LABEL = "http://www.w3.org/2000/01/rdf-schema#label";

    @TempDir Path dataDirectory;

    ProjectService projectService;
    DataSourceService dataSourceService;
    RdfEntityService entityService;
    final List<Object> events = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        Path projects = Files.createDirectories(dataDirectory.resolve("projects"));
        ApplicationConfigurationDirectory applicationConfigurationDirectory = new ApplicationConfigurationDirectory() {
            @Override public Path projectsDirectory() { return projects; }
        };
        ImporterRegistry registry = new ImporterRegistry(Files.createDirectories(dataDirectory.resolve("bundled")),
                Files.createDirectories(dataDirectory.resolve("user-plugins")));
        dataSourceService = new DataSourceService(null, registry, events::add);
        projectService = new ProjectService(new RicoOntologyGraphService(), dataSourceService, applicationConfigurationDirectory, events::add);
        entityService = new RdfEntityService(projectService, dataSourceService, new OntologyService(),
                new InternalDataBookkeeping(), events::add);
        projectService.createProject("alpha", null, "http://ex.org/alpha");
    }

    @AfterEach
    void tearDown() {
        ProjectContext.closeOpenProject();
    }

    static EntityPropertyDto literalProperty(String predicateIri, String value) {
        EntityPropertyValueDto propertyValue = new EntityPropertyValueDto();
        propertyValue.valueKind = ValueKind.LITERAL;
        propertyValue.value = value;
        EntityPropertyDto property = new EntityPropertyDto();
        property.predicateIri = predicateIri;
        property.valueKind = ValueKind.LITERAL;
        property.values = new ArrayList<>(List.of(propertyValue));
        return property;
    }

    EntityDto createPersonNamed(String name) {
        CreateEntityRequest request = new CreateEntityRequest();
        EntityTypeDto type = new EntityTypeDto();
        type.iri = RICO_PERSON;
        request.types = List.of(type);
        request.properties = List.of(literalProperty(RDFS_LABEL, name));
        return entityService.createEntity(request);
    }

    static EntityPropertyDto propertyOf(EntityDto entity, String predicateIri) {
        return entity.properties.stream().filter(property -> property.predicateIri.equals(predicateIri)).findFirst().orElse(null);
    }

    @Test
    void aPropertySentWithoutValuesRemovesItsInternalValues() {
        EntityDto created = createPersonNamed("Ada");
        assertThat(propertyOf(created, RDFS_LABEL)).isNotNull();

        ReplaceInternalPartOfEntityRequest request = new ReplaceInternalPartOfEntityRequest();
        EntityPropertyDto labelWithoutValues = literalProperty(RDFS_LABEL, "unused");
        labelWithoutValues.values = null;
        request.properties = List.of(labelWithoutValues);
        request.typeIris = List.of(RICO_PERSON);

        EntityDto replaced = entityService.replaceInternalPartOfEntity(created.iri, request);

        assertThat(propertyOf(replaced, RDFS_LABEL)).isNull();
    }

    @Test
    void internalValuesAndTypesCarryTheShortNameOfTheInternalSource() {
        EntityDto created = createPersonNamed("Ada");

        assertThat(propertyOf(created, RDFS_LABEL).values).extracting(value -> value.dataSourceShortName).containsOnly("alpha_internal");
        assertThat(created.types).extracting(type -> type.dataSourceShortName).containsOnly("alpha_internal");
    }
}
