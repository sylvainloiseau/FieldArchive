package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.ProjectDataChangedEvent;
import fr.cnrs.lacito.fieldarchive.dtos.SparqlResultCellDto;
import fr.cnrs.lacito.fieldarchive.dtos.SparqlSelectResultDto;
import fr.cnrs.lacito.fieldarchive.dtos.ValueKind;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.SparqlSyntaxException;
import org.eclipse.rdf4j.model.Literal;
import org.eclipse.rdf4j.model.Value;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.model.vocabulary.RDF4J;
import org.eclipse.rdf4j.model.vocabulary.XSD;
import org.eclipse.rdf4j.query.BindingSet;
import org.eclipse.rdf4j.query.Dataset;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Resource;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.query.MalformedQueryException;
import org.eclipse.rdf4j.query.QueryLanguage;
import org.eclipse.rdf4j.query.TupleQuery;
import org.eclipse.rdf4j.query.TupleQueryResult;
import org.eclipse.rdf4j.query.Update;
import org.eclipse.rdf4j.query.impl.SimpleDataset;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class SparqlService {

    /** Execution limit, in seconds, of a SELECT sent from the SPARQL page. */
    private static final int SPARQL_PAGE_SELECT_TIME_LIMIT_SECONDS = 60;

    /** The most rows the SPARQL page receives; a longer result is cut, and says so ({@code isTruncated}). */
    public static final int SPARQL_PAGE_MAX_RESULT_ROWS = 10_000;

    /** The position RDF4J's parser gives in its messages: "… at line 3, column 12." */
    private static final Pattern PARSE_ERROR_POSITION_PATTERN = Pattern.compile("line (\\d+), column (\\d+)");

    private final DataSourceService dataSourceService;
    private final InternalDataBookkeeping internalDataBookkeeping;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final RdfEntityService rdfEntityService;

    public SparqlService(@Lazy DataSourceService dataSourceService, InternalDataBookkeeping internalDataBookkeeping,
                         ApplicationEventPublisher applicationEventPublisher, @Lazy RdfEntityService rdfEntityService) {
        this.dataSourceService = dataSourceService;
        this.internalDataBookkeeping = internalDataBookkeeping;
        this.applicationEventPublisher = applicationEventPublisher;
        this.rdfEntityService = rdfEntityService;
    }

    /** Parses a SPARQL query or runSparqlUpdate; throws a readable 400 on a syntax error. */
    public static ParsedOperation parseSparqlOperation(String sparql) {
        if (sparql == null || sparql.isBlank()) {
            throw new BadRequestException("The query is empty.");
        }
        try {
            return QueryParserUtil.parseOperation(QueryLanguage.SPARQL, sparql, null);
        } catch (MalformedQueryException e) {
            throw sparqlSyntaxExceptionOf(e);
        }
    }

    /** The parse error with its position, when the parser's message gives one. */
    static SparqlSyntaxException sparqlSyntaxExceptionOf(MalformedQueryException malformedQueryException) {
        String parserMessage = String.valueOf(malformedQueryException.getMessage());
        Matcher positionMatcher = PARSE_ERROR_POSITION_PATTERN.matcher(parserMessage);
        Integer lineNumber = null;
        Integer columnNumber = null;
        if (positionMatcher.find()) {
            lineNumber = Integer.valueOf(positionMatcher.group(1));
            columnNumber = Integer.valueOf(positionMatcher.group(2));
        }
        // the parser's message goes on with the long list of the tokens it expected: its first line is enough
        int endOfFirstLine = parserMessage.indexOf('\n');
        String firstLineOfMessage = endOfFirstLine > 0 ? parserMessage.substring(0, endOfFirstLine) : parserMessage;
        return new SparqlSyntaxException("Invalid SPARQL: " + firstLineOfMessage, lineNumber, columnNumber);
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
        if (!ProjectContext.isProjectOpen()) throw new BadRequestException("No project is open.");
    }

    public List<Map<String, String>> runSparqlSelect(String sparql) {
        return runSparqlSelect(sparql, SPARQL_PAGE_SELECT_TIME_LIMIT_SECONDS);
    }

    public List<Map<String, String>> runSparqlSelect(String sparql, int maxExecutionSeconds) {
        return runSparqlSelect(sparql, maxExecutionSeconds, false);
    }

    /**
     * A SELECT asked by a natural-language agent, which sends the result to an external service: it does not see the
     * project property graph, which holds the absolute paths of the defined folders (they can reveal a user name).
     */
    public List<Map<String, String>> runSparqlSelectForAgent(String sparql, int maxExecutionSeconds) {
        return runSparqlSelect(sparql, maxExecutionSeconds, true);
    }

    private static final IRI NO_GRAPH = SimpleValueFactory.getInstance().createIRI("urn:fieldarchive:no-graph");

    /** Every graph of the project (or those the query asks for, FROM) but the project property graph. */
    private static Dataset datasetWithoutProjectPropertyGraph(RepositoryConnection connection, Dataset datasetOfQuery) {
        IRI projectPropertyGraph = ProjectService.projectPropertyGraphCtx(ProjectContext.getOpenProjectName(), connection.getValueFactory());
        SimpleDataset dataset = new SimpleDataset();
        if (datasetOfQuery != null) {
            datasetOfQuery.getDefaultGraphs().stream().filter(graph -> !projectPropertyGraph.equals(graph)).forEach(dataset::addDefaultGraph);
            datasetOfQuery.getNamedGraphs().stream().filter(graph -> !projectPropertyGraph.equals(graph)).forEach(dataset::addNamedGraph);
            // an empty dataset would mean every graph: a graph that does not exist stands for "none"
            dataset.addDefaultGraph(NO_GRAPH);
            dataset.addNamedGraph(NO_GRAPH);
            return dataset;
        }
        dataset.addDefaultGraph(RDF4J.NIL); // the statements without a graph
        try (var graphs = connection.getContextIDs()) {
            for (Resource graph : graphs) {
                if (!(graph instanceof IRI graphIri) || projectPropertyGraph.equals(graphIri)) continue;
                dataset.addDefaultGraph(graphIri);
                dataset.addNamedGraph(graphIri);
            }
        }
        return dataset;
    }

    private List<Map<String, String>> runSparqlSelect(String sparql, int maxExecutionSeconds, boolean isForAgent) {
        requireProjectOpen();

        if (!(parseSparqlOperation(sparql) instanceof ParsedTupleQuery parsedQuery)) {
            throw new BadRequestException("This endpoint only accepts SELECT queries.");
        }

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            TupleQuery query = connection.prepareTupleQuery(QueryLanguage.SPARQL, sparql);
            query.setMaxExecutionTime(maxExecutionSeconds);
            if (isForAgent) query.setDataset(datasetWithoutProjectPropertyGraph(connection, parsedQuery.getDataset()));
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

    /**
     * A SELECT run from the SPARQL page: typed cells, the display names of the IRIs that are entities, at most
     * {@link #SPARQL_PAGE_MAX_RESULT_ROWS} rows.
     */
    public SparqlSelectResultDto runSparqlSelectForSparqlPage(String sparql) {
        requireProjectOpen();
        if (!(parseSparqlOperation(sparql) instanceof ParsedTupleQuery)) {
            throw new BadRequestException("This endpoint only accepts SELECT queries.");
        }
        long startedAtMillis = System.currentTimeMillis();
        List<String> columnNames;
        List<Map<String, Value>> valueRows = new ArrayList<>();
        boolean isTruncated = false;
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            TupleQuery query = connection.prepareTupleQuery(QueryLanguage.SPARQL, sparql);
            query.setMaxExecutionTime(SPARQL_PAGE_SELECT_TIME_LIMIT_SECONDS);
            try (TupleQueryResult queryResult = query.evaluate()) {
                columnNames = new ArrayList<>(queryResult.getBindingNames());
                while (queryResult.hasNext()) {
                    if (valueRows.size() >= SPARQL_PAGE_MAX_RESULT_ROWS) {
                        isTruncated = true;
                        break;
                    }
                    BindingSet bindingSet = queryResult.next();
                    Map<String, Value> valueRow = new LinkedHashMap<>();
                    for (String columnName : columnNames) {
                        Value value = bindingSet.getValue(columnName);
                        if (value != null) valueRow.put(columnName, value);
                    }
                    valueRows.add(valueRow);
                }
            }
        } catch (MalformedQueryException e) {
            throw sparqlSyntaxExceptionOf(e);
        } catch (BadRequestException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new BadRequestException("Error while executing the SELECT: " + e.getMessage());
        }

        Set<IRI> distinctIris = new LinkedHashSet<>();
        for (Map<String, Value> valueRow : valueRows) {
            for (Value value : valueRow.values()) if (value instanceof IRI iri) distinctIris.add(iri);
        }
        Map<String, String> displayNameByEntityIri = rdfEntityService.displayNameByEntityIriAmong(distinctIris);

        List<Map<String, SparqlResultCellDto>> rows = new ArrayList<>(valueRows.size());
        for (Map<String, Value> valueRow : valueRows) {
            Map<String, SparqlResultCellDto> row = new LinkedHashMap<>();
            valueRow.forEach((columnName, value) -> row.put(columnName, resultCellOf(value, displayNameByEntityIri)));
            rows.add(row);
        }
        return new SparqlSelectResultDto(columnNames, rows, isTruncated, System.currentTimeMillis() - startedAtMillis);
    }

    private static SparqlResultCellDto resultCellOf(Value value, Map<String, String> displayNameByEntityIri) {
        if (value instanceof IRI iri) {
            return new SparqlResultCellDto(ValueKind.IRI, iri.stringValue(), null, null, displayNameByEntityIri.get(iri.stringValue()));
        }
        if (value instanceof Literal literal) {
            String language = literal.getLanguage().orElse(null);
            IRI datatype = literal.getDatatype();
            boolean hasNoDatatypeToShow = datatype == null || XSD.STRING.equals(datatype) || RDF.LANGSTRING.equals(datatype);
            return new SparqlResultCellDto(ValueKind.LITERAL, literal.getLabel(), hasNoDatatypeToShow ? null : datatype.stringValue(), language, null);
        }
        return new SparqlResultCellDto(ValueKind.OTHER, value.stringValue(), null, null, null);
    }
}
