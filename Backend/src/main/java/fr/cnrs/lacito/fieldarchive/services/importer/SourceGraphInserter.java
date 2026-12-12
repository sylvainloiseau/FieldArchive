package fr.cnrs.lacito.fieldarchive.services.importer;

import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.eclipse.rdf4j.repository.util.RDFInserter;
import org.eclipse.rdf4j.rio.helpers.RDFHandlerWrapper;

/**
 * The handler every import writes into (the importers of external sources, and the Turtle import
 * into the internal source): statements go straight into {@code dataSourceGraph} on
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
        RDFInserter graphInserter = new RDFInserter(connection);
        graphInserter.enforceContext(dataSourceGraph);
        return graphInserter;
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
