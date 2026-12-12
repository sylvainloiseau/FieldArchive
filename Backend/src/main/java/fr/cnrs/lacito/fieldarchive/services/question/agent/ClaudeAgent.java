package fr.cnrs.lacito.fieldarchive.services.question.agent;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.*;
import com.anthropic.models.messages.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import fr.cnrs.lacito.fieldarchive.dtos.AgentStatusDto;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.services.question.ApiKeyStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.*;

/** Claude, through the Anthropic Messages API. */
@Component
public class ClaudeAgent implements LlmAgent {

    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

    private final ApiKeyStore apiKeyStore;
    private final String model;
    private final long maxOutputTokens;
    private final int totalTimeoutSeconds;
    private final boolean isServerSideFallbackEnabled;

    private AnthropicClient cachedClient;
    private String apiKeyOfCachedClient;

    public ClaudeAgent(ApiKeyStore apiKeyStore,
                          @Value("${fieldarchive.nlquery.claude.model:claude-opus-5-5}") String model,
                          @Value("${fieldarchive.nlquery.max-output-tokens:16000}") long maxOutputTokens,
                          @Value("${fieldarchive.nlquery.total-timeout-seconds:180}") int totalTimeoutSeconds,
                          @Value("${fieldarchive.nlquery.claude.fallbacks:true}") boolean isServerSideFallbackEnabled) {
        this.apiKeyStore = apiKeyStore;
        this.model = model;
        this.maxOutputTokens = maxOutputTokens;
        this.totalTimeoutSeconds = totalTimeoutSeconds;
        this.isServerSideFallbackEnabled = isServerSideFallbackEnabled;
    }

    @Override public String id() { return "claude"; }
    @Override public String apiKeyEnvironmentVariable() { return "ANTHROPIC_API_KEY"; }
    @Override public String label() { return "Claude (Anthropic)"; }
    @Override public String model() { return model; }
    @Override public ContextBudget contextBudget() { return ContextBudget.FULL; }
    @Override public int totalTimeoutSeconds() { return totalTimeoutSeconds; }

    @Override
    public AgentStatusDto status() {
        AgentStatusDto agentStatus = new AgentStatusDto();
        agentStatus.agentId = id();
        agentStatus.label = label();
        agentStatus.model = model;
        agentStatus.isFree = false;
        agentStatus.apiKeySource = apiKeyStore.apiKeySourceOf(id(), apiKeyEnvironmentVariable());
        agentStatus.isAvailable = agentStatus.apiKeySource != null;
        agentStatus.unavailabilityReason = agentStatus.isAvailable ? null : "No Anthropic API key";
        return agentStatus;
    }

    private synchronized AnthropicClient clientForCurrentApiKey() {
        String apiKey = apiKeyStore.apiKeyOf(id(), apiKeyEnvironmentVariable()).orElseThrow(() -> new BadRequestException("Claude: no Anthropic API key is set."));
        if (cachedClient == null || !apiKey.equals(apiKeyOfCachedClient)) {
            cachedClient = buildClient(apiKey);
            apiKeyOfCachedClient = apiKey;
        }
        return cachedClient;
    }

    private static AnthropicClient buildClient(String apiKey) {
        return AnthropicOkHttpClient.builder().apiKey(apiKey).timeout(Duration.ofMinutes(5)).maxRetries(2).build();
    }

    @Override
    public void validateApiKey(String apiKey) {
        try {
            buildClient(apiKey).models().list();
        } catch (RuntimeException e) {
            throw toReadableBadRequestException(e);
        }
    }

