package fr.cnrs.lacito.fieldarchive.services.matching;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Value;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.query.BindingSet;
import org.eclipse.rdf4j.query.TupleQueryResult;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.*;

/**
 * The data sources of the open project as the matching needs them (short name, graph, last
 * change), read directly from the metadata graph.
 */
@Component
public class DataSourceDescriptorReader {

    /** @param lastChange latest of {@code app:lastSync} and {@code dcterms:modified}, or null */
    public record DataSourceDescriptor(String shortName, String displayName, String storedKind, IRI graphIri, Instant lastChangedAt) {}

    public List<DataSourceDescriptor> listDataSourceDescriptors() {
        if (!ProjectContext.isProjectOpen()) throw new BadRequestException("No project is open.");
        String q = """
                PREFIX app: <%s>
                PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
                PREFIX dcterms: <http://purl.org/dc/terms/>
                SELECT ?sn ?type ?g ?label ?sync ?mod WHERE {
                  GRAPH <%s> {
                    ?ds app:sourceType ?type ; app:shortName ?sn ; app:graph ?g .
                    OPTIONAL { ?ds rdfs:label ?label }
                    OPTIONAL { ?ds app:lastSync ?sync }
                    OPTIONAL { ?ds dcterms:modified ?mod }
                  }
                }""".formatted(RdfNamespaces.APP_NAMESPACE, NamedGraphs.METADATA_GRAPH_IRI);
        Map<String, DataSourceDescriptor> byName = new TreeMap<>();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection();
             TupleQueryResult r = connection.prepareTupleQuery(q).evaluate()) {
            for (BindingSet bs : r) {
                if (!(bs.getValue("g") instanceof IRI graph)) continue;
                String sn = bs.getValue("sn").stringValue();
                Instant change = laterOf(instantOrNull(bs.getValue("sync")), instantOrNull(bs.getValue("mod")));
                DataSourceDescriptor previous = byName.get(sn);
                if (previous != null) change = laterOf(change, previous.lastChangedAt());
                Value label = bs.getValue("label");
                byName.put(sn, new DataSourceDescriptor(sn, label != null ? label.stringValue() : sn,
                        bs.getValue("type").stringValue(), graph, change));
            }
        }
        return new ArrayList<>(byName.values());
    }

    public DataSourceDescriptor getDataSourceDescriptor(String shortName) {
        return findDataSourceDescriptor(shortName).orElseThrow(() -> new NotFoundException("Unknown data source: " + shortName));
    }

    public Optional<DataSourceDescriptor> findDataSourceDescriptor(String shortName) {
        return listDataSourceDescriptors().stream().filter(d -> d.shortName().equals(shortName)).findFirst();
    }

    static Instant instantOrNull(Value v) {
        if (v == null) return null;
        String s = v.stringValue();
        try {
            return OffsetDateTime.parse(s).toInstant();
        } catch (DateTimeParseException e) {
            try {
                return Instant.parse(s);
            } catch (DateTimeParseException e2) {
                return null;
            }
        }
    }

    static Instant laterOf(Instant x, Instant y) {
        if (x == null) return y;
        if (y == null) return x;
        return x.isAfter(y) ? x : y;
    }
}
