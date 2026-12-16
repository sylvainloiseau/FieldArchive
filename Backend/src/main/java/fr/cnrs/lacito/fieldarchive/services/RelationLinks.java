package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.core.RicoRelationTerms;
import fr.cnrs.lacito.fieldarchive.dtos.RelationClassDto;
import fr.cnrs.lacito.fieldarchive.dtos.RelationSide;
import org.eclipse.rdf4j.model.*;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.repository.RepositoryConnection;

import java.util.*;

/**
 * Reading the wiring of relation entities in the store, in every graph but the same-as graph. A link
 * may be asserted from the relation ({@code <relation> rico:relationHasSource <entity>}) or, as some
 * data does, from the entity ({@code <entity> rico:thingIsSourceOfRelation <relation>}): both are read.
 */
final class RelationLinks {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    static final IRI RELATION_HAS_SOURCE = VALUE_FACTORY.createIRI(RicoRelationTerms.RELATION_HAS_SOURCE_IRI);
    static final IRI RELATION_HAS_TARGET = VALUE_FACTORY.createIRI(RicoRelationTerms.RELATION_HAS_TARGET_IRI);
    static final IRI RELATION_CONNECTS = VALUE_FACTORY.createIRI(RicoRelationTerms.RELATION_CONNECTS_IRI);
    static final IRI THING_IS_SOURCE_OF_RELATION = VALUE_FACTORY.createIRI(RicoRelationTerms.THING_IS_SOURCE_OF_RELATION_IRI);
    static final IRI THING_IS_TARGET_OF_RELATION = VALUE_FACTORY.createIRI(RicoRelationTerms.THING_IS_TARGET_OF_RELATION_IRI);
    static final IRI THING_IS_CONNECTED_TO_RELATION = VALUE_FACTORY.createIRI(RicoRelationTerms.THING_IS_CONNECTED_TO_RELATION_IRI);

    private static final IRI SAME_AS_GRAPH = VALUE_FACTORY.createIRI(NamedGraphs.SAME_AS_GRAPH_IRI);

    /** The wiring predicates, from the relation and from the entity: never values of the relation. */
    static final Set<IRI> WIRING_PREDICATES_FROM_RELATION = Set.of(RELATION_HAS_SOURCE, RELATION_HAS_TARGET, RELATION_CONNECTS);
    static final Set<IRI> WIRING_PREDICATES_FROM_ENTITY = Set.of(THING_IS_SOURCE_OF_RELATION, THING_IS_TARGET_OF_RELATION, THING_IS_CONNECTED_TO_RELATION);
    /** Each inverse wiring predicate (asserted from the linked entity) → its forward one (asserted from the relation). */
    static final Map<IRI, IRI> FORWARD_WIRING_PREDICATE_BY_INVERSE = Map.of(
            THING_IS_SOURCE_OF_RELATION, RELATION_HAS_SOURCE,
            THING_IS_TARGET_OF_RELATION, RELATION_HAS_TARGET,
            THING_IS_CONNECTED_TO_RELATION, RELATION_CONNECTS);
    static final Map<IRI, IRI> INVERSE_WIRING_PREDICATE_BY_FORWARD = Map.of(
            RELATION_HAS_SOURCE, THING_IS_SOURCE_OF_RELATION,
            RELATION_HAS_TARGET, THING_IS_TARGET_OF_RELATION,
            RELATION_CONNECTS, THING_IS_CONNECTED_TO_RELATION);

    private RelationLinks() {}

    /** A relation entity linking an entity, the side of the entity, and the relation's class. */
    record RelationLink(IRI relationEntity, RelationSide sideOfEntity, RelationClassDto relationClass) {}

    /**
     * The relation entities that link an entity, each once: as SOURCE or TARGET before CONNECTED (a source is
     * also, in RiC-O, a connected entity). Only subjects with a type that is a relation class of a known shape.
     */
    static List<RelationLink> relationsLinking(RepositoryConnection connection, IRI entity, OntologyService ontologyService) {
        Map<IRI, RelationSide> sideByRelationEntity = new LinkedHashMap<>();
        collectRelationsLinking(connection, entity, RELATION_HAS_SOURCE, THING_IS_SOURCE_OF_RELATION, RelationSide.SOURCE, sideByRelationEntity);
        collectRelationsLinking(connection, entity, RELATION_HAS_TARGET, THING_IS_TARGET_OF_RELATION, RelationSide.TARGET, sideByRelationEntity);
        collectRelationsLinking(connection, entity, RELATION_CONNECTS, THING_IS_CONNECTED_TO_RELATION, RelationSide.CONNECTED, sideByRelationEntity);

        List<RelationLink> relationLinks = new ArrayList<>();
        sideByRelationEntity.forEach((relationEntity, sideOfEntity) ->
                ontologyService.relationClassOfTypes(typeIrisOf(connection, relationEntity))
                        .ifPresent(relationClass -> relationLinks.add(new RelationLink(relationEntity, sideOfEntity, relationClass))));
        return relationLinks;
    }

