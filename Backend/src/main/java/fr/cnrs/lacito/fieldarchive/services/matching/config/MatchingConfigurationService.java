package fr.cnrs.lacito.fieldarchive.services.matching.config;

import fr.cnrs.lacito.fieldarchive.utils.BackedUpProjectFile;
import fr.cnrs.lacito.fieldarchive.dtos.matching.ConfigurationOrigin;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingConfigurationDto;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingConfigurationEnvelopeDto;
import fr.cnrs.lacito.fieldarchive.dtos.matching.ValidationReportDto;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.InvalidMatchingConfigurationException;
import fr.cnrs.lacito.fieldarchive.utils.ApplicationConfigurationDirectory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Objects;

/**
 * The matching configuration of the open project: {@code <project dir>/matching-configuration.json}
 * when it exists, else the bundled default. Cached, and reloaded when the file's modification
 * time changes, so a hand edit is picked up without a restart.
 */
@Service
public class MatchingConfigurationService implements BackedUpProjectFile {

    public static final String FILE_NAME = "matching-configuration.json";
    public static final String DEFAULT_RESOURCE = "matching/default-matching-configuration.json";

    private final ApplicationConfigurationDirectory applicationConfigurationDirectory;
    private MatchingConfigurationDto defaultConfigurationDto;

    private String cachedProjectName;
    private FileTime cachedFileModifiedTime;
    private MatchingConfigurationDto cachedConfigurationDto;
    private CompiledMatchingConfiguration cachedCompiledConfiguration;

    public MatchingConfigurationService(ApplicationConfigurationDirectory applicationConfigurationDirectory) {
        this.applicationConfigurationDirectory = applicationConfigurationDirectory;
    }

    // =========================
    //  Reading
    // =========================

