package fr.cnrs.lacito.fieldarchive.services.question.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.core.JsonValue;
import com.openai.errors.*;
import com.openai.models.Reasoning;
import com.openai.models.ReasoningEffort;
import com.openai.models.responses.*;
import fr.cnrs.lacito.fieldarchive.dtos.AgentStatusDto;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.services.question.ApiKeyStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.*;

/**
 * ChatGPT, through the OpenAI Responses API. Stateless: {@code store: false}, and the encrypted
 * reasoning items are sent back with the rest of the transcript on every turn.
 * {@link LocalModelAgent} reuses this class against Ollama's OpenAI-compatible endpoint.
 */
@Component
@Primary
public class OpenAiAgent implements LlmAgent {

    protected static final ObjectMapper JSON_MAPPER = new ObjectMapper();
    protected static final String SUBMIT_ANSWER_TOOL_NAME = "submit_answer";

    protected final ApiKeyStore apiKeyStore;
    protected final String model;
    protected final long maxOutputTokens;
    protected final int totalTimeoutSeconds;

    private OpenAIClient cachedClient;
    private String apiKeyOfCachedClient;

    public OpenAiAgent(ApiKeyStore apiKeyStore,
                          @Value("${fieldarchive.nlquery.openai.model:gpt-6-astra}") String model,
                          @Value("${fieldarchive.nlquery.max-output-tokens:16000}") long maxOutputTokens,
                          @Value("${fieldarchive.nlquery.total-timeout-seconds:180}") int totalTimeoutSeconds) {
        this.apiKeyStore = apiKeyStore;
        this.model = model;
        this.maxOutputTokens = maxOutputTokens;
        this.totalTimeoutSeconds = totalTimeoutSeconds;
    }

    @Override public String id() { return "openai"; }
    @Override public String apiKeyEnvironmentVariable() { return "OPENAI_API_KEY"; }
    @Override public String label() { return "ChatGPT (OpenAI)"; }
    @Override public String model() { return model; }
    @Override public ContextBudget contextBudget() { return ContextBudget.FULL; }
    @Override public int totalTimeoutSeconds() { return totalTimeoutSeconds; }

    /** The local variant: no strict schemas, final answer through a tool, no reasoning options. */
    protected boolean isLocalModel() { return false; }

    protected String agentShortName() { return "ChatGPT"; }

    @Override
    public AgentStatusDto status() {
        AgentStatusDto agentStatus = new AgentStatusDto();
        agentStatus.agentId = id();
        agentStatus.label = label();
        agentStatus.model = model;
        agentStatus.isFree = false;
        agentStatus.apiKeySource = apiKeyStore.apiKeySourceOf(id(), apiKeyEnvironmentVariable());
        agentStatus.isAvailable = agentStatus.apiKeySource != null;
        agentStatus.unavailabilityReason = agentStatus.isAvailable ? null : "No OpenAI API key";
        return agentStatus;
    }

    protected synchronized OpenAIClient clientForCurrentApiKey() {
        String apiKey = apiKeyStore.apiKeyOf(id(), apiKeyEnvironmentVariable()).orElseThrow(() -> new BadRequestException("ChatGPT: no OpenAI API key is set."));
        if (cachedClient == null || !apiKey.equals(apiKeyOfCachedClient)) {
            cachedClient = OpenAIOkHttpClient.builder().apiKey(apiKey).timeout(Duration.ofMinutes(5)).maxRetries(2).build();
            apiKeyOfCachedClient = apiKey;
        }
        return cachedClient;
    }

    @Override
    public void validateApiKey(String apiKey) {
        try {
            OpenAIOkHttpClient.builder().apiKey(apiKey).build().models().list();
        } catch (RuntimeException e) {
            throw toReadableBadRequestException(e);
        }
    }

