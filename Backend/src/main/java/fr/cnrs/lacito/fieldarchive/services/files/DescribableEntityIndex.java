package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.core.DateInterval;
import fr.cnrs.lacito.fieldarchive.core.PartialDate;
import fr.cnrs.lacito.fieldarchive.core.RicoDescriptionTerms;
import fr.cnrs.lacito.fieldarchive.core.RicoRelationTerms;
import fr.cnrs.lacito.fieldarchive.dtos.DataSourceKind;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.DescribedEntityDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.DescriptionLevel;
import fr.cnrs.lacito.fieldarchive.services.DirectLinkKind;
import fr.cnrs.lacito.fieldarchive.services.OntologyService;
import fr.cnrs.lacito.fieldarchive.services.RdfEntityService;
import fr.cnrs.lacito.fieldarchive.services.matching.profile.RdfLinkedValueLookup;
import org.eclipse.rdf4j.model.*;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.repository.RepositoryConnection;

import java.util.*;

/**
 * The entities of the description chain — the Instantiations, the record resources and the events of every data source —
 * with their names, identifiers and dates, and the links that go up the chain. Immutable; see {@link FileIndexService}.
 */
public final class DescribableEntityIndex {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    /** @param identifiers the {@code rico:identifier} and {@code rico:title} values */
    public record DescribableEntity(IRI iri, DescriptionLevel level, String name, String typeIri, List<String> identifiers, DateInterval date,
                                    DataSourceKind dataSourceKind, String dataSourceShortName) {
        public DescribedEntityDto toDto() {
            return new DescribedEntityDto(iri.stringValue(), name, level, typeIri, date == null ? null : date.toString(), dataSourceKind, dataSourceShortName);
        }
    }

    private final Map<IRI, DescribableEntity> entityByIri = new LinkedHashMap<>();
    private final Map<IRI, Set<IRI>> recordResourcesByInstantiation = new HashMap<>();
    private final Map<IRI, Set<IRI>> instantiationsByRecordResource = new HashMap<>();
    private final Map<IRI, Set<IRI>> containersByRecordResource = new HashMap<>();
    private final Map<IRI, Set<IRI>> contentByRecordResource = new HashMap<>();
    private final Map<IRI, Set<IRI>> eventsByRecordResource = new HashMap<>();
    private final Map<IRI, Set<IRI>> recordResourcesByEvent = new HashMap<>();
    private final Set<IRI> analogueInstantiations = new HashSet<>();

    private DescribableEntityIndex() {}

