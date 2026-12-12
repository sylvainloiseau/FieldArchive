package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.ProjectDataChangedEvent;
import fr.cnrs.lacito.fieldarchive.core.ProjectOpenedEvent;
import fr.cnrs.lacito.fieldarchive.dtos.ImportResultDto;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.ImportException;
import fr.cnrs.lacito.fieldarchive.exception.ServerErrorException;
import fr.cnrs.lacito.fieldarchive.services.matching.MatchingFileStore;
import fr.cnrs.lacito.fieldarchive.services.matching.config.MatchingConfigurationService;
import fr.cnrs.lacito.fieldarchive.services.question.QuestionHistoryService;
import fr.cnrs.lacito.fieldarchive.utils.ApplicationConfigurationDirectory;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.repository.Repository;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.eclipse.rdf4j.repository.RepositoryResult;
import org.eclipse.rdf4j.repository.util.RDFInserter;
import org.eclipse.rdf4j.rio.RDFFormat;
import org.eclipse.rdf4j.rio.RDFParser;
import org.eclipse.rdf4j.rio.RDFWriter;
import org.eclipse.rdf4j.rio.Rio;
import org.eclipse.rdf4j.rio.helpers.BasicParserSettings;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * The backup of a project: a zip of the internal data source, the metadata graph, the project
 * property graph and the same-as graph (TriG), plus the question history and the data matching
 * files. RiC-O and the external data sources are not in a backup.
 */
@Service
public class BackupService {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    private final ProjectService projectService;
    private final DataSourceService dataSourceService;
    private final RicoOntologyGraphService ricoOntologyGraphService;
    private final ApplicationConfigurationDirectory applicationConfigurationDirectory;
    private final ApplicationEventPublisher applicationEventPublisher;

    public BackupService(ProjectService projectService,
                         DataSourceService dataSourceService,
                         RicoOntologyGraphService ricoOntologyGraphService,
                         ApplicationConfigurationDirectory applicationConfigurationDirectory,
                         ApplicationEventPublisher applicationEventPublisher) {
        this.projectService = projectService;
        this.dataSourceService = dataSourceService;
        this.ricoOntologyGraphService = ricoOntologyGraphService;
        this.applicationConfigurationDirectory = applicationConfigurationDirectory;
        this.applicationEventPublisher = applicationEventPublisher;
    }

    public void writeBackupZip(OutputStream outputStream) {
        Repository repository = ProjectContext.getOpenProjectRepository();
        if (repository == null) {
            throw new BadRequestException("No project is open.");
        }

        String projectName = projectService.getOpenProject().name;
        IRI internalGraph = dataSourceService.internalDataSourceGraphIri();
        IRI metadataGraph = VALUE_FACTORY.createIRI(NamedGraphs.METADATA_GRAPH_IRI);
        IRI projectPropertyGraph = projectService.projectPropertyGraphCtx(projectName, VALUE_FACTORY);

        try (RepositoryConnection connection = repository.getConnection()) {
            ZipOutputStream zipStream = new ZipOutputStream(outputStream);
            zipStream.putNextEntry(new ZipEntry(projectName+"/project-backup.trig"));

            RDFWriter writer = Rio.createWriter(RDFFormat.TRIG, zipStream);

            connection.begin();
            writer.startRDF();

            try (RepositoryResult<Statement> statements =
                         connection.getStatements(null, null, null, false, internalGraph, metadataGraph, projectPropertyGraph,
                                 VALUE_FACTORY.createIRI(NamedGraphs.SAME_AS_GRAPH_IRI))) {
                for (Statement statement : statements) {
                    writer.handleStatement(statement); // keep context — this is a quad export
                }
            }

            writer.endRDF();
            connection.commit();

            zipStream.closeEntry();

            // The natural-language query history lives next to the store, outside the RDF data.
            Path questionHistoryFile = applicationConfigurationDirectory.projectDirectoryOf(projectName).resolve(QuestionHistoryService.FILE_NAME);
            if (Files.exists(questionHistoryFile)) {
                zipStream.putNextEntry(new ZipEntry(projectName + "/" + QuestionHistoryService.FILE_NAME));
                zipStream.write(Files.readAllBytes(questionHistoryFile));
                zipStream.closeEntry();
            }
            // Data matching decisions and configuration, also next to the store
            for (String matchingFileName : List.of(MatchingFileStore.FILE_NAME, MatchingConfigurationService.FILE_NAME)) {
                Path matchingFile = applicationConfigurationDirectory.projectDirectoryOf(projectName).resolve(matchingFileName);
                if (Files.exists(matchingFile)) {
                    zipStream.putNextEntry(new ZipEntry(projectName + "/" + matchingFileName));
                    zipStream.write(Files.readAllBytes(matchingFile));
                    zipStream.closeEntry();
                }
            }
            zipStream.finish();
        } catch (Exception e) {
            throw new ServerErrorException("Backup export failed: " + e.getMessage(), e);
        }
    }

