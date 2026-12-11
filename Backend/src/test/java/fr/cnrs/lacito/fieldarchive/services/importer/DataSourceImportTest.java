package fr.cnrs.lacito.fieldarchive.services.importer;

import fr.cnrs.lacito.fieldarchive.dtos.ImporterResolutionStatus;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.ProjectDataChangedEvent;
import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.CreateExternalDataSourceRequest;
import fr.cnrs.lacito.fieldarchive.dtos.DataSourceDto;
import fr.cnrs.lacito.fieldarchive.dtos.ImportResultDto;
import fr.cnrs.lacito.fieldarchive.dtos.UpdateDataSourceRequest;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import fr.cnrs.lacito.fieldarchive.services.DataSourceService;
import fr.cnrs.lacito.fieldarchive.services.DataSourceService.ImportParameters;
import fr.cnrs.lacito.fieldarchive.services.ProjectService;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Resource;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.eclipse.rdf4j.repository.sail.SailRepository;
import org.eclipse.rdf4j.sail.memory.MemoryStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Imports into external data sources with the real lameta plugin (the jar copied by the build
 * into target/ricImporterPlugins) and with RDF files, on an in-memory store.
 */
class DataSourceImportTest {

    static final String PROJECT_NAME = "demo";
    static final String PREFIX = "http://example.org/demo";
    static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    @TempDir
    Path tmp;

    SailRepository repo;
    ImporterRegistry registry;
    DataSourceService service;
    final List<Object> events = new ArrayList<>();

