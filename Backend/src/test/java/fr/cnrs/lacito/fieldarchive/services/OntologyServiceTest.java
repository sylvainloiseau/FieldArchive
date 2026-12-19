package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.OntologyPropertyDto;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The property definitions of the defined ontologies (bug 1 of backend-naming.md §10). */
class OntologyServiceTest {

    static final OntologyService ONTOLOGY_SERVICE = new OntologyService(new RicoOntologyModel());

    @Test
    void aFoafPropertyHasItsDefinition() {
        OntologyPropertyDto foafName = ONTOLOGY_SERVICE.getPropertyDefinition("http://xmlns.com/foaf/0.1/name");
        assertThat(foafName).isNotNull();
        assertThat(foafName.getDomainIri()).isNotBlank();
    }

    @Test
    void aSkosPropertyHasItsDefinition() {
        assertThat(ONTOLOGY_SERVICE.getPropertyDefinition("http://www.w3.org/2004/02/skos/core#prefLabel")).isNotNull();
    }

    @Test
    void aRicoPropertyStillHasItsDefinition() {
        OntologyPropertyDto ricoName = ONTOLOGY_SERVICE.getPropertyDefinition(RdfNamespaces.RICO_NAMESPACE + "hasOrHadName");
        assertThat(ricoName).isNotNull();
        assertThat(ricoName.getIri()).isEqualTo(RdfNamespaces.RICO_NAMESPACE + "hasOrHadName");
    }

    @Test
    void theCatalogIsGivenWithNoOpenProject() {
        assertThat(ProjectContext.isProjectOpen()).isFalse();
        var ontologyCatalog = ONTOLOGY_SERVICE.getOntologyCatalog();
        assertThat(ontologyCatalog).containsKey("http://xmlns.com/foaf/0.1/");
        assertThat(ontologyCatalog.values()).allSatisfy(entry -> assertThat(entry.usedTypeIris()).isEmpty());
    }

    @Test
    void theRicoEntryCarriesItsDatatypeHintsAndFoafHasNone() {
        var ontologyCatalog = ONTOLOGY_SERVICE.getOntologyCatalog();
        var ricoHints = ontologyCatalog.get("https://www.ica.org/standards/RiC/ontology").datatypeChoiceByPropertyLocalName();
        assertThat(ricoHints).containsEntry("birthDate", "date").containsEntry("normalizedDateValue", "edtfDate");
        assertThat(ontologyCatalog.get("http://xmlns.com/foaf/0.1/").datatypeChoiceByPropertyLocalName()).isNull();
    }

    @Test
    void anInversePropertyIsReadEitherWay() {
        String ricoNamespace = RdfNamespaces.RICO_NAMESPACE;
        assertThat(ONTOLOGY_SERVICE.inversePropertyIriOf(ricoNamespace + "isOrWasPerformedBy")).isEqualTo(ricoNamespace + "performsOrPerformed");
        assertThat(ONTOLOGY_SERVICE.inversePropertyIriOf(ricoNamespace + "performsOrPerformed")).isEqualTo(ricoNamespace + "isOrWasPerformedBy");
        assertThat(ONTOLOGY_SERVICE.getPropertyDefinition(ricoNamespace + "isOrWasPerformedBy").getInversePropertyIri())
                .isEqualTo(ricoNamespace + "performsOrPerformed");
        assertThat(ONTOLOGY_SERVICE.inversePropertyIriOf("http://example.org/unknown#property")).isNull();
    }

    @Test
    void anUnknownPropertyHasNoDefinitionAndCachesNoSchema() {
        assertThat(ONTOLOGY_SERVICE.getPropertyDefinition("http://example.org/unknown#property")).isNull();
        assertThat(ONTOLOGY_SERVICE.getOntologySchema("http://xmlns.com/foaf/0.1").getPropertyDefinitions()).isEmpty();
        assertThat(ONTOLOGY_SERVICE.getOntologySchema("http://xmlns.com/foaf/0.1/").getPropertyDefinitions()).isNotEmpty();
    }

    private static final String RICO = RdfNamespaces.RICO_NAMESPACE;
    private static final String RICO_NAMESPACE_KEY = "https://www.ica.org/standards/RiC/ontology";

