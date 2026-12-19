package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.*;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Resource;
import org.eclipse.rdf4j.model.Value;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.OWL;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The incoming statements of an entity (incoming-statements-section.md §3, §4). */
class IncomingStatementServiceTest extends OpenProjectTestBase {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();
    private static final String RICO = RdfNamespaces.RICO_NAMESPACE;
    private static final IRI EXTERNAL_GRAPH = VALUE_FACTORY.createIRI("urn:datasource:corpusA");

    private IncomingStatementService incomingStatementService;
    private RelationEntityService relationEntityService;
    private EntityDto agent;

    @BeforeEach
    void createServicesAndAnExternalSource() {
        incomingStatementService = new IncomingStatementService(dataSourceService, ontologyService, entityService);
        relationEntityService = new RelationEntityService(entityService, ontologyService, dataSourceService, internalDataBookkeeping, events::add);
        // the descriptor of an external source "corpusA", as an import writes it
        IRI metadataGraph = VALUE_FACTORY.createIRI(NamedGraphs.METADATA_GRAPH_IRI);
        IRI descriptor = VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE + "/datasource/corpusA");
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            connection.add(descriptor, VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "shortName"), VALUE_FACTORY.createLiteral("corpusA"), metadataGraph);
            connection.add(descriptor, VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "sourceType"), VALUE_FACTORY.createLiteral("external"), metadataGraph);
            connection.add(descriptor, VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "graph"), EXTERNAL_GRAPH, metadataGraph);
        }
        agent = createEntity("Person", "Abigael Kelele");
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

    private void add(Resource subject, String predicateIri, Value object, Resource graph) {
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            connection.add(subject, VALUE_FACTORY.createIRI(predicateIri), object, graph);
        }
    }

    private void addLink(String subjectIri, String predicateIri, String objectIri, Resource graph) {
        add(VALUE_FACTORY.createIRI(subjectIri), predicateIri, VALUE_FACTORY.createIRI(objectIri), graph);
    }

    private IRI internalGraph() {
        return dataSourceService.internalDataSourceGraphIri();
    }

    private List<IncomingPropertyDto> incomingPropertiesOf(String entityIri) {
        return incomingStatementService.getIncomingStatements(entityIri, null, 0, IncomingStatementService.DEFAULT_STATEMENT_LIMIT).incomingProperties();
    }

    private List<String> predicateIrisOf(List<IncomingPropertyDto> incomingProperties) {
        return incomingProperties.stream().map(IncomingPropertyDto::predicateIri).toList();
    }

    // ---------- tests ----------

    @Test
    void anIncomingStatementIsListedWithItsSubjectAndItsDataSource() {
        EntityDto activity = createEntity("Activity", "Recording session 3");
        EntityDto elicitation = createEntity("Activity", "Elicitation");
        addLink(activity.iri, RICO + "isOrWasPerformedBy", agent.iri, internalGraph());
        addLink(elicitation.iri, RICO + "isOrWasPerformedBy", agent.iri, EXTERNAL_GRAPH);

        List<IncomingPropertyDto> incomingProperties = incomingPropertiesOf(agent.iri);

        assertThat(predicateIrisOf(incomingProperties)).containsExactly(RICO + "isOrWasPerformedBy");
        IncomingPropertyDto performedBy = incomingProperties.get(0);
        assertThat(performedBy.inversePropertyIri()).isEqualTo(RICO + "performsOrPerformed");
        assertThat(performedBy.propertyDefinition()).isNotNull();
        assertThat(performedBy.statementCount()).isEqualTo(2);
        assertThat(performedBy.internalStatementCount()).isEqualTo(1);
        assertThat(performedBy.externalDataSourceShortNames()).containsExactly("corpusA");
        // internal first
        assertThat(performedBy.statements()).extracting(IncomingStatementDto::subjectDisplayName, IncomingStatementDto::dataSourceKind,
                        IncomingStatementDto::dataSourceShortName)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("Recording session 3", DataSourceKind.INTERNAL, dataSourceService.internalDataSourceShortName()),
                        org.assertj.core.groups.Tuple.tuple("Elicitation", DataSourceKind.EXTERNAL, "corpusA"));
        assertThat(performedBy.statements().get(0).subjectTypeIris()).containsExactly(RICO + "Activity");
    }

    @Test
    void theStatementsOfGraphsThatAreNotDataSourcesAreLeftOut() {
        EntityDto activity = createEntity("Activity", "Recording session 3");
        addLink(activity.iri, RICO + "isOrWasPerformedBy", agent.iri, VALUE_FACTORY.createIRI(NamedGraphs.SAME_AS_GRAPH_IRI));
        addLink(activity.iri, RICO + "isOrWasPerformedBy", agent.iri, VALUE_FACTORY.createIRI(NamedGraphs.METADATA_GRAPH_IRI));
        addLink(activity.iri, OWL.SAMEAS.stringValue(), agent.iri, VALUE_FACTORY.createIRI(NamedGraphs.SAME_AS_GRAPH_IRI));
        addLink(activity.iri, RICO + "isOrWasPerformedBy", agent.iri, VALUE_FACTORY.createIRI("urn:some:stray:graph"));

        assertThat(incomingPropertiesOf(agent.iri)).isEmpty();
    }

    @Test
    void typesWiringRelationValuedAndSelfStatementsAreLeftOut() {
        EntityDto activity = createEntity("Activity", "Recording session 3");
        // the agent used as a class, the agent pointing to itself
        addLink(activity.iri, RDF.TYPE.stringValue(), agent.iri, internalGraph());
        addLink(agent.iri, RICO + "isAssociatedWith", agent.iri, internalGraph());
        // a relation of which the agent is the target: shown as a relation row
        relationEntityService.createRelation(new CreateRelationRequest(RICO + "PerformanceRelation", activity.iri, agent.iri, null));

        assertThat(incomingPropertiesOf(agent.iri)).isEmpty();
    }

    @Test
    void theInverseWiringOfARelationIsLeftOutOnTheRelation() {
        EntityDto activity = createEntity("Activity", "Recording session 3");
        EntityDto relation = relationEntityService.createRelation(new CreateRelationRequest(RICO + "PerformanceRelation", activity.iri, agent.iri, null));
        addLink(agent.iri, RICO + "thingIsTargetOfRelation", relation.iri, EXTERNAL_GRAPH);

        assertThat(incomingPropertiesOf(relation.iri)).isEmpty();
    }

    @Test
    void aStatementAlsoStatedFromTheEntityIsMarked() {
        EntityDto activity = createEntity("Activity", "Recording session 3");
        EntityDto otherActivity = createEntity("Activity", "Elicitation");
        addLink(activity.iri, RICO + "isOrWasPerformedBy", agent.iri, internalGraph());
        addLink(agent.iri, RICO + "performsOrPerformed", activity.iri, EXTERNAL_GRAPH);
        addLink(otherActivity.iri, RICO + "isOrWasPerformedBy", agent.iri, internalGraph());
        // a symmetric property, stated both ways
        EntityDto sibling = createEntity("Person", "Cleo");
        addLink(sibling.iri, RICO + "hasSibling", agent.iri, internalGraph());
        addLink(agent.iri, RICO + "hasSibling", sibling.iri, internalGraph());

        List<IncomingPropertyDto> incomingProperties = incomingPropertiesOf(agent.iri);

        IncomingPropertyDto performedBy = incomingProperties.stream().filter(property -> property.predicateIri().equals(RICO + "isOrWasPerformedBy")).findFirst().orElseThrow();
        assertThat(performedBy.statements()).extracting(IncomingStatementDto::subjectDisplayName, IncomingStatementDto::isAlsoStatedFromEntity)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("Elicitation", false), org.assertj.core.groups.Tuple.tuple("Recording session 3", true));
        IncomingPropertyDto hasSibling = incomingProperties.stream().filter(property -> property.predicateIri().equals(RICO + "hasSibling")).findFirst().orElseThrow();
        assertThat(hasSibling.statements()).singleElement().extracting(IncomingStatementDto::isAlsoStatedFromEntity).isEqualTo(true);
    }

    @Test
    void aBlankNodeSubjectAndAPredicateOfAnUnknownOntologyAreListed() {
        add(VALUE_FACTORY.createBNode(), "http://example.org/vocabulary#mentions", VALUE_FACTORY.createIRI(agent.iri), EXTERNAL_GRAPH);

        List<IncomingPropertyDto> incomingProperties = incomingPropertiesOf(agent.iri);

        assertThat(incomingProperties).singleElement().satisfies(incomingProperty -> {
            assertThat(incomingProperty.propertyDefinition()).isNull();
            assertThat(incomingProperty.inversePropertyIri()).isNull();
            assertThat(incomingProperty.statements()).singleElement().satisfies(incomingStatement -> {
                assertThat(incomingStatement.subjectIri()).isNull();
                assertThat(incomingStatement.subjectDisplayName()).isNull();
            });
        });
    }

    @Test
    void theStatementsArePagedAndOnePredicateCanBeAsked() {
        for (int activityNumber = 1; activityNumber <= 5; activityNumber++) {
            EntityDto activity = createEntity("Activity", "Session " + activityNumber);
            addLink(activity.iri, RICO + "isOrWasPerformedBy", agent.iri, internalGraph());
        }
        EntityDto record = createEntity("Record", "Photo 001");
        addLink(record.iri, RICO + "hasCreator", agent.iri, internalGraph());

        IncomingStatementsDto secondPage = incomingStatementService.getIncomingStatements(agent.iri, RICO + "isOrWasPerformedBy", 2, 2);

        assertThat(secondPage.incomingProperties()).singleElement().satisfies(incomingProperty -> {
            assertThat(incomingProperty.statementCount()).isEqualTo(5);
            assertThat(incomingProperty.statements()).extracting(IncomingStatementDto::subjectDisplayName).containsExactly("Session 3", "Session 4");
        });
    }

    @Test
    void anEntityKnownOnlyAsAnObjectIsFoundAndAnUnknownOneIsNot() {
        EntityDto activity = createEntity("Activity", "Recording session 3");
        addLink(activity.iri, RICO + "hasOrHadLocation", "http://ex.org/places/paris", EXTERNAL_GRAPH);

        assertThat(predicateIrisOf(incomingPropertiesOf("http://ex.org/places/paris"))).containsExactly(RICO + "hasOrHadLocation");
        assertThatThrownBy(() -> incomingPropertiesOf("http://ex.org/nowhere")).isInstanceOf(NotFoundException.class);
    }
}
