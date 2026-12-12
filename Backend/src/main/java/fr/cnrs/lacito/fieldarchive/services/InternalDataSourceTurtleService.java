package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.ProjectDataChangedEvent;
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
import org.eclipse.rdf4j.rio.RDFParseException;
import org.eclipse.rdf4j.rio.RDFParser;
import org.eclipse.rdf4j.rio.RDFWriter;
import org.eclipse.rdf4j.rio.Rio;
import org.eclipse.rdf4j.rio.helpers.BasicParserSettings;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.io.OutputStream;

/**
 * The internal data source as a Turtle file: the *internal export*, and the import of a Turtle
 * file into the internal data source of the open project.
 */
@Service
public class InternalDataSourceTurtleService {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    private final DataSourceService dataSourceService;
    private final ApplicationEventPublisher applicationEventPublisher;

    public InternalDataSourceTurtleService(DataSourceService dataSourceService,
                                           ApplicationEventPublisher applicationEventPublisher) {
        this.dataSourceService = dataSourceService;
        this.applicationEventPublisher = applicationEventPublisher;
    }

    /**
     * Exports only the InternalDataSource named graph (the data the user
     * actually created/imported in the app) as plain Turtle triples.
     * The named graph itself is NOT part of the output — Turtle has no
     * notion of context, so the statements come out as bare triples,
     * ready to be fed into any other RDF-consuming application.
     */
    public void writeInternalDataSourceAsTurtle(OutputStream outputStream) {
        Repository repository = ProjectContext.getOpenProjectRepository();
        if (repository == null) {
            throw new BadRequestException("No project is open.");
        }

        IRI internalGraph = dataSourceService.internalDataSourceGraphIri();

        try (RepositoryConnection connection = repository.getConnection()) {
            RDFWriter writer = Rio.createWriter(RDFFormat.TURTLE, outputStream);

            connection.begin();
            writer.startRDF();

            try (RepositoryResult<Statement> statements =
                         connection.getStatements(null, null, null, false, internalGraph)) {
                for (Statement statement : statements) {
                    // Re-emit as a context-free statement so the writer never
                    // even sees the graph — belt and braces alongside Turtle's
                    // own lack of context support.
                    writer.handleStatement(VALUE_FACTORY.createStatement(
                            statement.getSubject(), statement.getPredicate(), statement.getObject()));
                }
            }

            writer.endRDF();
            connection.commit();
        } catch (Exception e) {
            throw new ServerErrorException("Export failed: " + e.getMessage(), e);
        }
    }

    /** Imports a Turtle file into the internal data source of the open project. */
    public ImportResultDto importTurtleIntoInternalDataSource(InputStream turtleStream, String baseIri) {
        Repository repository = ProjectContext.getOpenProjectRepository();
        if (repository == null) {
            throw new BadRequestException("No project is open.");
        }
        return importTurtleIntoGraph(turtleStream, baseIri, dataSourceService.internalDataSourceGraphIri());
    }

    /** Imports a Turtle file into a named graph of the open project, every statement being moved into it. */
    public ImportResultDto importTurtleIntoGraph(InputStream turtleStream, String baseIri, IRI targetGraph) {
        Repository repository = ProjectContext.getOpenProjectRepository();
        if (repository == null) {
            throw new BadRequestException("No project is open.");
        }
        try (RepositoryConnection connection = repository.getConnection()) {
            connection.begin();

            RDFInserter graphInserter = new RDFInserter(connection);
            graphInserter.enforceContext(targetGraph);

            RDFParser parser = Rio.createParser(RDFFormat.TURTLE);
            parser.setRDFHandler(graphInserter);
            parser.getParserConfig()
                    .set(BasicParserSettings.VERIFY_RELATIVE_URIS, false);

            parser.parse(turtleStream, baseIri);

            connection.commit();
            applicationEventPublisher.publishEvent(new ProjectDataChangedEvent(ProjectContext.getOpenProjectName()));
            // The size of the whole target graph after the import, not the number of statements imported.
            long targetGraphSizeAfterImport = connection.size(targetGraph);
            ImportResultDto result = ImportResultDto.successful(targetGraphSizeAfterImport);
            result.targetGraphIri = targetGraph.stringValue();
            return result;
        } catch (RDFParseException e) {
            throw new ImportException(e.getLineNumber(), e.getColumnNumber(), e.getMessage());
        } catch (Exception e) {
            throw new ImportException("Import failed: " + e.getMessage());
        }
    }
}
