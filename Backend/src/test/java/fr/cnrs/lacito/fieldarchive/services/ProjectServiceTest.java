package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.ProjectDto;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import fr.cnrs.lacito.fieldarchive.services.importer.ImporterRegistry;
import fr.cnrs.lacito.fieldarchive.utils.ApplicationConfigurationDirectory;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Creating, renaming and reopening projects (bugs 31 and 32 of the components-naming plan). */
class ProjectServiceTest {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();
    private static final String RICO_PERSON = RdfNamespaces.RICO_NAMESPACE + "Person";

    @TempDir Path dataDirectory;

    ProjectService projectService;
    DataSourceService dataSourceService;
    RdfEntityService entityService;
    InternalDataSourceTurtleService internalDataSourceTurtleService;
    ImporterRegistry registry;
    final List<Object> events = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        Path projects = Files.createDirectories(dataDirectory.resolve("projects"));
        ApplicationConfigurationDirectory applicationConfigurationDirectory = new ApplicationConfigurationDirectory() {
            @Override public Path projectsDirectory() { return projects; }
        };
        registry = new ImporterRegistry(Files.createDirectories(dataDirectory.resolve("bundled")),
                Files.createDirectories(dataDirectory.resolve("user-plugins")));
        dataSourceService = new DataSourceService(null, registry, events::add);
        projectService = new ProjectService(new RicoOntologyGraphService(new RicoOntologyModel()), dataSourceService, applicationConfigurationDirectory, events::add);
        entityService = new RdfEntityService(projectService, dataSourceService, new OntologyService(new RicoOntologyModel()),
                new InternalDataBookkeeping(), events::add);
        internalDataSourceTurtleService = new InternalDataSourceTurtleService(dataSourceService, events::add);
    }

    @AfterEach
    void tearDown() {
        ProjectContext.closeOpenProject();

    }

    private void addToInternalSource(String subject, String label) {
        IRI internalGraph = dataSourceService.internalDataSourceGraphIri();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            connection.add(VALUE_FACTORY.createIRI(subject), VALUE_FACTORY.createIRI("http://www.w3.org/2000/01/rdf-schema#label"),
                    VALUE_FACTORY.createLiteral(label), internalGraph);
        }
    }

    private String exportedInternalSource() {
        ByteArrayOutputStream turtle = new ByteArrayOutputStream();
        internalDataSourceTurtleService.writeInternalDataSourceAsTurtle(turtle);
        return turtle.toString(StandardCharsets.UTF_8);
    }

    @Test
    void renamingTheOpenProjectKeepsItsPrefixDatesAndInternalSource() throws Exception {
        ProjectDto created = projectService.createProject("alpha", "first", "http://ex.org/alpha");
        addToInternalSource("http://ex.org/alpha/Person/1", "Ada");

        projectService.updateProject("alpha", "beta", "renamed");
        projectService.updateProject("beta", "gamma", "renamed twice");

        ProjectDto current = projectService.getOpenProject();
        assertThat(current.isOpen).isTrue();
        assertThat(current.name).isEqualTo("gamma");
        assertThat(current.iriPrefix).isEqualTo("http://ex.org/alpha");
        assertThat(current.createdAt).isEqualTo(created.createdAt);
        assertThat(current.description).isEqualTo("renamed twice");

        // The internal source keeps the name it was created with, and is still found.
        assertThat(dataSourceService.internalDataSourceShortName()).isEqualTo("alpha_internal");
        assertThat(exportedInternalSource()).contains("Ada");
        // New entity IRIs still use the prefix; existing IRIs are not rewritten.
        assertThat(entityService.mintNewEntityIri(RICO_PERSON).stringValue()).startsWith("http://ex.org/alpha/Person/");

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            assertThat(connection.size(projectService.projectPropertyGraphCtx("alpha", VALUE_FACTORY))).isZero();
            assertThat(connection.size(projectService.projectPropertyGraphCtx("beta", VALUE_FACTORY))).isZero();
        }
    }

    private static String storedTripleIndexesOf(Path storeDirectory) throws Exception {
        java.util.Properties tripleProperties = new java.util.Properties();
        try (var reader = Files.newBufferedReader(storeDirectory.resolve("triples.prop"))) {
            tripleProperties.load(reader);
        }
        return tripleProperties.getProperty("triple-indexes");
    }

    @Test
    void aProjectStoreGetsTheObjectIndexAndTheListingOfClosedProjectsKeepsIt() throws Exception {
        projectService.createProject("alpha", null, "http://ex.org/alpha");
        addToInternalSource("http://ex.org/alpha/Person/1", "Ada");
        Path storeDirectory = dataDirectory.resolve("projects").resolve("alpha").resolve("store");
        assertThat(storedTripleIndexesOf(storeDirectory)).isEqualTo(ProjectService.PROJECT_STORE_TRIPLE_INDEXES);

        projectService.closeProject();
        // a store of an earlier version, without the object index
        var earlierRepository = new org.eclipse.rdf4j.repository.sail.SailRepository(
                new org.eclipse.rdf4j.sail.nativerdf.NativeStore(storeDirectory.toFile(), "spoc,posc"));
        earlierRepository.init();
        earlierRepository.shutDown();
        assertThat(storedTripleIndexesOf(storeDirectory)).isEqualTo("spoc,posc");

        projectService.openProject("alpha");
        assertThat(storedTripleIndexesOf(storeDirectory)).isEqualTo(ProjectService.PROJECT_STORE_TRIPLE_INDEXES);
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            assertThat(connection.hasStatement(null, null, VALUE_FACTORY.createLiteral("Ada"), false)).isTrue();
        }

        projectService.closeProject();
        projectService.listProjects();
        assertThat(storedTripleIndexesOf(storeDirectory)).isEqualTo(ProjectService.PROJECT_STORE_TRIPLE_INDEXES);
    }

    @Test
    void aTurtleImportCountsTheStatementsItRead() {
        projectService.createProject("alpha", null, "http://ex.org/alpha");
        addToInternalSource("http://ex.org/alpha/Person/1", "Ada");
        String turtle = """
                @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
                <http://ex.org/alpha/Person/2> rdfs:label "Grace" .
                <http://ex.org/alpha/Person/3> rdfs:label "Alan" .
                <http://ex.org/alpha/Person/4> rdfs:label "Barbara" .
                """;

        var importResult = internalDataSourceTurtleService.importTurtleIntoInternalDataSource(
                new java.io.ByteArrayInputStream(turtle.getBytes(StandardCharsets.UTF_8)), "http://ex.org/alpha");

        assertThat(importResult.importedTripleCount).isEqualTo(3);
        assertThat(exportedInternalSource()).contains("Ada", "Grace");
    }

    @Test
    void aProjectWhoseStoreCannotBeReadIsListedAsUnreadable() throws Exception {
        projectService.createProject("alpha", null, "http://ex.org/alpha");
        Path brokenStore = Files.createDirectories(dataDirectory.resolve("projects").resolve("broken").resolve("store"));
        Files.writeString(brokenStore.resolve("triples.prop"), "triple-indexes=not an index\n");

        ProjectDto broken = projectService.listProjects().stream()
                .filter(project -> project.name.equals("broken")).findFirst().orElseThrow();

        assertThat(broken.isUnreadable).isTrue();
        assertThat(broken.iriPrefix).isNull();
        assertThat(projectService.listProjects()).filteredOn(project -> project.name.equals("alpha"))
                .singleElement().satisfies(alpha -> assertThat(alpha.isUnreadable).isFalse());
    }

    @Test
    void renamingAProjectThatIsNotOpenKeepsTheOpenOne() throws Exception {
        projectService.createProject("alpha", null, "http://ex.org/alpha");
        projectService.createProject("beta", null, "http://ex.org/beta");

        ProjectDto answered = projectService.updateProject("alpha", "delta", null);

        assertThat(answered.name).isEqualTo("delta");
        assertThat(answered.iriPrefix).isEqualTo("http://ex.org/alpha");
        assertThat(answered.isOpen).isFalse();
        assertThat(projectService.getOpenProject().name).isEqualTo("beta");
        ProjectDto renamed = projectService.listProjects().stream()
                .filter(project -> project.name.equals("delta")).findFirst().orElseThrow();
        assertThat(renamed.iriPrefix).isEqualTo("http://ex.org/alpha");
        assertThat(renamed.isOpen).isFalse();
    }

    @Test
    void aFailedCreationKeepsTheOpenProjectAndLeavesNoDirectory() {
        projectService.createProject("alpha", null, "http://ex.org/alpha");

        assertThatThrownBy(() -> projectService.createProject("bad name!", null, "http://ex.org/bad"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> projectService.createProject("other", null, "not an iri"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> projectService.createProject("alpha", null, "http://ex.org/again"))
                .isInstanceOf(ConflictException.class);

        assertThat(projectService.getOpenProject().name).isEqualTo("alpha");
        assertThat(projectService.listProjects()).extracting(project -> project.name).containsExactly("alpha");
        assertThat(dataDirectory.resolve("projects").resolve("bad name!")).doesNotExist();
        assertThat(dataDirectory.resolve("projects").resolve("other")).doesNotExist();
    }

    @Test
    void openingAProjectDamagedByTheFormerRenameRecoversItsProperties() throws Exception {
        ProjectDto created = projectService.createProject("alpha", "first", "http://ex.org/alpha");
        projectService.closeProject();
        // What the former rename left: the directory moved, the property graph still under the old name.
        // Renamed twice: alpha -> zeta -> epsilon; the first rename wrote a label and dates under zeta.
        Path projects = dataDirectory.resolve("projects");
        Files.move(projects.resolve("alpha"), projects.resolve("epsilon"));
        var repository = new org.eclipse.rdf4j.repository.sail.SailRepository(
                new org.eclipse.rdf4j.sail.nativerdf.NativeStore(projects.resolve("epsilon").resolve("store").toFile()));
        try (RepositoryConnection connection = repository.getConnection()) {
            connection.add(VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE + "/projects#zeta"), VALUE_FACTORY.createIRI("http://www.w3.org/2000/01/rdf-schema#label"),
                    VALUE_FACTORY.createLiteral("zeta"), projectService.projectPropertyGraphCtx("zeta", VALUE_FACTORY));
        } finally {
            repository.shutDown();
        }

        ProjectDto opened = projectService.openProject("epsilon");

        assertThat(opened.iriPrefix).isEqualTo("http://ex.org/alpha");
        assertThat(opened.createdAt).isEqualTo(created.createdAt);
        assertThat(opened.description).isEqualTo("first");
        assertThat(entityService.mintNewEntityIri(RICO_PERSON).stringValue()).startsWith("http://ex.org/alpha/Person/");
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            assertThat(connection.size(projectService.projectPropertyGraphCtx("alpha", VALUE_FACTORY))).isZero();
            assertThat(connection.size(projectService.projectPropertyGraphCtx("zeta", VALUE_FACTORY))).isZero();
        }
    }
}