    static DescribableEntityIndex load(RepositoryConnection connection, RdfEntityService rdfEntityService, OntologyService ontologyService,
                                       IRI internalGraph, Map<IRI, String> dataSourceShortNameByGraph) {
        DescribableEntityIndex index = new DescribableEntityIndex();
        Resource[] graphs = dataSourceShortNameByGraph.keySet().toArray(new Resource[0]);
        if (graphs.length == 0) return index;
        RdfLinkedValueLookup linkedValueLookup = new RdfLinkedValueLookup(connection, dataSourceShortNameByGraph.keySet());
        for (DescriptionLevel level : DescriptionLevel.values()) {
            IRI levelType = switch (level) {
                case INSTANTIATION -> RicoDescriptionTerms.INSTANTIATION;
                case RECORD_RESOURCE -> RicoDescriptionTerms.RECORD_RESOURCE;
                case EVENT -> RicoDescriptionTerms.EVENT;
            };
            index.readEntitiesOfLevel(connection, level, ontologyService.typeIriAndSubtypeIris(levelType.stringValue()), rdfEntityService, ontologyService, linkedValueLookup,
                    internalGraph, dataSourceShortNameByGraph, graphs);
        }
        index.readLinks(connection, RicoDescriptionTerms.INSTANTIATION_TO_RECORD_RESOURCE, RicoDescriptionTerms.RECORD_RESOURCE_TO_INSTANTIATION,
                DescriptionLevel.INSTANTIATION, DescriptionLevel.RECORD_RESOURCE, index.recordResourcesByInstantiation, index.instantiationsByRecordResource, ontologyService, graphs);
        index.readLinks(connection, RicoDescriptionTerms.RECORD_RESOURCE_TO_CONTAINER, RicoDescriptionTerms.CONTAINER_TO_RECORD_RESOURCE,
                DescriptionLevel.RECORD_RESOURCE, DescriptionLevel.RECORD_RESOURCE, index.containersByRecordResource, index.contentByRecordResource, ontologyService, graphs);
        index.readLinks(connection, RicoDescriptionTerms.RECORD_RESOURCE_TO_EVENT, RicoDescriptionTerms.EVENT_TO_RECORD_RESOURCE,
                DescriptionLevel.RECORD_RESOURCE, DescriptionLevel.EVENT, index.eventsByRecordResource, index.recordResourcesByEvent, ontologyService, graphs);
        forEach(connection, null, RicoDescriptionTerms.IS_ANALOGUE_INSTANTIATION_OF, null, graphs, statement -> {
            if (statement.getSubject() instanceof IRI instantiation) index.analogueInstantiations.add(instantiation);
        });
        forEach(connection, null, RicoDescriptionTerms.HAS_ANALOGUE_INSTANTIATION, null, graphs, statement -> {
            if (statement.getObject() instanceof IRI instantiation) index.analogueInstantiations.add(instantiation);
        });
        return index;
    }

    private void readEntitiesOfLevel(RepositoryConnection connection, DescriptionLevel level, Set<String> typeIrisOfLevel, RdfEntityService rdfEntityService,
                                     OntologyService ontologyService, RdfLinkedValueLookup linkedValueLookup, IRI internalGraph,
                                     Map<IRI, String> dataSourceShortNameByGraph, Resource[] graphs) {
        Map<IRI, List<Statement>> typeStatementsByEntity = new LinkedHashMap<>();
        for (String typeIri : typeIrisOfLevel) {
            forEach(connection, null, RDF.TYPE, VALUE_FACTORY.createIRI(typeIri), graphs, statement -> {
                if (statement.getSubject() instanceof IRI entity) typeStatementsByEntity.computeIfAbsent(entity, absentEntity -> new ArrayList<>()).add(statement);
            });
        }
        typeStatementsByEntity.forEach((entity, typeStatements) -> {
            if (entityByIri.containsKey(entity)) return;
            Statement statementOfSource = typeStatements.stream().filter(statement -> internalGraph.equals(statement.getContext())).findFirst().orElse(typeStatements.get(0));
            List<String> typeIris = typeStatements.stream().map(statement -> statement.getObject().stringValue()).distinct().toList();
            List<String> identifiers = new ArrayList<>();
            for (IRI identifierPredicate : List.of(RicoDescriptionTerms.IDENTIFIER, RicoDescriptionTerms.TITLE)) {
                forEach(connection, entity, identifierPredicate, null, graphs, statement -> {
                    if (statement.getObject() instanceof Literal literal && !identifiers.contains(literal.getLabel())) identifiers.add(literal.getLabel());
                });
            }
            entityByIri.put(entity, new DescribableEntity(entity, level, rdfEntityService.displayNameOf(connection, entity), mostSpecificTypeOf(typeIris, ontologyService),
                    List.copyOf(identifiers), dateOf(connection, entity, linkedValueLookup, graphs),
                    DataSourceKind.fromIsInternal(internalGraph.equals(statementOfSource.getContext())), dataSourceShortNameByGraph.get(statementOfSource.getContext())));
        });
    }

    private static String mostSpecificTypeOf(List<String> typeIris, OntologyService ontologyService) {
        if (typeIris.size() == 1) return typeIris.get(0);
        return typeIris.stream().filter(typeIri -> typeIris.stream().noneMatch(otherTypeIri -> !otherTypeIri.equals(typeIri)
                && ontologyService.typeIriAndSubtypeIris(typeIri).contains(otherTypeIri))).findFirst().orElse(typeIris.get(0));
    }