    static BadRequestException toReadableBadRequestException(RuntimeException failure) {
        if (failure instanceof UnauthorizedException || failure instanceof PermissionDeniedException) {
            return new BadRequestException("Claude: the API key was refused. Check it, or try another agent.");
        }
        if (failure instanceof RateLimitException) {
            return new BadRequestException("Claude: rate limit or quota reached. Wait a moment, or try another agent.");
        }
        if (failure instanceof AnthropicServiceException serviceException) {
            if (serviceException.statusCode() >= 500) return new BadRequestException("Claude: the service is unavailable right now. Try again, or try another agent.");
            return new BadRequestException("Claude: the request was rejected (" + serviceException.statusCode() + "): " + serviceException.getMessage());
        }
        if (failure instanceof AnthropicIoException) {
            return new BadRequestException("Claude: cannot reach the Anthropic API (network). Check the connection, or try another agent.");
        }
        return new BadRequestException("Claude: " + failure.getMessage());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, JsonValue> asJsonValues(JsonNode schemaNode) {
        Map<String, Object> valueByName = JSON_MAPPER.convertValue(schemaNode, Map.class);
        Map<String, JsonValue> jsonValueByName = new LinkedHashMap<>();
        valueByName.forEach((name, value) -> jsonValueByName.put(name, JsonValue.from(value)));
        return jsonValueByName;
    }

    @Override
    public AgentSession startSession(AgentRequest agentRequest) {
        List<Tool> tools = new ArrayList<>();
        for (ToolSpec toolSpec : agentRequest.toolSpecs()) {
            JsonNode parametersSchema = toolSpec.parametersSchema();
            List<String> required = new ArrayList<>();
            parametersSchema.path("required").forEach(requiredProperty -> required.add(requiredProperty.asText()));
            Tool.InputSchema.Properties.Builder propertySchemas = Tool.InputSchema.Properties.builder();
            asJsonValues(parametersSchema.path("properties")).forEach(propertySchemas::putAdditionalProperty);
            tools.add(Tool.builder()
                    .name(toolSpec.toolName())
                    .description(toolSpec.description())
                    .inputSchema(Tool.InputSchema.builder()
                            .properties(propertySchemas.build())
                            .required(required)
                            .putAdditionalProperty("additionalProperties", JsonValue.from(false))
                            .build())
                    .strict(true)
                    .build());
        }
        OutputConfig outputConfig = OutputConfig.builder()
                .effort(OutputConfig.Effort.MEDIUM)
                .format(JsonOutputFormat.builder()
                        .schema(JsonOutputFormat.Schema.builder().putAllAdditionalProperties(asJsonValues(agentRequest.outputSchema())).build())
                        .build())
                .build();
        List<TextBlockParam> systemBlocks = List.of(
                TextBlockParam.builder().text(agentRequest.staticSystemPart()).cacheControl(CacheControlEphemeral.builder().build()).build(),
                TextBlockParam.builder().text(agentRequest.projectSystemPart()).build());

        List<MessageParam> messages = new ArrayList<>();
        messages.add(MessageParam.builder().role(MessageParam.Role.USER).content(agentRequest.userMessage()).build());
        AnthropicClient anthropicClient = clientForCurrentApiKey();

        return new AgentSession() {
            @Override
            public AgentTurn nextTurn() {
                MessageCreateParams.Builder requestParams = MessageCreateParams.builder()
                        .model(model)
                        .maxTokens(maxOutputTokens)
                        .systemOfTextBlockParams(systemBlocks)
                        .outputConfig(outputConfig)
                        .messages(messages);
                tools.forEach(requestParams::addTool);
                if (isServerSideFallbackEnabled) {
                    // Server-side refusal fallback: a declined request is re-run on a fallback model.
                    requestParams.putAdditionalHeader("anthropic-beta", "server-side-fallback-2026-07-01");
                    requestParams.putAdditionalBodyProperty("fallbacks", JsonValue.from("default"));
                }
                Message response;
                try {
                    response = anthropicClient.messages().create(requestParams.build());
                } catch (RuntimeException e) {
                    throw toReadableBadRequestException(e);
                }
                // Append unchanged: the thinking blocks must be passed back as they came.
                messages.add(response.toParam());

                Usage tokenUsage = response.usage();
                String tokenUsageSummary = "in=" + tokenUsage.inputTokens() + " out=" + tokenUsage.outputTokens()
                        + " cacheRead=" + tokenUsage.cacheReadInputTokens().orElse(0L)
                        + " cacheWrite=" + tokenUsage.cacheCreationInputTokens().orElse(0L);

                StopReason stopReason = response.stopReason().orElse(StopReason.END_TURN);
                if (StopReason.REFUSAL.equals(stopReason)) return new AgentTurn(AgentTurnKind.REFUSED, List.of(), null, tokenUsageSummary);
                if (StopReason.MAX_TOKENS.equals(stopReason) || StopReason.MODEL_CONTEXT_WINDOW_EXCEEDED.equals(stopReason)
                        || StopReason.PAUSE_TURN.equals(stopReason)) {
                    return new AgentTurn(AgentTurnKind.TRUNCATED, List.of(), null, tokenUsageSummary);
                }

                List<ToolCall> toolCalls = new ArrayList<>();
                StringBuilder text = new StringBuilder();
                for (ContentBlock block : response.content()) {
                    block.toolUse().ifPresent(toolUse -> {
                        String argumentsJson;
                        try {
                            argumentsJson = JSON_MAPPER.writeValueAsString(toolUse._input().convert(Object.class));
                        } catch (Exception serializationFailure) {
                            argumentsJson = "{}";
                        }
                        toolCalls.add(new ToolCall(toolUse.id(), toolUse.name(), argumentsJson));
                    });
                    block.text().ifPresent(textBlock -> text.append(textBlock.text()));
                }
                if (StopReason.TOOL_USE.equals(stopReason) && !toolCalls.isEmpty()) {
                    return new AgentTurn(AgentTurnKind.TOOL_CALLS, toolCalls, null, tokenUsageSummary);
                }
                return new AgentTurn(AgentTurnKind.FINAL, List.of(), text.toString(), tokenUsageSummary);
            }

            @Override
            public void addToolResults(List<ToolResult> toolResults) {
                List<ContentBlockParam> toolResultBlocks = new ArrayList<>();
                for (ToolResult toolResult : toolResults) {
                    toolResultBlocks.add(ContentBlockParam.ofToolResult(ToolResultBlockParam.builder()
                            .toolUseId(toolResult.callId())
                            .content(toolResult.content())
                            .isError(toolResult.isError())
                            .build()));
                }
                // All results of one turn in a single user message.
                messages.add(MessageParam.builder().role(MessageParam.Role.USER).contentOfBlockParams(toolResultBlocks).build());
            }

            @Override
            public void addUserMessage(String text) {
                messages.add(MessageParam.builder().role(MessageParam.Role.USER).content(text).build());
            }
        };
    }
}
