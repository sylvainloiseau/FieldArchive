package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.IriNames;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.ProjectDataChangedEvent;
import fr.cnrs.lacito.fieldarchive.dtos.*;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import org.eclipse.rdf4j.model.*;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * Writing relation entities (relation-entities.md §3.2, §4.5): creating one, turning a direct link into a
 * relation, and turning a relation into direct links. Every write is one transaction in the internal graph,
 * with the bookkeeping triples and a {@link ProjectDataChangedEvent}.
 */
@Service
public class RelationEntityService {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    private static final IRI DCTERMS_CREATED = VALUE_FACTORY.createIRI(InternalDataBookkeeping.DCTERMS_CREATED);
    private static final IRI DCTERMS_MODIFIED = VALUE_FACTORY.createIRI(InternalDataBookkeeping.DCTERMS_MODIFIED);

    private final RdfEntityService rdfEntityService;
    private final OntologyService ontologyService;
    private final DataSourceService dataSourceService;
    private final InternalDataBookkeeping internalDataBookkeeping;
    private final ApplicationEventPublisher applicationEventPublisher;

    public RelationEntityService(RdfEntityService rdfEntityService, OntologyService ontologyService, DataSourceService dataSourceService,
                                 InternalDataBookkeeping internalDataBookkeeping, ApplicationEventPublisher applicationEventPublisher) {
        this.rdfEntityService = rdfEntityService;
        this.ontologyService = ontologyService;
        this.dataSourceService = dataSourceService;
        this.internalDataBookkeeping = internalDataBookkeeping;
        this.applicationEventPublisher = applicationEventPublisher;
    }

    // =========================
    //  Creation
    // =========================

