package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.OntologyPropertyDto;
import org.junit.jupiter.api.Test;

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
    void anUnknownPropertyHasNoDefinitionAndCachesNoSchema() {
        assertThat(ONTOLOGY_SERVICE.getPropertyDefinition("http://example.org/unknown#property")).isNull();
        assertThat(ONTOLOGY_SERVICE.getOntologySchema("http://xmlns.com/foaf/0.1").getPropertyDefinitions()).isEmpty();
        assertThat(ONTOLOGY_SERVICE.getOntologySchema("http://xmlns.com/foaf/0.1/").getPropertyDefinitions()).isNotEmpty();
    }
}
