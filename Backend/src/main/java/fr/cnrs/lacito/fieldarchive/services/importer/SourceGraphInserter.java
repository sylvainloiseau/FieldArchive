package fr.cnrs.lacito.fieldarchive.services.importer;

import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.eclipse.rdf4j.repository.util.RDFInserter;
import org.eclipse.rdf4j.rio.helpers.RDFHandlerWrapper;

/**
 * The handler every importer writes into: statements go straight into {@code dataSourceGraph} on
 * {@code connection} (whatever context the importer gives them), inside the transaction the caller
 * opened, and are counted. Namespaces are added to the store when their prefix is not defined
 * yet ({@link RDFInserter}'s behaviour).
 */
public final class SourceGraphInserter extends RDFHandlerWrapper {

    private long insertedStatementCount;

    public SourceGraphInserter(RepositoryConnection connection, IRI dataSourceGraph) {
        super(newInserterIntoGraph(connection, dataSourceGraph));
    }

    private static RDFInserter newInserterIntoGraph(RepositoryConnection connection, IRI dataSourceGraph) {
        RDFInserter newInserterIntoGraph = new RDFInserter(connection);
        newInserterIntoGraph.enforceContext(dataSourceGraph);
        return newInserterIntoGraph;
    }

    @Override
    public void handleStatement(Statement statement) {
        super.handleStatement(statement);
        insertedStatementCount++;
    }

    public long insertedStatementCount() {
        return insertedStatementCount;
    }
}
