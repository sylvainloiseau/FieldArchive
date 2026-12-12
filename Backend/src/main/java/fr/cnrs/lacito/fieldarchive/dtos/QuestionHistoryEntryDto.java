package fr.cnrs.lacito.fieldarchive.dtos;

import com.fasterxml.jackson.annotation.JsonAlias;

import java.util.ArrayList;
import java.util.List;

/**
 * One entry of {@code natural_language_query_history.json}. The {@code @JsonAlias} read the names
 * written by earlier versions.
 */
public class QuestionHistoryEntryDto {
    public String id;
    /** Rewritten each time the same question and SPARQL are run again. */
    @JsonAlias("timestamp")
    public String lastUsedAt;
    public String question;
    public List<QuestionClarificationDto> clarifications = new ArrayList<>();
    /** SELECT | UPDATE: the operation run (unlike QuestionProposalDto.proposalKind, never CLARIFY). */
    @JsonAlias("queryType")
    public SparqlOperation sparqlOperation;
    /** The SPARQL actually run. */
    @JsonAlias("sparql")
    public String executedSparql;
    /** The SPARQL proposed by the agent, kept only when the user edited it before the run. */
    public String generatedSparql;
    @JsonAlias("edited")
    public boolean wasEditedBeforeRun;
    @JsonAlias("entities")
    public List<MentionedEntityDto> entitiesMentionedInSparql = new ArrayList<>();
    public String targetEntityIri;
    public List<String> createdEntityIris = new ArrayList<>();
    public Integer resultCount;
    public int useCount = 1;
    @JsonAlias("provider")
    public String agentId;
    public String model;
}
