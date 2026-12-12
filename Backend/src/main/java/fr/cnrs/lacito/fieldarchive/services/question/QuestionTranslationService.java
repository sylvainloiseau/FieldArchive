package fr.cnrs.lacito.fieldarchive.services.question;

import fr.cnrs.lacito.fieldarchive.dtos.ClarificationKind;
import fr.cnrs.lacito.fieldarchive.dtos.ProposalKind;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.dtos.*;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.services.DataSourceService;
import fr.cnrs.lacito.fieldarchive.services.RdfEntityService;
import fr.cnrs.lacito.fieldarchive.services.question.agent.*;
import fr.cnrs.lacito.fieldarchive.services.question.agent.LlmAgent.*;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.repository.Repository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Translates a natural-language question into SPARQL with the agent chosen by the user.
 * Everything here is provider-neutral: the prompt, the tool loop, the validation, the IRI
 * minting. Nothing is executed: the query runs through the /sparql endpoints once the user
 * confirms it.
 */
@Service
public class QuestionTranslationService {

    private static final Logger LOGGER = LoggerFactory.getLogger(QuestionTranslationService.class);
    private static final ObjectMapper JSON_MAPPER = new ObjectMapper().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    /** Agents write {@code <urn:fieldarchive:new:N>} for an entity to create; it is replaced by a minted IRI. */
    public static final String NEW_ENTITY_PLACEHOLDER_PREFIX = "urn:fieldarchive:new:";
    private static final List<String> AGENT_IDS_IN_DISPLAY_ORDER = List.of("claude", "openai", "local", "builtin");

    private final Map<String, Agent> agentById = new LinkedHashMap<>();
    private final AgentPromptBuilder agentPromptBuilder;
    private final AgentTools agentTools;
    private final RdfEntityService rdfEntityService;
    private final DataSourceService dataSourceService;
    private final ApiKeyStore apiKeyStore;
    private final int maxAgentTurns;

    private final Set<String> cancelledTranslationRequestIds = ConcurrentHashMap.newKeySet();

    public QuestionTranslationService(List<Agent> agents, AgentPromptBuilder agentPromptBuilder, AgentTools agentTools,
                          RdfEntityService rdfEntityService, DataSourceService dataSourceService, ApiKeyStore apiKeyStore,
                          @Value("${fieldarchive.nlquery.max-turns:8}") int maxAgentTurns) {
        Map<String, Agent> agentByIdUnordered = new HashMap<>();
        for (Agent agent : agents) agentByIdUnordered.put(agent.id(), agent);
        for (String agentId : AGENT_IDS_IN_DISPLAY_ORDER) if (agentByIdUnordered.containsKey(agentId)) this.agentById.put(agentId, agentByIdUnordered.get(agentId));
        this.agentPromptBuilder = agentPromptBuilder;
        this.agentTools = agentTools;
        this.rdfEntityService = rdfEntityService;
        this.dataSourceService = dataSourceService;
        this.apiKeyStore = apiKeyStore;
        this.maxAgentTurns = maxAgentTurns;
    }

    // =========================
    //  Status and keys
    // =========================

    public List<AgentStatusDto> getAgentStatuses() {
        List<AgentStatusDto> agentStatuses = new ArrayList<>();
        for (Agent agent : agentById.values()) agentStatuses.add(agent.status());
        return agentStatuses;
    }

    public void saveApiKey(SaveApiKeyRequest request) {
        if (request == null || request.apiKey == null || request.apiKey.isBlank()) throw new BadRequestException("The API key is empty.");
        if (!(agentById.get(request.agentId) instanceof LlmAgent llmAgent) || llmAgent.apiKeyEnvironmentVariable() == null) {
            throw new BadRequestException("No API key is used by agent: " + request.agentId);
        }
        llmAgent.validateApiKey(request.apiKey.trim());   // throws a readable error when refused; nothing is written then
        apiKeyStore.saveApiKey(request.agentId, request.apiKey.trim());
    }

