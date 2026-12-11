package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.exception.ImportException;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.repository.Repository;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.eclipse.rdf4j.repository.RepositoryResult;
import org.eclipse.rdf4j.rio.RDFFormat;
import org.eclipse.rdf4j.rio.RDFWriter;
import org.eclipse.rdf4j.rio.Rio;
import org.springframework.stereotype.Service;

import fr.cnrs.lacito.fieldarchive.services.matching.MatchingFileStore;
import fr.cnrs.lacito.fieldarchive.services.matching.config.MatchingConfigurationService;
import fr.cnrs.lacito.fieldarchive.services.question.QuestionHistoryService;
import fr.cnrs.lacito.fieldarchive.utils.ApplicationConfigurationDirectory;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Service
public class FileExportService {
    private static final ValueFactory vf = SimpleValueFactory.getInstance();
    private final ProjectService projectService;
    private final DataSourceService dsService;
    private final ApplicationConfigurationDirectory projectsDirectory;

    public FileExportService(ProjectService projectService, DataSourceService dsService, ApplicationConfigurationDirectory projectsDirectory) {
        this.projectService = projectService;
        this.dsService = dsService;
        this.projectsDirectory = projectsDirectory;
    }

    /**
     * Exports only the InternalDataSource named graph (the data the user
     * actually created/imported in the app) as plain Turtle triples.
     * The named graph itself is NOT part of the output — Turtle has no
     * notion of context, so the statements come out as bare triples,
     * ready to be fed into any other RDF-consuming application.
     */
    public void exportInternalDataSource(OutputStream out) {
        Repository repo = ProjectContext.getRepository();
        if (repo == null) {
            throw new ImportException("No project opened");
        }

        String projectName = projectService.readCurrentProject().name;
        IRI ctxInternal = dsService.internalDataSourceGraphIri();

        try (RepositoryConnection conn = repo.getConnection()) {
            RDFWriter writer = Rio.createWriter(RDFFormat.TURTLE, out);

            conn.begin();
            writer.startRDF();

            try (RepositoryResult<Statement> statements =
                         conn.getStatements(null, null, null, false, ctxInternal)) {
                for (Statement st : statements) {
                    // Re-emit as a context-free statement so the writer never
                    // even sees the graph — belt and braces alongside Turtle's
                    // own lack of context support.
                    writer.handleStatement(
                            vf.createStatement(st.getSubject(), st.getPredicate(), st.getObject()));
                }
            }

            writer.endRDF();
            conn.commit();
        } catch (Exception e) {
            throw new ImportException("Export failed: " + e.getMessage());
        }
    }

    public void exportBackup(OutputStream zipOut) {
        Repository repo = ProjectContext.getRepository();
        if (repo == null) {
            throw new ImportException("No project opened");
        }

        String projectName = projectService.readCurrentProject().name;
        IRI ctxInternal = dsService.internalDataSourceGraphIri();
        IRI ctxMeta = vf.createIRI(NamedGraphs.METADATA_GRAPH_IRI);
        IRI projectPropertyGraph = projectService.projectPropertyGraphCtx(projectName, vf);

        try (RepositoryConnection conn = repo.getConnection()) {
            ZipOutputStream zip = new ZipOutputStream(zipOut);
            zip.putNextEntry(new ZipEntry(projectName+"/project-backup.trig"));

            RDFWriter writer = Rio.createWriter(RDFFormat.TRIG, zip);

            conn.begin();
            writer.startRDF();

            try (RepositoryResult<Statement> statements =
                         conn.getStatements(null, null, null, false, ctxInternal, ctxMeta, projectPropertyGraph,
                                 vf.createIRI(NamedGraphs.SAME_AS_GRAPH_IRI))) {
                for (Statement st : statements) {
                    writer.handleStatement(st); // keep context — this is a quad export
                }
            }

            writer.endRDF();
            conn.commit();

            zip.closeEntry();

            // The natural-language query history lives next to the store, outside the RDF data.
            Path history = projectsDirectory.getPublicPath().resolve(projectName).resolve(QuestionHistoryService.FILE_NAME);
            if (Files.exists(history)) {
                zip.putNextEntry(new ZipEntry(projectName + "/" + QuestionHistoryService.FILE_NAME));
                zip.write(Files.readAllBytes(history));
                zip.closeEntry();
            }
            // Data matching decisions and configuration, also next to the store
            for (String name : List.of(MatchingFileStore.FILE_NAME, MatchingConfigurationService.FILE_NAME)) {
                Path file = projectsDirectory.getPublicPath().resolve(projectName).resolve(name);
                if (Files.exists(file)) {
                    zip.putNextEntry(new ZipEntry(projectName + "/" + name));
                    zip.write(Files.readAllBytes(file));
                    zip.closeEntry();
                }
            }
            zip.finish();
        } catch (Exception e) {
            throw new ImportException("Backup export failed: " + e.getMessage());
        }
    }
}
