package fr.cnrs.lacito.fieldarchive.services.sparql;

import fr.cnrs.lacito.fieldarchive.core.IriNames;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.PrefixDeclarationDto;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.services.DataSourceService;
import fr.cnrs.lacito.fieldarchive.services.question.NamespacePrefixes;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.query.BindingSet;
import org.eclipse.rdf4j.query.QueryLanguage;
import org.eclipse.rdf4j.query.TupleQuery;
import org.eclipse.rdf4j.query.TupleQueryResult;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * The prefix declarations offered by the SPARQL page: the standard and configured prefixes ({@link NamespacePrefixes}),
 * {@code app:}, and generated ones ({@code ns1}…) for the other namespaces of the types and predicates of the
 * project's data sources; each marked as used in the project or not.
 */
@Service
public class SparqlPrefixService {

    private static final int PREFIX_QUERY_TIME_LIMIT_SECONDS = 20;

    private final NamespacePrefixes namespacePrefixes;
    private final DataSourceService dataSourceService;

    public SparqlPrefixService(NamespacePrefixes namespacePrefixes, DataSourceService dataSourceService) {
        this.namespacePrefixes = namespacePrefixes;
        this.dataSourceService = dataSourceService;
    }

    public List<PrefixDeclarationDto> listPrefixDeclarations() {
        if (!ProjectContext.isProjectOpen()) throw new BadRequestException("No project is open.");
        Set<String> namespacesUsedInProject = namespacesOfTypesAndPredicatesOfDataSources();
        Map<String, String> namespaceByPrefix = new LinkedHashMap<>(namespacePrefixes.withGeneratedPrefixesFor(namespacesUsedInProject));
        namespaceByPrefix.putIfAbsent("app", RdfNamespaces.APP_NAMESPACE);
        List<PrefixDeclarationDto> prefixDeclarations = new ArrayList<>();
        namespaceByPrefix.forEach((prefix, namespaceIri) ->
                prefixDeclarations.add(new PrefixDeclarationDto(prefix, namespaceIri, namespacesUsedInProject.contains(namespaceIri))));
        return prefixDeclarations;
    }

    private Set<String> namespacesOfTypesAndPredicatesOfDataSources() {
        Set<String> namespaces = new LinkedHashSet<>();
        Set<IRI> dataSourceGraphs = dataSourceService.dataSourceShortNameByGraph().keySet();
        if (dataSourceGraphs.isEmpty()) return namespaces;
        StringBuilder graphValues = new StringBuilder();
        for (IRI dataSourceGraph : dataSourceGraphs) graphValues.append('<').append(dataSourceGraph.stringValue()).append("> ");
        String sparql = "SELECT DISTINCT ?term WHERE { VALUES ?g { " + graphValues + "} "
                + "{ GRAPH ?g { ?s ?term ?o } } UNION { GRAPH ?g { ?s a ?term } FILTER(isIRI(?term)) } }";
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            TupleQuery query = connection.prepareTupleQuery(QueryLanguage.SPARQL, sparql);
            query.setMaxExecutionTime(PREFIX_QUERY_TIME_LIMIT_SECONDS);
            try (TupleQueryResult queryResult = query.evaluate()) {
                while (queryResult.hasNext()) {
                    BindingSet bindingSet = queryResult.next();
                    String namespace = IriNames.namespaceWithSeparatorOf(bindingSet.getValue("term").stringValue());
                    if (namespace != null && !namespace.isBlank()) namespaces.add(namespace);
                }
            }
        }
        return namespaces;
    }
}
