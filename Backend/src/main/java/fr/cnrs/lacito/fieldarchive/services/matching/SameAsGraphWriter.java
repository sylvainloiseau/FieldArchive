package fr.cnrs.lacito.fieldarchive.services.matching;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.services.matching.EntityNode;
import fr.cnrs.lacito.fieldarchive.services.matching.cluster.MatchClusters;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.OWL;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Rewrites the {@code owl:sameAs} graph ({@link NamedGraphs#SAME_AS_GRAPH_IRI}) from the clusters:
 * for every two distinct IRIs of a cluster, both {@code x owl:sameAs y} and
 * {@code y owl:sameAs x}, so that a plain triple pattern finds every equivalent without
 * reasoning. Derived data: it does not publish a data change event.
 */
@Component
public class SameAsGraphWriter {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    public static IRI sameAsGraphIri() {
        return VALUE_FACTORY.createIRI(NamedGraphs.SAME_AS_GRAPH_IRI);
    }

    /** @return the number of triples written */
    public int rewriteSameAsGraph(MatchClusters clusters) {
        IRI sameAsGraph = sameAsGraphIri();
        int writtenTripleCount = 0;
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            connection.begin();
            connection.clear(sameAsGraph);
            for (Set<EntityNode> cluster : clusters.clustersOfMinimumSize(2)) {
                Set<String> clusterIris = new TreeSet<>();
                for (EntityNode node : cluster) clusterIris.add(node.iri());
                List<String> sortedClusterIris = new ArrayList<>(clusterIris);
                for (String iriX : sortedClusterIris) {
                    for (String iriY : sortedClusterIris) {
                        if (iriX.equals(iriY)) continue;
                        connection.add(VALUE_FACTORY.createIRI(iriX), OWL.SAMEAS, VALUE_FACTORY.createIRI(iriY), sameAsGraph);
                        writtenTripleCount++;
                    }
                }
            }
            connection.commit();
        }
        return writtenTripleCount;
    }
}