    /* Restaure un projet depuis un backup (.zip contenant un .trig avec
        * les graphes InternalDataSource + métadonnées projet/datasource).
        * Le nom du projet est déduit du chemin interne du zip
        * (dossier parent de project-backup.trig), pas du nom de fichier uploadé.
    */
    public ImportResultDto restoreBackupZip(InputStream backupZipStream) {
        byte[] trigBytes = null;
        byte[] questionHistoryBytes = null;
        Map<String, byte[]> matchingFileBytesByFileName = new LinkedHashMap<>();
        String projectName = null;

        try (ZipInputStream zipEntries = new ZipInputStream(backupZipStream)) {
            ZipEntry entry;
            // Read every entry: the natural-language query history may come after the .trig
            while ((entry = zipEntries.getNextEntry()) != null) {
                if (entry.getName().endsWith("project-backup.trig")) {
                    // ex: "archive2025/project-backup.trig" → "archive2025"
                    String entryPath = entry.getName();
                    int lastSlashIndex = entryPath.lastIndexOf('/');
                    if (lastSlashIndex <= 0) {
                        throw new ImportException("Invalid Backup Project : Can't find project's name.");
                    }
                    projectName = entryPath.substring(0, lastSlashIndex);

                    ByteArrayOutputStream entryBytes = new ByteArrayOutputStream();
                    zipEntries.transferTo(entryBytes);
                    trigBytes = entryBytes.toByteArray();
                } else if (entry.getName().endsWith("/" + QuestionHistoryService.FILE_NAME)) {
                    ByteArrayOutputStream entryBytes = new ByteArrayOutputStream();
                    zipEntries.transferTo(entryBytes);
                    questionHistoryBytes = entryBytes.toByteArray();
                } else if (entry.getName().endsWith("/" + MatchingFileStore.FILE_NAME)
                        || entry.getName().endsWith("/" + MatchingConfigurationService.FILE_NAME)) {
                    ByteArrayOutputStream entryBytes = new ByteArrayOutputStream();
                    zipEntries.transferTo(entryBytes);
                    String matchingFileName = entry.getName().substring(entry.getName().lastIndexOf('/') + 1);
                    matchingFileBytesByFileName.put(matchingFileName, entryBytes.toByteArray());
                }
            }
        } catch (ImportException e) {
            throw e;
        } catch (Exception e) {
            throw new ImportException("Cannot read the archive : " + e.getMessage());
        }

        if (trigBytes == null || projectName == null) {
            throw new ImportException("No file project-backup.trig found.");
        }

        // 1) Create a new empty repository (fails if already exists)
        projectService.createAndOpenEmptyProjectStore(projectName);

        Repository repository = ProjectContext.getOpenProjectRepository();

        try (RepositoryConnection connection = repository.getConnection()) {
            connection.begin();

            try (InputStream trigStream = new ByteArrayInputStream(trigBytes)) {
                RDFParser parser = Rio.createParser(RDFFormat.TRIG);
                parser.getParserConfig().set(BasicParserSettings.VERIFY_URI_SYNTAX, false); // ✅ tolère les IRIs non strictement conformes (double '#')
                parser.getParserConfig().set(BasicParserSettings.VERIFY_RELATIVE_URIS, false);

                RDFInserter inserter = new RDFInserter(connection); // pas de enforceContext() : conserve les graphes tels qu'écrits dans le .trig
                parser.setRDFHandler(inserter);
                parser.parse(trigStream, "");
            }

            connection.commit();
        } catch (Exception e) {
            throw new ImportException("Failed to extract backup project's content: " + e.getMessage());
        }

        // 3) Recharger l'ontologie RICO — absente du backup, l'app en a besoin.
        //    ensureRicoLoaded() est idempotent : il ne réécrit rien si déjà présent.
        ricoOntologyGraphService.ensureRicoLoaded();

        // 4) The natural-language query history, when the backup has one
        if (questionHistoryBytes != null) {
            try {
                Files.write(applicationConfigurationDirectory.projectDirectoryOf(projectName).resolve(QuestionHistoryService.FILE_NAME),
                        questionHistoryBytes);
            } catch (Exception e) {
                System.err.println("WARNING: could not restore the natural-language query history: " + e.getMessage());
            }
        }
        // 5) Data matching decisions and configuration
        for (Map.Entry<String, byte[]> matchingFileEntry : matchingFileBytesByFileName.entrySet()) {
            try {
                Files.write(applicationConfigurationDirectory.projectDirectoryOf(projectName).resolve(matchingFileEntry.getKey()), matchingFileEntry.getValue());
            } catch (Exception e) {
                System.err.println("WARNING: could not restore " + matchingFileEntry.getKey() + ": " + e.getMessage());
            }
        }
        applicationEventPublisher.publishEvent(new ProjectDataChangedEvent(projectName));
        applicationEventPublisher.publishEvent(new ProjectOpenedEvent(projectName));

        long restoredStatementCount;
        try (RepositoryConnection connection = repository.getConnection()) {
            restoredStatementCount = connection.size();
        }
        return ImportResultDto.successful(restoredStatementCount);
    }
}
