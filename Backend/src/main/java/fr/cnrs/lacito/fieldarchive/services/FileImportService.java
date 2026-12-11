package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.dtos.ImportResultDto;
import fr.cnrs.lacito.fieldarchive.exception.ImportException;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.repository.Repository;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.eclipse.rdf4j.repository.util.RDFInserter;
import org.eclipse.rdf4j.rio.RDFFormat;
import org.eclipse.rdf4j.rio.RDFParseException;
import org.eclipse.rdf4j.rio.RDFParser;
import org.eclipse.rdf4j.rio.Rio;
import org.eclipse.rdf4j.rio.helpers.BasicParserSettings;
import org.springframework.stereotype.Service;

import fr.cnrs.lacito.fieldarchive.core.ProjectDataChangedEvent;
import fr.cnrs.lacito.fieldarchive.core.ProjectOpenedEvent;
import fr.cnrs.lacito.fieldarchive.services.matching.MatchingFileStore;
import fr.cnrs.lacito.fieldarchive.services.matching.config.MatchingConfigurationService;
import fr.cnrs.lacito.fieldarchive.services.question.QuestionHistoryService;
import fr.cnrs.lacito.fieldarchive.utils.ApplicationConfigurationDirectory;
import org.springframework.context.ApplicationEventPublisher;

import java.io.InputStream;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

@Service
public class FileImportService {

    private static final ValueFactory vf = SimpleValueFactory.getInstance();
    private final ProjectService projectService;
    private final DataSourceService dsService;
    private final RicoOntologyGraphService builtinOntologyService; // ✅ pour recharger RICO après restauration
    private final ApplicationConfigurationDirectory projectsDirectory;
    private final ApplicationEventPublisher events;

    public FileImportService(ProjectService projectService,
                             DataSourceService dsService,
                             RicoOntologyGraphService builtinOntologyService,
                             ApplicationConfigurationDirectory projectsDirectory,
                             ApplicationEventPublisher events
    ) {
        this.projectService = projectService;
        this.dsService = dsService;
        this.builtinOntologyService = builtinOntologyService;
        this.projectsDirectory = projectsDirectory;
        this.events = events;
    }

    public ImportResultDto importTurtle(InputStream ttlStream, String baseURI, String graphName) {
        Repository repo = ProjectContext.getRepository();
        if (repo == null) {
            throw new ImportException("No project opened");
        }
        String projectName = projectService.readCurrentProject().name;
        IRI ctxName;
        if (graphName == null || graphName.isEmpty()) {
            ctxName = dsService.internalDataSourceGraphIri();
        } else {
            ctxName = dsService.getGraphIri(graphName);
        }
        return importTurtle(ttlStream, baseURI, ctxName);
    }

    // overload: already resolved the target graph, skip the lookup entirely
    public ImportResultDto importTurtle(InputStream ttlStream, String baseURI, IRI ctxName) {
        Repository repo = ProjectContext.getRepository();
        if (repo == null) {
            throw new ImportException("No project opened");
        }
        try (RepositoryConnection conn = repo.getConnection()) {
            conn.begin();

            RDFInserter inserter = new RDFInserter(conn);
            inserter.enforceContext(ctxName);

            RDFParser parser = Rio.createParser(RDFFormat.TURTLE);
            parser.setRDFHandler(inserter);
            parser.getParserConfig()
                    .set(BasicParserSettings.VERIFY_RELATIVE_URIS, false);

            parser.parse(ttlStream, baseURI);

            conn.commit();
            events.publishEvent(new ProjectDataChangedEvent(ProjectContext.getProjectName()));
            ImportResultDto result = ImportResultDto.success(conn.size(ctxName));
            result.targetGraphIri = ctxName.stringValue();
            return result;
        } catch (RDFParseException e) {
            throw new ImportException(e.getLineNumber(), e.getColumnNumber(), e.getMessage());
        } catch (Exception e) {
            throw new ImportException("Import failed: " + e.getMessage());
        }
    }


