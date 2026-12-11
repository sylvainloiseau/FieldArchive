package fr.cnrs.lacito.fieldarchive.services.question;

import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.services.InternalDataBookkeeping;
import fr.cnrs.lacito.fieldarchive.services.SparqlService;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Resource;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.query.Dataset;
import org.eclipse.rdf4j.query.algebra.*;
import org.eclipse.rdf4j.query.algebra.helpers.collectors.StatementPatternCollector;
import org.eclipse.rdf4j.query.parser.ParsedOperation;
import org.eclipse.rdf4j.query.parser.ParsedTupleQuery;
import org.eclipse.rdf4j.query.parser.ParsedUpdate;
import org.eclipse.rdf4j.query.parser.sparql.SPARQLUpdateDataBlockParser;
import org.eclipse.rdf4j.rio.helpers.StatementCollector;

import java.io.StringReader;
import java.util.*;
import java.util.function.Predicate;

/**
 * Checks a generated query before it is shown to the user (decisions 4 and 10 of the plan):
 * the operation matches the announced type; an UPDATE writes only into the internal graph,
 * with explicit GRAPH clauses (no WITH), never LOAD / CLEAR / DROP / CREATE / COPY / MOVE / ADD,
 * never the bookkeeping triples; and every concrete subject it writes exists.
 */
public final class SparqlGuard {

    private SparqlGuard() {}

    public static final class CheckedSparql {
        public final Set<String> writtenSubjectIris = new LinkedHashSet<>();
        public final Set<String> newEntityPlaceholdersUsed = new LinkedHashSet<>();
    }

    public static CheckedSparql check(String sparql, String proposalKind, IRI internalGraph, Predicate<String> entityExists) {
        ParsedOperation parsedOperation;
        try {
            parsedOperation = SparqlService.parseSparqlOperation(sparql);
        } catch (BadRequestException e) {
            throw new SparqlGuardException(e.getMessage());
        }
        CheckedSparql checkedSparql = new CheckedSparql();
        collectNewEntityPlaceholders(sparql, checkedSparql);

        if ("SELECT".equals(proposalKind)) {
            if (!(parsedOperation instanceof ParsedTupleQuery)) {
                throw new SparqlGuardException("queryType is SELECT but the query is not a SELECT (ASK, CONSTRUCT and DESCRIBE are not supported).");
            }
            return checkedSparql;
        }
        if (!(parsedOperation instanceof ParsedUpdate update)) {
            throw new SparqlGuardException("queryType is UPDATE but the query is not a SPARQL UPDATE.");
        }

        for (UpdateExpr updateExpression : update.getUpdateExprs()) {
            if (updateExpression instanceof Load || updateExpression instanceof Clear || updateExpression instanceof Create
                    || updateExpression instanceof Copy || updateExpression instanceof Move || updateExpression instanceof Add) {
                throw new SparqlGuardException(updateExpression.getClass().getSimpleName().toUpperCase(Locale.ROOT)
                        + " is not allowed. Use INSERT / DELETE on the internal graph only.");
            }
            Dataset datasetOfExpression = update.getDatasetMapping().get(updateExpression);
            if (datasetOfExpression != null && (datasetOfExpression.getDefaultInsertGraph() != null || !datasetOfExpression.getDefaultRemoveGraphs().isEmpty())) {
                throw new SparqlGuardException("WITH is not allowed: write GRAPH <" + internalGraph + "> { … } explicitly in the INSERT and DELETE templates.");
            }
            if (updateExpression instanceof Modify modify) {
                for (TupleExpr template : Arrays.asList(modify.getDeleteExpr(), modify.getInsertExpr())) {
                    if (template == null) continue;
                    for (StatementPattern statementPattern : StatementPatternCollector.process(template)) {
                        checkWrittenPattern(statementPattern.getSubjectVar(), statementPattern.getPredicateVar(), statementPattern.getContextVar(), internalGraph, checkedSparql);
                    }
                }
            } else if (updateExpression instanceof InsertData dataBlockUpdate) {
                checkDataBlock(dataBlockUpdate.getDataBlock(), internalGraph, checkedSparql);
            } else if (updateExpression instanceof DeleteData dataBlockUpdate) {
                checkDataBlock(dataBlockUpdate.getDataBlock(), internalGraph, checkedSparql);
            }
        }

        for (String writtenSubjectIri : checkedSparql.writtenSubjectIris) {
            if (writtenSubjectIri.startsWith(QuestionTranslationService.NEW_ENTITY_PLACEHOLDER_PREFIX)) continue;
            if (!entityExists.test(writtenSubjectIri)) {
                throw new SparqlGuardException("<" + writtenSubjectIri + "> does not exist in the project. Look entities up with search_entities instead of writing IRIs, and use <"
                        + QuestionTranslationService.NEW_ENTITY_PLACEHOLDER_PREFIX + "N> placeholders for new entities.");
            }
        }
        return checkedSparql;
    }

