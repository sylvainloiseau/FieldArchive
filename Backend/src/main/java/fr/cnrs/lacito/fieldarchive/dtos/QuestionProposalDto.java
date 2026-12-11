package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.ArrayList;
import java.util.List;

/** Answer of {@code POST /nl-query/translations}: the agent's proposal, or its clarification request. */
public class QuestionProposalDto {
    /** SELECT | UPDATE | CLARIFY | UNSUPPORTED */
    public ProposalKind proposalKind;
    /** Placeholders already replaced; null for CLARIFY / UNSUPPORTED. */
    public String sparql;
    public String explanation;
    public String targetEntityIri;
    public List<String> createdEntityIris = new ArrayList<>();
    /** ENTITY | ENCODING (CLARIFY only). */
    public ClarificationKind clarificationKind;
    public List<CandidateEntityDto> candidateEntities = new ArrayList<>();
    public List<EncodingOptionDto> encodingOptions = new ArrayList<>();
    public List<String> lookups = new ArrayList<>();
    /** UNSUPPORTED only. */
    public List<String> exampleQuestions = new ArrayList<>();
    public String agentId;
    public String model;
}
