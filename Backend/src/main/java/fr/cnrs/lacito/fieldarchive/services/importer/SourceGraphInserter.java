package fr.cnrs.lacito.fieldarchive.services.importer;

import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.eclipse.rdf4j.repository.util.RDFInserter;
import org.eclipse.rdf4j.rio.helpers.RDFHandlerWrapper;

/**
 * The handler every importer writes into: statements go straight into {@code graph} on
 * {@code connection} (whatever context the importer gives them), inside the transaction the caller
 * opened, and are counted. Namespaces are added to the store when their prefix is not defined
 * yet ({@link RDFInserter}'s behaviour).
 */
public final class SourceGraphInserter extends RDFHandlerWrapper {

    private long count;

    public SourceGraphInserter(RepositoryConnection connection, IRI graph) {
        super(inserter(connection, graph));
    }

    private static RDFInserter inserter(RepositoryConnection connection, IRI graph) {
        RDFInserter inserter = new RDFInserter(connection);
        inserter.enforceContext(graph);
        return inserter;
    }

    @Override
    public void handleStatement(Statement st) {
        super.handleStatement(st);
        count++;
    }

    public long count() {
        return count;
    }
}
