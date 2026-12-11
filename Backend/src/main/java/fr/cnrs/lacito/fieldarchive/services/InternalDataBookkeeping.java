package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Literal;
import org.eclipse.rdf4j.model.Resource;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.model.vocabulary.XSD;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Set;

/**
 * The triples the application maintains itself, whatever way the data was changed:
 * {@code dcterms:created} / {@code dcterms:modified} on entities of the internal graph, and
 * the internal data source's {@code dcterms:modified} in {@code METADATA_GRAPH_IRI}.
 * Shared by {@link RdfEntityService} (UI edits) and {@link SparqlService} (SPARQL updates).
 */
@Component
public class InternalDataBookkeeping {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    public static final String DCTERMS_CREATED = "http://purl.org/dc/terms/created";
    public static final String DCTERMS_MODIFIED = "http://purl.org/dc/terms/modified";

    private IRI pCreated() { return VALUE_FACTORY.createIRI(DCTERMS_CREATED); }
    private IRI pModified() { return VALUE_FACTORY.createIRI(DCTERMS_MODIFIED); }

    /** Refreshes the internal data source's modification date. */
    public void refreshInternalDataSourceModifiedDate(RepositoryConnection connection) {
        IRI metadataGraph = VALUE_FACTORY.createIRI(NamedGraphs.METADATA_GRAPH_IRI);
        IRI internalDataSourceDescriptor = DataSourceService.internalDataSourceDescriptor(connection);
        if (internalDataSourceDescriptor == null) return;

        String now = OffsetDateTime.now().toString();
        connection.remove(internalDataSourceDescriptor, pModified(), null, metadataGraph);
        connection.add(internalDataSourceDescriptor, pModified(), VALUE_FACTORY.createLiteral(now), metadataGraph);
    }

    /**
     * Applied inside the transaction of a SPARQL update, after it ran.
     *
     * @param changedSubjects subjects that had statements added or removed in the internal graph
     * @param existedBefore   the subset of them that had at least one statement in the internal
     *                        graph before the update (read on a separate connection, which does
     *                        not see the uncommitted update)
     */
    public void writeBookkeepingTriplesAfterSparqlUpdate(RepositoryConnection connection, IRI internalGraph,
                            Set<Resource> changedSubjects, Set<Resource> subjectsInInternalGraphBeforeUpdate) {
        if (changedSubjects.isEmpty()) return;

        Literal nowDateTime = VALUE_FACTORY.createLiteral(Instant.now().toString(), XSD.DATETIME);
        for (Resource changedSubject : changedSubjects) {
            if (!(changedSubject instanceof IRI changedEntity)) continue;
            boolean isStillInInternalGraph = connection.hasStatement(changedEntity, null, null, false, internalGraph);
            if (!isStillInInternalGraph) continue; // deleted: nothing to date

            if (!subjectsInInternalGraphBeforeUpdate.contains(changedEntity)) {
                if (connection.hasStatement(changedEntity, RDF.TYPE, null, false, internalGraph)
                        && !connection.hasStatement(changedEntity, pCreated(), null, false, internalGraph)) {
                    connection.add(changedEntity, pCreated(), nowDateTime, internalGraph);
                }
            } else {
                connection.remove(changedEntity, pModified(), null, internalGraph);
                connection.add(changedEntity, pModified(), nowDateTime, internalGraph);
            }
        }
        refreshInternalDataSourceModifiedDate(connection);
    }
}
