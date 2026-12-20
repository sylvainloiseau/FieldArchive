package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.dtos.SparqlResultCellDto;
import fr.cnrs.lacito.fieldarchive.dtos.SparqlSelectResultDto;
import fr.cnrs.lacito.fieldarchive.dtos.ValueKind;
import fr.cnrs.lacito.fieldarchive.exception.SparqlSyntaxException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The SELECT of the SPARQL page: typed cells, entity names, parse errors with their position. */
class SparqlServiceTest extends OpenProjectTestBase {

    SparqlService sparqlService;

    @BeforeEach
    void createSparqlService() {
        sparqlService = new SparqlService(dataSourceService, internalDataBookkeeping, events::add, entityService);
    }

    @Test
    void theCellsTellEntitiesFromOntologyIrisAndLiteralsFromIris() {
        String abigaelIri = createPersonNamed("Abigael").iri;

        SparqlSelectResultDto selectResult = sparqlService.runSparqlSelectForSparqlPage(
                "SELECT ?person ?type ?label (STRLEN(?label) AS ?length) ?missing WHERE { VALUES ?type { <" + RICO_PERSON + "> } ?person a ?type ; <" + RDFS_LABEL + "> ?label }");

        assertThat(selectResult.columnNames()).containsExactly("person", "type", "label", "length", "missing");
        assertThat(selectResult.isTruncated()).isFalse();
        assertThat(selectResult.rows()).singleElement().satisfies(row -> {
            assertThat(row.get("person")).isEqualTo(new SparqlResultCellDto(ValueKind.IRI, abigaelIri, null, null, "Abigael"));
            assertThat(row.get("type")).isEqualTo(new SparqlResultCellDto(ValueKind.IRI, RICO_PERSON, null, null, null));
            assertThat(row.get("label")).isEqualTo(new SparqlResultCellDto(ValueKind.LITERAL, "Abigael", null, null, null));
            assertThat(row.get("length").datatypeIri()).isEqualTo("http://www.w3.org/2001/XMLSchema#integer");
            assertThat(row).doesNotContainKey("missing");
        });
    }

    @Test
    void aParseErrorGivesItsLineAndColumn() {
        assertThatThrownBy(() -> sparqlService.runSparqlSelectForSparqlPage("SELECT ?s\nWHERE { ?s ?p }"))
                .isInstanceOfSatisfying(SparqlSyntaxException.class, syntaxException -> {
                    assertThat(syntaxException.getLineNumber()).isEqualTo(2);
                    assertThat(syntaxException.getColumnNumber()).isPositive();
                });
    }
}
