package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.*;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Resource;
import org.eclipse.rdf4j.model.Value;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Relation entities: reading them with an entity, creating them, switching to and from direct links, deleting (relation-entities.md). */
class RelationEntityServiceTest extends OpenProjectTestBase {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();
    private static final String RICO = RdfNamespaces.RICO_NAMESPACE;
    private static final IRI EXTERNAL_GRAPH = VALUE_FACTORY.createIRI("urn:datasource:lameta");

    private RelationEntityService relationEntityService;

    @BeforeEach
    void createRelationEntityService() {
        relationEntityService = new RelationEntityService(entityService, ontologyService, dataSourceService, internalDataBookkeeping, events::add);
    }

    // ---------- helpers ----------

    private EntityDto createEntity(String typeLocalName, String name) {
        CreateEntityRequest request = new CreateEntityRequest();
        EntityTypeDto type = new EntityTypeDto();
        type.iri = RICO + typeLocalName;
        request.types = List.of(type);
        request.properties = List.of(literalProperty(RICO + "name", name));
        return entityService.createEntity(request);
    }

    private IRI internalGraph() {
        return dataSourceService.internalDataSourceGraphIri();
    }

    private void add(String subjectIri, String predicateIri, Value object, Resource graph) {
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            connection.add(VALUE_FACTORY.createIRI(subjectIri), VALUE_FACTORY.createIRI(predicateIri), object, graph);
        }
    }

    private void addLink(String subjectIri, String predicateIri, String objectIri, Resource graph) {
        add(subjectIri, predicateIri, VALUE_FACTORY.createIRI(objectIri), graph);
    }

    private boolean hasStatement(String subjectIri, String predicateIri, String objectIri) {
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            return connection.hasStatement(VALUE_FACTORY.createIRI(subjectIri), VALUE_FACTORY.createIRI(predicateIri),
                    VALUE_FACTORY.createIRI(objectIri), false);
        }
    }

    private boolean isMentioned(String entityIri) {
        IRI entity = VALUE_FACTORY.createIRI(entityIri);
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            return connection.hasStatement(entity, null, null, false) || connection.hasStatement(null, null, entity, false);
        }
    }

    private EntityDto createPerformance(EntityDto activity, EntityDto agent) {
        return relationEntityService.createRelation(new CreateRelationRequest(RICO + "PerformanceRelation", activity.iri, agent.iri, null));
    }

    private EntityDto createSiblings(EntityDto... persons) {
        return relationEntityService.createRelation(new CreateRelationRequest(RICO + "SiblingRelation", null, null,
                java.util.Arrays.stream(persons).map(person -> person.iri).toList()));
    }

    // ---------- reading and creating ----------

    @Test
    void aCreatedRelationIsReadWithItsSourceAndItsTarget() {
        EntityDto session = createEntity("Activity", "Session 3");
        EntityDto abigael = createEntity("Person", "Abigael Kelele");

        EntityDto relation = createPerformance(session, abigael);

        assertThat(relation.types).extracting(type -> type.iri).containsExactly(RICO + "PerformanceRelation");
        EntityDto sessionRead = entityService.getEntity(session.iri);
        assertThat(sessionRead.relations).singleElement().satisfies(relationOfEntity -> {
            assertThat(relationOfEntity.sideOfEntity()).isEqualTo(RelationSide.SOURCE);
            assertThat(relationOfEntity.relationClassIri()).isEqualTo(RICO + "PerformanceRelation");
            assertThat(relationOfEntity.relationEntity().iri).isEqualTo(relation.iri);
            assertThat(relationOfEntity.relationEntity().relations).isEmpty();
        });
        assertThat(entityService.getEntity(abigael.iri).relations).singleElement()
                .satisfies(relationOfEntity -> assertThat(relationOfEntity.sideOfEntity()).isEqualTo(RelationSide.TARGET));
        assertThat(entityService.displayNameOfExistingEntity(VALUE_FACTORY.createIRI(relation.iri))).isEqualTo("Session 3 → Abigael Kelele");
    }

    @Test
    void aRelationAssertedFromTheEntityIsReadToo() {
        EntityDto abigael = createEntity("Person", "Abigael Kelele");
        String relationIri = "http://ex.org/lameta/relation/1";
        addLink(relationIri, RDF.TYPE.stringValue(), RICO + "PerformanceRelation", EXTERNAL_GRAPH);
        addLink(abigael.iri, RICO + "thingIsTargetOfRelation", relationIri, EXTERNAL_GRAPH);

        assertThat(entityService.getEntity(abigael.iri).relations).singleElement().satisfies(relationOfEntity -> {
            assertThat(relationOfEntity.sideOfEntity()).isEqualTo(RelationSide.TARGET);
            assertThat(relationOfEntity.relationEntity().dataSourceKind).isEqualTo(DataSourceKind.EXTERNAL);
        });
    }

    @Test
    void aConnectingRelationIsReadOnTheConnectedEntitiesAndNamedAfterThem() {
        EntityDto cleo = createEntity("Person", "Cleo");
        EntityDto hugo = createEntity("Person", "Hugo");

        EntityDto siblings = createSiblings(cleo, hugo);

        assertThat(entityService.getEntity(hugo.iri).relations).singleElement()
                .satisfies(relationOfEntity -> assertThat(relationOfEntity.sideOfEntity()).isEqualTo(RelationSide.CONNECTED));
        assertThat(entityService.displayNameOfExistingEntity(VALUE_FACTORY.createIRI(siblings.iri))).isEqualTo("Cleo — Hugo");
    }

    @Test
    void aRelationOfTheWrongShapeOrClassIsRefused() {
        EntityDto session = createEntity("Activity", "Session 3");
        EntityDto cleo = createEntity("Person", "Cleo");

        assertThatThrownBy(() -> relationEntityService.createRelation(new CreateRelationRequest(RICO + "PerformanceRelation", session.iri, null, null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> createSiblings(cleo))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> relationEntityService.createRelation(new CreateRelationRequest(RICO + "Person", session.iri, cleo.iri, null)))
                .isInstanceOf(BadRequestException.class);
    }

    /** The values of one predicate of an entity: the IRIs of its linked entities, with their names and kinds. */
    private static List<String> linkedValuesOf(EntityDto entity, String predicateIri) {
        return entity.properties.stream().filter(property -> property.predicateIri.equals(predicateIri))
                .flatMap(property -> property.values.stream())
                .map(value -> value.linkedEntityName + "|" + value.dataSourceKind).toList();
    }

    @Test
    void aRelationWiredFromItsEntitiesReadsLikeOneWiredFromItself() {
        EntityDto session = createEntity("Activity", "Session 3");
        EntityDto abigael = createEntity("Person", "Abigael Kelele");
        String relationIri = "http://ex.org/alpha/relation/inverse";
        addLink(relationIri, RDF.TYPE.stringValue(), RICO + "PerformanceRelation", internalGraph());
        addLink(session.iri, RICO + "thingIsSourceOfRelation", relationIri, internalGraph());
        addLink(abigael.iri, RICO + "thingIsTargetOfRelation", relationIri, EXTERNAL_GRAPH);
        EntityDto forwardRelation = createPerformance(createEntity("Activity", "Session 4"), abigael);

        EntityDto inverseRelation = entityService.getEntity(relationIri);
        EntityDto forwardRelationRead = entityService.getEntity(forwardRelation.iri);

        assertThat(linkedValuesOf(inverseRelation, RICO + "relationHasSource")).containsExactly("Session 3|INTERNAL");
        assertThat(linkedValuesOf(inverseRelation, RICO + "relationHasTarget")).containsExactly("Abigael Kelele|EXTERNAL");
        assertThat(linkedValuesOf(forwardRelationRead, RICO + "relationHasTarget")).containsExactly("Abigael Kelele|INTERNAL");
        assertThat(entityService.getEntity(session.iri).relations).singleElement()
                .satisfies(relationOfEntity -> assertThat(linkedValuesOf(relationOfEntity.relationEntity(), RICO + "relationHasTarget"))
                        .containsExactly("Abigael Kelele|EXTERNAL"));
        // the inverse statements are not values of the entities' own properties shown elsewhere twice
        assertThat(inverseRelation.properties).noneMatch(property -> property.predicateIri.startsWith(RICO + "thingIs"));
    }

    @Test
    void savingARelationWiredFromItsEntitiesWritesTheForwardPropertiesOnly() {
        EntityDto session = createEntity("Activity", "Session 3");
        EntityDto abigael = createEntity("Person", "Abigael Kelele");
        String relationIri = "http://ex.org/alpha/relation/inverse";
        addLink(relationIri, RDF.TYPE.stringValue(), RICO + "PerformanceRelation", internalGraph());
        addLink(session.iri, RICO + "thingIsSourceOfRelation", relationIri, internalGraph());
        addLink(abigael.iri, RICO + "thingIsTargetOfRelation", relationIri, internalGraph());

        // what the editor sends: the relation's properties as read, plus a certainty
        EntityDto relation = entityService.getEntity(relationIri);
        ReplaceInternalPartOfEntityRequest request = new ReplaceInternalPartOfEntityRequest();
        request.typeIris = List.of(RICO + "PerformanceRelation");
        request.properties = new java.util.ArrayList<>(relation.properties);
        request.properties.add(literalProperty(RICO + "relationCertainty", "probable"));
        entityService.replaceInternalPartOfEntity(relationIri, request);

        assertThat(hasStatement(relationIri, RICO + "relationHasSource", session.iri)).isTrue();
        assertThat(hasStatement(relationIri, RICO + "relationHasTarget", abigael.iri)).isTrue();
        assertThat(hasStatement(session.iri, RICO + "thingIsSourceOfRelation", relationIri)).isFalse();
        assertThat(hasStatement(abigael.iri, RICO + "thingIsTargetOfRelation", relationIri)).isFalse();
        assertThat(linkedValuesOf(entityService.getEntity(relationIri), RICO + "relationHasTarget")).containsExactly("Abigael Kelele|INTERNAL");
    }

    @Test
    void creatingARelationWritesNoInverseProperty() {
        EntityDto session = createEntity("Activity", "Session 3");
        EntityDto abigael = createEntity("Person", "Abigael Kelele");
        EntityDto cleo = createEntity("Person", "Cleo");
        EntityDto hugo = createEntity("Person", "Hugo");
        createPerformance(session, abigael);
        createSiblings(cleo, hugo);
        addLink(session.iri, RICO + "isOrWasPerformedBy", cleo.iri, internalGraph());
        relationEntityService.turnDirectLinkIntoRelation(new DirectLinkToRelationRequest(session.iri, RICO + "isOrWasPerformedBy", cleo.iri));

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            for (String inversePredicate : List.of("thingIsSourceOfRelation", "thingIsTargetOfRelation", "thingIsConnectedToRelation")) {
                assertThat(connection.hasStatement(null, VALUE_FACTORY.createIRI(RICO + inversePredicate), null, false)).as(inversePredicate).isFalse();
            }
        }
    }

    // ---------- direct link → relation ----------

    @Test
    void aForwardDirectLinkBecomesARelationFromItsSubjectToItsObject() {
        EntityDto session = createEntity("Activity", "Session 3");
        EntityDto abigael = createEntity("Person", "Abigael Kelele");
        addLink(session.iri, RICO + "isOrWasPerformedBy", abigael.iri, internalGraph());

        EntityDto relation = relationEntityService.turnDirectLinkIntoRelation(
                new DirectLinkToRelationRequest(session.iri, RICO + "isOrWasPerformedBy", abigael.iri));

        assertThat(hasStatement(session.iri, RICO + "isOrWasPerformedBy", abigael.iri)).isFalse();
        assertThat(hasStatement(relation.iri, RICO + "relationHasSource", session.iri)).isTrue();
        assertThat(hasStatement(relation.iri, RICO + "relationHasTarget", abigael.iri)).isTrue();
    }

    @Test
    void anInverseDirectLinkBecomesARelationFromItsObjectToItsSubject() {
        EntityDto session = createEntity("Activity", "Session 3");
        EntityDto abigael = createEntity("Person", "Abigael Kelele");
        addLink(abigael.iri, RICO + "performsOrPerformed", session.iri, internalGraph());

        EntityDto relation = relationEntityService.turnDirectLinkIntoRelation(
                new DirectLinkToRelationRequest(abigael.iri, RICO + "performsOrPerformed", session.iri));

        assertThat(hasStatement(relation.iri, RICO + "relationHasSource", session.iri)).isTrue();
        assertThat(hasStatement(relation.iri, RICO + "relationHasTarget", abigael.iri)).isTrue();
        assertThat(hasStatement(abigael.iri, RICO + "performsOrPerformed", session.iri)).isFalse();
    }

    @Test
    void aSymmetricDirectLinkBecomesAConnectingRelationAndItsReverseLinkGoesToo() {
        EntityDto cleo = createEntity("Person", "Cleo");
        EntityDto hugo = createEntity("Person", "Hugo");
        addLink(cleo.iri, RICO + "hasSibling", hugo.iri, internalGraph());
        addLink(hugo.iri, RICO + "hasSibling", cleo.iri, internalGraph());

        EntityDto relation = relationEntityService.turnDirectLinkIntoRelation(new DirectLinkToRelationRequest(cleo.iri, RICO + "hasSibling", hugo.iri));

        assertThat(relation.types).extracting(type -> type.iri).containsExactly(RICO + "SiblingRelation");
        assertThat(hasStatement(relation.iri, RICO + "relationConnects", cleo.iri)).isTrue();
        assertThat(hasStatement(relation.iri, RICO + "relationConnects", hugo.iri)).isTrue();
        assertThat(hasStatement(cleo.iri, RICO + "hasSibling", hugo.iri)).isFalse();
        assertThat(hasStatement(hugo.iri, RICO + "hasSibling", cleo.iri)).isFalse();
    }

    @Test
    void aRelationThatAlreadyLinksTheSameEntitiesIsReused() {
        EntityDto session = createEntity("Activity", "Session 3");
        EntityDto abigael = createEntity("Person", "Abigael Kelele");
        EntityDto existingRelation = createPerformance(session, abigael);
        addLink(session.iri, RICO + "isOrWasPerformedBy", abigael.iri, internalGraph());

        EntityDto relation = relationEntityService.turnDirectLinkIntoRelation(
                new DirectLinkToRelationRequest(session.iri, RICO + "isOrWasPerformedBy", abigael.iri));

        assertThat(relation.iri).isEqualTo(existingRelation.iri);
        assertThat(entityService.getEntity(session.iri).relations).hasSize(1);
    }

    @Test
    void anExternalDirectLinkOrAPropertyWithoutRelationIsRefused() {
        EntityDto session = createEntity("Activity", "Session 3");
        EntityDto abigael = createEntity("Person", "Abigael Kelele");
        addLink(session.iri, RICO + "isOrWasPerformedBy", abigael.iri, EXTERNAL_GRAPH);

        assertThatThrownBy(() -> relationEntityService.turnDirectLinkIntoRelation(
                new DirectLinkToRelationRequest(session.iri, RICO + "isOrWasPerformedBy", abigael.iri))).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> relationEntityService.turnDirectLinkIntoRelation(
                new DirectLinkToRelationRequest(session.iri, RICO + "hasOrHadLanguage", abigael.iri))).isInstanceOf(BadRequestException.class);
        assertThat(hasStatement(session.iri, RICO + "isOrWasPerformedBy", abigael.iri)).isTrue();
    }

    // ---------- relation → direct links ----------

    @Test
    void theDryRunListsTheLostValuesAndWritesNothingThenTheConversionDeletesTheRelation() {
        EntityDto session = createEntity("Activity", "Session 3");
        EntityDto abigael = createEntity("Person", "Abigael Kelele");
        EntityDto record = createEntity("Record", "Record 12");
        EntityDto relation = createPerformance(session, abigael);
        add(relation.iri, RICO + "relationCertainty", VALUE_FACTORY.createLiteral("probable"), internalGraph());
        addLink(record.iri, RICO + "evidences", relation.iri, internalGraph());
        addLink(session.iri, RICO + "thingIsSourceOfRelation", relation.iri, internalGraph());

        RelationToDirectLinksResultDto dryRun = relationEntityService.turnRelationIntoDirectLinks(relation.iri, session.iri, true);

        assertThat(dryRun.directLinks()).singleElement().satisfies(directLink -> {
            assertThat(directLink.subjectIri()).isEqualTo(session.iri);
            assertThat(directLink.propertyIri()).isEqualTo(RICO + "isOrWasPerformedBy");
            assertThat(directLink.objectName()).isEqualTo("Abigael Kelele");
            assertThat(directLink.isAlreadyPresent()).isFalse();
        });
        assertThat(dryRun.valuesToLose()).extracting(LostValueDto::propertyIri)
                .containsExactlyInAnyOrder(RICO + "relationCertainty", RICO + "evidences");
        assertThat(dryRun.valuesToLose()).filteredOn(LostValueDto::isRelationTheObject).singleElement()
                .satisfies(lostValue -> assertThat(lostValue.linkedEntityName()).isEqualTo("Record 12"));
        assertThat(isMentioned(relation.iri)).isTrue();
        assertThat(hasStatement(session.iri, RICO + "isOrWasPerformedBy", abigael.iri)).isFalse();

        relationEntityService.turnRelationIntoDirectLinks(relation.iri, session.iri, false);

        assertThat(hasStatement(session.iri, RICO + "isOrWasPerformedBy", abigael.iri)).isTrue();
        assertThat(isMentioned(relation.iri)).isFalse();
        assertThat(entityService.getEntity(session.iri).relations).isEmpty();
    }

    @Test
    void threeSiblingsGiveOneLinkPerPairWithTheActingEntityAsSubject() {
        EntityDto ada = createEntity("Person", "Ada");
        EntityDto bea = createEntity("Person", "Bea");
        EntityDto cleo = createEntity("Person", "Cleo");
        EntityDto siblings = createSiblings(ada, bea, cleo);

        RelationToDirectLinksResultDto result = relationEntityService.turnRelationIntoDirectLinks(siblings.iri, cleo.iri, false);

        assertThat(result.directLinks()).extracting(directLink -> directLink.subjectName() + ">" + directLink.objectName())
                .containsExactly("Cleo>Ada", "Cleo>Bea", "Ada>Bea");
        assertThat(result.valuesToLose()).isEmpty();
        assertThat(result.directLinks()).noneMatch(DirectLinkDto::isAlreadyPresent);
        assertThat(hasStatement(cleo.iri, RICO + "hasSibling", ada.iri)).isTrue();
        assertThat(hasStatement(ada.iri, RICO + "hasSibling", bea.iri)).isTrue();
        assertThat(hasStatement(bea.iri, RICO + "hasSibling", ada.iri)).isFalse();
        assertThat(isMentioned(siblings.iri)).isFalse();
    }

    @Test
    void aDirectLinkAlreadyPresentIsMarkedAndNotWrittenTwice() {
        EntityDto session = createEntity("Activity", "Session 3");
        EntityDto abigael = createEntity("Person", "Abigael Kelele");
        EntityDto relation = createPerformance(session, abigael);
        addLink(session.iri, RICO + "isOrWasPerformedBy", abigael.iri, internalGraph());

        RelationToDirectLinksResultDto result = relationEntityService.turnRelationIntoDirectLinks(relation.iri, session.iri, false);

        assertThat(result.directLinks()).singleElement().satisfies(directLink -> assertThat(directLink.isAlreadyPresent()).isTrue());
        assertThat(hasStatement(session.iri, RICO + "isOrWasPerformedBy", abigael.iri)).isTrue();
        assertThat(isMentioned(relation.iri)).isFalse();
    }

    @Test
    void anExternalRelationCannotBeTurnedIntoDirectLinks() {
        EntityDto session = createEntity("Activity", "Session 3");
        EntityDto abigael = createEntity("Person", "Abigael Kelele");
        String relationIri = "http://ex.org/lameta/relation/2";
        addLink(relationIri, RDF.TYPE.stringValue(), RICO + "PerformanceRelation", EXTERNAL_GRAPH);
        addLink(relationIri, RICO + "relationHasSource", session.iri, EXTERNAL_GRAPH);
        addLink(relationIri, RICO + "relationHasTarget", abigael.iri, EXTERNAL_GRAPH);

        assertThatThrownBy(() -> relationEntityService.turnRelationIntoDirectLinks(relationIri, session.iri, true))
                .isInstanceOf(ConflictException.class);
    }

    // ---------- deleting an entity ----------

    @Test
    void deletingAnEntityDeletesItsInternalRelationsButNotTheExternalOnes() {
        EntityDto session = createEntity("Activity", "Session 3");
        EntityDto abigael = createEntity("Person", "Abigael Kelele");
        EntityDto internalRelation = createPerformance(session, abigael);
        String externalRelationIri = "http://ex.org/lameta/relation/3";
        addLink(externalRelationIri, RDF.TYPE.stringValue(), RICO + "PerformanceRelation", EXTERNAL_GRAPH);
        addLink(externalRelationIri, RICO + "relationHasSource", session.iri, EXTERNAL_GRAPH);
        addLink(externalRelationIri, RICO + "relationHasTarget", abigael.iri, EXTERNAL_GRAPH);

        entityService.deleteEntityFromInternalSource(session.iri);

        assertThat(isMentioned(internalRelation.iri)).isFalse();
        assertThat(hasStatement(externalRelationIri, RICO + "relationHasSource", session.iri)).isTrue();
    }

    @Test
    void deletingAConnectedEntityKeepsARelationThatStillConnectsTwoEntities() {
        EntityDto ada = createEntity("Person", "Ada");
        EntityDto bea = createEntity("Person", "Bea");
        EntityDto cleo = createEntity("Person", "Cleo");
        EntityDto threeSiblings = createSiblings(ada, bea, cleo);
        EntityDto twoSiblings = createSiblings(ada, bea);

        entityService.deleteEntityFromInternalSource(ada.iri);

        assertThat(hasStatement(threeSiblings.iri, RICO + "relationConnects", bea.iri)).isTrue();
        assertThat(hasStatement(threeSiblings.iri, RICO + "relationConnects", ada.iri)).isFalse();
        assertThat(isMentioned(twoSiblings.iri)).isFalse();
    }
}