    /** The bundled default (a fresh copy). */
    public synchronized MatchingConfigurationDto defaultConfigurationDto() {
        if (defaultConfigurationDto == null) {
            try (InputStream defaultStream = new ClassPathResource(DEFAULT_RESOURCE).getInputStream()) {
                defaultConfigurationDto = MatchingConfigurationLoader.parse(new String(defaultStream.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException unreadable) {
                throw new IllegalStateException("Cannot read " + DEFAULT_RESOURCE + ": " + unreadable.getMessage(), unreadable);
            }
        }
        return MatchingConfigurationLoader.deepCopy(defaultConfigurationDto);
    }

    public Path configurationFileOf(String projectName) {
        return applicationConfigurationDirectory.projectDirectoryOf(projectName).resolve(FILE_NAME);
    }

    // =========================
    //  Backups
    // =========================

    @Override
    public String fileName() {
        return FILE_NAME;
    }

    @Override
    public synchronized byte[] rawBytesOrNull(String projectName) throws IOException {
        Path configurationFile = configurationFileOf(projectName);
        return Files.exists(configurationFile) ? Files.readAllBytes(configurationFile) : null;
    }

    @Override
    public synchronized void restoreFromBackup(String projectName, byte[] fileBytes) throws IOException {
        BackedUpProjectFile.writeAtomically(configurationFileOf(projectName), fileBytes);
        cachedProjectName = null; // read again at the next use
    }

    /** PROJECT when the project has its own file, else DEFAULT. */
    public ConfigurationOrigin currentConfigurationOrigin() {
        return Files.exists(configurationFileOf(requireOpenProjectName())) ? ConfigurationOrigin.PROJECT : ConfigurationOrigin.DEFAULT;
    }

    /**
     * The configuration as written (full form), whether valid or not.
     *
     * @throws BadRequestException when the project file is not readable JSON
     */
    public synchronized MatchingConfigurationDto currentConfigurationDto() {
        String projectName = requireOpenProjectName();
        Path configurationFile = configurationFileOf(projectName);
        if (!Files.exists(configurationFile)) return defaultConfigurationDto();
        try {
            FileTime fileModifiedTime = Files.getLastModifiedTime(configurationFile);
            if (!projectName.equals(cachedProjectName) || !Objects.equals(fileModifiedTime, cachedFileModifiedTime) || cachedConfigurationDto == null) {
                cachedConfigurationDto = MatchingConfigurationLoader.parse(Files.readString(configurationFile, StandardCharsets.UTF_8));
                cachedProjectName = projectName;
                cachedFileModifiedTime = fileModifiedTime;
            }
            return MatchingConfigurationLoader.deepCopy(cachedConfigurationDto);
        } catch (IOException | IllegalArgumentException unreadable) {
            throw new BadRequestException("The project's " + FILE_NAME + " cannot be read (" + unreadable.getMessage()
                    + "). Fix or reset it in the matching settings.");
        }
    }

    /**
     * The configuration the algorithm uses.
     *
     * @throws InvalidMatchingConfigurationException when the project configuration has errors
     */
    public CompiledMatchingConfiguration compiledCurrentConfiguration() {
        MatchingConfigurationDto configurationDto = currentConfigurationDto();
        ValidationReportDto validationReport = MatchingConfigurationValidator.validate(configurationDto, null);
        if (validationReport.hasErrors()) {
            throw new InvalidMatchingConfigurationException(
                    "The project's matching configuration has errors; fix them in the matching settings.", validationReport);
        }
        String configurationHash = MatchingConfigurationLoader.configurationHashOf(configurationDto);
        synchronized (this) {
            // the same object while the configuration is unchanged: caches keyed by it stay valid
            if (cachedCompiledConfiguration == null || !cachedCompiledConfiguration.configurationHash().equals(configurationHash)) cachedCompiledConfiguration = MatchingConfigurationLoader.compile(configurationDto);
            return cachedCompiledConfiguration;
        }
    }

    public MatchingConfigurationEnvelopeDto toEnvelopeDto(MatchingConfigurationDto configurationDto, ConfigurationOrigin configurationOrigin,
                                                     MatchingConfigurationValidator.ProjectVocabulary projectVocabulary) {
        MatchingConfigurationEnvelopeDto invalidConfiguration = new MatchingConfigurationEnvelopeDto();
        invalidConfiguration.configuration = configurationDto;
        invalidConfiguration.origin = configurationOrigin;
        invalidConfiguration.configurationHash = MatchingConfigurationLoader.configurationHashOf(configurationDto);
        invalidConfiguration.validation = MatchingConfigurationValidator.validate(configurationDto, projectVocabulary);
        return invalidConfiguration;
    }

    // =========================
    //  Writing
    // =========================

    /** Validates and writes the project file. @throws InvalidMatchingConfigurationException on errors */
    public synchronized MatchingConfigurationDto saveConfiguration(MatchingConfigurationDto configurationDto) {
        MatchingConfigurationDto fullFormDto = MatchingConfigurationLoader.toFullForm(configurationDto);
        ValidationReportDto validationReport = MatchingConfigurationValidator.validate(fullFormDto, null);
        if (validationReport.hasErrors()) {
            throw new InvalidMatchingConfigurationException("The configuration has errors and was not saved.", validationReport);
        }
        Path configurationFile = configurationFileOf(requireOpenProjectName());
        try {
            BackedUpProjectFile.writeAtomically(configurationFile, MatchingConfigurationWriter.toFileJson(fullFormDto).getBytes(StandardCharsets.UTF_8));
        } catch (IOException unwritable) {
            throw new IllegalStateException("Cannot write " + configurationFile + ": " + unwritable.getMessage(), unwritable);
        }
        cachedConfigurationDto = null;
        return fullFormDto;
    }

    /** Deletes the project file: the default applies again. */
    public synchronized void resetToDefault() {
        try {
            Files.deleteIfExists(configurationFileOf(requireOpenProjectName()));
        } catch (IOException undeletable) {
            throw new IllegalStateException("Cannot delete " + FILE_NAME + ": " + undeletable.getMessage(), undeletable);
        }
        cachedConfigurationDto = null;
    }

    /** The effective configuration as it would be written in the project file. */
    public byte[] exportFileBytes() {
        return MatchingConfigurationWriter.toFileJson(currentConfigurationDto()).getBytes(StandardCharsets.UTF_8);
    }

    /** Parses an imported file (any accepted form). @throws BadRequestException when it is not a configuration */
    public MatchingConfigurationDto parseUploadedConfiguration(String json) {
        try {
            return MatchingConfigurationLoader.parse(json);
        } catch (IllegalArgumentException invalidFile) {
            throw new BadRequestException(invalidFile.getMessage());
        }
    }

    // =========================
    //  Backups
    // =========================

    private static String requireOpenProjectName() {
        if (!ProjectContext.isProjectOpen()) throw new BadRequestException("No project is open.");
        return ProjectContext.getOpenProjectName();
    }
}
