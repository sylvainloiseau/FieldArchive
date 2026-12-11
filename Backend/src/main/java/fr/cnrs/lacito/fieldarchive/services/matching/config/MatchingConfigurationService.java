package fr.cnrs.lacito.fieldarchive.services.matching.config;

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
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.Objects;

/**
 * The matching configuration of the open project: {@code <project dir>/matching-configuration.json}
 * when it exists, else the bundled default. Cached, and reloaded when the file's modification
 * time changes, so a hand edit is picked up without a restart.
 */
@Service
public class MatchingConfigurationService {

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
            try (InputStream in = new ClassPathResource(DEFAULT_RESOURCE).getInputStream()) {
                defaultConfigurationDto = MatchingConfigurationLoader.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new IllegalStateException("Cannot read " + DEFAULT_RESOURCE + ": " + e.getMessage(), e);
            }
        }
        return MatchingConfigurationLoader.deepCopy(defaultConfigurationDto);
    }

    public Path configurationFileOf(String projectName) {
        return applicationConfigurationDirectory.projectDirectoryOf(projectName).resolve(FILE_NAME);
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
        String project = requireOpenProjectName();
        Path file = configurationFileOf(project);
        if (!Files.exists(file)) return defaultConfigurationDto();
        try {
            FileTime modified = Files.getLastModifiedTime(file);
            if (!project.equals(cachedProjectName) || !Objects.equals(modified, cachedFileModifiedTime) || cachedConfigurationDto == null) {
                cachedConfigurationDto = MatchingConfigurationLoader.parse(Files.readString(file, StandardCharsets.UTF_8));
                cachedProjectName = project;
                cachedFileModifiedTime = modified;
            }
            return MatchingConfigurationLoader.deepCopy(cachedConfigurationDto);
        } catch (IOException | IllegalArgumentException e) {
            throw new BadRequestException("The project's " + FILE_NAME + " cannot be read (" + e.getMessage()
                    + "). Fix or reset it in the matching settings.");
        }
    }

    /**
     * The configuration the algorithm uses.
     *
     * @throws InvalidMatchingConfigurationException when the project configuration has errors
     */
    public CompiledMatchingConfiguration compiledCurrentConfiguration() {
        MatchingConfigurationDto dto = currentConfigurationDto();
        ValidationReportDto report = MatchingConfigurationValidator.validate(dto, null);
        if (report.hasErrors()) {
            throw new InvalidMatchingConfigurationException(
                    "The project's matching configuration has errors; fix them in the matching settings.", report);
        }
        String hash = MatchingConfigurationLoader.configurationHashOf(dto);
        synchronized (this) {
            // the same object while the configuration is unchanged: caches keyed by it stay valid
            if (cachedCompiledConfiguration == null || !cachedCompiledConfiguration.configurationHash().equals(hash)) cachedCompiledConfiguration = MatchingConfigurationLoader.compile(dto);
            return cachedCompiledConfiguration;
        }
    }

    public MatchingConfigurationEnvelopeDto toEnvelopeDto(MatchingConfigurationDto dto, ConfigurationOrigin configurationOrigin,
                                                     MatchingConfigurationValidator.ProjectVocabulary data) {
        MatchingConfigurationEnvelopeDto e = new MatchingConfigurationEnvelopeDto();
        e.configuration = dto;
        e.origin = configurationOrigin;
        e.configurationHash = MatchingConfigurationLoader.configurationHashOf(dto);
        e.validation = MatchingConfigurationValidator.validate(dto, data);
        return e;
    }

    // =========================
    //  Writing
    // =========================

    /** Validates and writes the project file. @throws InvalidMatchingConfigurationException on errors */
    public synchronized MatchingConfigurationDto saveConfiguration(MatchingConfigurationDto dto) {
        MatchingConfigurationDto normalized = MatchingConfigurationLoader.toFullForm(dto);
        ValidationReportDto report = MatchingConfigurationValidator.validate(normalized, null);
        if (report.hasErrors()) {
            throw new InvalidMatchingConfigurationException("The configuration has errors and was not saved.", report);
        }
        Path file = configurationFileOf(requireOpenProjectName());
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(FILE_NAME + ".tmp");
            Files.writeString(tmp, MatchingConfigurationWriter.toFileJson(normalized), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot write " + file + ": " + e.getMessage(), e);
        }
        cachedConfigurationDto = null;
        return normalized;
    }

    /** Deletes the project file: the default applies again. */
    public synchronized void resetToDefault() {
        try {
            Files.deleteIfExists(configurationFileOf(requireOpenProjectName()));
        } catch (IOException e) {
            throw new IllegalStateException("Cannot delete " + FILE_NAME + ": " + e.getMessage(), e);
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
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage());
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
