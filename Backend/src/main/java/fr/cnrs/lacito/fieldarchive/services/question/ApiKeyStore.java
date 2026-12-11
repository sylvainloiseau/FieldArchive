package fr.cnrs.lacito.fieldarchive.services.question;

import fr.cnrs.lacito.fieldarchive.dtos.ApiKeySource;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import fr.cnrs.lacito.fieldarchive.utils.ApplicationConfigurationDirectory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * API keys of the paid agents. An environment variable wins; otherwise the key saved from the
 * dialog in {@code $FIELD_ARCHIVE_DATA/settings/llm-keys.json} (outside {@code projects/}, so it
 * is never part of an export or a backup). A packaged app started from the Dock or the Start
 * menu does not see the shell's environment, which is why the file exists.
 */
@Component
public class ApiKeyStore {

    public static final String FILE_NAME = "llm-keys.json";
    private static final Map<String, String> ENVIRONMENT_VARIABLE_BY_AGENT_ID = Map.of(
            "claude", "ANTHROPIC_API_KEY",
            "openai", "OPENAI_API_KEY");

    private final ApplicationConfigurationDirectory applicationConfigurationDirectory;
    private static final ObjectMapper JSON_MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public ApiKeyStore(ApplicationConfigurationDirectory applicationConfigurationDirectory) {
        this.applicationConfigurationDirectory = applicationConfigurationDirectory;
    }

    private Path savedApiKeysFile() {
        return applicationConfigurationDirectory.settingsDirectory().resolve(FILE_NAME);
    }

    public Optional<String> apiKeyOf(String agentId) {
        String apiKeyFromEnvironment = apiKeyFromEnvironmentOf(agentId);
        if (apiKeyFromEnvironment != null) return Optional.of(apiKeyFromEnvironment);
        String savedApiKey = readSavedApiKeyByAgentId().get(agentId);
        return savedApiKey == null || savedApiKey.isBlank() ? Optional.empty() : Optional.of(savedApiKey);
    }

    /** Where the key of an agent comes from; null when it has none. */
    public ApiKeySource apiKeySourceOf(String agentId) {
        if (apiKeyFromEnvironmentOf(agentId) != null) return ApiKeySource.ENVIRONMENT;
        String savedApiKey = readSavedApiKeyByAgentId().get(agentId);
        return savedApiKey == null || savedApiKey.isBlank() ? null : ApiKeySource.SETTINGS;
    }

    private String apiKeyFromEnvironmentOf(String agentId) {
        String environmentVariable = ENVIRONMENT_VARIABLE_BY_AGENT_ID.get(agentId);
        String environmentValue = environmentVariable == null ? null : System.getenv(environmentVariable);
        return environmentValue == null || environmentValue.isBlank() ? null : environmentValue.trim();
    }

    private synchronized Map<String, String> readSavedApiKeyByAgentId() {
        Path savedApiKeysFile = savedApiKeysFile();
        if (!Files.exists(savedApiKeysFile)) return new LinkedHashMap<>();
        try {
            return JSON_MAPPER.readValue(savedApiKeysFile.toFile(), new TypeReference<LinkedHashMap<String, String>>() {});
        } catch (IOException e) {
            System.err.println("WARNING: unreadable " + savedApiKeysFile + ": " + e.getMessage());
            return new LinkedHashMap<>();
        }
    }

    public synchronized void saveApiKey(String agentId, String apiKey) {
        Map<String, String> savedApiKeyByAgentId = readSavedApiKeyByAgentId();
        savedApiKeyByAgentId.put(agentId, apiKey.trim());
        writeSavedApiKeyByAgentId(savedApiKeyByAgentId);
    }

    public synchronized void deleteSavedApiKey(String agentId) {
        Map<String, String> savedApiKeyByAgentId = readSavedApiKeyByAgentId();
        if (savedApiKeyByAgentId.remove(agentId) != null) writeSavedApiKeyByAgentId(savedApiKeyByAgentId);
    }

    private void writeSavedApiKeyByAgentId(Map<String, String> savedApiKeyByAgentId) {
        Path savedApiKeysFile = savedApiKeysFile();
        try {
            Files.createDirectories(savedApiKeysFile.getParent());
            Path temporaryFile = savedApiKeysFile.resolveSibling(FILE_NAME + ".tmp");
            JSON_MAPPER.writeValue(temporaryFile.toFile(), savedApiKeyByAgentId);
            try {
                Files.setPosixFilePermissions(temporaryFile, PosixFilePermissions.fromString("rw-------"));
            } catch (UnsupportedOperationException | IOException ignored) {
                // not a POSIX filesystem (Windows): the user's profile folder is already private
            }
            Files.move(temporaryFile, savedApiKeysFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot write " + savedApiKeysFile + ": " + e.getMessage(), e);
        }
    }
}
