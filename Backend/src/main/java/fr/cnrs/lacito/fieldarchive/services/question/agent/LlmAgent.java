package fr.cnrs.lacito.fieldarchive.services.question.agent;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

/**
 * An LLM agent driven by the provider-neutral loop of {@code QuestionTranslationService}. Implementations
 * are the only classes that import an SDK.
 */
public interface LlmAgent extends Agent {

    enum ContextBudget { FULL, COMPACT }

    ContextBudget contextBudget();

    /** Maximum duration, in seconds, of a whole translation with this provider. */
    int totalTimeoutSeconds();

    AgentSession startSession(AgentRequest request);

    /**
     * The environment variable holding this agent's API key ({@code ANTHROPIC_API_KEY}…), or null
     * for an agent that needs no key. Only an agent with one accepts a key saved from the dialog.
     */
    default String apiKeyEnvironmentVariable() {
        return null;
    }

    /** For providers that need an API key: check it with a cheap authenticated call; throws a readable error when refused. */
    default void validateApiKey(String apiKey) {
        throw new UnsupportedOperationException(id() + " does not use an API key");
    }

    record ToolSpec(String toolName, String description, JsonNode parametersSchema) {}

    record AgentRequest(String staticSystemPart, String projectSystemPart, String userMessage,
                        List<ToolSpec> toolSpecs, JsonNode outputSchema, String promptCacheKey) {}

    record ToolCall(String callId, String toolName, String argumentsJson) {}

    record ToolResult(String callId, String content, boolean isError) {}

    enum AgentTurnKind { TOOL_CALLS, FINAL, REFUSED, TRUNCATED }

    record AgentTurn(AgentTurnKind kind, List<ToolCall> toolCalls, String finalAnswerJson, String tokenUsageSummary) {}

    /** Holds the provider-native transcript, so reasoning state is kept between turns. */
    interface AgentSession {
        AgentTurn nextTurn();
        void addToolResults(List<ToolResult> results);
        void addUserMessage(String text);
    }
}
