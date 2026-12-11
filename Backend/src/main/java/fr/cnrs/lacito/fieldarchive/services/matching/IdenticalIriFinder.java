package fr.cnrs.lacito.fieldarchive.services.matching;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.ProjectDataChangedEvent;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.query.BindingSet;
import org.eclipse.rdf4j.query.TupleQueryResult;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * The IRIs that are subjects in at least two data graphs: the same entity, by construction.
 * Cached until the project data changes.
 */
@Component
public class IdenticalIriFinder {

    private final DataSourceDescriptorReader dataSourceDescriptorReader;
    private Map<String, Set<String>> cachedDataSourceShortNamesByIri;
    private String cachedProjectName;

    public IdenticalIriFinder(DataSourceDescriptorReader dataSourceDescriptorReader) {
        this.dataSourceDescriptorReader = dataSourceDescriptorReader;
    }

    @EventListener
    public synchronized void onProjectDataChanged(ProjectDataChangedEvent event) {
        cachedDataSourceShortNamesByIri = null;
    }

    /** IRI → short names of the data sources in which it is a subject (two or more). */
    public synchronized Map<String, Set<String>> dataSourceShortNamesByIdenticalIri() {
        String projectName = ProjectContext.getOpenProjectName();
        if (cachedDataSourceShortNamesByIri != null && Objects.equals(projectName, cachedProjectName)) return cachedDataSourceShortNamesByIri;
        Map<String, String> dataSourceShortNameByGraphIri = new HashMap<>();
        StringBuilder graphValues = new StringBuilder();
        for (DataSourceDescriptorReader.DataSourceDescriptor dataSourceDescriptor : dataSourceDescriptorReader.listDataSourceDescriptors()) {
            dataSourceShortNameByGraphIri.put(dataSourceDescriptor.graphIri().stringValue(), dataSourceDescriptor.shortName());
            graphValues.append('<').append(dataSourceDescriptor.graphIri().stringValue()).append("> ");
        }
        Map<String, Set<String>> dataSourceShortNamesByIri = new HashMap<>();
        if (dataSourceShortNameByGraphIri.size() >= 2) {
            String subjectsQuery = "SELECT DISTINCT ?s ?g WHERE { VALUES ?g { " + graphValues + "} GRAPH ?g { ?s ?p ?o } FILTER(isIRI(?s)) }";
            Map<String, Set<String>> dataSourceShortNamesBySubjectIri = new HashMap<>();
            try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection();
                 TupleQueryResult queryResult = connection.prepareTupleQuery(subjectsQuery).evaluate()) {
                for (BindingSet bindingSet : queryResult) {
                    if (bindingSet.getValue("s") instanceof IRI subject) {
                        dataSourceShortNamesBySubjectIri.computeIfAbsent(subject.stringValue(), absentIri -> new TreeSet<>())
                                .add(dataSourceShortNameByGraphIri.get(bindingSet.getValue("g").stringValue()));
                    }
                }
            }
            dataSourceShortNamesBySubjectIri.forEach((iri, dataSourceShortNames) -> {
                if (dataSourceShortNames.size() > 1) dataSourceShortNamesByIri.put(iri, dataSourceShortNames);
            });
        }
        cachedDataSourceShortNamesByIri = dataSourceShortNamesByIri;
        cachedProjectName = projectName;
        return dataSourceShortNamesByIri;
    }
}
