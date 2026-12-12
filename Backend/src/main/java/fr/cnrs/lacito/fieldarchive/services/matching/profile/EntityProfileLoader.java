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

    public static EntityProfiles loadProfiles(RepositoryConnection connection, String dataSourceShortName, IRI dataSourceGraph,
                                              CompiledMatchingConfiguration configuration) {
        EntityProfiles profiles = new EntityProfiles(dataSourceShortName);
        Map<String, EntityProfile> profileByIri = new HashMap<>();

        try (RepositoryResult<Statement> statements = connection.getStatements(null, RDF.TYPE, null, false, dataSourceGraph)) {
            for (Statement statement : statements) {
                if (statement.getSubject() instanceof IRI subject && statement.getObject() instanceof IRI typeIri) {
                    profileByIri.computeIfAbsent(subject.stringValue(), absentIri -> new EntityProfile(new EntityNode(dataSourceShortName, absentIri)))
                            .typeIris().add(typeIri.stringValue());
                }
            }
        }
        for (String predicateIri : predicateIrisToRead(configuration)) {
            try (RepositoryResult<Statement> statements = connection.getStatements(null, VALUE_FACTORY.createIRI(predicateIri), null, false, dataSourceGraph)) {
                for (Statement statement : statements) {
                    if (statement.getSubject() instanceof IRI subject) {
                        profileByIri.computeIfAbsent(subject.stringValue(), absentIri -> new EntityProfile(new EntityNode(dataSourceShortName, absentIri)))
                                .addValue(predicateIri, statement.getObject());
                    }
                }
            }
        }
        profileByIri.values().stream()
                .sorted((profileX, profileY) -> profileX.iri().compareTo(profileY.iri()))
                .forEach(profile -> {
                    profile.setName(nameOf(profile));
                    profiles.add(profile);
                });
        return profiles;
    }

    /** One entity's profile in one graph, or null when the graph says nothing about it. */
    public static EntityProfile loadProfile(RepositoryConnection connection, String dataSourceShortName, IRI dataSourceGraph, String iri,
                                            CompiledMatchingConfiguration configuration) {
        IRI subject = VALUE_FACTORY.createIRI(iri);
        if (!connection.hasStatement(subject, null, null, false, dataSourceGraph)) return null;
        EntityProfile profile = new EntityProfile(new EntityNode(dataSourceShortName, iri));
        try (RepositoryResult<Statement> statements = connection.getStatements(subject, null, null, false, dataSourceGraph)) {
            Set<String> predicateIrisToRead = predicateIrisToRead(configuration);
            for (Statement statement : statements) {
                String predicateIri = statement.getPredicate().stringValue();
                if (statement.getPredicate().equals(RDF.TYPE) && statement.getObject() instanceof IRI typeIri) {
                    profile.typeIris().add(typeIri.stringValue());
                } else if (predicateIrisToRead.contains(predicateIri)) {
                    profile.addValue(predicateIri, statement.getObject());
                }
            }
        }
        profile.setName(nameOf(profile));
        return profile;
    }

    private static Set<String> predicateIrisToRead(CompiledMatchingConfiguration configuration) {
        Set<String> predicateIris = new LinkedHashSet<>(configuration.allPredicateIris());
        predicateIris.addAll(RdfEntityService.NAME_PREDICATES);
        predicateIris.remove(RDF.TYPE.stringValue());
        return predicateIris;
    }

    private static String nameOf(EntityProfile profile) {
        for (String namePredicate : RdfEntityService.NAME_PREDICATES) {
            for (var value : profile.valuesOf(namePredicate)) {
                if (value instanceof Literal literal && !literal.getLabel().isBlank()) return literal.getLabel();
            }
        }
        return null;
    }
}
