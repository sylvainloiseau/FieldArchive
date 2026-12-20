package fr.cnrs.lacito.fieldarchive.dtos;

import fr.cnrs.lacito.fieldarchive.dtos.SparqlOperation;
import com.fasterxml.jackson.databind.ObjectMapper;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchLink;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingRunSummaryDto;
import fr.cnrs.lacito.fieldarchive.services.matching.MatchingFile;
import fr.cnrs.lacito.fieldarchive.services.question.QuestionHistoryService.QuestionHistoryFile;
import fr.cnrs.lacito.fieldarchive.services.sparql.SavedQueryService.SavedQueriesFile;
import fr.cnrs.lacito.fieldarchive.utils.ProjectJsonFile;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The shapes written to disk keep loading after the renaming of their fields: each test reads a
 * file written with the names of the earlier version.
 */
class StoredShapesCompatibilityTest {

    @Test
    void aQuestionHistoryFileOfTheEarlierVersionLoads() throws Exception {
        String earlierHistoryFile = """
                { "version": 1, "entries": [ {
                    "id": "e1", "timestamp": "2026-11-02T10:00:00Z", "question": "Who created the record?",
                    "clarifications": [ { "kind": "ENCODING", "optionId": "rico:hasCreator", "statement": "use hasCreator" } ],
                    "queryType": "UPDATE", "sparql": "INSERT DATA {}", "generatedSparql": "INSERT {}", "edited": true,
                    "entities": [ { "iri": "http://ex.org/p1", "label": "Ana" } ],
                    "targetEntityIri": "http://ex.org/r1", "createdEntityIris": [], "resultCount": null, "useCount": 3,
                    "provider": "builtin", "model": "patterns" } ] }""";

        QuestionHistoryFile historyFile = ProjectJsonFile.JSON_MAPPER.readValue(earlierHistoryFile, QuestionHistoryFile.class);

        assertThat(historyFile.formatVersion).isEqualTo(1);
        QuestionHistoryEntryDto entry = historyFile.entries.get(0);
        assertThat(entry.lastUsedAt).isEqualTo("2026-11-02T10:00:00Z");
        assertThat(entry.sparqlOperation).isEqualTo(SparqlOperation.UPDATE);
        assertThat(entry.executedSparql).isEqualTo("INSERT DATA {}");
        assertThat(entry.generatedSparql).isEqualTo("INSERT {}");
        assertThat(entry.wasEditedBeforeRun).isTrue();
        assertThat(entry.entitiesMentionedInSparql).extracting(mentioned -> mentioned.displayName).containsExactly("Ana");
        assertThat(entry.agentId).isEqualTo("builtin");
        assertThat(entry.useCount).isEqualTo(3);
        assertThat(entry.clarifications.get(0).encodingOptionId).isEqualTo("rico:hasCreator");
    }

    @Test
    void aDataMatchingFileOfTheEarlierVersionLoads() throws Exception {
        String earlierMatchingFile = """
                { "formatVersion": 1,
                  "runs": { "gramps⇄tropy": { "dataSourceA": "gramps", "dataSourceB": "tropy", "durationMs": 12,
                                              "proposalCountByGroup": { "person": 2 }, "proposalCount": 2,
                                              "notInAnyGroupA": 3, "notInAnyGroupB": 4, "untypedA": 5, "untypedB": 6,
                                              "excludedMatchedA": 7, "excludedMatchedB": 8 } },
                  "links": [ { "id": "l1",
                               "a": { "dataSource": "gramps", "iri": "http://gramps.local/P1", "label": "Ana",
                                      "types": ["https://www.ica.org/standards/RiC/ontology#Person"] },
                               "b": { "dataSource": "tropy", "iri": "http://tropy.local/i1", "label": "Ana", "types": [] },
                               "status": "ACCEPTED", "origin": "ALGORITHM", "score": 0.9,
                               "evidence": [ { "concept": "name", "comparator": "name", "weight": 3.0, "score": 1.0,
                                               "valueA": "Ana", "valueB": "Ana" } ] } ] }""";

        MatchingFile matchingFile = ProjectJsonFile.JSON_MAPPER.readValue(earlierMatchingFile, MatchingFile.class);

        MatchingRunSummaryDto run = matchingFile.runs.get("gramps⇄tropy");
        assertThat(run.dataSourceShortNameA).isEqualTo("gramps");
        assertThat(run.dataSourceShortNameB).isEqualTo("tropy");
        assertThat(run.durationInMilliseconds).isEqualTo(12);
        assertThat(run.proposalCountByTypeGroupId).containsEntry("person", 2);
        assertThat(run.notInAnyTypeGroupCountA).isEqualTo(3);
        assertThat(run.notInAnyTypeGroupCountB).isEqualTo(4);
        assertThat(run.untypedEntityCountA).isEqualTo(5);
        assertThat(run.untypedEntityCountB).isEqualTo(6);
        assertThat(run.alreadyMatchedEntityCountA).isEqualTo(7);
        assertThat(run.alreadyMatchedEntityCountB).isEqualTo(8);
        MatchLink link = matchingFile.links.get(0);
        assertThat(link.entityA.dataSourceShortName).isEqualTo("gramps");
        assertThat(link.entityA.iri).isEqualTo("http://gramps.local/P1");
        assertThat(link.entityA.displayName).isEqualTo("Ana");
        assertThat(link.entityB.dataSourceShortName).isEqualTo("tropy");
        assertThat(link.entityA.typeIris).containsExactly("https://www.ica.org/standards/RiC/ontology#Person");
        assertThat(link.evidence.get(0).conceptName).isEqualTo("name");
    }

