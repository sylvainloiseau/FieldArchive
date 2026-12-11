package fr.cnrs.lacito.fieldarchive.services.matching.profile;

import fr.cnrs.lacito.fieldarchive.services.RdfEntityService;
import fr.cnrs.lacito.fieldarchive.services.matching.EntityNode;
import fr.cnrs.lacito.fieldarchive.services.matching.config.CompiledMatchingConfiguration;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Literal;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.eclipse.rdf4j.repository.RepositoryResult;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Reads the profiles of the entities of one data source from its named graph only: types,
 * label, and the values of the predicates the configuration compares. Blank-node subjects are
 * ignored (they cannot be linked durably).
 */
public final class EntityProfileLoader {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    private EntityProfileLoader() {}

    public static EntityProfiles loadProfiles(RepositoryConnection connection, String dataSource, IRI graph,
                                              CompiledMatchingConfiguration configuration) {
        EntityProfiles out = new EntityProfiles(dataSource);
        Map<String, EntityProfile> byIri = new HashMap<>();

        try (RepositoryResult<Statement> st = connection.getStatements(null, RDF.TYPE, null, false, graph)) {
            for (Statement s : st) {
                if (s.getSubject() instanceof IRI subject && s.getObject() instanceof IRI type) {
                    byIri.computeIfAbsent(subject.stringValue(), k -> new EntityProfile(new EntityNode(dataSource, k)))
                            .typeIris().add(type.stringValue());
                }
            }
        }
        for (String predicate : predicateIrisToRead(configuration)) {
            try (RepositoryResult<Statement> st = connection.getStatements(null, VALUE_FACTORY.createIRI(predicate), null, false, graph)) {
                for (Statement s : st) {
                    if (s.getSubject() instanceof IRI subject) {
                        byIri.computeIfAbsent(subject.stringValue(), k -> new EntityProfile(new EntityNode(dataSource, k)))
                                .addValue(predicate, s.getObject());
                    }
                }
            }
        }
        byIri.values().stream()
                .sorted((x, y) -> x.iri().compareTo(y.iri()))
                .forEach(p -> {
                    p.setName(nameOf(p));
                    out.add(p);
                });
        return out;
    }

    /** One entity's profile in one graph, or null when the graph says nothing about it. */
    public static EntityProfile loadProfile(RepositoryConnection connection, String dataSource, IRI graph, String iri,
                                            CompiledMatchingConfiguration configuration) {
        IRI subject = VALUE_FACTORY.createIRI(iri);
        if (!connection.hasStatement(subject, null, null, false, graph)) return null;
        EntityProfile p = new EntityProfile(new EntityNode(dataSource, iri));
        try (RepositoryResult<Statement> st = connection.getStatements(subject, null, null, false, graph)) {
            Set<String> wanted = predicateIrisToRead(configuration);
            for (Statement s : st) {
                String predicate = s.getPredicate().stringValue();
                if (s.getPredicate().equals(RDF.TYPE) && s.getObject() instanceof IRI type) {
                    p.typeIris().add(type.stringValue());
                } else if (wanted.contains(predicate)) {
                    p.addValue(predicate, s.getObject());
                }
            }
        }
        p.setName(nameOf(p));
        return p;
    }

    private static Set<String> predicateIrisToRead(CompiledMatchingConfiguration configuration) {
        Set<String> out = new LinkedHashSet<>(configuration.allPredicateIris());
        out.addAll(RdfEntityService.NAME_PREDICATES);
        out.remove(RDF.TYPE.stringValue());
        return out;
    }

    private static String nameOf(EntityProfile p) {
        for (String predicate : RdfEntityService.NAME_PREDICATES) {
            for (var v : p.valuesOf(predicate)) {
                if (v instanceof Literal l && !l.getLabel().isBlank()) return l.getLabel();
            }
        }
        return null;
    }
}
