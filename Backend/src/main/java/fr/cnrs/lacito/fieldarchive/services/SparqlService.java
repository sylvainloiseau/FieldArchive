package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.ProjectDataChangedEvent;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Resource;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.query.MalformedQueryException;
import org.eclipse.rdf4j.query.QueryLanguage;
import org.eclipse.rdf4j.query.TupleQuery;
import org.eclipse.rdf4j.query.TupleQueryResult;
import org.eclipse.rdf4j.query.Update;
import org.eclipse.rdf4j.query.parser.ParsedOperation;
import org.eclipse.rdf4j.query.parser.ParsedTupleQuery;
import org.eclipse.rdf4j.query.parser.ParsedUpdate;
import org.eclipse.rdf4j.query.parser.QueryParserUtil;
import org.eclipse.rdf4j.repository.Repository;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.eclipse.rdf4j.repository.sail.SailRepositoryConnection;
import org.eclipse.rdf4j.sail.NotifyingSailConnection;
import org.eclipse.rdf4j.sail.SailConnectionListener;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
public class SparqlService {

    /** Execution limit, in seconds, of a SELECT sent from the SPARQL page. */
    private static final int SPARQL_PAGE_SELECT_TIME_LIMIT_SECONDS = 60;

    private final DataSourceService dataSourceService;
    private final InternalDataBookkeeping internalDataBookkeeping;
    private final ApplicationEventPublisher applicationEventPublisher;

    public SparqlService(@Lazy DataSourceService dataSourceService, InternalDataBookkeeping internalDataBookkeeping,
                         ApplicationEventPublisher applicationEventPublisher) {
        this.dataSourceService = dataSourceService;
        this.internalDataBookkeeping = internalDataBookkeeping;
        this.applicationEventPublisher = applicationEventPublisher;
    }

    /** Parses a SPARQL query or runSparqlUpdate; throws a readable 400 on a syntax error. */
    public static ParsedOperation parseSparqlOperation(String sparql) {
        if (sparql == null || sparql.isBlank()) {
            throw new BadRequestException("The query is empty.");
        }
        try {
            return QueryParserUtil.parseOperation(QueryLanguage.SPARQL, sparql, null);
        } catch (MalformedQueryException e) {
            throw new BadRequestException("Invalid SPARQL: " + e.getMessage());
        }
    }

    public void runSparqlUpdate(String sparql) {

        requireProjectOpen();

        if (!(parseSparqlOperation(sparql) instanceof ParsedUpdate)) {
            throw new BadRequestException("This endpoint only accepts SPARQL UPDATE requests (INSERT, DELETE…).");
        }

        Repository repository = ProjectContext.getOpenProjectRepository();
        IRI internalGraph = dataSourceService.internalDataSourceGraphIri();

        try (RepositoryConnection connection = repository.getConnection()) {

            // Collect the subjects the runSparqlUpdate touches in the internal graph, for the internalDataBookkeeping triples.
            Set<Resource> changedSubjects = new LinkedHashSet<>();
            SailConnectionListener changedSubjectCollector = new SailConnectionListener() {
                @Override public void statementAdded(Statement st) { collect(st); }
                @Override public void statementRemoved(Statement st) { collect(st); }
                private void collect(Statement statement) {
                    if (internalGraph.equals(statement.getContext())) changedSubjects.add(statement.getSubject());
                }
            };
            NotifyingSailConnection notifyingSailConnection =
                    connection instanceof SailRepositoryConnection sailRepositoryConnection && sailRepositoryConnection.getSailConnection() instanceof NotifyingSailConnection sailConnection
                            ? sailConnection : null;
            if (notifyingSailConnection != null) notifyingSailConnection.addConnectionListener(changedSubjectCollector);

            connection.begin();
            try {
                Update sparqlUpdate = connection.prepareUpdate(QueryLanguage.SPARQL, sparql);
                sparqlUpdate.execute();

                // What existed before is read on a separate connection, which doesn't see this uncommitted runSparqlUpdate.
                // Snapshot first: the internalDataBookkeeping writes below are themselves reported to the listener.
                Set<Resource> changedSubjectsSnapshot = new LinkedHashSet<>(changedSubjects);
                Set<Resource> existedBefore = new HashSet<>();
                try (RepositoryConnection connectionNotSeeingUpdate = repository.getConnection()) {
                    for (Resource changedSubject : changedSubjectsSnapshot) {
                        if (connectionNotSeeingUpdate.hasStatement(changedSubject, null, null, false, internalGraph)) existedBefore.add(changedSubject);
                    }
                }
                internalDataBookkeeping.writeBookkeepingTriplesAfterSparqlUpdate(connection, internalGraph, changedSubjectsSnapshot, existedBefore);
                connection.commit();
            } catch (RuntimeException e) {
                if (connection.isActive()) connection.rollback();
                throw new BadRequestException("Error while executing the UPDATE: " + e.getMessage());
            } finally {
                if (notifyingSailConnection != null) notifyingSailConnection.removeConnectionListener(changedSubjectCollector);
            }
        }
        applicationEventPublisher.publishEvent(new ProjectDataChangedEvent(ProjectContext.getOpenProjectName()));
    }

    private void requireProjectOpen() {
        if (!ProjectContext.isProjectOpen()) throw new BadRequestException("Aucun projet ouvert.");
    }

    public List<Map<String, String>> runSparqlSelect(String sparql) {
        return runSparqlSelect(sparql, SPARQL_PAGE_SELECT_TIME_LIMIT_SECONDS);
    }

    public List<Map<String, String>> runSparqlSelect(String sparql, int maxExecutionSeconds) {
        requireProjectOpen();

        if (!(parseSparqlOperation(sparql) instanceof ParsedTupleQuery)) {
            throw new BadRequestException("This endpoint only accepts SELECT queries.");
        }

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            TupleQuery query = connection.prepareTupleQuery(QueryLanguage.SPARQL, sparql);
            query.setMaxExecutionTime(maxExecutionSeconds);
            try (TupleQueryResult queryResult = query.evaluate()) {
                List<String> bindingNames = queryResult.getBindingNames();
                List<Map<String, String>> resultRows = new ArrayList<>();
                while (queryResult.hasNext()) {
                    var bindingSet = queryResult.next();
                    Map<String, String> row = new LinkedHashMap<>();
                    for (String bindingName : bindingNames) {
                        row.put(bindingName, bindingSet.hasBinding(bindingName) ? bindingSet.getValue(bindingName).stringValue() : null);
                    }
                    resultRows.add(row);
                }
                return resultRows;
            }
        } catch (BadRequestException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new BadRequestException("Error while executing the SELECT: " + e.getMessage());
        }
    }
}
