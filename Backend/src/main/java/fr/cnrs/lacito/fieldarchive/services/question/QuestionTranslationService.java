package fr.cnrs.lacito.fieldarchive.services.question;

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
    private static final List<String> AGENT_ORDER = List.of("claude", "openai", "local", "builtin");

    private final Map<String, Agent> agents = new LinkedHashMap<>();
    private final AgentPromptBuilder promptBuilder;
    private final AgentTools tools;
    private final RdfEntityService rdfEntityService;
    private final DataSourceService dataSourceService;
    private final ApiKeyStore keys;
    private final int maxTurns;

    private final Map<String, Boolean> cancelled = new ConcurrentHashMap<>();

    public QuestionTranslationService(List<Agent> agentBeans, AgentPromptBuilder promptBuilder, AgentTools tools,
                          RdfEntityService rdfEntityService, DataSourceService dataSourceService, ApiKeyStore keys,
                          @Value("${fieldarchive.nlquery.max-turns:8}") int maxTurns) {
        Map<String, Agent> byId = new HashMap<>();
        for (Agent a : agentBeans) byId.put(a.id(), a);
        for (String id : AGENT_ORDER) if (byId.containsKey(id)) agents.put(id, byId.get(id));
        this.promptBuilder = promptBuilder;
        this.tools = tools;
        this.rdfEntityService = rdfEntityService;
        this.dataSourceService = dataSourceService;
        this.keys = keys;
        this.maxTurns = maxTurns;
    }

    // =========================
    //  Status and keys
    // =========================

    public List<AgentStatusDto> getAgentStatuses() {
        List<AgentStatusDto> agentStatuses = new ArrayList<>();
        for (Agent a : agents.values()) agentStatuses.add(a.status());
        return agentStatuses;
    }

    public void saveKey(SaveApiKeyRequest req) {
        if (req == null || req.apiKey == null || req.apiKey.isBlank()) throw new BadRequestException("The API key is empty.");
        if (!(agents.get(req.agentId) instanceof LlmAgent p) || !List.of("claude", "openai").contains(req.agentId)) {
            throw new BadRequestException("No API key is used by agent: " + req.agentId);
        }
        p.validateKey(req.apiKey.trim());   // throws a readable error when refused; nothing is written then
        keys.save(req.agentId, req.apiKey.trim());
    }

    public void deleteKey(String provider) {
        if (!List.of("claude", "openai").contains(provider)) throw new BadRequestException("No API key is used by agent: " + provider);
        keys.delete(provider);
    }

    public void cancel(String requestId) {
        if (requestId != null) cancelled.put(requestId, true);
    }

    // =========================
    //  Translation
    // =========================

    /** Everything a translation must re-check before each step: cancel, deadline, same project. */
    private final class TranslationInterruptionCheck {
        final String requestId;
        final long deadline;
        final Repository repo;
        final String agentName;

        TranslationInterruptionCheck(String requestId, int timeoutSeconds, String agentName) {
            this.requestId = requestId;
            this.deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
            this.repo = ProjectContext.getOpenProjectRepository();
            this.agentName = agentName;
        }

        void check() {
            if (requestId != null && cancelled.containsKey(requestId)) throw new BadRequestException("Cancelled.");
            if (System.currentTimeMillis() > deadline) throw new BadRequestException(agentName + ": timed out.");
            if (ProjectContext.getOpenProjectRepository() != repo) {
                throw new BadRequestException("The project changed during the translation: nothing was done.");
            }
        }
    }

    public QuestionProposalDto translate(QuestionTranslationRequest req) {
        if (!ProjectContext.isProjectOpen()) throw new BadRequestException("Aucun projet ouvert.");
        if (req == null || req.question == null || req.question.isBlank()) throw new BadRequestException("The question is empty.");
        Agent agent = agents.get(req.agentId);
        if (agent == null) throw new BadRequestException("Unknown agent: " + req.agentId);
        AgentStatusDto st = agent.status();
        if (!st.isAvailable) throw new BadRequestException(agent.label() + " is not available: " + st.unavailabilityReason);
        List<QuestionClarificationDto> clarifications = req.clarifications != null ? req.clarifications : List.of();

        try {
            IRI internalGraph = dataSourceService.internalDataSourceGraphIri();
            if (agent instanceof DirectAgent direct) {
                TranslationInterruptionCheck guard = new TranslationInterruptionCheck(req.translationRequestId, 60, agent.label());
                DirectAgent.DirectAgentAnswer answer = direct.translate(req.question, clarifications);
                guard.check();
                QuestionProposalDto dto = new QuestionProposalDto();
                dto.lookups.addAll(answer.lookups());
                dto.exampleQuestions.addAll(answer.examples());
                if ("UNSUPPORTED".equals(answer.output().queryType)) {
                    dto.proposalKind = "UNSUPPORTED";
                    dto.explanation = answer.output().explanation;
                    return withAgent(dto, agent);
                }
                SparqlGuard.CheckedSparql checked = validate(answer.output(), internalGraph); // no retry: a failure is a bug in a pattern
                return withAgent(finish(answer.output(), checked, dto), agent);
            }
            LlmAgent provider = (LlmAgent) agent;
            return withAgent(runLoop(provider, req, clarifications, internalGraph), agent);
        } finally {
            if (req.translationRequestId != null) cancelled.remove(req.translationRequestId);
        }
    }

    private static QuestionProposalDto withAgent(QuestionProposalDto dto, Agent agent) {
        dto.agentId = agent.id();
        dto.model = agent.model();
        return dto;
    }

    private QuestionProposalDto runLoop(LlmAgent provider, QuestionTranslationRequest req, List<QuestionClarificationDto> clarifications, IRI internalGraph) {
        TranslationInterruptionCheck guard = new TranslationInterruptionCheck(req.translationRequestId, provider.totalTimeoutSeconds(), provider.label());
        boolean compact = provider.contextBudget() == ContextBudget.COMPACT;
        int toolChars = compact ? 1000 : 4000;

        AgentPromptBuilder.AgentPrompt prompt = promptBuilder.build(req.question, clarifications, provider.contextBudget());
        LOGGER.debug("NL query [{}] prompt: static={} chars, project={} chars, {} history examples",
                provider.id(), prompt.staticSystem().length(), prompt.projectSystem().length(), prompt.examples().size());
        LOGGER.debug("NL query user message:\n{}", prompt.userMessage());
        LOGGER.trace("NL query project part:\n{}", prompt.projectSystem());

        AgentSession session = provider.start(new AgentRequest(prompt.staticSystem(), prompt.projectSystem(), prompt.userMessage(),
                tools.specs(), tools.outputSchema(), ProjectContext.getOpenProjectName()));

        QuestionProposalDto dto = new QuestionProposalDto();
        int validationFailures = 0;
        String lastSparql = null;
        for (int turn = 0; turn < maxTurns; turn++) {
            guard.check();
            AgentTurn t = session.next();
            LOGGER.debug("NL query [{}] turn {}: {} {}", provider.id(), turn + 1, t.kind(), t.usage());
            switch (t.kind()) {
                case REFUSED -> throw new BadRequestException(provider.label() + " declined this request.");
                case TRUNCATED -> throw new BadRequestException(provider.label() + " ran out of output space before finishing. Try a simpler question.");
                case TOOL_CALLS -> {
                    List<ToolResult> results = new ArrayList<>();
                    for (ToolCall call : t.toolCalls()) {
                        guard.check();
                        AgentTools.ToolCallOutcome o = tools.run(call.name(), call.argumentsJson(), toolChars, prompt.prefixes());
                        dto.lookups.add(o.trace());
                        results.add(new ToolResult(call.id(), o.content(), o.isError()));
                    }
                    session.addToolResults(results);
                }
                case FINAL -> {
                    AgentAnswer output;
                    SparqlGuard.CheckedSparql checked;
                    try {
                        output = parseOutput(t.finalJson());
                        lastSparql = output.sparql;
                        checked = validate(output, internalGraph);
                    } catch (SparqlGuard.SparqlGuardException e) {
                        validationFailures++;
                        LOGGER.debug("NL query [{}] answer rejected: {}", provider.id(), e.getMessage());
                        if (validationFailures >= 2) {
                            throw new BadRequestException(provider.label() + " could not produce a valid query: " + e.getMessage()
                                    + (lastSparql != null && !lastSparql.isBlank() ? "\nLast query:\n" + lastSparql : ""));
                        }
                        session.addUserText("Your answer was rejected: " + e.getMessage() + "\nFix it and give your final answer again.");
                        continue;
                    }
                    return finish(output, checked, dto);
                }
            }
        }
        throw new BadRequestException(provider.label() + " did not finish within " + maxTurns + " steps. Try a more specific question.");
    }

    private AgentAnswer parseOutput(String json) {
        JsonNode node;
        try {
            String s = json == null ? "" : json.trim();
            // tolerate a fenced block from a local model
            if (s.startsWith("```")) s = s.replaceAll("^```(json)?\\s*", "").replaceAll("\\s*```$", "");
            node = JSON_MAPPER.readTree(s);
        } catch (Exception e) {
            throw new SparqlGuard.SparqlGuardException("The final answer is not valid JSON: " + e.getMessage());
        }
        List<String> problems = JsonSchemaSubsetValidator.validate(node, tools.outputSchema());
        if (!problems.isEmpty()) throw new SparqlGuard.SparqlGuardException("The final answer does not follow the schema: " + String.join("; ", problems));
        return JSON_MAPPER.convertValue(node, AgentAnswer.class);
    }

    private boolean exists(String iri) {
        try {
            return rdfEntityService.entityExists(SimpleValueFactory.getInstance().createIRI(iri));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** Checks an answer before it is shown; throws a GuardException the model can act upon. */
    private SparqlGuard.CheckedSparql validate(AgentAnswer o, IRI internalGraph) {
        if ("CLARIFY".equals(o.queryType)) {
            if ("ENTITY".equals(o.clarifyKind)) {
                for (String iri : o.candidateIris) {
                    if (!exists(iri)) throw new SparqlGuard.SparqlGuardException("Candidate <" + iri + "> does not exist: give only IRIs found with search_entities.");
                }
            } else if ("ENCODING".equals(o.clarifyKind)) {
                if (o.encodingOptions.isEmpty()) throw new SparqlGuard.SparqlGuardException("An ENCODING clarify needs at least one option.");
            } else {
                throw new SparqlGuard.SparqlGuardException("A CLARIFY answer needs clarifyKind ENTITY or ENCODING.");
            }
            return new SparqlGuard.CheckedSparql();
        }
        if (o.sparql == null || o.sparql.isBlank()) throw new SparqlGuard.SparqlGuardException("The query is empty.");
        SparqlGuard.CheckedSparql r = SparqlGuard.check(o.sparql, o.queryType, internalGraph, this::exists);

        Set<String> declared = new LinkedHashSet<>();
        for (AgentAnswer.NewEntity ne : o.newEntities) {
            if (ne.typeIri == null || ne.typeIri.isBlank()) throw new SparqlGuard.SparqlGuardException("newEntities: " + ne.placeholder + " has no typeIri.");
            declared.add(ne.placeholder);
        }
        for (String used : r.placeholdersUsed) {
            if (!declared.contains(used)) throw new SparqlGuard.SparqlGuardException("<" + used + "> is used in the query but not listed in newEntities.");
        }
        for (String d : declared) {
            if (!r.placeholdersUsed.contains(d)) throw new SparqlGuard.SparqlGuardException(d + " is listed in newEntities but not used in the query.");
        }
        return r;
    }

    /** Mints the IRIs of new entities and builds the answer. */
    private QuestionProposalDto finish(AgentAnswer o, SparqlGuard.CheckedSparql checked, QuestionProposalDto dto) {
        dto.proposalKind = o.queryType;
        dto.explanation = o.explanation;

        if ("CLARIFY".equals(o.queryType)) {
            dto.clarificationKind = o.clarifyKind;
            for (String iri : o.candidateIris) {
                CandidateEntityDto m = rdfEntityService.candidateEntityOf(SimpleValueFactory.getInstance().createIRI(iri));
                if (m != null) dto.candidateEntities.add(m);
            }
            for (AgentAnswer.EncodingOption opt : o.encodingOptions) {
                EncodingOptionDto e = new EncodingOptionDto();
                e.id = opt.id;
                e.label = opt.label;
                e.description = opt.description;
                e.basis = opt.basis;
                e.exampleTriple = opt.exampleTriple;
                e.statement = opt.statement;
                dto.encodingOptions.add(e);
            }
            return dto;
        }

        String sparql = o.sparql;
        Map<String, String> minted = new LinkedHashMap<>();
        for (AgentAnswer.NewEntity ne : o.newEntities) {
            String iri = rdfEntityService.mintNewEntityIri(ne.typeIri).stringValue();
            minted.put(ne.placeholder, iri);
            sparql = sparql.replace("<" + ne.placeholder + ">", "<" + iri + ">");
            dto.createdEntityIris.add(iri);
        }
        dto.sparql = sparql;

        String target = o.targetEntityIri == null ? "" : o.targetEntityIri.trim();
        if (minted.containsKey(target)) target = minted.get(target);
        if ("UPDATE".equals(o.queryType)) {
            boolean written = checked.writtenSubjects.contains(o.targetEntityIri) || minted.containsValue(target);
            if (!written) {
                // the target must be something the update actually writes
                target = !dto.createdEntityIris.isEmpty() ? dto.createdEntityIris.get(0)
                        : checked.writtenSubjects.stream().filter(s -> !s.startsWith(QuestionHistoryService.PLACEHOLDER_PREFIX)).findFirst().orElse("");
            }
        } else if (!target.isEmpty() && !exists(target)) {
            target = "";
        }
        dto.targetEntityIri = target.isEmpty() ? null : target;
        return dto;
    }
}