    /** The date of an entity, from a literal (rico:date, creationDate, beginningDate / endDate) or from a linked rico:Date. */
    private static DateInterval dateOf(RepositoryConnection connection, IRI entity, RdfLinkedValueLookup linkedValueLookup, Resource[] graphs) {
        for (IRI datePredicate : List.of(RicoDescriptionTerms.DATE, RicoDescriptionTerms.CREATION_DATE)) {
            try (var statements = connection.getStatements(entity, datePredicate, null, false, graphs)) {
                for (Statement statement : statements) {
                    Optional<DateInterval> date = PartialDate.parse(statement.getObject().stringValue());
                    if (date.isPresent()) return date.get();
                }
            }
        }
        Optional<DateInterval> dateOfEntity = linkedValueLookup.dateOf(entity.stringValue()); // beginning and end dates
        if (dateOfEntity.isPresent()) return dateOfEntity.get();
        for (IRI datePredicate : List.of(RicoDescriptionTerms.OCCURRED_AT_DATE, RicoDescriptionTerms.HAS_DATE)) {
            try (var statements = connection.getStatements(entity, datePredicate, null, false, graphs)) {
                for (Statement statement : statements) {
                    Optional<DateInterval> date = statement.getObject() instanceof IRI dateEntity ? linkedValueLookup.dateOf(dateEntity.stringValue()) : Optional.empty();
                    if (date.isPresent()) return date.get();
                }
            }
        }
        return null;
    }

    /** Reads the links from one level to the next: stated in either direction, or by a relation entity of the equivalent class. */
    private void readLinks(RepositoryConnection connection, List<IRI> upwardPredicates, List<IRI> downwardPredicates, DescriptionLevel lowerLevel, DescriptionLevel upperLevel,
                           Map<IRI, Set<IRI>> upperEntitiesByLowerEntity, Map<IRI, Set<IRI>> lowerEntitiesByUpperEntity, OntologyService ontologyService, Resource[] graphs) {
        for (IRI upwardPredicate : upwardPredicates) {
            forEach(connection, null, upwardPredicate, null, graphs, statement ->
                    addLink(statement.getSubject(), statement.getObject(), lowerLevel, upperLevel, upperEntitiesByLowerEntity, lowerEntitiesByUpperEntity));
            DirectLinkKind directLinkKind = ontologyService.directLinkKindOf(upwardPredicate.stringValue()).orElse(null);
            if (directLinkKind == null) continue;
            IRI relationHasSource = VALUE_FACTORY.createIRI(RicoRelationTerms.RELATION_HAS_SOURCE_IRI);
            IRI relationHasTarget = VALUE_FACTORY.createIRI(RicoRelationTerms.RELATION_HAS_TARGET_IRI);
            boolean isSourceTheLowerEntity = directLinkKind.direction() == DirectLinkKind.Direction.FORWARD;
            forEach(connection, null, RDF.TYPE, VALUE_FACTORY.createIRI(directLinkKind.relationClassIri()), graphs, typeStatement ->
                    forEach(connection, typeStatement.getSubject(), relationHasSource, null, graphs, sourceStatement ->
                            forEach(connection, typeStatement.getSubject(), relationHasTarget, null, graphs, targetStatement -> {
                                Value lowerEntity = isSourceTheLowerEntity ? sourceStatement.getObject() : targetStatement.getObject();
                                Value upperEntity = isSourceTheLowerEntity ? targetStatement.getObject() : sourceStatement.getObject();
                                addLink(lowerEntity, upperEntity, lowerLevel, upperLevel, upperEntitiesByLowerEntity, lowerEntitiesByUpperEntity);
                            })));
        }
        for (IRI downwardPredicate : downwardPredicates) {
            forEach(connection, null, downwardPredicate, null, graphs, statement ->
                    addLink(statement.getObject(), statement.getSubject(), lowerLevel, upperLevel, upperEntitiesByLowerEntity, lowerEntitiesByUpperEntity));
        }
    }