    public void deleteSavedApiKey(String agentId) {
        if (!(agentById.get(agentId) instanceof LlmAgent llmAgent) || llmAgent.apiKeyEnvironmentVariable() == null) {
            throw new BadRequestException("No API key is used by agent: " + agentId);
        }
        apiKeyStore.deleteSavedApiKey(agentId);
    }

    public void cancelTranslation(String translationRequestId) {
        if (translationRequestId != null) cancelledTranslationRequestIds.add(translationRequestId);
    }

    // =========================
    //  Translation
    // =========================

    /** Everything a translation must re-check before each step: cancel, deadline, same project. */
    private final class TranslationInterruptionCheck {
        final String translationRequestId;
        final long deadlineMillis;
        final Repository repositoryWhenStarted;
        final String agentLabel;

        TranslationInterruptionCheck(String translationRequestId, int timeoutSeconds, String agentLabel) {
            this.translationRequestId = translationRequestId;
            this.deadlineMillis = System.currentTimeMillis() + timeoutSeconds * 1000L;
            this.repositoryWhenStarted = ProjectContext.getOpenProjectRepository();
            this.agentLabel = agentLabel;
        }

        void throwIfCancelledTimedOutOrProjectChanged() {
            if (translationRequestId != null && cancelledTranslationRequestIds.contains(translationRequestId)) throw new BadRequestException("Cancelled.");
            if (System.currentTimeMillis() > deadlineMillis) throw new BadRequestException(agentLabel + ": timed out.");
            if (ProjectContext.getOpenProjectRepository() != repositoryWhenStarted) {
                throw new BadRequestException("The project changed during the translation: nothing was done.");
            }
        }
    }

    public QuestionProposalDto translateQuestion(QuestionTranslationRequest request) {
        if (!ProjectContext.isProjectOpen()) throw new BadRequestException("Aucun projet ouvert.");
        if (request == null || request.question == null || request.question.isBlank()) throw new BadRequestException("The question is empty.");
        Agent agent = agentById.get(request.agentId);
        if (agent == null) throw new BadRequestException("Unknown agent: " + request.agentId);
        AgentStatusDto agentStatus = agent.status();
        if (!agentStatus.isAvailable) throw new BadRequestException(agent.label() + " is not available: " + agentStatus.unavailabilityReason);
        List<QuestionClarificationDto> clarifications = request.clarifications != null ? request.clarifications : List.of();

        try {
            IRI internalGraph = dataSourceService.internalDataSourceGraphIri();
            if (agent instanceof DirectAgent directAgent) {
                TranslationInterruptionCheck interruptionCheck = new TranslationInterruptionCheck(request.translationRequestId, 60, agent.label());
                DirectAgent.DirectAgentAnswer directAgentAnswer = directAgent.translateQuestion(request.question, clarifications);
                interruptionCheck.throwIfCancelledTimedOutOrProjectChanged();
                QuestionProposalDto proposal = new QuestionProposalDto();
                proposal.lookups.addAll(directAgentAnswer.lookups());
                proposal.exampleQuestions.addAll(directAgentAnswer.exampleQuestions());
                if ("UNSUPPORTED".equals(directAgentAnswer.agentAnswer().queryType)) {
                    proposal.proposalKind = ProposalKind.UNSUPPORTED;
                    proposal.explanation = directAgentAnswer.agentAnswer().explanation;
                    return withAgentIdAndModel(proposal, agent);
                }
                SparqlGuard.CheckedSparql checkedSparql = validateAgentAnswer(directAgentAnswer.agentAnswer(), internalGraph); // no retry: a failure is a bug in a pattern
                return withAgentIdAndModel(toProposalWithMintedIris(directAgentAnswer.agentAnswer(), checkedSparql, proposal), agent);
            }
            LlmAgent llmAgent = (LlmAgent) agent;
            return withAgentIdAndModel(runAgentLoop(llmAgent, request, clarifications, internalGraph), agent);
        } finally {
            if (request.translationRequestId != null) cancelledTranslationRequestIds.remove(request.translationRequestId);
        }
    }

