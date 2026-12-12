package fr.cnrs.lacito.fieldarchive.services.question;

import fr.cnrs.lacito.fieldarchive.dtos.QuestionProposalDto;
import fr.cnrs.lacito.fieldarchive.services.question.agent.AgentAnswer;
import org.junit.jupiter.api.Test;

import java.util.List;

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
}
