package fr.cnrs.lacito.fieldarchive.services.matching;

import fr.cnrs.lacito.fieldarchive.services.matching.EntityNode;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.repository.RepositoryConnection;

import java.util.HashMap;
import java.util.Map;

/**
 * Whether a node still exists: its data source exists and its IRI has statements in that
 * source's graph. One instance per request (results are cached).
 */
public final class OrphanDetector {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    private final RepositoryConnection connection;
    private final Map<String, IRI> graphIriByDataSourceShortName;
    private final Map<EntityNode, Boolean> isOrphanByNode = new HashMap<>();

    public OrphanDetector(RepositoryConnection connection, Map<String, IRI> graphIriByDataSourceShortName) {
        this.connection = connection;
        this.graphIriByDataSourceShortName = graphIriByDataSourceShortName;
    }

    public boolean isOrphan(EntityNode node) {
        return isOrphanByNode.computeIfAbsent(node, cachedNode -> {
            IRI dataSourceGraph = graphIriByDataSourceShortName.get(cachedNode.dataSourceShortName());
            if (dataSourceGraph == null) return true;
            return !connection.hasStatement(VALUE_FACTORY.createIRI(cachedNode.iri()), null, null, false, dataSourceGraph);
        });
    }
}
