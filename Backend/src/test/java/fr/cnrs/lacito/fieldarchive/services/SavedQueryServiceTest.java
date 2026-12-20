package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.dtos.QueryPlaceholderDto;
import fr.cnrs.lacito.fieldarchive.dtos.QueryPlaceholderKind;
import fr.cnrs.lacito.fieldarchive.dtos.SaveQueryRequest;
import fr.cnrs.lacito.fieldarchive.dtos.SavedQueryDto;
import fr.cnrs.lacito.fieldarchive.dtos.SparqlOperation;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import fr.cnrs.lacito.fieldarchive.services.sparql.SavedQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The rules of the manual, *Saved queries*: unique names, what a replacement keeps, which run counts. */
class SavedQueryServiceTest extends OpenProjectTestBase {

    SavedQueryService savedQueryService;

    @BeforeEach
    void createSavedQueryService() {
        savedQueryService = new SavedQueryService(applicationConfigurationDirectory);
    }

    static SaveQueryRequest saveQueryRequest(String name, String sparql) {
        return new SaveQueryRequest(name, "a description", sparql, SparqlOperation.SELECT,
                List.of(new QueryPlaceholderDto("entity", QueryPlaceholderKind.ENTITY, "Entity", null, null)), null);
    }

    @Test
    void aSavedQueryIsListedWithItsPlaceholdersAndNoRunYet() {
        SavedQueryDto savedQuery = savedQueryService.createSavedQuery(saveQueryRequest("  Named graphs ", "SELECT * WHERE { {{entity}} ?p ?o }"), false);

        assertThat(savedQuery.name()).isEqualTo("Named graphs");
        assertThat(savedQuery.runCount()).isZero();
        assertThat(savedQuery.firstRunAt()).isNull();
        assertThat(savedQueryService.listSavedQueries()).singleElement().satisfies(listed -> {
            assertThat(listed.id()).isEqualTo(savedQuery.id());
            assertThat(listed.placeholders()).extracting(QueryPlaceholderDto::name).containsExactly("entity");
        });
    }

    @Test
    void aNameDifferingOnlyByCaseOrSpacesIsTakenUnlessReplaced() {
        SavedQueryDto savedQuery = savedQueryService.createSavedQuery(saveQueryRequest("Named graphs", "SELECT ?g WHERE { GRAPH ?g {} }"), false);

        assertThatThrownBy(() -> savedQueryService.createSavedQuery(saveQueryRequest(" named GRAPHS", "SELECT 1"), false))
                .isInstanceOf(ConflictException.class)
                .satisfies(conflict -> assertThat(((ConflictException) conflict).getProblemExtensions()).containsEntry("existingSavedQueryId", savedQuery.id()));
    }

    @Test
    void replacingFromANewQueryKeepsTheIdAndTheRunStatisticsOfTheReplacedOne() {
        SavedQueryDto savedQuery = savedQueryService.createSavedQuery(saveQueryRequest("Persons", "SELECT ?p WHERE { ?p a ?t }"), false);
        savedQueryService.recordRunOfSavedQueryNamed("persons");
        savedQueryService.recordRunOfSavedQueryNamed("Persons ");

        SavedQueryDto replacingQuery = savedQueryService.createSavedQuery(saveQueryRequest("PERSONS", "SELECT ?person WHERE { ?person a ?type }"), true);

        assertThat(replacingQuery.id()).isEqualTo(savedQuery.id());
        assertThat(replacingQuery.name()).isEqualTo("PERSONS");
        assertThat(replacingQuery.sparql()).isEqualTo("SELECT ?person WHERE { ?person a ?type }");
        assertThat(replacingQuery.runCount()).isEqualTo(2);
        assertThat(replacingQuery.firstRunAt()).isNotNull();
        assertThat(replacingQuery.createdAt()).isEqualTo(savedQuery.createdAt());
        assertThat(savedQueryService.listSavedQueries()).hasSize(1);
    }

    @Test
    void renamingOntoAnotherNameDeletesTheOtherOneAndKeepsTheRenamedStatistics() {
        SavedQueryDto renamedQuery = savedQueryService.createSavedQuery(saveQueryRequest("First", "SELECT 1"), false);
        SavedQueryDto otherQuery = savedQueryService.createSavedQuery(saveQueryRequest("Second", "SELECT 2"), false);
        savedQueryService.recordRunOfSavedQueryNamed("First");
        savedQueryService.recordRunOfSavedQueryNamed("Second");
        savedQueryService.recordRunOfSavedQueryNamed("Second");

        assertThatThrownBy(() -> savedQueryService.updateSavedQuery(renamedQuery.id(), saveQueryRequest("second", "SELECT 1"), false))
                .isInstanceOf(ConflictException.class);
        SavedQueryDto updatedQuery = savedQueryService.updateSavedQuery(renamedQuery.id(), saveQueryRequest("second", "SELECT 1"), true);

        assertThat(updatedQuery.id()).isEqualTo(renamedQuery.id());
        assertThat(updatedQuery.runCount()).isEqualTo(1);
        assertThat(savedQueryService.listSavedQueries()).extracting(SavedQueryDto::id).containsExactly(renamedQuery.id()).doesNotContain(otherQuery.id());
    }

    @Test
    void editingASavedQueryKeepsItsRunStatistics() {
        SavedQueryDto savedQuery = savedQueryService.createSavedQuery(saveQueryRequest("Graphs", "SELECT 1"), false);
        savedQueryService.recordRunOfSavedQueryNamed("Graphs");

        SavedQueryDto editedQuery = savedQueryService.updateSavedQuery(savedQuery.id(), saveQueryRequest("Graphs, edited", "SELECT 2"), false);

        assertThat(editedQuery.runCount()).isEqualTo(1);
        assertThat(editedQuery.name()).isEqualTo("Graphs, edited");
        assertThat(editedQuery.sparql()).isEqualTo("SELECT 2");
    }

    @Test
    void aRunCountsOnlyForTheSavedQueryOfTheGivenName() {
        savedQueryService.createSavedQuery(saveQueryRequest("Graphs", "SELECT 1"), false);

        savedQueryService.recordRunOfSavedQueryNamed("Unsaved name");
        savedQueryService.recordRunOfSavedQueryNamed(null);
        savedQueryService.recordRunOfSavedQueryNamed("graphs");

        SavedQueryDto savedQuery = savedQueryService.listSavedQueries().get(0);
        assertThat(savedQuery.runCount()).isEqualTo(1);
        assertThat(savedQuery.lastRunAt()).isEqualTo(savedQuery.firstRunAt());
    }

    @Test
    void deletingASavedQueryRemovesIt() {
        SavedQueryDto savedQuery = savedQueryService.createSavedQuery(saveQueryRequest("Graphs", "SELECT 1"), false);

        savedQueryService.deleteSavedQuery(savedQuery.id());

        assertThat(savedQueryService.listSavedQueries()).isEmpty();
    }
}
