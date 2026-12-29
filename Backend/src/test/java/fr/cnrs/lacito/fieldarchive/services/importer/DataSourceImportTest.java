package fr.cnrs.lacito.fieldarchive.services.importer;

import fr.cnrs.lacito.fieldarchive.dtos.ImporterResolutionStatus;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.ProjectDataChangedEvent;
import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.core.PremisTerms;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.CreateExternalDataSourceRequest;
import fr.cnrs.lacito.fieldarchive.dtos.CreateInternalDataSourceRequest;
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
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.model.vocabulary.RDFS;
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
        service.createInternalDataSource(new CreateInternalDataSourceRequest(PROJECT_NAME + "_internal", null, null));
    }

    @AfterEach
    void close() {
        ProjectContext.closeOpenProject();
        registry.close();
    }

    static Path lametaProject() throws Exception {
        return Path.of(DataSourceImportTest.class.getResource("/importer/lameta/Test2").toURI());
    }

    /** A defined folder of the user, as DefinedFolderService writes it; a null path: a folder to locate. */
    private String defineFolder(String name, Path path) {
        IRI folder = VALUE_FACTORY.createIRI(PREFIX + "/StorageLocation/" + name);
        try (RepositoryConnection connection = repo.getConnection()) {
            connection.add(folder, RDF.TYPE, PremisTerms.STORAGE_LOCATION, service.internalDataSourceGraphIri());
            connection.add(folder, RDFS.LABEL, VALUE_FACTORY.createLiteral(name), service.internalDataSourceGraphIri());
            if (path != null) locateFolder(connection, folder, path);
        }
        return folder.stringValue();
    }

    private void locateFolder(RepositoryConnection connection, IRI folder, Path path) {
        IRI projectPropertyGraph = VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE + "/projects#" + PROJECT_NAME + "/metadata");
        connection.remove(folder, null, null, projectPropertyGraph);
        connection.add(folder, RDF.TYPE, VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "DefinedFolder"), projectPropertyGraph);
        connection.add(folder, RDF.VALUE, VALUE_FACTORY.createLiteral(path.toString()), projectPropertyGraph);
    }

    private static ImportParameters fromDefinedFolder(String definedFolderIri) {
        return new ImportParameters(null, null, null, null, definedFolderIri, null);
    }

    private DataSourceDto createLameta(String shortName, Path input) {
        return createLameta(shortName, defineFolder(input.getFileName().toString(), input));
    }

    private DataSourceDto createLameta(String shortName, String definedFolderIri) {
        CreateExternalDataSourceRequest request = new CreateExternalDataSourceRequest();
        request.setShortName(shortName);
        request.setDisplayName("Lameta recordings");
        request.setImporterId("LAMETA"); // matched ignoring case, stored as "lameta"
        request.setDefinedFolderIri(definedFolderIri);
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
            assertThat(i.isDefinedFolderRequired()).isTrue();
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
        assertThat(ds.lastImport.warnings).contains("Empty metadata file ignored: " + Path.of("Sessions", "Session2", "131110_03_Source.WAV.meta"));
        assertThat(subjects(graph)).allSatisfy(s -> assertThat(s.stringValue()).startsWith(PREFIX + "/source/lameta-src/"));
        assertThat(events).hasAtLeastOneElementOfType(ProjectDataChangedEvent.class);

        // The source refers to the folder, whose path is read again at each import
        String lametaProjectPath = lametaProject().toString();
        assertThat(ds.definedFolderIri).isEqualTo(PREFIX + "/StorageLocation/Test2");
        assertThat(ds.definedFolderName).isEqualTo("Test2");
        assertThat(ds.sourceLocation).isEqualTo(lametaProject().toString());
        assertThat(ds.importerOptions).as("the folder is not an option to show").isEmpty();
        try (RepositoryConnection connection = repo.getConnection()) {
            IRI folder = VALUE_FACTORY.createIRI(ds.definedFolderIri);
            assertThat(connection.hasStatement(null, VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "sourceLocation"), null, false)).isFalse();
            assertThat(ds.lastImport.inputPathOrFileName).isEqualTo("Test2");
            assertThat(connection.getStatements(null, null, null, false, VALUE_FACTORY.createIRI(NamedGraphs.METADATA_GRAPH_IRI), graph).stream()
                    .map(statement -> statement.getObject().stringValue())).as("the path is written with the folder only").noneMatch(value -> value.contains(lametaProjectPath));
            assertThat(connection.hasStatement(null, PremisTerms.IS_PART_OF, folder, false, graph)).isTrue();
            assertThat(connection.getStatements(null, PremisTerms.IS_PART_OF, null, false, graph).stream().map(Statement::getObject).distinct()).containsExactly(folder);
        }

        // Nothing outside the source graph and the metadata graph
        try (RepositoryConnection connection = repo.getConnection()) {
            assertThat(connection.getContextIDs().stream().map(Resource::stringValue).toList())
                    .containsExactlyInAnyOrder(ds.graphIri, NamedGraphs.METADATA_GRAPH_IRI, service.internalDataSourceGraphIri().stringValue(),
                            RdfNamespaces.APP_NAMESPACE + "/projects#" + PROJECT_NAME + "/metadata");
        }

        // A re-import gives the same IRIs and the same statements
        Set<Resource> before = subjects(graph);
        ImportResultDto again = service.synchronizeExternalDataSource("lameta-src", new ImportParameters(null, null, null, null, null, null));
        assertThat(again.importedTripleCount).isEqualTo(ds.tripleCount);
        assertThat(again.importerId).isEqualTo("lameta");
        assertThat(subjects(graph)).isEqualTo(before);
    }

    @Test
    void aFailedImportKeepsThePreviousContent() throws Exception {
        DataSourceDto ds = createLameta("lameta-src", lametaProject());
        IRI graph = VALUE_FACTORY.createIRI(ds.graphIri);
        Path notALametaProject = Files.createDirectories(tmp.resolve("empty"));

        assertThatThrownBy(() -> service.synchronizeExternalDataSource("lameta-src", fromDefinedFolder(defineFolder("empty", notALametaProject))))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Import with lameta failed for " + notALametaProject);

        assertThat(size(graph)).isEqualTo(ds.tripleCount);
        // the folder of the failed import is not recorded
        assertThat(service.getDataSource("lameta-src").definedFolderIri).isEqualTo(ds.definedFolderIri);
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
                "http://corpus.example.org/tuwari/", null, null, null));
        assertThat(r.importedTripleCount).isPositive();

        DataSourceDto ds = service.getDataSource("lameta-src");
        // defaults and unknown options are not stored; the trailing slash is the plugin's business
        assertThat(ds.importerOptions).containsExactly(Map.entry("unmapped", "drop"));
        assertThat(ds.importBaseIri).isEqualTo("http://corpus.example.org/tuwari/");
        assertThat(subjects(VALUE_FACTORY.createIRI(ds.graphIri)))
                .allSatisfy(s -> assertThat(s.stringValue()).startsWith("http://corpus.example.org/tuwari/"));
    }

    @Test
    void aSourceFollowsItsFolder() throws Exception {
        Path project = copyOfTest2(tmp.resolve("before"));
        DataSourceDto ds = createLameta("lameta-src", project);
        IRI graph = VALUE_FACTORY.createIRI(ds.graphIri);
        Set<Resource> subjectsBefore = subjects(graph);

        // the disk moves: only the folder is located again
        Path movedProject = Files.move(project, Files.createDirectories(tmp.resolve("after")).resolve("Test2"));
        assertThatThrownBy(() -> service.synchronizeExternalDataSource("lameta-src", fromDefinedFolder(null)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("\"Test2\"").hasMessageContaining(project.toString());
        assertThat(size(graph)).as("the previous content is kept").isEqualTo(ds.tripleCount);
        try (RepositoryConnection connection = repo.getConnection()) {
            locateFolder(connection, VALUE_FACTORY.createIRI(ds.definedFolderIri), movedProject);
        }
        assertThat(service.synchronizeExternalDataSource("lameta-src", fromDefinedFolder(null)).importedTripleCount).isEqualTo(ds.tripleCount);
        assertThat(subjects(graph)).isEqualTo(subjectsBefore);
        assertThat(service.getDataSource("lameta-src").sourceLocation).isEqualTo(movedProject.toString());

        // another folder: the same entities, part of the new one
        String otherFolderIri = defineFolder("Other", movedProject);
        service.synchronizeExternalDataSource("lameta-src", fromDefinedFolder(otherFolderIri));
        assertThat(subjects(graph)).isEqualTo(subjectsBefore);
        assertThat(service.getDataSource("lameta-src").definedFolderIri).isEqualTo(otherFolderIri);
        try (RepositoryConnection connection = repo.getConnection()) {
            assertThat(connection.hasStatement(null, null, VALUE_FACTORY.createIRI(ds.definedFolderIri), false)).isFalse();
        }
    }

    private static Path copyOfTest2(Path parent) throws Exception {
        Path source = lametaProject();
        Path copy = Files.createDirectories(parent).resolve("Test2");
        try (var files = Files.walk(source)) {
            for (Path file : files.toList()) Files.copy(file, copy.resolve(source.relativize(file).toString()));
        }
        return copy;
    }

    @Test
    void onlyAFolderOfTheUserWithAPathIsImported() throws Exception {
        assertThatThrownBy(() -> createLameta("lameta-src", (String) null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Choose the folder");
        assertThatThrownBy(() -> createLameta("lameta-src", PREFIX + "/StorageLocation/unknown"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Not one of the folders");
        assertThatThrownBy(() -> createLameta("lameta-src", "no iri"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Not the IRI of a folder");
        assertThatThrownBy(() -> createLameta("lameta-src", defineFolder("ToLocate", null)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("\"ToLocate\"").hasMessageContaining("no path on this computer");
        // a location of the source itself is not a folder of the user
        DataSourceDto ds = createLameta("lameta-src", lametaProject());
        assertThatThrownBy(() -> service.synchronizeExternalDataSource("lameta-src", fromDefinedFolder(ds.importBaseIri + "/storageLocation/Sessions")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Not one of the folders");
    }

    /** A source imported by an earlier version has a path and no folder: the user chooses one. */
    @Test
    void aSourceWithAPathOnlyAsksForItsFolder() throws Exception {
        DataSourceDto ds = createLameta("lameta-src", lametaProject());
        IRI descriptor = VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE + "/datasource/lameta-src");
        IRI meta = VALUE_FACTORY.createIRI(NamedGraphs.METADATA_GRAPH_IRI);
        try (RepositoryConnection connection = repo.getConnection()) {
            connection.remove(descriptor, VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "definedFolder"), null, meta);
            connection.add(descriptor, VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "sourceLocation"), VALUE_FACTORY.createLiteral(lametaProject().toString()), meta);
        }
        DataSourceDto formerSource = service.getDataSource("lameta-src");
        assertThat(formerSource.definedFolderIri).isNull();
        assertThat(formerSource.sourceLocation).isEqualTo(lametaProject().toString());
        assertThatThrownBy(() -> service.synchronizeExternalDataSource("lameta-src", fromDefinedFolder(null)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Choose the folder");

        service.synchronizeExternalDataSource("lameta-src", fromDefinedFolder(ds.definedFolderIri));
        assertThat(service.getDataSource("lameta-src").definedFolderIri).isEqualTo(ds.definedFolderIri);
    }

    @Test
    void theFolderAndThePathReplaceEachOther() throws Exception {
        DataSourceDto ds = createLameta("lameta-src", lametaProject());
        Path ttl = Files.writeString(tmp.resolve("a.ttl"), "<http://ex.org/a> <http://ex.org/p> 1 .");

        // the edit form: another folder, then another importer with a path
        UpdateDataSourceRequest otherFolder = new UpdateDataSourceRequest();
        otherFolder.setDefinedFolderIri(defineFolder("Other", lametaProject()));
        service.updateDataSource("lameta-src", otherFolder);
        assertThat(service.getDataSource("lameta-src").definedFolderName).isEqualTo("Other");
        UpdateDataSourceRequest descriptionOnly = new UpdateDataSourceRequest();
        descriptionOnly.setDescription("A description");
        service.updateDataSource("lameta-src", descriptionOnly);
        assertThat(service.getDataSource("lameta-src").definedFolderName).isEqualTo("Other");
        UpdateDataSourceRequest rdfFile = new UpdateDataSourceRequest();
        rdfFile.setImporterId(RdfFileImporter.ID);
        rdfFile.setSourceLocation(ttl.toString());
        service.updateDataSource("lameta-src", rdfFile);
        assertThat(service.getDataSource("lameta-src").definedFolderIri).isNull();
        assertThat(service.getDataSource("lameta-src").sourceLocation).isEqualTo(ttl.toString());

        // the same with an import
        service.synchronizeExternalDataSource("lameta-src", new ImportParameters("lameta", null, null, null, ds.definedFolderIri, null));
        assertThat(service.getDataSource("lameta-src").definedFolderIri).isEqualTo(ds.definedFolderIri);
        service.synchronizeExternalDataSource("lameta-src", new ImportParameters(RdfFileImporter.ID, null, null, ttl.toString(), null, null));
        assertThat(service.getDataSource("lameta-src").definedFolderIri).isNull();
        assertThat(service.getDataSource("lameta-src").sourceLocation).isEqualTo(ttl.toString());
    }

    @Test
    void aPluginRefusesAnUpload() throws Exception {
        createLameta("lameta-src", lametaProject());
        MockMultipartFile upload = new MockMultipartFile("file", "a.ttl", "text/turtle", new byte[]{1});
        assertThatThrownBy(() -> service.synchronizeExternalDataSource("lameta-src",
                new ImportParameters(null, null, null, null, null, upload)))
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
        ImportResultDto r = service.synchronizeExternalDataSource("files", new ImportParameters(null, null, null, trig.toString(), null, null));
        assertThat(r.importedTripleCount).isEqualTo(2);
        assertThat(size(VALUE_FACTORY.createIRI(ds.graphIri))).isEqualTo(2);
        assertThat(service.getDataSource("files").sourceLocation).isEqualTo(trig.toString());

        // Upload of a Turtle file, chosen by its name
        MockMultipartFile upload = new MockMultipartFile("file", "x.ttl", "text/turtle",
                "<http://ex.org/d> <http://ex.org/p> 3 .".getBytes(StandardCharsets.UTF_8));
        assertThat(service.synchronizeExternalDataSource("files", new ImportParameters(null, null, null, null, null, upload))
                .importedTripleCount).isEqualTo(1);

        // A malformed file: 400 naming the file and the line, previous content kept
        Path bad = Files.writeString(tmp.resolve("bad.ttl"), "this is not turtle\n");
        assertThatThrownBy(() -> service.synchronizeExternalDataSource("files",
                new ImportParameters(null, null, null, bad.toString(), null, null)))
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
        assertThatThrownBy(() -> service.synchronizeExternalDataSource("gramps", new ImportParameters(null, null, null, null, null, null)))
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
        ImportResultDto r = service.synchronizeExternalDataSource("gramps", new ImportParameters(null, null, null, null, null, null));
        assertThat(r.importerId).isEqualTo(RdfFileImporter.ID);
        assertThat(service.getDataSource("gramps").storedImporterValue).isEqualTo(RdfFileImporter.ID);
    }
}
