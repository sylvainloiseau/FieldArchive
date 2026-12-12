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
import java.util.Set;

/**
 * The triples the application maintains itself, whatever way the data was changed:
 * {@code dcterms:created} / {@code dcterms:modified} on entities of the internal graph, and
 * the internal data source's {@code dcterms:modified} in {@code METADATA_GRAPH_IRI}.
 * the internal data source's and the open project's {@code dcterms:modified}.
 * Shared by {@link RdfEntityService} (UI edits) and {@link SparqlService} (SPARQL updates).
 *
 * <p>Every date the application writes is an {@code xsd:dateTime} in UTC ({@link #nowLiteral()}).
 * An entity is <em>created</em> when it first gets statements in the internal graph, typed or not.</p>
 */
@Component
public class InternalDataBookkeeping {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    public static final String DCTERMS_CREATED = "http://purl.org/dc/terms/created";
    public static final String DCTERMS_MODIFIED = "http://purl.org/dc/terms/modified";

    private IRI pCreated() { return VALUE_FACTORY.createIRI(DCTERMS_CREATED); }

    /** Now, as the application writes every date: an {@code xsd:dateTime} in UTC. */
    public static Literal nowLiteral() {
        return dateTimeLiteral(Instant.now());
    }

    public static Literal dateTimeLiteral(Instant instant) {
        return VALUE_FACTORY.createLiteral(instant.toString(), XSD.DATETIME);
    }
    private IRI pModified() { return VALUE_FACTORY.createIRI(DCTERMS_MODIFIED); }

    /** Refreshes the modification date of the internal data source, and the same date for the open project. */
    public void refreshInternalDataSourceModifiedDate(RepositoryConnection connection) {
        Literal now = nowLiteral();
        IRI metadataGraph = VALUE_FACTORY.createIRI(NamedGraphs.METADATA_GRAPH_IRI);
        IRI internalDataSourceDescriptor = DataSourceService.internalDataSourceDescriptor(connection);
        if (internalDataSourceDescriptor != null) {
            connection.remove(internalDataSourceDescriptor, pModified(), null, metadataGraph);
            connection.add(internalDataSourceDescriptor, pModified(), now, metadataGraph);
        }
        String openProjectName = ProjectContext.getOpenProjectName();
        if (openProjectName != null) {
            IRI projectIri = ProjectService.projectIri(openProjectName, VALUE_FACTORY);
            IRI projectPropertyGraph = ProjectService.projectPropertyGraphCtx(openProjectName, VALUE_FACTORY);
            connection.remove(projectIri, pModified(), null, projectPropertyGraph);
            connection.add(projectIri, pModified(), now, projectPropertyGraph);
        }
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

        Literal nowDateTime = nowLiteral();
        for (Resource changedSubject : changedSubjects) {
            if (!(changedSubject instanceof IRI changedEntity)) continue;
            boolean isStillInInternalGraph = connection.hasStatement(changedEntity, null, null, false, internalGraph);
            if (!isStillInInternalGraph) continue; // deleted: nothing to date

            if (!subjectsInInternalGraphBeforeUpdate.contains(changedEntity)) {
                // new to the internal graph: created, typed or not
                if (!connection.hasStatement(changedEntity, pCreated(), null, false, internalGraph)) {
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
