package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.dtos.ApplicationPreferencesDto;
import fr.cnrs.lacito.fieldarchive.dtos.UpdateApplicationPreferencesRequest;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.utils.ApplicationConfigurationDirectory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The application preferences file: defaults, round trip, invalid values. */
class ApplicationPreferencesServiceTest {

    @TempDir
    Path dataDirectory;

    private Path settingsDirectory;
    private ApplicationPreferencesService applicationPreferencesService;

    @BeforeEach
    void createService() {
        settingsDirectory = dataDirectory.resolve("settings");
        applicationPreferencesService = new ApplicationPreferencesService(new ApplicationConfigurationDirectory() {
            @Override public Path settingsDirectory() { return settingsDirectory; }
        });
    }

    @Test
    void withoutFileThePreferencesAreTheDefaults() {
        assertThat(applicationPreferencesService.readApplicationPreferences())
                .isEqualTo(new ApplicationPreferencesDto(ApplicationPreferencesService.DEFAULT_MAXIMUM_DROP_DOWN_SIZE));
    }

    @Test
    void anUpdatedPreferenceIsReadBack() {
        ApplicationPreferencesDto updated = applicationPreferencesService.updateApplicationPreferences(new UpdateApplicationPreferencesRequest(12));

        assertThat(updated.maximumDropDownSize()).isEqualTo(12);
        assertThat(applicationPreferencesService.readApplicationPreferences().maximumDropDownSize()).isEqualTo(12);
        assertThat(applicationPreferencesService.updateApplicationPreferences(new UpdateApplicationPreferencesRequest(null)).maximumDropDownSize())
                .isEqualTo(12);
    }

    @Test
    void anInvalidSizeIsRefused() {
        assertThatThrownBy(() -> applicationPreferencesService.updateApplicationPreferences(new UpdateApplicationPreferencesRequest(0)))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void anUnreadableFileOrAnInvalidStoredValueGivesTheDefault() throws Exception {
        Files.createDirectories(settingsDirectory);
        Path preferencesFile = settingsDirectory.resolve(ApplicationPreferencesService.FILE_NAME);

        Files.writeString(preferencesFile, "{ not json");
        assertThat(applicationPreferencesService.readApplicationPreferences().maximumDropDownSize())
                .isEqualTo(ApplicationPreferencesService.DEFAULT_MAXIMUM_DROP_DOWN_SIZE);

        Files.writeString(preferencesFile, "{\"maximumDropDownSize\": -3, \"someLaterPreference\": true}");
        assertThat(applicationPreferencesService.readApplicationPreferences().maximumDropDownSize())
                .isEqualTo(ApplicationPreferencesService.DEFAULT_MAXIMUM_DROP_DOWN_SIZE);
    }
}
