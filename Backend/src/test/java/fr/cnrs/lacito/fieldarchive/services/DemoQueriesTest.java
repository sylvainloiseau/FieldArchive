package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.DemoQueryDto;
import fr.cnrs.lacito.fieldarchive.dtos.QueryPlaceholderDto;
import fr.cnrs.lacito.fieldarchive.dtos.SparqlResultCellDto;
import fr.cnrs.lacito.fieldarchive.dtos.SparqlSelectResultDto;
import fr.cnrs.lacito.fieldarchive.services.sparql.DemoQueryService;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.OWL;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** Every demo query parses and runs once its placeholders are filled; the same-as ones find a whole cluster. */
class DemoQueriesTest extends OpenProjectTestBase {

    static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();
    static final String RICO_NAME = RdfNamespaces.RICO_NAMESPACE + "name";

    SparqlService sparqlService;
    DemoQueryService demoQueryService;
    IRI abigael;
    IRI abigaelElsewhere;
    IRI abigaelInAThirdSource;
    IRI hugo;
    IRI recordingSession;

    @BeforeEach
    void createPersonsAnActivityAndASameAsCluster() {
        sparqlService = new SparqlService(dataSourceService, internalDataBookkeeping, events::add, entityService);
        demoQueryService = new DemoQueryService();
        abigael = VALUE_FACTORY.createIRI(createPersonNamed("Abigael Kelele").iri);
        hugo = VALUE_FACTORY.createIRI(createPersonNamed("Hugo").iri);
        abigaelElsewhere = VALUE_FACTORY.createIRI("http://other.example/person/abigael");
        abigaelInAThirdSource = VALUE_FACTORY.createIRI("http://third.example/p/7");
        recordingSession = VALUE_FACTORY.createIRI("http://ex.org/alpha/Activity/session-3");
        IRI internalGraph = dataSourceService.internalDataSourceGraphIri();
        IRI sameAsGraph = VALUE_FACTORY.createIRI(NamedGraphs.SAME_AS_GRAPH_IRI);
        IRI rico = VALUE_FACTORY.createIRI(RdfNamespaces.RICO_NAMESPACE);
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            connection.add(abigaelElsewhere, VALUE_FACTORY.createIRI(RDFS_LABEL), VALUE_FACTORY.createLiteral("Abigaël"), internalGraph);
            connection.add(abigaelInAThirdSource, VALUE_FACTORY.createIRI(RDFS_LABEL), VALUE_FACTORY.createLiteral("A. Kelele"), internalGraph);
            connection.add(recordingSession, RDF.TYPE, VALUE_FACTORY.createIRI(rico + "Activity"), internalGraph);
            connection.add(recordingSession, VALUE_FACTORY.createIRI(RICO_NAME), VALUE_FACTORY.createLiteral("Session 3"), internalGraph);
            // Abigael by a direct property, Hugo by a relation, to a same-as entity of Abigael's
            connection.add(recordingSession, VALUE_FACTORY.createIRI(rico + "isOrWasPerformedBy"), abigaelElsewhere, internalGraph);
            IRI performanceRelation = VALUE_FACTORY.createIRI("http://ex.org/alpha/PerformanceRelation/1");
            connection.add(performanceRelation, RDF.TYPE, VALUE_FACTORY.createIRI(rico + "PerformanceRelation"), internalGraph);
            connection.add(performanceRelation, VALUE_FACTORY.createIRI(rico + "relationHasSource"), recordingSession, internalGraph);
            connection.add(performanceRelation, VALUE_FACTORY.createIRI(rico + "relationHasTarget"), hugo, internalGraph);
            List<IRI> cluster = List.of(abigael, abigaelElsewhere, abigaelInAThirdSource);
            for (IRI member : cluster) for (IRI otherMember : cluster) if (!member.equals(otherMember)) connection.add(member, OWL.SAMEAS, otherMember, sameAsGraph);
        }
    }

    /** The text with every placeholder filled: entities are Abigael, properties rdfs:label, types rico:Person. */
    String filledSparqlOf(DemoQueryDto demoQuery) {
        String sparql = demoQuery.sparql();
        for (QueryPlaceholderDto placeholder : demoQuery.placeholders()) {
            String value = switch (placeholder.kind()) {
                case ENTITY -> "<" + abigael + ">";
                case PROPERTY -> "<" + RDFS_LABEL + ">";
                case TYPE -> "<" + RICO_PERSON + ">";
                case DATA_SOURCE -> "<" + dataSourceService.internalDataSourceGraphIri() + ">";
                case TEXT -> "\"Abigael\"";
            };
            sparql = sparql.replace("{{" + placeholder.name() + "}}", value);
        }
        return sparql;
    }

    DemoQueryDto demoQuery(String demoQueryId) {
        return demoQueryService.listDemoQueries().stream().filter(demoQuery -> demoQuery.id().equals(demoQueryId)).findFirst().orElseThrow();
    }

    @Test
    void everyDemoQueryDeclaresItsPlaceholdersAndRuns() {
        assertThat(demoQueryService.listDemoQueries()).hasSizeGreaterThanOrEqualTo(12);
        for (DemoQueryDto demoQuery : demoQueryService.listDemoQueries()) {
            Set<String> declaredPlaceholderNames = new HashSet<>();
            demoQuery.placeholders().forEach(placeholder -> declaredPlaceholderNames.add(placeholder.name()));
            assertThat(declaredPlaceholderNames).as(demoQuery.id()).containsExactlyInAnyOrderElementsOf(DemoQueryService.placeholderNamesIn(demoQuery.sparql()));

            SparqlSelectResultDto selectResult = sparqlService.runSparqlSelectForSparqlPage(filledSparqlOf(demoQuery));

            assertThat(selectResult.columnNames()).as(demoQuery.id()).isNotEmpty();
        }
    }

    @Test
    void theOutgoingStatementsOfAnEntityAndItsSameAsEntitiesCoverTheWholeCluster() {
        SparqlSelectResultDto selectResult = sparqlService.runSparqlSelectForSparqlPage(filledSparqlOf(demoQuery("outgoing-statements-of-property-with-same-as")));

        assertThat(selectResult.rows()).extracting(row -> row.get("member").value())
                .containsExactlyInAnyOrder(abigael.stringValue(), abigaelElsewhere.stringValue(), abigaelInAThirdSource.stringValue());
    }

    @Test
    void thePersonsSharingAnActivityAreFoundThroughADirectPropertyAndARelation() {
        SparqlSelectResultDto selectResult = sparqlService.runSparqlSelectForSparqlPage(filledSparqlOf(demoQuery("persons-sharing-an-activity")));

        assertThat(selectResult.rows()).singleElement().satisfies(row -> {
            SparqlResultCellDto otherPerson = row.get("otherPerson");
            assertThat(otherPerson.value()).isEqualTo(hugo.stringValue());
            assertThat(otherPerson.displayName()).isEqualTo("Hugo");
            assertThat(row.get("commonActivities").value()).isEqualTo("Session 3");
        });
    }

    @Test
    void theEntitiesOfATypeComeWithTheirCounts() {
        SparqlSelectResultDto selectResult = sparqlService.runSparqlSelectForSparqlPage(filledSparqlOf(demoQuery("entities-of-type")));

        Map<String, String> relationCountByEntityIri = new HashMap<>();
        selectResult.rows().forEach(row -> relationCountByEntityIri.put(row.get("entity").value(), row.get("relationCount").value()));
        assertThat(relationCountByEntityIri).containsEntry(hugo.stringValue(), "1").containsEntry(abigael.stringValue(), "0");
    }

}