    @Test
    void aLastImportLiteralOfTheEarlierVersionLoads() throws Exception {
        String earlierLastImport = """
                { "importer": "lameta", "importerVersion": "1.2", "statements": 42, "date": "2026-11-02T10:00:00Z",
                  "input": "/data/corpus", "warnings": ["w"] }""";

        // the mapper of DataSourceService (fails on unknown properties)
        LastImportDto lastImport = new ObjectMapper().readValue(earlierLastImport, LastImportDto.class);

        assertThat(lastImport.importerId).isEqualTo("lameta");
        assertThat(lastImport.statementCount).isEqualTo(42);
        assertThat(lastImport.importedAt).isEqualTo("2026-11-02T10:00:00Z");
        assertThat(lastImport.inputPathOrFileName).isEqualTo("/data/corpus");
    }

    @Test
    void booleanFieldsKeepTheirIsPrefixInJson() throws Exception {
        ProjectDto project = new ProjectDto();
        project.isOpen = true;
        AgentStatusDto agentStatus = new AgentStatusDto();
        agentStatus.isAvailable = true;

        ObjectMapper mapper = new ObjectMapper();
        assertThat(mapper.readTree(mapper.writeValueAsString(project)).has("isOpen")).isTrue();
        assertThat(mapper.readTree(mapper.writeValueAsString(agentStatus)).has("isAvailable")).isTrue();
        assertThat(mapper.readTree(mapper.writeValueAsString(new EntitySummaryDto())).has("isEditable")).isTrue();
    }

    @Test
    void aSavedQueriesFileOfTheFirstFormatLoads() throws Exception {
        String firstSavedQueriesFile = """
                { "formatVersion": 1, "savedQueries": [ {
                    "id": "q1", "name": "Named graphs", "description": "", "sparql": "SELECT DISTINCT ?g WHERE { GRAPH ?g { ?s ?p ?o } }",
                    "operation": "SELECT", "placeholders": [ { "name": "entity", "kind": "ENTITY", "label": "Person",
                                                                "typeIri": "https://www.ica.org/standards/RiC/ontology#Person" } ],
                    "createdAt": "2026-12-19T10:00:00Z", "modifiedAt": "2026-12-19T10:00:00Z",
                    "firstRunAt": "2026-12-19T10:05:00Z", "lastRunAt": "2026-12-19T11:00:00Z", "runCount": 4,
                    "demoQueryId": "named-graphs" } ] }""";

        SavedQueriesFile savedQueriesFile = ProjectJsonFile.JSON_MAPPER.readValue(firstSavedQueriesFile, SavedQueriesFile.class);

        SavedQueryDto savedQuery = savedQueriesFile.savedQueries.get(0);
        assertThat(savedQuery.operation()).isEqualTo(SparqlOperation.SELECT);
        assertThat(savedQuery.runCount()).isEqualTo(4);
        assertThat(savedQuery.placeholders().get(0).kind()).isEqualTo(QueryPlaceholderKind.ENTITY);
        assertThat(savedQuery.placeholders().get(0).defaultIri()).isNull();
    }
}
