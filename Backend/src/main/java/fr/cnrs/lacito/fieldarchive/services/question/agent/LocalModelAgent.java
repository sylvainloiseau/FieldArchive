package fr.cnrs.lacito.fieldarchive.services.question.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import fr.cnrs.lacito.fieldarchive.dtos.AgentStatusDto;
import fr.cnrs.lacito.fieldarchive.services.question.ApiKeyStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * A model running on the user's computer through Ollama's OpenAI-compatible API. Free, no key,
 * and no project data leaves the machine; slower and less reliable than the paid agents.
 */
@Component
public class LocalModelAgent extends OpenAiAgent {

    private final String baseUrl;
    private final String localModelName;
    private final int requestTimeoutSeconds;
    private final int translationTimeoutSeconds;
    private OpenAIClient cachedOllamaClient;

    public LocalModelAgent(ApiKeyStore apiKeyStore,
                         @Value("${fieldarchive.nlquery.local.base-url:http://localhost:11434/v1}") String baseUrl,
                         @Value("${fieldarchive.nlquery.local.model:gpt-oss:20b}") String localModelName,
                         @Value("${fieldarchive.nlquery.max-output-tokens:16000}") long maxOutputTokens,
                         @Value("${fieldarchive.nlquery.local.timeout-seconds:300}") int requestTimeoutSeconds,
                         @Value("${fieldarchive.nlquery.local.total-timeout-seconds:900}") int translationTimeoutSeconds) {
        super(apiKeyStore, localModelName, maxOutputTokens, translationTimeoutSeconds);
        this.baseUrl = baseUrl;
        this.localModelName = localModelName;
        this.requestTimeoutSeconds = requestTimeoutSeconds;
        this.translationTimeoutSeconds = translationTimeoutSeconds;
    }

    @Override public String id() { return "local"; }
    @Override public String apiKeyEnvironmentVariable() { return null; } // Ollama needs no key
    @Override public String label() { return "Local model (Ollama)"; }
    @Override public String model() { return localModelName; }
    @Override public ContextBudget contextBudget() { return ContextBudget.COMPACT; }
    @Override public int totalTimeoutSeconds() { return translationTimeoutSeconds; }
    @Override protected boolean isLocalModel() { return true; }
    @Override protected String agentShortName() { return "Local model"; }

    @Override
    protected synchronized OpenAIClient clientForCurrentApiKey() {
        if (cachedOllamaClient == null) {
            cachedOllamaClient = OpenAIOkHttpClient.builder()
                    .baseUrl(baseUrl)
                    .apiKey("ollama") // required by the client, ignored by Ollama
                    .timeout(Duration.ofSeconds(requestTimeoutSeconds))
                    .maxRetries(0)
                    .build();
        }
        return cachedOllamaClient;
    }

    @Override
    public void validateApiKey(String apiKey) {
        throw new UnsupportedOperationException("The local model does not use an API key");
    }

    private String ollamaRootUrl() {
        String rootUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        return rootUrl.endsWith("/v1") ? rootUrl.substring(0, rootUrl.length() - 3) : rootUrl;
    }

    @Override
    public AgentStatusDto status() {
        AgentStatusDto agentStatus = new AgentStatusDto();
        agentStatus.agentId = id();
        agentStatus.label = label();
        agentStatus.model = localModelName;
        agentStatus.isFree = true;
        agentStatus.apiKeySource = null;
        try {
            HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
            HttpResponse<String> tagsResponse = httpClient.send(HttpRequest.newBuilder(URI.create(ollamaRootUrl() + "/api/tags"))
                    .timeout(Duration.ofSeconds(2)).GET().build(), HttpResponse.BodyHandlers.ofString());
            JsonNode installedModels = JSON_MAPPER.readTree(tagsResponse.body());
            boolean isModelInstalled = false;
            for (JsonNode installedModel : installedModels.path("models")) {
                String installedModelName = installedModel.path("name").asText("");
                if (installedModelName.equals(localModelName) || installedModelName.equals(localModelName + ":latest")) isModelInstalled = true;
            }
            agentStatus.isAvailable = isModelInstalled;
            agentStatus.unavailabilityReason = isModelInstalled ? null
                    : "Model " + localModelName + " is not installed: run `ollama pull " + localModelName + "`";
        } catch (Exception e) {
            agentStatus.isAvailable = false;
            agentStatus.unavailabilityReason = "Ollama is not running (install it from ollama.com)";
        }
        return agentStatus;
    }
}