    protected BadRequestException toReadableBadRequestException(RuntimeException failure) {
        String agentShortName = agentShortName();
        if (failure instanceof UnauthorizedException || failure instanceof PermissionDeniedException) {
            return new BadRequestException(agentShortName + ": the API key was refused. Check it, or try another agent.");
        }
        if (failure instanceof RateLimitException) {
            return new BadRequestException(agentShortName + ": rate limit or quota reached (on OpenAI this is also the error of an account without credit). Try again later, or try another agent.");
        }
        if (failure instanceof OpenAIServiceException serviceException) {
            if (serviceException.statusCode() >= 500) return new BadRequestException(agentShortName + ": the service is unavailable right now. Try again, or try another agent.");
            return new BadRequestException(agentShortName + ": the request was rejected (" + serviceException.statusCode() + "): " + serviceException.getMessage());
        }
        if (failure instanceof OpenAIIoException) {
            return new BadRequestException(agentShortName + ": cannot reach the service (network or timeout). Try again, or try another agent.");
        }
        return new BadRequestException(agentShortName + ": " + failure.getMessage());
    }

    @SuppressWarnings("unchecked")
    protected static Map<String, JsonValue> asJsonValues(JsonNode schemaNode) {
        Map<String, Object> valueByName = JSON_MAPPER.convertValue(schemaNode, Map.class);
        Map<String, JsonValue> jsonValueByName = new LinkedHashMap<>();
        valueByName.forEach((name, value) -> jsonValueByName.put(name, JsonValue.from(value)));
        return jsonValueByName;
    }

    private FunctionTool functionToolOf(String toolName, String description, JsonNode parametersSchema) {
        FunctionTool.Builder toolBuilder = FunctionTool.builder()
                .name(toolName)
                .description(description)
                .parameters(FunctionTool.Parameters.builder().putAllAdditionalProperties(asJsonValues(parametersSchema)).build());
        toolBuilder.strict(!isLocalModel());
        return toolBuilder.build();
    }

