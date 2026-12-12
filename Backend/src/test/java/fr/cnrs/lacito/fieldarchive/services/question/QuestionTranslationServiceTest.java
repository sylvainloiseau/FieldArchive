package fr.cnrs.lacito.fieldarchive.services.question;

import fr.cnrs.lacito.fieldarchive.dtos.QuestionProposalDto;
import fr.cnrs.lacito.fieldarchive.services.question.agent.AgentAnswer;
import fr.cnrs.lacito.fieldarchive.dtos.SaveApiKeyRequest;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.services.question.agent.ClaudeAgent;
import fr.cnrs.lacito.fieldarchive.services.question.agent.LocalModelAgent;
import fr.cnrs.lacito.fieldarchive.utils.ApplicationConfigurationDirectory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;

class QuestionTranslationServiceTest {

    private final QuestionTranslationService questionTranslationService =
            new QuestionTranslationService(List.of(), null, null, null, null, null, 8);

    @Test
    void targetEntityIriWrittenWithSpacesIsKeptWhenTheUpdateWritesIt() {
        String writtenIri = "http://example.org/person/1";
        String otherWrittenIri = "http://example.org/person/2";
        SparqlGuard.CheckedSparql checkedSparql = new SparqlGuard.CheckedSparql();
        checkedSparql.writtenSubjectIris.add(otherWrittenIri);
        checkedSparql.writtenSubjectIris.add(writtenIri);
        AgentAnswer agentAnswer = new AgentAnswer();
        agentAnswer.queryType = "UPDATE";
        agentAnswer.sparql = "INSERT DATA { }";
        agentAnswer.targetEntityIri = "  " + writtenIri + " ";

        QuestionProposalDto proposal = questionTranslationService.toProposalWithMintedIris(agentAnswer, checkedSparql, new QuestionProposalDto());

        assertEquals(writtenIri, proposal.targetEntityIri);
    }

    @TempDir Path dataDirectory;

    @Test
    void onlyAnAgentWithAnApiKeyVariableTakesAKey() {
        ApiKeyStore apiKeyStore = new ApiKeyStore(new ApplicationConfigurationDirectory() {
            @Override public Path applicationConfigurationDirectory() { return dataDirectory; }
        });
        QuestionTranslationService service = new QuestionTranslationService(List.of(
                new ClaudeAgent(apiKeyStore, "model", 1000, 60, false),
                new LocalModelAgent(apiKeyStore, "http://localhost:1/v1", "model", 1000, 60, 60)),
                null, null, null, null, apiKeyStore, 8);
        for (String agentIdWithoutKey : List.of("local", "builtin", "unknown")) {
            SaveApiKeyRequest request = new SaveApiKeyRequest();
            request.agentId = agentIdWithoutKey;
            request.apiKey = "key";
            assertThatThrownBy(() -> service.saveApiKey(request)).isInstanceOf(BadRequestException.class);
            assertThatThrownBy(() -> service.deleteSavedApiKey(agentIdWithoutKey)).isInstanceOf(BadRequestException.class);
        }
        assertThatCode(() -> service.deleteSavedApiKey("claude")).doesNotThrowAnyException();
    }
}
