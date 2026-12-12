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
        String descriptorsQuery = """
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
        Map<String, DataSourceDescriptor> descriptorByShortName = new TreeMap<>();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection();
             TupleQueryResult queryResult = connection.prepareTupleQuery(descriptorsQuery).evaluate()) {
            for (BindingSet bindingSet : queryResult) {
                if (!(bindingSet.getValue("g") instanceof IRI graphIri)) continue;
                String shortName = bindingSet.getValue("sn").stringValue();
                Instant lastChangedAt = laterOf(instantOrNull(bindingSet.getValue("sync")), instantOrNull(bindingSet.getValue("mod")));
                DataSourceDescriptor previousDescriptor = descriptorByShortName.get(shortName);
                if (previousDescriptor != null) lastChangedAt = laterOf(lastChangedAt, previousDescriptor.lastChangedAt());
                Value displayName = bindingSet.getValue("label");
                descriptorByShortName.put(shortName, new DataSourceDescriptor(shortName, displayName != null ? displayName.stringValue() : shortName,
                        bindingSet.getValue("type").stringValue(), graphIri, lastChangedAt));
            }
        }
        return new ArrayList<>(descriptorByShortName.values());
    }

    public DataSourceDescriptor getDataSourceDescriptor(String shortName) {
        return findDataSourceDescriptor(shortName).orElseThrow(() -> new NotFoundException("Unknown data source: " + shortName));
    }

    public Optional<DataSourceDescriptor> findDataSourceDescriptor(String shortName) {
        return listDataSourceDescriptors().stream().filter(descriptor -> descriptor.shortName().equals(shortName)).findFirst();
    }

    static Instant instantOrNull(Value value) {
        if (value == null) return null;
        String text = value.stringValue();
        try {
            return OffsetDateTime.parse(text).toInstant();
        } catch (DateTimeParseException notOffsetDateTime) {
            try {
                return Instant.parse(text);
            } catch (DateTimeParseException notInstant) {
                return null;
            }
        }
    }

    static Instant laterOf(Instant instantX, Instant instantY) {
        if (instantX == null) return instantY;
        if (instantY == null) return instantX;
        return instantX.isAfter(instantY) ? instantX : instantY;
    }
}