    @Override
    public AgentSession startSession(AgentRequest agentRequest) {
        List<FunctionTool> functionTools = new ArrayList<>();
        for (ToolSpec toolSpec : agentRequest.toolSpecs()) functionTools.add(functionToolOf(toolSpec.toolName(), toolSpec.description(), toolSpec.parametersSchema()));
        if (isLocalModel()) {
            // Structured output is not guaranteed through Ollama's compatibility API: the final answer is a tool call.
            functionTools.add(functionToolOf(SUBMIT_ANSWER_TOOL_NAME,
                    "Give your final answer. Call this exactly once, when you are done looking things up.",
                    agentRequest.outputSchema()));
        }
        String instructions = agentRequest.staticSystemPart() + "\n\n" + agentRequest.projectSystemPart();
        List<ResponseInputItem> transcript = new ArrayList<>();
        transcript.add(userInputItem(agentRequest.userMessage()));
        OpenAIClient openAiClient = clientForCurrentApiKey();

        ResponseTextConfig textConfig = isLocalModel() ? null : ResponseTextConfig.builder()
                .format(ResponseFormatTextJsonSchemaConfig.builder()
                        .name("nl_query_answer")
                        .schema(ResponseFormatTextJsonSchemaConfig.Schema.builder()
                                .putAllAdditionalProperties(asJsonValues(agentRequest.outputSchema())).build())
                        .strict(true)
                        .build())
                .build();

        return new AgentSession() {
            @Override
            public AgentTurn nextTurn() {
                ResponseCreateParams.Builder requestBuilder = ResponseCreateParams.builder()
                        .model(model)
                        .instructions(instructions)
                        .inputOfResponse(transcript)
                        .maxOutputTokens(maxOutputTokens)
                        .parallelToolCalls(true);
                functionTools.forEach(requestBuilder::addTool);
                if (!isLocalModel()) {
                    requestBuilder.text(textConfig)
                            .reasoning(Reasoning.builder().effort(ReasoningEffort.MEDIUM).build())
                            .store(false)
                            .addInclude(ResponseIncludable.REASONING_ENCRYPTED_CONTENT)
                            .promptCacheKey(agentRequest.promptCacheKey());
                }
                Response response;
                try {
                    response = openAiClient.responses().create(requestBuilder.build());
                } catch (RuntimeException e) {
                    throw toReadableBadRequestException(e);
                }

                List<ToolCall> toolCalls = new ArrayList<>();
                String submittedAnswerJson = null;
                StringBuilder text = new StringBuilder();
                boolean isRefused = false;
                for (ResponseOutputItem outputItem : response.output()) {
                    // Append every item unchanged (reasoning included), the transcript is re-sent in full.
                    if (outputItem.isReasoning()) {
                        transcript.add(ResponseInputItem.ofReasoning(outputItem.reasoning().get()));
                    } else if (outputItem.isFunctionCall()) {
                        ResponseFunctionToolCall functionCall = outputItem.functionCall().get();
                        transcript.add(ResponseInputItem.ofFunctionCall(functionCall));
                        if (isLocalModel() && SUBMIT_ANSWER_TOOL_NAME.equals(functionCall.name())) submittedAnswerJson = functionCall.arguments();
                        else toolCalls.add(new ToolCall(functionCall.callId(), functionCall.name(), functionCall.arguments()));
                    } else if (outputItem.isMessage()) {
                        ResponseOutputMessage outputMessage = outputItem.message().get();
                        transcript.add(ResponseInputItem.ofResponseOutputMessage(outputMessage));
                        for (ResponseOutputMessage.Content contentPart : outputMessage.content()) {
                            contentPart.outputText().ifPresent(outputText -> text.append(outputText.text()));
                            if (contentPart.refusal().isPresent()) isRefused = true;
                        }
                    }
                }
                String tokenUsageSummary = response.usage().map(responseUsage -> "in=" + responseUsage.inputTokens() + " out=" + responseUsage.outputTokens()
                        + " cached=" + responseUsage.inputTokensDetails().cachedTokens()).orElse("");

                if (submittedAnswerJson != null) return new AgentTurn(AgentTurnKind.FINAL, List.of(), submittedAnswerJson, tokenUsageSummary);
                if (!toolCalls.isEmpty()) return new AgentTurn(AgentTurnKind.TOOL_CALLS, toolCalls, null, tokenUsageSummary);
                if (isRefused) return new AgentTurn(AgentTurnKind.REFUSED, List.of(), null, tokenUsageSummary);
                if (response.status().map(ResponseStatus.INCOMPLETE::equals).orElse(false)) {
                    return new AgentTurn(AgentTurnKind.TRUNCATED, List.of(), null, tokenUsageSummary);
                }
                return new AgentTurn(AgentTurnKind.FINAL, List.of(), text.toString(), tokenUsageSummary);
            }

            @Override
            public void addToolResults(List<ToolResult> toolResults) {
                for (ToolResult toolResult : toolResults) {
                    String toolOutputJson = toolResult.isError() ? toolErrorJson(toolResult.content()) : toolResult.content();
                    transcript.add(ResponseInputItem.ofFunctionCallOutput(ResponseInputItem.FunctionCallOutput.builder()
                            .callId(toolResult.callId())
                            .output(toolOutputJson)
                            .build()));
                }
            }

            @Override
            public void addUserMessage(String text) {
                transcript.add(userInputItem(text));
            }
        };
    }

    private static String toolErrorJson(String errorMessage) {
        try {
            return JSON_MAPPER.writeValueAsString(Map.of("error", errorMessage));
        } catch (Exception e) {
            return "{\"error\":\"tool failed\"}";
        }
    }

    private static ResponseInputItem userInputItem(String messageText) {
        return ResponseInputItem.ofEasyInputMessage(EasyInputMessage.builder()
                .role(EasyInputMessage.Role.USER)
                .content(messageText)
                .build());
    }
}