    private static QuestionProposalDto withAgentIdAndModel(QuestionProposalDto proposal, Agent agent) {
        proposal.agentId = agent.id();
        proposal.model = agent.model();
        return proposal;
    }

    private QuestionProposalDto runAgentLoop(LlmAgent llmAgent, QuestionTranslationRequest request, List<QuestionClarificationDto> clarifications, IRI internalGraph) {
        TranslationInterruptionCheck interruptionCheck = new TranslationInterruptionCheck(request.translationRequestId, llmAgent.totalTimeoutSeconds(), llmAgent.label());
        boolean isCompactContext = llmAgent.contextBudget() == ContextBudget.COMPACT;
        int maxToolResultCharacters = isCompactContext ? 1000 : 4000;

        AgentPromptBuilder.AgentPrompt agentPrompt = agentPromptBuilder.buildPrompt(request.question, clarifications, llmAgent.contextBudget());
        LOGGER.debug("NL query [{}] prompt: static={} chars, project={} chars, {} history examples",
                llmAgent.id(), agentPrompt.staticSystemPart().length(), agentPrompt.projectSystemPart().length(), agentPrompt.historyExamples().size());
        LOGGER.debug("NL query user message:\n{}", agentPrompt.userMessage());
        LOGGER.trace("NL query project part:\n{}", agentPrompt.projectSystemPart());

        AgentSession agentSession = llmAgent.startSession(new AgentRequest(agentPrompt.staticSystemPart(), agentPrompt.projectSystemPart(), agentPrompt.userMessage(),
                agentTools.toolSpecs(), agentTools.outputSchema(), ProjectContext.getOpenProjectName()));

        QuestionProposalDto proposal = new QuestionProposalDto();
        int validationFailures = 0;
        String lastRejectedSparql = null;
        for (int turnIndex = 0; turnIndex < maxAgentTurns; turnIndex++) {
            interruptionCheck.throwIfCancelledTimedOutOrProjectChanged();
            AgentTurn agentTurn = agentSession.nextTurn();
            LOGGER.debug("NL query [{}] turn {}: {} {}", llmAgent.id(), turnIndex + 1, agentTurn.kind(), agentTurn.tokenUsageSummary());
            switch (agentTurn.kind()) {
                case REFUSED -> throw new BadRequestException(llmAgent.label() + " declined this request.");
                case TRUNCATED -> throw new BadRequestException(llmAgent.label() + " ran out of output space before finishing. Try a simpler question.");
                case TOOL_CALLS -> {
                    List<ToolResult> toolResults = new ArrayList<>();
                    for (ToolCall toolCall : agentTurn.toolCalls()) {
                        interruptionCheck.throwIfCancelledTimedOutOrProjectChanged();
                        AgentTools.ToolCallOutcome toolCallOutcome = agentTools.runTool(toolCall.toolName(), toolCall.argumentsJson(), maxToolResultCharacters, agentPrompt.namespaceByPrefix());
                        proposal.lookups.add(toolCallOutcome.traceForUser());
                        toolResults.add(new ToolResult(toolCall.callId(), toolCallOutcome.contentForAgent(), toolCallOutcome.isError()));
                    }
                    agentSession.addToolResults(toolResults);
                }
                case FINAL -> {
                    AgentAnswer agentAnswer;
                    SparqlGuard.CheckedSparql checkedSparql;
                    try {
                        agentAnswer = parseAgentAnswer(agentTurn.finalAnswerJson());
                        lastRejectedSparql = agentAnswer.sparql;
                        checkedSparql = validateAgentAnswer(agentAnswer, internalGraph);
                    } catch (SparqlGuard.SparqlGuardException e) {
                        validationFailures++;
                        LOGGER.debug("NL query [{}] answer rejected: {}", llmAgent.id(), e.getMessage());
                        if (validationFailures >= 2) {
                            throw new BadRequestException(llmAgent.label() + " could not produce a valid query: " + e.getMessage()
                                    + (lastRejectedSparql != null && !lastRejectedSparql.isBlank() ? "\nLast query:\n" + lastRejectedSparql : ""));
                        }
                        agentSession.addUserMessage("Your answer was rejected: " + e.getMessage() + "\nFix it and give your final answer again.");
                        continue;
                    }
                    return toProposalWithMintedIris(agentAnswer, checkedSparql, proposal);
                }
            }
        }
        throw new BadRequestException(llmAgent.label() + " did not finish within " + maxAgentTurns + " steps. Try a more specific question.");
    }