    private void addLink(Value lower, Value upper, DescriptionLevel lowerLevel, DescriptionLevel upperLevel,
                         Map<IRI, Set<IRI>> upperEntitiesByLowerEntity, Map<IRI, Set<IRI>> lowerEntitiesByUpperEntity) {
        DescribableEntity lowerEntity = entityByIri.get(lower);
        DescribableEntity upperEntity = entityByIri.get(upper);
        if (lowerEntity == null || upperEntity == null || lowerEntity.level() != lowerLevel || upperEntity.level() != upperLevel || lower.equals(upper)) return;
        upperEntitiesByLowerEntity.computeIfAbsent(lowerEntity.iri(), absentEntity -> new LinkedHashSet<>()).add(upperEntity.iri());
        lowerEntitiesByUpperEntity.computeIfAbsent(upperEntity.iri(), absentEntity -> new LinkedHashSet<>()).add(lowerEntity.iri());
    }

    private static void forEach(RepositoryConnection connection, Resource subject, IRI predicate, Value object, Resource[] graphs, java.util.function.Consumer<Statement> action) {
        try (var statements = connection.getStatements(subject, predicate, object, false, graphs)) {
            for (Statement statement : statements) action.accept(statement);
        }
    }

    // =========================
    //  Reading
    // =========================

    /** Null when the entity is of none of the three levels. */
    public DescribableEntity entityOf(IRI entity) {
        return entityByIri.get(entity);
    }

    public Collection<DescribableEntity> entities() {
        return entityByIri.values();
    }

    public List<DescribableEntity> entitiesOfLevel(DescriptionLevel level) {
        return entityByIri.values().stream().filter(entity -> entity.level() == level).toList();
    }

    public List<DescribableEntity> recordResourcesOfInstantiation(IRI instantiation) {
        return entitiesOf(recordResourcesByInstantiation.get(instantiation));
    }

    public List<DescribableEntity> instantiationsOfRecordResource(IRI recordResource) {
        return entitiesOf(instantiationsByRecordResource.get(recordResource));
    }

    /** The RecordSets and Records that contain a record resource directly. */
    public List<DescribableEntity> containersOf(IRI recordResource) {
        return entitiesOf(containersByRecordResource.get(recordResource));
    }

    public List<DescribableEntity> contentOf(IRI recordResource) {
        return entitiesOf(contentByRecordResource.get(recordResource));
    }

    public List<DescribableEntity> eventsOfRecordResource(IRI recordResource) {
        return entitiesOf(eventsByRecordResource.get(recordResource));
    }

    public List<DescribableEntity> recordResourcesOfEvent(IRI event) {
        return entitiesOf(recordResourcesByEvent.get(event));
    }

    /** The events of a record resource, else those of what contains it (a session is an event of its RecordSet). */
    public List<DescribableEntity> eventsAbove(IRI recordResource) {
        Set<IRI> visited = new HashSet<>(Set.of(recordResource));
        List<IRI> currentRecordResources = List.of(recordResource);
        while (!currentRecordResources.isEmpty()) {
            List<DescribableEntity> events = currentRecordResources.stream().flatMap(current -> eventsOfRecordResource(current).stream()).distinct().toList();
            if (!events.isEmpty()) return events;
            currentRecordResources = currentRecordResources.stream().flatMap(current -> containersOf(current).stream()).map(DescribableEntity::iri).filter(visited::add).toList();
        }
        return List.of();
    }

    /** A tape, a paper: it has no file. */
    public boolean isAnalogueInstantiation(IRI instantiation) {
        return analogueInstantiations.contains(instantiation);
    }

    private List<DescribableEntity> entitiesOf(Collection<IRI> iris) {
        return iris == null ? List.of() : iris.stream().map(entityByIri::get).filter(Objects::nonNull).toList();
    }
}
