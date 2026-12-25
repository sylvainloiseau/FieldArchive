package fr.cnrs.lacito.fieldarchive.services;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import fr.cnrs.lacito.fieldarchive.dtos.ApplicationPreferencesDto;
import fr.cnrs.lacito.fieldarchive.dtos.UpdateApplicationPreferencesRequest;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.ServerErrorException;
import fr.cnrs.lacito.fieldarchive.utils.ApplicationConfigurationDirectory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * The application preferences, in {@code $FIELD_ARCHIVE_DATA/settings/application-preferences.json} (outside
 * {@code projects/}: never part of an export or a backup). A missing or unreadable file, or a missing or invalid
 * value, gives the default.
 */
@Service
public class ApplicationPreferencesService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ApplicationPreferencesService.class);

    public static final String FILE_NAME = "application-preferences.json";
    public static final int DEFAULT_MAXIMUM_DROP_DOWN_SIZE = 30;
    public static final int LARGEST_MAXIMUM_DROP_DOWN_SIZE = 10_000;

    private static final ObjectMapper JSON_MAPPER = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private final ApplicationConfigurationDirectory applicationConfigurationDirectory;

    public ApplicationPreferencesService(ApplicationConfigurationDirectory applicationConfigurationDirectory) {
        this.applicationConfigurationDirectory = applicationConfigurationDirectory;
    }

    private Path applicationPreferencesFile() {
        return applicationConfigurationDirectory.settingsDirectory().resolve(FILE_NAME);
    }

    public synchronized ApplicationPreferencesDto readApplicationPreferences() {
        Path applicationPreferencesFile = applicationPreferencesFile();
        int maximumDropDownSize = DEFAULT_MAXIMUM_DROP_DOWN_SIZE;
        if (Files.exists(applicationPreferencesFile)) {
            try {
                JsonNode storedPreferences = JSON_MAPPER.readTree(applicationPreferencesFile.toFile());
                JsonNode storedMaximumDropDownSize = storedPreferences == null ? null : storedPreferences.get("maximumDropDownSize");
                if (storedMaximumDropDownSize != null && storedMaximumDropDownSize.canConvertToInt()
                        && isValidMaximumDropDownSize(storedMaximumDropDownSize.intValue())) {
                    maximumDropDownSize = storedMaximumDropDownSize.intValue();
                } else if (storedMaximumDropDownSize != null) {
                    LOGGER.warn("{}: invalid maximumDropDownSize {}, the default ({}) is used", applicationPreferencesFile,
                            storedMaximumDropDownSize, DEFAULT_MAXIMUM_DROP_DOWN_SIZE);
                }
            } catch (IOException e) {
                LOGGER.warn("Unreadable {}, the default preferences are used: {}", applicationPreferencesFile, e.getMessage());
            }
        }
        return new ApplicationPreferencesDto(maximumDropDownSize);
    }

    public synchronized ApplicationPreferencesDto updateApplicationPreferences(UpdateApplicationPreferencesRequest request) {
        if (request == null) throw new BadRequestException("The request body is missing.");
        ApplicationPreferencesDto currentPreferences = readApplicationPreferences();
        int maximumDropDownSize = currentPreferences.maximumDropDownSize();
        if (request.maximumDropDownSize() != null) {
            if (!isValidMaximumDropDownSize(request.maximumDropDownSize())) {
                throw new BadRequestException("The maximum drop-down size must be between 1 and " + LARGEST_MAXIMUM_DROP_DOWN_SIZE + ".");
            }
            maximumDropDownSize = request.maximumDropDownSize();
        }
        ApplicationPreferencesDto updatedPreferences = new ApplicationPreferencesDto(maximumDropDownSize);
        writeApplicationPreferences(updatedPreferences);
        return updatedPreferences;
    }

    private static boolean isValidMaximumDropDownSize(int maximumDropDownSize) {
        return maximumDropDownSize >= 1 && maximumDropDownSize <= LARGEST_MAXIMUM_DROP_DOWN_SIZE;
    }

    private void writeApplicationPreferences(ApplicationPreferencesDto applicationPreferences) {
        Path applicationPreferencesFile = applicationPreferencesFile();
        try {
            Files.createDirectories(applicationPreferencesFile.getParent());
            Path temporaryFile = applicationPreferencesFile.resolveSibling(FILE_NAME + ".tmp");
            JSON_MAPPER.writeValue(temporaryFile.toFile(), applicationPreferences);
            Files.move(temporaryFile, applicationPreferencesFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new ServerErrorException("Cannot write " + applicationPreferencesFile + ": " + e.getMessage(), e);
        }
    }
}
