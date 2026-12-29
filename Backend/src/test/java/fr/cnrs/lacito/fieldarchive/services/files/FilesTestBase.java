package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.dtos.CreateExternalDataSourceRequest;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.*;
import fr.cnrs.lacito.fieldarchive.services.DataSourceService;
import fr.cnrs.lacito.fieldarchive.services.InternalDataSourceTurtleService;
import fr.cnrs.lacito.fieldarchive.services.OpenProjectTestBase;
import fr.cnrs.lacito.fieldarchive.services.files.properties.EmbeddedMetadataReader;
import fr.cnrs.lacito.fieldarchive.services.files.properties.FileChecksumService;
import fr.cnrs.lacito.fieldarchive.services.files.candidate.DescriptionCandidateService;
import fr.cnrs.lacito.fieldarchive.services.files.candidate.SureSuggestionService;
import fr.cnrs.lacito.fieldarchive.services.files.transcription.TranscriptionService;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.junit.jupiter.api.BeforeEach;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** The services of the Files page over the project "alpha", and a directory {@code corpus} to define as a folder. */
abstract class FilesTestBase extends OpenProjectTestBase {

    static final String EX = "http://ex.org/";
    static final String PREFIXES = """
            @prefix ex: <http://ex.org/> .
            @prefix rico: <https://www.ica.org/standards/RiC/ontology#> .
            @prefix premis: <http://www.loc.gov/premis/rdf/v3/> .
            @prefix relSubType: <http://id.loc.gov/vocabulary/preservation/relationshipSubType/> .
            @prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
            @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
            @prefix dcterms: <http://purl.org/dc/terms/> .
            @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
            """;

    Path corpus;
    DefinedFolderStore definedFolderStore;
    FileIndexService fileIndexService;
    FolderScanService folderScanService;
    DefinedFolderService definedFolderService;
    FilesSettingsStore filesSettingsStore;
    EmbeddedMetadataReader embeddedMetadataReader;
    FileChecksumService fileChecksumService;
    FolderItemService folderItemService;
    FileAssociationService fileAssociationService;
    TranscriptionService transcriptionService;
    AssociationPlanner associationPlanner;
    DescribeTogetherService describeTogetherService;
    DescriptionCandidateService descriptionCandidateService;
    SureSuggestionService sureSuggestionService;
    EntityWithoutFileService entityWithoutFileService;
    RelinkCandidateService relinkCandidateService;
    FileVerificationService fileVerificationService;
    FileReportService fileReportService;

    @BeforeEach
    void createFileServices() throws IOException {
        corpus = Files.createDirectories(dataDirectory.resolve("disk/corpus"));
        dataSourceService = importingDataSourceService();
        definedFolderStore = new DefinedFolderStore(dataSourceService);
        fileIndexService = new FileIndexService(definedFolderStore, dataSourceService, entityService, ontologyService);
        folderScanService = new FolderScanService();
        definedFolderService = new DefinedFolderService(definedFolderStore, fileIndexService, folderScanService, dataSourceService, entityService,
                ontologyService, internalDataBookkeeping, events::add);
        filesSettingsStore = new FilesSettingsStore();
        transcriptionService = new TranscriptionService(filesSettingsStore);
        embeddedMetadataReader = new EmbeddedMetadataReader();
        fileChecksumService = new FileChecksumService();
        folderItemService = new FolderItemService(definedFolderStore, fileIndexService, folderScanService, embeddedMetadataReader, transcriptionService);
        FileContentComparer fileContentComparer = new FileContentComparer();
        fileAssociationService = new FileAssociationService(fileIndexService, filesSettingsStore, dataSourceService, entityService, ontologyService,
                internalDataBookkeeping, embeddedMetadataReader, fileContentComparer, fileChecksumService, events::add);
        associationPlanner = new AssociationPlanner(definedFolderStore, fileIndexService, folderScanService, folderItemService, filesSettingsStore, transcriptionService,
                embeddedMetadataReader, ontologyService);
        describeTogetherService = new DescribeTogetherService(associationPlanner, fileAssociationService);
        descriptionCandidateService = new DescriptionCandidateService(fileIndexService, folderScanService, folderItemService, fileContentComparer, transcriptionService);
        sureSuggestionService = new SureSuggestionService(fileIndexService, folderScanService, transcriptionService, new SureSuggestionWriter(associationPlanner, fileAssociationService));
        entityWithoutFileService = new EntityWithoutFileService(fileIndexService, folderScanService);
        relinkCandidateService = new RelinkCandidateService(fileIndexService, folderScanService, fileChecksumService);
        fileVerificationService = new FileVerificationService(fileIndexService, definedFolderStore, fileChecksumService);
        fileReportService = new FileReportService(folderItemService, fileIndexService, definedFolderStore, folderScanService);
    }

    /** Creates a file of the corpus with some content. */
    Path writeFile(String relativePath, String content) throws IOException {
        Path file = corpus.resolve(relativePath);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, content);
    }

    DefinedFolderDto defineCorpus() {
        return definedFolderService.createDefinedFolder(new CreateDefinedFolderRequest("MyCorpus", corpus.toString(), null));
    }

    /** Scans the corpus and waits for the end, as the page does before it asks for anything. */
    void scanCorpus(String definedFolderIri) {
        folderScanService.scanAndWait(definedFolderStore.getDefinedFolder(definedFolderIri));
    }

    void importTurtle(String turtle) {
        new InternalDataSourceTurtleService(dataSourceService, events::add)
                .importTurtleIntoInternalDataSource(new ByteArrayInputStream((PREFIXES + turtle).getBytes(StandardCharsets.UTF_8)), EX);
        fileIndexService.forgetIndexes();
    }

    /** The answer of a SPARQL ASK over the whole store. */
    boolean ask(String pattern) {
        String prefixes = PREFIXES.replace("@prefix", "PREFIX").replace("> .", ">");
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            return connection.prepareBooleanQuery(prefixes + "ASK { " + pattern + " }").evaluate();
        }
    }

    /** How many solutions a pattern has over the whole store. */
    int count(String pattern) {
        String prefixes = PREFIXES.replace("@prefix", "PREFIX").replace("> .", ">");
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection();
             var result = connection.prepareTupleQuery(prefixes + "SELECT * WHERE { " + pattern + " }").evaluate()) {
            int solutionCount = 0;
            while (result.hasNext()) {
                result.next();
                solutionCount++;
            }
            return solutionCount;
        }
    }

    /** An external data source, filled with some Turtle. */
    void importExternalTurtle(String shortName, String turtle) throws IOException {
        Path file = Files.writeString(dataDirectory.resolve(shortName + ".ttl"), PREFIXES + turtle);
        CreateExternalDataSourceRequest request = new CreateExternalDataSourceRequest();
        request.setShortName(shortName);
        request.setSourceLocation(file.toString());
        dataSourceService.createExternalDataSource(request, null);
        fileIndexService.forgetIndexes();
    }

    void synchronize(String shortName) {
        dataSourceService.synchronizeExternalDataSource(shortName, new DataSourceService.ImportParameters(null, null, null, null, null, null));
        fileIndexService.forgetIndexes();
    }

    /** The one of the base class is built before the project service, without which nothing is imported. */
    private DataSourceService importingDataSourceService() {
        return new DataSourceService(projectService, importerRegistry, events::add);
    }
}