    @Test
    void symmetryIsReadForEveryProperty() {
        assertThat(ONTOLOGY_SERVICE.isSymmetricProperty(RICO + "hasSibling")).isTrue();
        assertThat(ONTOLOGY_SERVICE.isSymmetricProperty(RICO + "knows")).isTrue();
        assertThat(ONTOLOGY_SERVICE.isSymmetricProperty(RICO + "isOrWasPerformedBy")).isFalse();
        assertThat(ONTOLOGY_SERVICE.getPropertyDefinition(RICO + "hasSibling").isSymmetric()).isTrue();
        assertThat(ONTOLOGY_SERVICE.isSymmetricProperty("http://xmlns.com/foaf/0.1/knows")).isFalse();
    }

    @Test
    void directPropertiesKnowTheirRelationClassAndDirection() {
        assertThat(ONTOLOGY_SERVICE.directLinkKindOf(RICO + "isOrWasPerformedBy"))
                .contains(new DirectLinkKind(RICO + "PerformanceRelation", DirectLinkKind.Direction.FORWARD));
        assertThat(ONTOLOGY_SERVICE.directLinkKindOf(RICO + "performsOrPerformed"))
                .contains(new DirectLinkKind(RICO + "PerformanceRelation", DirectLinkKind.Direction.INVERSE));
        assertThat(ONTOLOGY_SERVICE.directLinkKindOf(RICO + "hasSibling"))
                .contains(new DirectLinkKind(RICO + "SiblingRelation", DirectLinkKind.Direction.CONNECTING));
        assertThat(ONTOLOGY_SERVICE.directLinkKindOf(RICO + "name")).isEmpty();
    }

    @Test
    void relationValuedPropertiesAreKnown() {
        assertThat(ONTOLOGY_SERVICE.isRelationValuedProperty(RICO + "thingIsSourceOfRelation")).isTrue();
        assertThat(ONTOLOGY_SERVICE.isRelationValuedProperty(RICO + "performanceRelation_role")).isTrue();
        assertThat(ONTOLOGY_SERVICE.isRelationValuedProperty(RICO + "evidences")).isTrue();
        assertThat(ONTOLOGY_SERVICE.isRelationValuedProperty(RICO + "isOrWasPerformedBy")).isFalse();
    }

    @Test
    void theMostSpecificRelationClassOfAnEntityIsFound() {
        assertThat(ONTOLOGY_SERVICE.relationClassOfTypes(List.of(RICO + "CreationRelation", RICO + "AuthorshipRelation")))
                .map(relationClass -> relationClass.localName()).contains("AuthorshipRelation");
        assertThat(ONTOLOGY_SERVICE.relationClassOfTypes(List.of(RICO + "Person"))).isEmpty();
    }

    @Test
    void theRicoEntryCarriesItsMainRelationsWithCheckedProperties() {
        var ricoEntry = ONTOLOGY_SERVICE.getOntologyCatalog().get(RICO_NAMESPACE_KEY);
        assertThat(ricoEntry.mainRelationClassIris()).startsWith(RICO + "PerformanceRelation", RICO + "CreationRelation");
        assertThat(ricoEntry.mainPropertiesByRelationClassLocalName().get("CreationRelation")).containsExactly(RICO + "creationWithRole");
        assertThat(ricoEntry.mainPropertiesByRelationClassLocalName().get("PerformanceRelation")).contains(RICO + "relationCertainty");
        assertThat(ricoEntry.relationClasses()).hasSize(47);
        assertThat(ricoEntry.relationTypeIris()).containsAll(ricoEntry.mainRelationClassIris());
        assertThat(ricoEntry.relationValuedPropertyIris()).contains(RICO + "thingIsSourceOfRelation");
        assertThat(ricoEntry.otherDefinedTypes()).noneMatch(type -> type.getLocalName().equals("PerformanceRelation"));

        var foafEntry = ONTOLOGY_SERVICE.getOntologyCatalog().get("http://xmlns.com/foaf/0.1/");
        assertThat(foafEntry.mainRelationClassIris()).isNull();
        assertThat(foafEntry.relationClasses()).isEmpty();
    }

    @Test
    void theSymmetryFlagKeepsItsNameInJson() {
        String definitionJson = tools.jackson.databind.json.JsonMapper.builder().build()
                .writeValueAsString(ONTOLOGY_SERVICE.getPropertyDefinition(RICO + "hasSibling"));
        assertThat(definitionJson).contains("\"isSymmetric\":true").doesNotContain("\"symmetric\"");
    }
}