    /** Creates a relation entity in the internal graph: its type, its linked entities and {@code dcterms:created}. */
    public EntityDto createRelation(CreateRelationRequest request) {
        requireProjectOpen();
        if (request == null) throw new BadRequestException("Body is missing.");
        RelationClassDto relationClass = relationClassOrBadRequest(request.relationClassIri());

        List<IRI> sources = List.of();
        List<IRI> targets = List.of();
        List<IRI> connectedEntities = List.of();
        if (relationClass.shape() == RelationShape.DIRECTED) {
            if (isBlank(request.sourceIri()) || isBlank(request.targetIri()) || (request.connectedIris() != null && !request.connectedIris().isEmpty())) {
                throw new BadRequestException("A " + relationClass.label() + " needs a source and a target, and no connected entities.");
            }
            sources = List.of(VALUE_FACTORY.createIRI(request.sourceIri()));
            targets = List.of(VALUE_FACTORY.createIRI(request.targetIri()));
        } else {
            List<String> distinctConnectedIris = request.connectedIris() == null ? List.of()
                    : request.connectedIris().stream().filter(connectedIri -> !isBlank(connectedIri)).distinct().toList();
            if (distinctConnectedIris.size() < 2 || !isBlank(request.sourceIri()) || !isBlank(request.targetIri())) {
                throw new BadRequestException("A " + relationClass.label() + " connects at least two different entities, and has no source nor target.");
            }
            connectedEntities = distinctConnectedIris.stream().map(VALUE_FACTORY::createIRI).toList();
        }

        IRI relationEntity;
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            for (IRI linkedEntity : concat(sources, targets, connectedEntities)) requireExists(connection, linkedEntity);
            IRI internalGraph = dataSourceService.internalDataSourceGraphIri();
            connection.begin();
            relationEntity = addRelationEntity(connection, internalGraph, relationClass, sources, targets, connectedEntities);
            internalDataBookkeeping.refreshInternalDataSourceModifiedDate(connection);
            connection.commit();
        }
        publishDataChanged();
        return rdfEntityService.getEntity(relationEntity);
    }

    private IRI addRelationEntity(RepositoryConnection connection, IRI internalGraph, RelationClassDto relationClass,
                                  List<IRI> sources, List<IRI> targets, List<IRI> connectedEntities) {
        IRI relationEntity = rdfEntityService.mintNewEntityIri(relationClass.iri());
        connection.add(relationEntity, RDF.TYPE, VALUE_FACTORY.createIRI(relationClass.iri()), internalGraph);
        connection.add(relationEntity, DCTERMS_CREATED, InternalDataBookkeeping.nowLiteral(), internalGraph);
        for (IRI source : sources) connection.add(relationEntity, RelationLinks.RELATION_HAS_SOURCE, source, internalGraph);
        for (IRI target : targets) connection.add(relationEntity, RelationLinks.RELATION_HAS_TARGET, target, internalGraph);
        for (IRI connectedEntity : connectedEntities) connection.add(relationEntity, RelationLinks.RELATION_CONNECTS, connectedEntity, internalGraph);
        return relationEntity;
    }

    // =========================
    //  Direct link → relation
    // =========================

    /**
     * Replaces an internal direct link by a relation entity of the class whose equivalent (or inverse
     * equivalent) property it is: a forward link gives source = subject and target = object, an inverse one
     * the other way round, a connecting one connects both. For a symmetric property the internal reverse
     * link is removed too. A relation of the same class that already links the same entities is reused.
     */
    public EntityDto turnDirectLinkIntoRelation(DirectLinkToRelationRequest request) {
        requireProjectOpen();
        if (request == null || isBlank(request.subjectIri()) || isBlank(request.propertyIri()) || isBlank(request.objectIri())) {
            throw new BadRequestException("The subject, the property and the object of the direct link are required.");
        }
        DirectLinkKind directLinkKind = ontologyService.directLinkKindOf(request.propertyIri()).orElseThrow(() ->
                new BadRequestException(IriNames.localNameOf(request.propertyIri()) + " is the direct property of no relation class."));
        RelationClassDto relationClass = relationClassOrBadRequest(directLinkKind.relationClassIri());

        IRI subject = VALUE_FACTORY.createIRI(request.subjectIri());
        IRI property = VALUE_FACTORY.createIRI(request.propertyIri());
        IRI object = VALUE_FACTORY.createIRI(request.objectIri());

        List<IRI> sources = List.of();
        List<IRI> targets = List.of();
        List<IRI> connectedEntities = List.of();
        switch (directLinkKind.direction()) {
            case FORWARD -> { sources = List.of(subject); targets = List.of(object); }
            case INVERSE -> { sources = List.of(object); targets = List.of(subject); }
            case CONNECTING -> connectedEntities = List.of(subject, object);
        }

        IRI relationEntity;
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            IRI internalGraph = dataSourceService.internalDataSourceGraphIri();
            if (!connection.hasStatement(subject, property, object, false, internalGraph)) {
                throw new BadRequestException("This direct link is not in the internal data source: it cannot be replaced.");
            }
            boolean isReverseLinkRemoved = ontologyService.isSymmetricProperty(request.propertyIri())
                    && connection.hasStatement(object, property, subject, false, internalGraph);
            Set<Resource> changedSubjects = new LinkedHashSet<>(isReverseLinkRemoved ? List.of(subject, object) : List.of(subject));
            Set<Resource> subjectsInInternalGraphBefore = subjectsInInternalGraph(connection, internalGraph, changedSubjects.toArray(Resource[]::new));
            connection.begin();
            connection.remove(subject, property, object, internalGraph);
            if (isReverseLinkRemoved) connection.remove(object, property, subject, internalGraph);

            relationEntity = existingRelationLinking(connection, relationClass, sources, targets, connectedEntities)
                    .orElse(null);
            if (relationEntity == null) {
                relationEntity = addRelationEntity(connection, internalGraph, relationClass, sources, targets, connectedEntities);
            }
            internalDataBookkeeping.writeBookkeepingTriplesAfterSparqlUpdate(connection, internalGraph, changedSubjects, subjectsInInternalGraphBefore);
            connection.commit();
        }
        publishDataChanged();
        return rdfEntityService.getEntity(relationEntity);
    }

    /** A relation entity of the class (or a subclass) that already links exactly these sources and targets, or these connected entities. */
    private Optional<IRI> existingRelationLinking(RepositoryConnection connection, RelationClassDto relationClass,
                                                  List<IRI> sources, List<IRI> targets, List<IRI> connectedEntities) {
        IRI anyLinkedEntity = relationClass.shape() == RelationShape.DIRECTED ? sources.get(0) : connectedEntities.get(0);
        for (RelationLinks.RelationLink relationLink : RelationLinks.relationsLinking(connection, anyLinkedEntity, ontologyService)) {
            if (!ontologyService.typeIriAndSubtypeIris(relationClass.iri()).contains(relationLink.relationClass().iri())) continue;
            IRI candidateRelation = relationLink.relationEntity();
            boolean linksTheSameEntities = relationClass.shape() == RelationShape.DIRECTED
                    ? new HashSet<>(RelationLinks.sourcesOf(connection, candidateRelation)).equals(new HashSet<>(sources))
                      && new HashSet<>(RelationLinks.targetsOf(connection, candidateRelation)).equals(new HashSet<>(targets))
                    : new HashSet<>(RelationLinks.connectedEntitiesOf(connection, candidateRelation)).equals(new HashSet<>(connectedEntities));
            if (linksTheSameEntities) return Optional.of(candidateRelation);
        }
        return Optional.empty();
    }

    // =========================
    //  Relation → direct links
    // =========================

    /**
     * Turns a relation entity into direct links of its class's equivalent property: {@code source P target}
     * for each pair of a directed relation; for a connecting relation, one link per pair of connected entities
     * when P is symmetric (both directions when not), the entity {@code fromEntityIri} first, then the others
     * by name (a link already in the store is not written twice). Then deletes every internal statement with the
     * relation as subject or object. With {@code isDryRun}, writes nothing: the answer says what would be written and lost.
     */
    public RelationToDirectLinksResultDto turnRelationIntoDirectLinks(String relationIri, String fromEntityIri, boolean isDryRun) {
        requireProjectOpen();
        if (isBlank(relationIri)) throw new BadRequestException("The IRI of the relation is missing.");
        IRI relationEntity = VALUE_FACTORY.createIRI(relationIri);

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            requireExists(connection, relationEntity);
            RelationClassDto relationClass = ontologyService.relationClassOfTypes(RelationLinks.typeIrisOf(connection, relationEntity))
                    .orElseThrow(() -> new BadRequestException("This entity is not a relation of a known class."));
            if (relationClass.equivalentPropertyIri() == null) {
                throw new BadRequestException("A " + relationClass.label() + " has no direct property to turn into.");
            }
            IRI internalGraph = dataSourceService.internalDataSourceGraphIri();
            if (RelationLinks.hasStatementOutsideInternalGraph(connection, relationEntity, internalGraph)) {
                throw new ConflictException("This relation comes (at least partly) from an external data source: it cannot be deleted.");
            }

            IRI equivalentProperty = VALUE_FACTORY.createIRI(relationClass.equivalentPropertyIri());
            String equivalentPropertyLabel = propertyLabelOf(relationClass.equivalentPropertyIri());
            List<IRI[]> subjectObjectPairs = directLinkPairsOf(connection, relationEntity, relationClass, fromEntityIri);
            List<DirectLinkDto> directLinks = new ArrayList<>();
            for (IRI[] subjectObjectPair : subjectObjectPairs) {
                directLinks.add(new DirectLinkDto(
                        subjectObjectPair[0].stringValue(), nameOf(subjectObjectPair[0]),
                        equivalentProperty.stringValue(), equivalentPropertyLabel,
                        subjectObjectPair[1].stringValue(), nameOf(subjectObjectPair[1]),
                        connection.hasStatement(subjectObjectPair[0], equivalentProperty, subjectObjectPair[1], false)));
            }
            List<DirectLinkDto> directLinksToWrite = directLinks.stream().filter(directLink -> !directLink.isAlreadyPresent()).toList();
            List<LostValueDto> valuesToLose = valuesLostWithRelation(connection, relationEntity, relationClass, internalGraph);
            RelationToDirectLinksResultDto result = new RelationToDirectLinksResultDto(directLinks, valuesToLose);
            if (isDryRun) return result;

            Set<Resource> changedSubjects = new LinkedHashSet<>();
            directLinksToWrite.forEach(directLink -> changedSubjects.add(VALUE_FACTORY.createIRI(directLink.subjectIri())));
            // the entities whose statements point to the relation lose them
            try (var statementsPointingToRelation = connection.getStatements(null, null, relationEntity, internalGraph)) {
                statementsPointingToRelation.forEach(statement -> changedSubjects.add(statement.getSubject()));
            }
            Set<Resource> subjectsInInternalGraphBefore = subjectsInInternalGraph(connection, internalGraph, changedSubjects.toArray(Resource[]::new));
            connection.begin();
            for (DirectLinkDto directLink : directLinksToWrite) {
                connection.add(VALUE_FACTORY.createIRI(directLink.subjectIri()), equivalentProperty, VALUE_FACTORY.createIRI(directLink.objectIri()), internalGraph);
            }
            connection.remove(relationEntity, null, null, internalGraph);
            connection.remove((Resource) null, null, relationEntity, internalGraph);
            internalDataBookkeeping.writeBookkeepingTriplesAfterSparqlUpdate(connection, internalGraph, changedSubjects, subjectsInInternalGraphBefore);
            connection.commit();
            publishDataChanged();
            return result;
        }
    }

    /** The (subject, object) pairs of the direct links a relation turns into. */
    private List<IRI[]> directLinkPairsOf(RepositoryConnection connection, IRI relationEntity, RelationClassDto relationClass, String fromEntityIri) {
        List<IRI[]> subjectObjectPairs = new ArrayList<>();
        if (relationClass.shape() == RelationShape.DIRECTED) {
            for (IRI source : RelationLinks.sourcesOf(connection, relationEntity)) {
                for (IRI target : RelationLinks.targetsOf(connection, relationEntity)) subjectObjectPairs.add(new IRI[]{source, target});
            }
            return subjectObjectPairs;
        }
        // the entity the user acts from first (its links stay on its page), then the others by name
        List<IRI> connectedEntities = new ArrayList<>(RelationLinks.connectedEntitiesOf(connection, relationEntity));
        Map<IRI, String> nameByConnectedEntity = new HashMap<>();
        connectedEntities.forEach(connectedEntity -> nameByConnectedEntity.put(connectedEntity, nameOf(connectedEntity)));
        connectedEntities.sort(Comparator.comparing((IRI connectedEntity) -> !connectedEntity.stringValue().equals(fromEntityIri))
                .thenComparing(nameByConnectedEntity::get, String.CASE_INSENSITIVE_ORDER));
        boolean isEquivalentPropertySymmetric = ontologyService.isSymmetricProperty(relationClass.equivalentPropertyIri());
        for (int firstIndex = 0; firstIndex < connectedEntities.size(); firstIndex++) {
            for (int secondIndex = firstIndex + 1; secondIndex < connectedEntities.size(); secondIndex++) {
                subjectObjectPairs.add(new IRI[]{connectedEntities.get(firstIndex), connectedEntities.get(secondIndex)});
                if (!isEquivalentPropertySymmetric) subjectObjectPairs.add(new IRI[]{connectedEntities.get(secondIndex), connectedEntities.get(firstIndex)});
            }
        }
        return subjectObjectPairs;
    }

    /**
     * The internal statements of a relation that a direct link cannot hold: all but its types, its wiring,
     * its role property and its bookkeeping dates, as subject; all but the inverse wiring, as object.
     */
    private List<LostValueDto> valuesLostWithRelation(RepositoryConnection connection, IRI relationEntity, RelationClassDto relationClass, IRI internalGraph) {
        Set<IRI> predicatesKeptOutOfTheLostValues = new HashSet<>(RelationLinks.WIRING_PREDICATES_FROM_RELATION);
        predicatesKeptOutOfTheLostValues.addAll(List.of(RDF.TYPE, DCTERMS_CREATED, DCTERMS_MODIFIED));
        if (relationClass.rolePropertyIri() != null) predicatesKeptOutOfTheLostValues.add(VALUE_FACTORY.createIRI(relationClass.rolePropertyIri()));

        List<LostValueDto> valuesToLose = new ArrayList<>();
        try (var statements = connection.getStatements(relationEntity, null, null, internalGraph)) {
            for (Statement statement : statements) {
                if (predicatesKeptOutOfTheLostValues.contains(statement.getPredicate())) continue;
                Value object = statement.getObject();
                String linkedEntityName = object instanceof IRI linkedEntity ? nameOf(linkedEntity) : null;
                valuesToLose.add(new LostValueDto(statement.getPredicate().stringValue(), propertyLabelOf(statement.getPredicate().stringValue()),
                        object.stringValue(), linkedEntityName, false));
            }
        }
        try (var statements = connection.getStatements(null, null, relationEntity, internalGraph)) {
            for (Statement statement : statements) {
                if (RelationLinks.WIRING_PREDICATES_FROM_ENTITY.contains(statement.getPredicate())) continue;
                if (!(statement.getSubject() instanceof IRI subject)) continue;
                valuesToLose.add(new LostValueDto(statement.getPredicate().stringValue(), propertyLabelOf(statement.getPredicate().stringValue()),
                        subject.stringValue(), nameOf(subject), true));
            }
        }
        return valuesToLose;
    }

    // =========================
    //  Helpers
    // =========================

    private RelationClassDto relationClassOrBadRequest(String relationClassIri) {
        if (isBlank(relationClassIri)) throw new BadRequestException("The relation class is missing.");
        return ontologyService.getRelationClass(relationClassIri).orElseThrow(() ->
                new BadRequestException(IriNames.localNameOf(relationClassIri) + " is not a relation class."));
    }

    private void requireProjectOpen() {
        if (!ProjectContext.isProjectOpen()) throw new BadRequestException("No project is open.");
    }

    private static void requireExists(RepositoryConnection connection, IRI entity) {
        if (!connection.hasStatement(entity, null, null, false)) throw new NotFoundException("Entity not found: " + entity.stringValue());
    }

    /** The subjects among these that already have a statement in the internal graph (for the bookkeeping dates). */
    private static Set<Resource> subjectsInInternalGraph(RepositoryConnection connection, IRI internalGraph, Resource... subjects) {
        Set<Resource> subjectsInInternalGraph = new HashSet<>();
        for (Resource subject : subjects) {
            if (connection.hasStatement(subject, null, null, false, internalGraph)) subjectsInInternalGraph.add(subject);
        }
        return subjectsInInternalGraph;
    }

    private String nameOf(IRI entity) {
        String displayName = rdfEntityService.displayNameOfExistingEntity(entity);
        return displayName == null ? entity.stringValue() : displayName;
    }

    private String propertyLabelOf(String propertyIri) {
        OntologyPropertyDto propertyDefinition = ontologyService.getPropertyDefinition(propertyIri);
        return propertyDefinition != null && propertyDefinition.getLabel() != null ? propertyDefinition.getLabel() : IriNames.localNameOf(propertyIri);
    }

    private void publishDataChanged() {
        applicationEventPublisher.publishEvent(new ProjectDataChangedEvent(ProjectContext.getOpenProjectName()));
    }

    @SafeVarargs
    private static List<IRI> concat(List<IRI>... lists) {
        List<IRI> concatenated = new ArrayList<>();
        for (List<IRI> list : lists) concatenated.addAll(list);
        return concatenated;
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }
}