    /* Restaure un projet depuis un backup (.zip contenant un .trig avec
        * les graphes InternalDataSource + métadonnées projet/datasource).
        * Le nom du projet est déduit du chemin interne du zip
        * (dossier parent de project-backup.trig), pas du nom de fichier uploadé.
    */
    public ImportResultDto importBackup(InputStream zipStream) {
        byte[] trigContent = null;
        byte[] historyContent = null;
        Map<String, byte[]> matchingFiles = new LinkedHashMap<>();
        String projectName = null;

        try (ZipInputStream zip = new ZipInputStream(zipStream)) {
            ZipEntry entry;
            // Read every entry: the natural-language query history may come after the .trig
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.getName().endsWith("project-backup.trig")) {
                    // ex: "archive2025/project-backup.trig" → "archive2025"
                    String entryPath = entry.getName();
                    int slash = entryPath.lastIndexOf('/');
                    if (slash <= 0) {
                        throw new ImportException("Invalid Backup Project : Can't find project's name.");
                    }
                    projectName = entryPath.substring(0, slash);

                    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                    zip.transferTo(buffer);
                    trigContent = buffer.toByteArray();
                } else if (entry.getName().endsWith("/" + QuestionHistoryService.FILE_NAME)) {
                    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                    zip.transferTo(buffer);
                    historyContent = buffer.toByteArray();
                } else if (entry.getName().endsWith("/" + MatchingFileStore.FILE_NAME)
                        || entry.getName().endsWith("/" + MatchingConfigurationService.FILE_NAME)) {
                    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                    zip.transferTo(buffer);
                    String name = entry.getName().substring(entry.getName().lastIndexOf('/') + 1);
                    matchingFiles.put(name, buffer.toByteArray());
                }
            }
        } catch (ImportException e) {
            throw e;
        } catch (Exception e) {
            throw new ImportException("Cannot read the archive : " + e.getMessage());
        }

        if (trigContent == null || projectName == null) {
            throw new ImportException("No file project-backup.trig found.");
        }

        // 1) Create a new empty repo (fails if already exists)
        projectService.initEmptyProjectRepository(projectName);

        Repository repo = ProjectContext.getRepository();

        try (RepositoryConnection conn = repo.getConnection()) {
            conn.begin();

            try (InputStream trigStream = new ByteArrayInputStream(trigContent)) {
                RDFParser parser = Rio.createParser(RDFFormat.TRIG);
                parser.getParserConfig().set(BasicParserSettings.VERIFY_URI_SYNTAX, false); // ✅ tolère les IRIs non strictement conformes (double '#')
                parser.getParserConfig().set(BasicParserSettings.VERIFY_RELATIVE_URIS, false);

                RDFInserter inserter = new RDFInserter(conn); // pas de enforceContext() : conserve les graphes tels qu'écrits dans le .trig
                parser.setRDFHandler(inserter);
                parser.parse(trigStream, "");
            }

            conn.commit();
        } catch (Exception e) {
            throw new ImportException("Failed to extract backup project's content: " + e.getMessage());
        }

        // 3) Recharger l'ontologie RICO — absente du backup, l'app en a besoin.
        //    ensureRicoLoaded() est idempotent : il ne réécrit rien si déjà présent.
        builtinOntologyService.ensureRicoLoaded();

        // 4) The natural-language query history, when the backup has one
        if (historyContent != null) {
            try {
                Files.write(projectsDirectory.getPublicPath().resolve(projectName).resolve(QuestionHistoryService.FILE_NAME),
                        historyContent);
            } catch (Exception e) {
                System.err.println("WARNING: could not restore the natural-language query history: " + e.getMessage());
            }
        }
        // 5) Data matching decisions and configuration
        for (Map.Entry<String, byte[]> f : matchingFiles.entrySet()) {
            try {
                Files.write(projectsDirectory.getPublicPath().resolve(projectName).resolve(f.getKey()), f.getValue());
            } catch (Exception e) {
                System.err.println("WARNING: could not restore " + f.getKey() + ": " + e.getMessage());
            }
        }
        events.publishEvent(new ProjectDataChangedEvent(projectName));
        events.publishEvent(new ProjectOpenedEvent(projectName));

        return ImportResultDto.success(repo.getConnection().size());
    }

}
