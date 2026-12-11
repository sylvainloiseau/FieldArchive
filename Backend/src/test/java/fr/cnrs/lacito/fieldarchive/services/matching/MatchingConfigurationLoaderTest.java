package fr.cnrs.lacito.fieldarchive.services.matching;

import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingConfigurationDto;
import fr.cnrs.lacito.fieldarchive.dtos.matching.ValidationReportDto;
import fr.cnrs.lacito.fieldarchive.services.matching.config.*;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class MatchingConfigurationLoaderTest {

    /** An excerpt of ENTITY_EQUIVALENCES from the notebook, unchanged. */
    static final String NOTEBOOK = """
            {
              "prefixes": { "foaf": "http://xmlns.com/foaf/0.1/", "rico": "https://www.ica.org/standards/RiC/ontology#" },
              "note": "Groups of classes considered equivalent",
              "equivalentGroups": [
                { "groupLabel": "Person",
                  "equivalentTypes": ["http://xmlns.com/foaf/0.1/Person", "https://www.ica.org/standards/RiC/ontology#Person"],
                  "properties": {
                    "name": ["http://xmlns.com/foaf/0.1/name", "https://www.ica.org/standards/RiC/ontology#name"],
                    "nickname": ["http://xmlns.com/foaf/0.1/nick"] } },
                { "groupLabel": "Organization / Group / CorporateBody",
                  "equivalentTypes": ["http://xmlns.com/foaf/0.1/Organization"],
                  "properties": { "name": ["http://xmlns.com/foaf/0.1/name"] } }
              ]
            }""";

    @Test
    void theNotebookFormatLoadsUnchanged() {
        MatchingConfigurationDto dto = MatchingConfigurationLoader.parse(NOTEBOOK);
        assertThat(dto.typeGroups).extracting(g -> g.id).containsExactly("person", "organization-group-corporatebody");
        assertThat(dto.typeGroups.get(0).concepts.get("name").comparator).isEqualTo("auto");
        assertThat(dto.typeGroups.get(0).concepts.get("name").weight).isEqualTo(1.0);
        assertThat(MatchingConfigurationValidator.validate(dto, null).errors).isEmpty();
    }

    @Test
    void curiesAreExpandedOnReadAndCompactedOnWrite() {
        MatchingConfigurationDto dto = MatchingConfigurationLoader.parse("""
                { "prefixes": { "foaf": "http://xmlns.com/foaf/0.1/" },
                  "equivalentGroups": [ { "id": "p", "groupLabel": "P", "equivalentTypes": ["foaf:Person"],
                    "properties": { "name": { "predicates": ["foaf:name", "rdfs:label"], "comparator": "name", "weight": 3 } } } ] }""");
        assertThat(dto.typeGroups.get(0).equivalentTypes).containsExactly("http://xmlns.com/foaf/0.1/Person");
        assertThat(dto.typeGroups.get(0).concepts.get("name").predicates)
                .containsExactly("http://xmlns.com/foaf/0.1/name", "http://www.w3.org/2000/01/rdf-schema#label");
        String written = MatchingConfigurationWriter.toFileJson(dto);
        assertThat(written).contains("\"foaf:name\"").contains("\"foaf:Person\"");
        MatchingConfigurationDto reread = MatchingConfigurationLoader.parse(written);
        assertThat(MatchingConfigurationLoader.configurationHashOf(reread)).isEqualTo(MatchingConfigurationLoader.configurationHashOf(dto));
    }

    @Test
    void validationReportsPaths() {
        MatchingConfigurationDto dto = MatchingConfigurationLoader.parse("""
                { "defaults": { "threshold": 1.5 },
                  "equivalentGroups": [ { "id": "Bad Id", "groupLabel": "P", "equivalentTypes": ["nope:Person"],
                    "requiredConcepts": ["missing"],
                    "properties": { "name": { "predicates": ["http://x/name"], "comparator": "fuzzy", "weight": 0 },
                                    "date": { "predicates": ["http://x/d"], "comparator": "date", "options": { "partialOverlapScore": 2 } } } } ] }""");
        ValidationReportDto r = MatchingConfigurationValidator.validate(dto, null);
        assertThat(r.errors).extracting(i -> i.path).contains(
                "defaults.threshold",
                "typeGroups[0].id",
                "typeGroups[0].equivalentTypes",
                "typeGroups[0].requiredConcepts",
                "typeGroups[0].concepts.name.comparator",
                "typeGroups[0].concepts.name.weight",
                "typeGroups[0].concepts.date.options.partialOverlapScore");
    }

    @Test
    void theBundledDefaultIsValid() throws Exception {
        try (var in = getClass().getClassLoader().getResourceAsStream(MatchingConfigurationService.DEFAULT_RESOURCE)) {
            MatchingConfigurationDto dto = MatchingConfigurationLoader.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            ValidationReportDto r = MatchingConfigurationValidator.validate(dto, null);
            assertThat(r.errors).isEmpty();
            assertThat(dto.typeGroups).hasSize(8);
        }
    }

    /** Hashes computed by the version that wrote format 1 (before the renaming of the keys). */
    @Test
    void theHashOfAnUnchangedConfigurationDoesNotChangeWithTheFormatVersion() throws Exception {
        String defaultConfigurationInFormat2 = java.nio.file.Files.readString(
                java.nio.file.Path.of("src/main/resources/matching/default-matching-configuration.json"));
        String fixtureConfigurationInFormat1 = java.nio.file.Files.readString(
                java.nio.file.Path.of("src/test/resources/matching/fixture-configuration.json"));

        assertThat(MatchingConfigurationLoader.configurationHashOf(MatchingConfigurationLoader.parse(defaultConfigurationInFormat2)))
                .isEqualTo("sha256:6bb9c31fcbbcbae6c00b7e1bbd3aceacefb4c2c9a1571fcd4d4546d22a5ac87b");
        assertThat(MatchingConfigurationLoader.configurationHashOf(MatchingConfigurationLoader.parse(fixtureConfigurationInFormat1)))
                .isEqualTo("sha256:d82dfd77555549e86a2deb1e33021f26b41d4f263d757b8017ec0a6adf5c6a55");
    }

    @Test
    void aFormat1FileAndItsFormat2RewriteLoadTheSame() {
        MatchingConfigurationDto fromFormat1 = MatchingConfigurationLoader.parse(NOTEBOOK);
        String rewrittenInFormat2 = MatchingConfigurationWriter.toFileJson(fromFormat1);
        MatchingConfigurationDto fromFormat2 = MatchingConfigurationLoader.parse(rewrittenInFormat2);

        assertThat(rewrittenInFormat2).contains("\"typeGroups\"", "\"concepts\"", "\"label\"").doesNotContain("equivalentGroups", "groupLabel");
        assertThat(fromFormat2.formatVersion).isEqualTo(2);
        assertThat(MatchingConfigurationLoader.configurationHashOf(fromFormat2)).isEqualTo(MatchingConfigurationLoader.configurationHashOf(fromFormat1));
        assertThat(fromFormat2.typeGroups).extracting(g -> g.label).containsExactly("Person", "Organization / Group / CorporateBody");
    }
}