    private AgentAnswer parseAgentAnswer(String answerJson) {
        JsonNode answerNode;
        try {
            String trimmedJson = answerJson == null ? "" : answerJson.trim();
            // tolerate a fenced block from a local model
            if (trimmedJson.startsWith("```")) trimmedJson = trimmedJson.replaceAll("^```(json)?\\s*", "").replaceAll("\\s*```$", "");
            answerNode = JSON_MAPPER.readTree(trimmedJson);
        } catch (Exception e) {
            throw new SparqlGuard.SparqlGuardException("The final answer is not valid JSON: " + e.getMessage());
        }
        List<String> schemaProblems = JsonSchemaSubsetValidator.validate(answerNode, agentTools.outputSchema());
        if (!schemaProblems.isEmpty()) throw new SparqlGuard.SparqlGuardException("The final answer does not follow the schema: " + String.join("; ", schemaProblems));
        return JSON_MAPPER.convertValue(answerNode, AgentAnswer.class);
    }

    private boolean entityExists(String entityIri) {
        try {
            return rdfEntityService.entityExists(SimpleValueFactory.getInstance().createIRI(entityIri));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** Checks an answer before it is shown; throws a GuardException the model can act upon. */
    private SparqlGuard.CheckedSparql validateAgentAnswer(AgentAnswer agentAnswer, IRI internalGraph) {
        if ("CLARIFY".equals(agentAnswer.queryType)) {
            if ("ENTITY".equals(agentAnswer.clarifyKind)) {
                for (String iri : agentAnswer.candidateIris) {
                    if (!entityExists(iri)) throw new SparqlGuard.SparqlGuardException("Candidate <" + iri + "> does not exist: give only IRIs found with search_entities.");
                }
            } else if ("ENCODING".equals(agentAnswer.clarifyKind)) {
                if (agentAnswer.encodingOptions.isEmpty()) throw new SparqlGuard.SparqlGuardException("An ENCODING clarify needs at least one option.");
            } else {
                throw new SparqlGuard.SparqlGuardException("A CLARIFY answer needs clarifyKind ENTITY or ENCODING.");
            }
            return new SparqlGuard.CheckedSparql();
        }
        if (agentAnswer.sparql == null || agentAnswer.sparql.isBlank()) throw new SparqlGuard.SparqlGuardException("The query is empty.");
        SparqlGuard.CheckedSparql checkedSparql = SparqlGuard.check(agentAnswer.sparql, agentAnswer.queryType, internalGraph, this::entityExists);

        Set<String> declaredPlaceholders = new LinkedHashSet<>();
        for (AgentAnswer.NewEntity newEntity : agentAnswer.newEntities) {
            if (newEntity.typeIri == null || newEntity.typeIri.isBlank()) throw new SparqlGuard.SparqlGuardException("newEntities: " + newEntity.placeholder + " has no typeIri.");
            declaredPlaceholders.add(newEntity.placeholder);
        }
        for (String usedPlaceholder : checkedSparql.newEntityPlaceholdersUsed) {
            if (!declaredPlaceholders.contains(usedPlaceholder)) throw new SparqlGuard.SparqlGuardException("<" + usedPlaceholder + "> is used in the query but not listed in newEntities.");
        }
        for (String declaredPlaceholder : declaredPlaceholders) {
            if (!checkedSparql.newEntityPlaceholdersUsed.contains(declaredPlaceholder)) throw new SparqlGuard.SparqlGuardException(declaredPlaceholder + " is listed in newEntities but not used in the query.");
        }
        return checkedSparql;
    }

    /** Mints the IRIs of new entities and builds the answer. */
    QuestionProposalDto toProposalWithMintedIris(AgentAnswer agentAnswer, SparqlGuard.CheckedSparql checkedSparql, QuestionProposalDto proposal) {
        proposal.proposalKind = agentAnswer.queryType == null ? null : ProposalKind.valueOf(agentAnswer.queryType);
        proposal.explanation = agentAnswer.explanation;

        if ("CLARIFY".equals(agentAnswer.queryType)) {
            proposal.clarificationKind = agentAnswer.clarifyKind == null ? null : ClarificationKind.valueOf(agentAnswer.clarifyKind);
            for (String iri : agentAnswer.candidateIris) {
                CandidateEntityDto candidateEntity = rdfEntityService.candidateEntityOf(SimpleValueFactory.getInstance().createIRI(iri));
                if (candidateEntity != null) proposal.candidateEntities.add(candidateEntity);
            }
            for (AgentAnswer.EncodingOption encodingOption : agentAnswer.encodingOptions) {
                EncodingOptionDto encodingOptionDto = new EncodingOptionDto();
                encodingOptionDto.id = encodingOption.id;
                encodingOptionDto.label = encodingOption.label;
                encodingOptionDto.description = encodingOption.description;
                encodingOptionDto.basis = encodingOption.basis;
                encodingOptionDto.exampleTriple = encodingOption.exampleTriple;
                encodingOptionDto.statement = encodingOption.statement;
                proposal.encodingOptions.add(encodingOptionDto);
            }
            return proposal;
        }

        String sparql = agentAnswer.sparql;
        Map<String, String> mintedIriByPlaceholder = new LinkedHashMap<>();
        for (AgentAnswer.NewEntity newEntity : agentAnswer.newEntities) {
            String iri = rdfEntityService.mintNewEntityIri(newEntity.typeIri).stringValue();
            mintedIriByPlaceholder.put(newEntity.placeholder, iri);
            sparql = sparql.replace("<" + newEntity.placeholder + ">", "<" + iri + ">");
            proposal.createdEntityIris.add(iri);
        }
        proposal.sparql = sparql;

        String targetEntityIri = agentAnswer.targetEntityIri == null ? "" : agentAnswer.targetEntityIri.trim();
        if (mintedIriByPlaceholder.containsKey(targetEntityIri)) targetEntityIri = mintedIriByPlaceholder.get(targetEntityIri);
        if ("UPDATE".equals(agentAnswer.queryType)) {
            boolean isTargetWrittenByUpdate = checkedSparql.writtenSubjectIris.contains(targetEntityIri) || mintedIriByPlaceholder.containsValue(targetEntityIri);
            if (!isTargetWrittenByUpdate) {
                // the target must be something the update actually writes
                targetEntityIri = !proposal.createdEntityIris.isEmpty() ? proposal.createdEntityIris.get(0)
                        : checkedSparql.writtenSubjectIris.stream().filter(writtenSubjectIri -> !writtenSubjectIri.startsWith(QuestionTranslationService.NEW_ENTITY_PLACEHOLDER_PREFIX)).findFirst().orElse("");
            }
        } else if (!targetEntityIri.isEmpty() && !entityExists(targetEntityIri)) {
            targetEntityIri = "";
        }
        proposal.targetEntityIri = targetEntityIri.isEmpty() ? null : targetEntityIri;
        return proposal;
    }
}