    private static void collectRelationsLinking(RepositoryConnection connection, IRI entity, IRI predicateFromRelation, IRI predicateFromEntity,
                                                RelationSide sideOfEntity, Map<IRI, RelationSide> sideByRelationEntity) {
        try (var statements = connection.getStatements(null, predicateFromRelation, entity)) {
            for (Statement statement : statements) {
                if (!SAME_AS_GRAPH.equals(statement.getContext()) && statement.getSubject() instanceof IRI relationEntity) {
                    sideByRelationEntity.putIfAbsent(relationEntity, sideOfEntity);
                }
            }
        }
        try (var statements = connection.getStatements(entity, predicateFromEntity, null)) {
            for (Statement statement : statements) {
                if (!SAME_AS_GRAPH.equals(statement.getContext()) && statement.getObject() instanceof IRI relationEntity) {
                    sideByRelationEntity.putIfAbsent(relationEntity, sideOfEntity);
                }
            }
        }
    }

    /** The entities a relation links by one wiring property, asserted from the relation or from the entity, in reading order. */
    static List<IRI> linkedEntities(RepositoryConnection connection, IRI relationEntity, IRI predicateFromRelation, IRI predicateFromEntity) {
        Set<IRI> linkedEntities = new LinkedHashSet<>();
        try (var statements = connection.getStatements(relationEntity, predicateFromRelation, null)) {
            for (Statement statement : statements) {
                if (!SAME_AS_GRAPH.equals(statement.getContext()) && statement.getObject() instanceof IRI linkedEntity) linkedEntities.add(linkedEntity);
            }
        }
        try (var statements = connection.getStatements(null, predicateFromEntity, relationEntity)) {
            for (Statement statement : statements) {
                if (!SAME_AS_GRAPH.equals(statement.getContext()) && statement.getSubject() instanceof IRI linkedEntity) linkedEntities.add(linkedEntity);
            }
        }
        return new ArrayList<>(linkedEntities);
    }

    static List<IRI> sourcesOf(RepositoryConnection connection, IRI relationEntity) {
        return linkedEntities(connection, relationEntity, RELATION_HAS_SOURCE, THING_IS_SOURCE_OF_RELATION);
    }

    static List<IRI> targetsOf(RepositoryConnection connection, IRI relationEntity) {
        return linkedEntities(connection, relationEntity, RELATION_HAS_TARGET, THING_IS_TARGET_OF_RELATION);
    }

    static List<IRI> connectedEntitiesOf(RepositoryConnection connection, IRI relationEntity) {
        return linkedEntities(connection, relationEntity, RELATION_CONNECTS, THING_IS_CONNECTED_TO_RELATION);
    }

    static List<String> typeIrisOf(RepositoryConnection connection, IRI entity) {
        List<String> typeIris = new ArrayList<>();
        try (var statements = connection.getStatements(entity, RDF.TYPE, null)) {
            for (Statement statement : statements) {
                if (statement.getObject() instanceof IRI typeIri && !typeIris.contains(typeIri.stringValue())) typeIris.add(typeIri.stringValue());
            }
        }
        return typeIris;
    }

    /** Whether the entity has a statement, as subject or object, in a graph other than the internal and the same-as graphs. */
    static boolean hasStatementOutsideInternalGraph(RepositoryConnection connection, IRI entity, IRI internalGraph) {
        try (var statements = connection.getStatements(entity, null, null)) {
            for (Statement statement : statements) if (isOutside(statement, internalGraph)) return true;
        }
        try (var statements = connection.getStatements(null, null, entity)) {
            for (Statement statement : statements) if (isOutside(statement, internalGraph)) return true;
        }
        return false;
    }

    private static boolean isOutside(Statement statement, IRI internalGraph) {
        Resource graph = statement.getContext();
        return !internalGraph.equals(graph) && !SAME_AS_GRAPH.equals(graph);
    }
}
