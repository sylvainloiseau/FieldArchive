package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.services.matching.MatchingFile;
import fr.cnrs.lacito.fieldarchive.services.matching.MatchingFileStore;
import fr.cnrs.lacito.fieldarchive.services.matching.config.MatchingConfigurationService;
import fr.cnrs.lacito.fieldarchive.services.question.QuestionHistoryService;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** A backup and its restore, with the files kept next to the store. */
class BackupServiceTest extends OpenProjectTestBase {

    @Test
    void theFilesNextToTheStoreComeBackWithTheRestoredProject() throws Exception {
        MatchingFileStore matchingFileStore = new MatchingFileStore(applicationConfigurationDirectory);
        MatchingConfigurationService matchingConfigurationService = new MatchingConfigurationService(applicationConfigurationDirectory);
        QuestionHistoryService questionHistoryService = new QuestionHistoryService(applicationConfigurationDirectory, entityService);
        BackupService backupService = new BackupService(projectService, dataSourceService, new RicoOntologyGraphService(new RicoOntologyModel()),
                List.of(questionHistoryService, matchingFileStore, matchingConfigurationService), events::add);

        MatchingFile matchingFile = new MatchingFile();
        matchingFile.confirmedLinksRevokedAt = "2026-12-12T10:00:00Z";
        matchingFileStore.writeMatchingFile("alpha", matchingFile);
        Path projectDirectory = applicationConfigurationDirectory.projectDirectoryOf("alpha");
        Files.writeString(projectDirectory.resolve(MatchingConfigurationService.FILE_NAME), "{\"formatVersion\": 2, \"typeGroups\": []}");
        Files.writeString(projectDirectory.resolve(QuestionHistoryService.FILE_NAME), "{\"formatVersion\": 1, \"entries\": []}");
        byte[] matchingFileBytes = Files.readAllBytes(projectDirectory.resolve(MatchingFileStore.FILE_NAME));

        ByteArrayOutputStream backupZip = new ByteArrayOutputStream();
        backupService.writeBackupZip(backupZip);
        projectService.deleteProject("alpha");
        var restoreResult = backupService.restoreBackupZip(new ByteArrayInputStream(backupZip.toByteArray()));

        assertThat(restoreResult.warnings).isEmpty();
        assertThat(Files.readAllBytes(projectDirectory.resolve(MatchingFileStore.FILE_NAME))).isEqualTo(matchingFileBytes);
        assertThat(projectDirectory.resolve(MatchingConfigurationService.FILE_NAME)).hasContent("{\"formatVersion\": 2, \"typeGroups\": []}");
        assertThat(projectDirectory.resolve(QuestionHistoryService.FILE_NAME)).hasContent("{\"formatVersion\": 1, \"entries\": []}");
        try (Stream<Path> projectFiles = Files.list(projectDirectory)) {
            assertThat(projectFiles.map(path -> path.getFileName().toString())).noneMatch(fileName -> fileName.endsWith(".tmp"));
        }
        assertThat(dataSourceService.internalDataSourceShortName()).isEqualTo("alpha_internal");
    }
}
