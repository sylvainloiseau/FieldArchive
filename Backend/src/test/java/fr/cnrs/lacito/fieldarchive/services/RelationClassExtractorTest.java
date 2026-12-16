package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.dtos.RelationClassDto;
import fr.cnrs.lacito.fieldarchive.dtos.RelationShape;
import org.eclipse.rdf4j.model.Model;
import org.eclipse.rdf4j.rio.RDFFormat;
import org.eclipse.rdf4j.rio.Rio;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** The relation classes read from RiC-O (relation-entities.md §1, §4.1). */
class RelationClassExtractorTest {

    private static final String RICO = "https://www.ica.org/standards/RiC/ontology#";

    private static final List<RelationClassDto> RICO_RELATION_CLASSES =
            RelationClassExtractor.extractRelationClasses(new RicoOntologyModel().model());
    private static final Map<String, RelationClassDto> RELATION_CLASS_BY_LOCAL_NAME = RICO_RELATION_CLASSES.stream()
            .collect(Collectors.toMap(RelationClassDto::localName, Function.identity()));

    @Test
    void ricoHas36DirectedAnd11ConnectingRelationClassesAndRelationItselfIsLeftOut() {
        assertThat(RICO_RELATION_CLASSES.stream().filter(relationClass -> relationClass.shape() == RelationShape.DIRECTED)).hasSize(36);
        assertThat(RICO_RELATION_CLASSES.stream().filter(relationClass -> relationClass.shape() == RelationShape.CONNECTING)).hasSize(11);
        assertThat(RELATION_CLASS_BY_LOCAL_NAME).doesNotContainKey("Relation");
    }

    @Test
    void performanceRelationGoesFromAnActivityToAnAgentWithItsTwoDirectProperties() {
        RelationClassDto performanceRelation = RELATION_CLASS_BY_LOCAL_NAME.get("PerformanceRelation");
        assertThat(performanceRelation.shape()).isEqualTo(RelationShape.DIRECTED);
        assertThat(performanceRelation.label()).isEqualTo("Performance Relation");
        assertThat(performanceRelation.sourceTypeIris()).containsExactly(RICO + "Activity");
        assertThat(performanceRelation.targetTypeIris()).containsExactly(RICO + "Agent");
        assertThat(performanceRelation.connectedTypeIris()).isEmpty();
        assertThat(performanceRelation.equivalentPropertyIri()).isEqualTo(RICO + "isOrWasPerformedBy");
        assertThat(performanceRelation.inverseEquivalentPropertyIri()).isEqualTo(RICO + "performsOrPerformed");
        assertThat(performanceRelation.rolePropertyIri()).isEqualTo(RICO + "performanceRelation_role");
    }

    @Test
    void aUnionOfSourceTypesIsFlattened() {
        assertThat(RELATION_CLASS_BY_LOCAL_NAME.get("CreationRelation").sourceTypeIris())
                .containsExactlyInAnyOrder(RICO + "RecordResource", RICO + "Instantiation");
    }

    @Test
    void siblingRelationConnectsPersonsAndHasOneDirectProperty() {
        RelationClassDto siblingRelation = RELATION_CLASS_BY_LOCAL_NAME.get("SiblingRelation");
        assertThat(siblingRelation.shape()).isEqualTo(RelationShape.CONNECTING);
        assertThat(siblingRelation.connectedTypeIris()).containsExactly(RICO + "Person");
        assertThat(siblingRelation.sourceTypeIris()).isEmpty();
        assertThat(siblingRelation.equivalentPropertyIri()).isEqualTo(RICO + "hasSibling");
        assertThat(siblingRelation.inverseEquivalentPropertyIri()).isNull();
    }

    @Test
    void everyRelationClassHasARolePropertyAndAnEquivalentProperty() {
        assertThat(RICO_RELATION_CLASSES).allSatisfy(relationClass -> {
            assertThat(relationClass.rolePropertyIri()).isNotNull();
            assertThat(relationClass.equivalentPropertyIri()).isNotNull();
        });
        assertThat(RICO_RELATION_CLASSES.stream().filter(relationClass -> relationClass.shape() == RelationShape.DIRECTED))
                .allSatisfy(relationClass -> assertThat(relationClass.inverseEquivalentPropertyIri()).isNotNull());
    }

    @Test
    void aClassWithoutItsOwnRestrictionTakesThoseOfItsSuperclass() throws Exception {
        String turtle = """
                @prefix rico: <https://www.ica.org/standards/RiC/ontology#> .
                @prefix owl: <http://www.w3.org/2002/07/owl#> .
                @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
                rico:ParentRelation a owl:Class ; rdfs:subClassOf rico:Relation ;
                    rdfs:subClassOf [ a owl:Restriction ; owl:onProperty rico:relationHasSource ; owl:onClass rico:Person ] ;
                    rdfs:subClassOf [ a owl:Restriction ; owl:onProperty rico:relationHasTarget ; owl:onClass rico:Place ] .
                rico:ChildOfParentRelation a owl:Class ; rdfs:subClassOf rico:ParentRelation ;
                    rdfs:label "Child relation"@en .
                """;
        Model model = Rio.parse(new StringReader(turtle), "", RDFFormat.TURTLE);
        RelationClassDto childRelation = RelationClassExtractor.extractRelationClasses(model).stream()
                .filter(relationClass -> relationClass.localName().equals("ChildOfParentRelation")).findFirst().orElseThrow();
        assertThat(childRelation.shape()).isEqualTo(RelationShape.DIRECTED);
        assertThat(childRelation.sourceTypeIris()).containsExactly(RICO + "Person");
        assertThat(childRelation.targetTypeIris()).containsExactly(RICO + "Place");
        assertThat(childRelation.label()).isEqualTo("Child relation");
        assertThat(childRelation.equivalentPropertyIri()).isNull();
    }
}
