package fr.cnrs.lacito.fieldarchive.services;

import java.util.ArrayList;
import org.slf4j.LoggerFactory;
import org.slf4j.Logger;
import fr.cnrs.lacito.fieldarchive.utils.BackedUpProjectFile;
import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.ProjectDataChangedEvent;
import fr.cnrs.lacito.fieldarchive.core.ProjectOpenedEvent;
import fr.cnrs.lacito.fieldarchive.dtos.ImportResultDto;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.ImportException;
import fr.cnrs.lacito.fieldarchive.exception.ServerErrorException;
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

    private static final Logger LOGGER = LoggerFactory.getLogger(BackupService.class);
    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    private final ProjectService projectService;
    private final DataSourceService dataSourceService;
    private final RicoOntologyGraphService ricoOntologyGraphService;
    private final List<BackedUpProjectFile> backedUpProjectFiles;
    private final ApplicationEventPublisher applicationEventPublisher;

    public BackupService(ProjectService projectService,
                         DataSourceService dataSourceService,
                         RicoOntologyGraphService ricoOntologyGraphService,
                         List<BackedUpProjectFile> backedUpProjectFiles,
                         ApplicationEventPublisher applicationEventPublisher) {
        this.projectService = projectService;
        this.dataSourceService = dataSourceService;
        this.ricoOntologyGraphService = ricoOntologyGraphService;
        this.backedUpProjectFiles = List.copyOf(backedUpProjectFiles);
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

            // The files next to the store, outside the RDF data (question history, data matching)
            for (BackedUpProjectFile backedUpProjectFile : backedUpProjectFiles) {
                byte[] fileBytes = backedUpProjectFile.rawBytesOrNull(projectName);
                if (fileBytes == null) continue;
                zipStream.putNextEntry(new ZipEntry(projectName + "/" + backedUpProjectFile.fileName()));
                zipStream.write(fileBytes);
                zipStream.closeEntry();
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
        Map<String, BackedUpProjectFile> backedUpProjectFileByFileName = new LinkedHashMap<>();
        for (BackedUpProjectFile backedUpProjectFile : backedUpProjectFiles) backedUpProjectFileByFileName.put(backedUpProjectFile.fileName(), backedUpProjectFile);
        Map<BackedUpProjectFile, byte[]> fileBytesByBackedUpProjectFile = new LinkedHashMap<>();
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
                } else {
                    String entryFileName = entry.getName().substring(entry.getName().lastIndexOf('/') + 1);
                    BackedUpProjectFile backedUpProjectFile = backedUpProjectFileByFileName.get(entryFileName);
                    if (backedUpProjectFile != null && entry.getName().contains("/")) {
                        ByteArrayOutputStream entryBytes = new ByteArrayOutputStream();
                        zipEntries.transferTo(entryBytes);
                        fileBytesByBackedUpProjectFile.put(backedUpProjectFile, entryBytes.toByteArray());
                    }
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

        // 4) The files next to the store (question history, data matching), when the backup has them
        List<String> unrestoredFileWarnings = new ArrayList<>();
        for (Map.Entry<BackedUpProjectFile, byte[]> backedUpFileAndBytes : fileBytesByBackedUpProjectFile.entrySet()) {
            String fileName = backedUpFileAndBytes.getKey().fileName();
            try {
                backedUpFileAndBytes.getKey().restoreFromBackup(projectName, backedUpFileAndBytes.getValue());
            } catch (Exception e) {
                LOGGER.warn("Backup of {}: could not restore {}", projectName, fileName, e);
                unrestoredFileWarnings.add("Could not restore " + fileName + ": " + e.getMessage());
            }
        }
        applicationEventPublisher.publishEvent(new ProjectDataChangedEvent(projectName));
        applicationEventPublisher.publishEvent(new ProjectOpenedEvent(projectName));

        long restoredStatementCount;
        try (RepositoryConnection connection = repository.getConnection()) {
            restoredStatementCount = connection.size();
        }
        ImportResultDto importResult = ImportResultDto.successful(restoredStatementCount);
        importResult.warnings = List.copyOf(unrestoredFileWarnings);
        return importResult;
    }
}