    @BeforeEach
    void open() throws Exception {
        repo = new SailRepository(new MemoryStore());
        repo.init();
        try (RepositoryConnection connection = repo.getConnection()) {
            connection.add(VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE + "/projects#" + PROJECT_NAME), VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "prefix"),
                    VALUE_FACTORY.createLiteral(PREFIX), VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE + "/projects#" + PROJECT_NAME + "/metadata"));
        }
        ProjectContext.setOpenProject(repo, PROJECT_NAME);

        Path bundled = ImporterRegistry.defaultBundledPluginDirectory();
        assertThat(bundled).as("target/ricImporterPlugins, filled by the build").isNotNull();
        registry = new ImporterRegistry(bundled, tmp.resolve("user-plugins"));
        service = new DataSourceService(new ProjectService(null, null, null, events::add), registry, events::add);
    }

    @AfterEach
    void close() {
        ProjectContext.closeOpenProject();
        registry.close();
    }

    static Path lametaProject() throws Exception {
        return Path.of(DataSourceImportTest.class.getResource("/importer/lameta/Test2").toURI());
    }

    private DataSourceDto createLameta(String shortName, Path input) {
        CreateExternalDataSourceRequest request = new CreateExternalDataSourceRequest();
        request.setShortName(shortName);
        request.setDisplayName("Lameta recordings");
        request.setImporterId("LAMETA"); // matched ignoring case, stored as "lameta"
        request.setSourceLocation(input.toString());
        service.createExternalDataSource(request, null);
        return service.getDataSource(shortName);
    }

    private Set<Resource> subjects(IRI graph) {
        Set<Resource> out = new HashSet<>();
        try (RepositoryConnection connection = repo.getConnection(); var st = connection.getStatements(null, null, null, graph)) {
            st.forEach(s -> out.add(s.getSubject()));
        }
        return out;
    }

    private long size(IRI graph) {
        try (RepositoryConnection connection = repo.getConnection()) {
            return connection.size(graph);
        }
    }

    @Test
    void theBundledLametaPluginIsFound() {
        assertThat(registry.findImporterById("lameta")).get().satisfies(i -> {
            assertThat(i.origin()).isEqualTo(ImporterOrigin.BUNDLED);
            assertThat(i.inputKind().name()).isEqualTo("DIRECTORY");
            assertThat(i.version()).isNotBlank();
        });
        assertThat(registry.importerCatalog().importers()).last().extracting(Importer::id).isEqualTo(RdfFileImporter.ID);
    }

    @Test
    void importsALametaProjectStraightIntoTheSourceGraph() throws Exception {
        DataSourceDto ds = createLameta("lameta-src", lametaProject());
        IRI graph = VALUE_FACTORY.createIRI(ds.graphIri);

        assertThat(ds.importerId).isEqualTo("lameta");
        assertThat(ds.importerStatus).isEqualTo(ImporterResolutionStatus.PLUGIN);
        assertThat(ds.importBaseIri).isEqualTo(PREFIX + "/source/lameta-src");
        assertThat(ds.tripleCount).isPositive();
        assertThat(ds.lastImport.statementCount).isEqualTo(ds.tripleCount);
        assertThat(ds.lastImport.importerVersion).isNotBlank();
        // Test2 holds Test.sprj and empty .meta files: the plugin logs warnings, collected here
        assertThat(ds.lastImport.warnings).isNotEmpty();
        assertThat(subjects(graph)).allSatisfy(s -> assertThat(s.stringValue()).startsWith(PREFIX + "/source/lameta-src/"));
        assertThat(events).hasAtLeastOneElementOfType(ProjectDataChangedEvent.class);

        // Nothing outside the source graph and the metadata graph
        try (RepositoryConnection connection = repo.getConnection()) {
            assertThat(connection.getContextIDs().stream().map(Resource::stringValue).toList())
                    .containsExactlyInAnyOrder(ds.graphIri, NamedGraphs.METADATA_GRAPH_IRI,
                            RdfNamespaces.APP_NAMESPACE + "/projects#" + PROJECT_NAME + "/metadata");
        }

        // A re-import gives the same IRIs and the same statements
        Set<Resource> before = subjects(graph);
        ImportResultDto again = service.synchronizeExternalDataSource("lameta-src", new ImportParameters(null, null, null, null, null));
        assertThat(again.importedTripleCount).isEqualTo(ds.tripleCount);
        assertThat(again.importerId).isEqualTo("lameta");
        assertThat(subjects(graph)).isEqualTo(before);
    }

    @Test
    void aFailedImportKeepsThePreviousContent() throws Exception {
        DataSourceDto ds = createLameta("lameta-src", lametaProject());
        IRI graph = VALUE_FACTORY.createIRI(ds.graphIri);
        Path notALametaProject = Files.createDirectories(tmp.resolve("empty"));

        assertThatThrownBy(() -> service.synchronizeExternalDataSource("lameta-src",
                new ImportParameters(null, null, null, notALametaProject.toString(), null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Import with lameta failed for " + notALametaProject);

        assertThat(size(graph)).isEqualTo(ds.tripleCount);
        // the location of the failed import is not recorded
        assertThat(service.getDataSource("lameta-src").sourceLocation).isEqualTo(lametaProject().toString());
    }

    @Test
    void aFailedFirstImportCreatesNoSource() throws Exception {
        Path notALametaProject = Files.createDirectories(tmp.resolve("empty"));

        assertThatThrownBy(() -> createLameta("lameta-src", notALametaProject))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Import with lameta failed for " + notALametaProject);

        assertThatThrownBy(() -> service.getDataSource("lameta-src")).isInstanceOf(NotFoundException.class);
        IRI ds = VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE + "/datasource/lameta-src");
        try (RepositoryConnection connection = repo.getConnection()) {
            IRI meta = VALUE_FACTORY.createIRI(NamedGraphs.METADATA_GRAPH_IRI);
            assertThat(connection.hasStatement(ds, null, null, false, meta)).isFalse();
            assertThat(connection.hasStatement(null, null, ds, false, meta)).isFalse();
        }

        // the short name is free again
        DataSourceDto ds2 = createLameta("lameta-src", lametaProject());
        assertThat(ds2.tripleCount).isPositive();
        assertThat(size(VALUE_FACTORY.createIRI(ds2.graphIri))).isEqualTo(ds2.tripleCount);
    }

    @Test
    void optionsAndBaseIriAreRecordedAndUsed() throws Exception {
        createLameta("lameta-src", lametaProject());
        ImportResultDto r = service.synchronizeExternalDataSource("lameta-src", new ImportParameters(null,
                Map.of("unmapped", "drop", "includeContactInfo", "false", "unknown", "x"),
                "http://corpus.example.org/tuwari/", null, null));
        assertThat(r.importedTripleCount).isPositive();

        DataSourceDto ds = service.getDataSource("lameta-src");
        // defaults and unknown options are not stored; the trailing slash is the plugin's business
        assertThat(ds.importerOptions).containsExactly(Map.entry("unmapped", "drop"));
        assertThat(ds.importBaseIri).isEqualTo("http://corpus.example.org/tuwari/");
        assertThat(subjects(VALUE_FACTORY.createIRI(ds.graphIri)))
                .allSatisfy(s -> assertThat(s.stringValue()).startsWith("http://corpus.example.org/tuwari/"));
    }

    @Test
    void aDirectoryPluginRefusesAFileAndAnUpload() throws Exception {
        createLameta("lameta-src", lametaProject());
        Path file = Files.writeString(tmp.resolve("a.ttl"), "");
        assertThatThrownBy(() -> service.synchronizeExternalDataSource("lameta-src",
                new ImportParameters(null, null, null, file.toString(), null)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("reads a directory");
        MockMultipartFile upload = new MockMultipartFile("file", "a.ttl", "text/turtle", new byte[]{1});
        assertThatThrownBy(() -> service.synchronizeExternalDataSource("lameta-src",
                new ImportParameters(null, null, null, null, upload)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("reads a path");
    }

    @Test
    void rdfFilesOfAnyFormatGoIntoTheSourceGraph() throws Exception {
        Path rdfXml = Files.writeString(tmp.resolve("data.rdf"), """
                <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"
                         xmlns:rdfs="http://www.w3.org/2000/01/rdf-schema#">
                  <rdf:Description rdf:about="http://ex.org/a"><rdfs:label>A</rdfs:label></rdf:Description>
                </rdf:RDF>""");
        CreateExternalDataSourceRequest request = new CreateExternalDataSourceRequest();
        request.setShortName("files");
        request.setSourceLocation(rdfXml.toString());
        service.createExternalDataSource(request, null);
        DataSourceDto ds = service.getDataSource("files");
        assertThat(ds.importerId).isEqualTo(RdfFileImporter.ID);
        assertThat(ds.tripleCount).isEqualTo(1);

        // TriG: the statements' own graphs are replaced by the source's graph
        Path trig = Files.writeString(tmp.resolve("data.trig"),
                "<http://ex.org/g1> { <http://ex.org/b> <http://ex.org/p> 1 . }\n"
                        + "<http://ex.org/g2> { <http://ex.org/c> <http://ex.org/p> 2 . }\n");
        ImportResultDto r = service.synchronizeExternalDataSource("files", new ImportParameters(null, null, null, trig.toString(), null));
        assertThat(r.importedTripleCount).isEqualTo(2);
        assertThat(size(VALUE_FACTORY.createIRI(ds.graphIri))).isEqualTo(2);
        assertThat(service.getDataSource("files").sourceLocation).isEqualTo(trig.toString());

        // Upload of a Turtle file, chosen by its name
        MockMultipartFile upload = new MockMultipartFile("file", "x.ttl", "text/turtle",
                "<http://ex.org/d> <http://ex.org/p> 3 .".getBytes(StandardCharsets.UTF_8));
        assertThat(service.synchronizeExternalDataSource("files", new ImportParameters(null, null, null, null, upload))
                .importedTripleCount).isEqualTo(1);

        // A malformed file: 400 naming the file and the line, previous content kept
        Path bad = Files.writeString(tmp.resolve("bad.ttl"), "this is not turtle\n");
        assertThatThrownBy(() -> service.synchronizeExternalDataSource("files",
                new ImportParameters(null, null, null, bad.toString(), null)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("bad.ttl (line 1)");
        assertThat(size(VALUE_FACTORY.createIRI(ds.graphIri))).isEqualTo(1);
    }

    @Test
    void editingASourceKeepsItsLastSyncDate() throws Exception {
        Path ttl = Files.writeString(tmp.resolve("e.ttl"), "<http://ex.org/a> <http://ex.org/p> 1 .");
        CreateExternalDataSourceRequest request = new CreateExternalDataSourceRequest();
        request.setShortName("edited");
        request.setSourceLocation(ttl.toString());
        service.createExternalDataSource(request, null);
        String lastSyncedAt = service.getDataSource("edited").lastSyncedAt;
        assertThat(lastSyncedAt).isNotNull();

        Thread.sleep(5);
        UpdateDataSourceRequest description = new UpdateDataSourceRequest();
        description.setDescription("A new description");
        service.updateDataSource("edited", description);

        DataSourceDto edited = service.getDataSource("edited");
        assertThat(edited.description).isEqualTo("A new description");
        assertThat(edited.lastSyncedAt).isEqualTo(lastSyncedAt);
    }

    @Test
    void storedValuesWithoutPluginAreReportedMissing() throws Exception {
        Path ttl = Files.writeString(tmp.resolve("g.ttl"), "<http://ex.org/a> <http://ex.org/p> 1 .");
        CreateExternalDataSourceRequest request = new CreateExternalDataSourceRequest();
        request.setShortName("gramps");
        request.setSourceLocation(ttl.toString());
        service.createExternalDataSource(request, null);
        IRI ds = VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE + "/datasource/gramps");
        IRI tool = VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "sourceTool");
        IRI meta = VALUE_FACTORY.createIRI(NamedGraphs.METADATA_GRAPH_IRI);

        // Written by the former form
        try (RepositoryConnection connection = repo.getConnection()) {
            connection.remove(ds, tool, null, meta);
            connection.add(ds, tool, VALUE_FACTORY.createLiteral("Gramps"), meta);
        }
        DataSourceDto dto = service.getDataSource("gramps");
        assertThat(dto.importerStatus).isEqualTo(ImporterResolutionStatus.MISSING);
        assertThat(dto.importerId).isEqualTo("Gramps");
        assertThatThrownBy(() -> service.synchronizeExternalDataSource("gramps", new ImportParameters(null, null, null, null, null)))
                .isInstanceOf(ConflictException.class).hasMessageContaining("No plugin for this data source: \"Gramps\"");

        // Saving the other fields keeps the unknown value; an unknown new value is refused
        UpdateDataSourceRequest keep = new UpdateDataSourceRequest();
        keep.setImporterId("Gramps");
        service.updateDataSource("gramps", keep);
        UpdateDataSourceRequest unknown = new UpdateDataSourceRequest();
        unknown.setImporterId("tropy");
        assertThatThrownBy(() -> service.updateDataSource("gramps", unknown)).isInstanceOf(BadRequestException.class);

        // "Turn the value to raw RDF"
        try (RepositoryConnection connection = repo.getConnection()) {
            connection.remove(ds, tool, null, meta);
            connection.add(ds, tool, VALUE_FACTORY.createLiteral("Other"), meta);
        }
        assertThat(service.getDataSource("gramps").importerStatus).isEqualTo(ImporterResolutionStatus.RDF_FILE);
        ImportResultDto r = service.synchronizeExternalDataSource("gramps", new ImportParameters(null, null, null, null, null));
        assertThat(r.importerId).isEqualTo(RdfFileImporter.ID);
        assertThat(service.getDataSource("gramps").storedImporterValue).isEqualTo(RdfFileImporter.ID);
    }
}