    private static void checkWrittenPattern(Var subjectVariable, Var predicateVariable, Var graphVariable, IRI internalGraph, CheckedSparql checkedSparql) {
        if (graphVariable == null || !graphVariable.hasValue()) {
            throw new SparqlGuardException("Every INSERT / DELETE template must be inside GRAPH <" + internalGraph
                    + "> { … }: writes are allowed only in the project's internal graph.");
        }
        if (!internalGraph.equals(graphVariable.getValue())) {
            throw new SparqlGuardException("Writing into <" + graphVariable.getValue().stringValue() + "> is not allowed: only the internal graph <"
                    + internalGraph + "> can be changed (external data sources are read-only).");
        }
        rejectBookkeepingPredicate(predicateVariable.hasValue() ? predicateVariable.getValue().stringValue() : null);
        if (subjectVariable.hasValue() && subjectVariable.getValue() instanceof IRI writtenSubject) checkedSparql.writtenSubjectIris.add(writtenSubject.stringValue());
    }

    private static void rejectBookkeepingPredicate(String predicateIri) {
        if (InternalDataBookkeeping.DCTERMS_CREATED.equals(predicateIri) || InternalDataBookkeeping.DCTERMS_MODIFIED.equals(predicateIri)) {
            throw new SparqlGuardException("Do not write dcterms:created or dcterms:modified: the application maintains them.");
        }
    }

    private static void checkDataBlock(String dataBlock, IRI internalGraph, CheckedSparql checkedSparql) {
        SPARQLUpdateDataBlockParser parser = new SPARQLUpdateDataBlockParser(SimpleValueFactory.getInstance());
        StatementCollector collector = new StatementCollector();
        parser.setRDFHandler(collector);
        try {
            parser.parse(new StringReader(dataBlock), "");
        } catch (Exception e) {
            throw new SparqlGuardException("Cannot read the INSERT DATA / DELETE DATA block: " + e.getMessage());
        }
        for (Statement statement : collector.getStatements()) {
            Resource graph = statement.getContext();
            if (graph == null) {
                throw new SparqlGuardException("INSERT DATA / DELETE DATA must be inside GRAPH <" + internalGraph + "> { … }.");
            }
            if (!internalGraph.equals(graph)) {
                throw new SparqlGuardException("Writing into <" + graph.stringValue() + "> is not allowed: only the internal graph <"
                        + internalGraph + "> can be changed.");
            }
            rejectBookkeepingPredicate(statement.getPredicate().stringValue());
            if (statement.getSubject() instanceof IRI writtenSubject) checkedSparql.writtenSubjectIris.add(writtenSubject.stringValue());
        }
    }

    private static void collectNewEntityPlaceholders(String sparql, CheckedSparql checkedSparql) {
        java.util.regex.Matcher placeholderMatcher = java.util.regex.Pattern
                .compile("<(" + java.util.regex.Pattern.quote(QuestionTranslationService.NEW_ENTITY_PLACEHOLDER_PREFIX) + "\\d+)>").matcher(sparql);
        while (placeholderMatcher.find()) checkedSparql.newEntityPlaceholdersUsed.add(placeholderMatcher.group(1));
    }

    /** A validation failure, sent back to the model so it can fix its query. */
    public static class SparqlGuardException extends RuntimeException {
        public SparqlGuardException(String message) { super(message); }
    }
}
