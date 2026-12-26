package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.dtos.files.CandidateReason;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.*;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.*;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** What follows the associations: files moved or altered (§3.6), entities without file (§3.7), report (§3.9), settings. */
class FileFollowUpServicesTest extends FilesTestBase {

    private String corpusIri;

    @BeforeEach
    void createCorpus() throws Exception {
        writeFile("S3/S3.wav", "sound of three");
        writeFile("S3/=S4, \"b\".wav", "sound of four");
        corpusIri = defineCorpus().iri();
        assertEquals(FilesSettingsDto.DEFAULT, filesSettingsStore.getFilesSettings());
        filesSettingsStore.saveFilesSettings(new FilesSettingsDto(null, Set.of(TechnicalPropertyKind.values()), null, null, null));
        scanCorpus(corpusIri);
        describe("S3/S3.wav");
    }

    private void describe(String relativePath) throws Exception {
        fileAssociationService.associate(associationPlanner.proposalFor(corpusIri, List.of(relativePath), null).request(), false);
        fileChecksumService.waitForChecksums();
        fileIndexService.forgetIndexes();
    }

    // ---- moved files ----

    @Test
    void aFileMovedAndRenamedIsFoundByItsContentAndLinkedAgain() throws IOException {
        Files.createDirectories(corpus.resolve("Archive"));
        Files.move(corpus.resolve("S3/S3.wav"), corpus.resolve("Archive/Session three.wav"));
        writeFile("Archive/other.wav", "sound of thREE"); // the same size
        scanCorpus(corpusIri);
        List<RelinkCandidateDto> candidates = relinkCandidateService.findRelinkCandidates(corpusIri, "S3/S3.wav");
        assertEquals(List.of("Archive/Session three.wav"), candidates.stream().map(RelinkCandidateDto::relativePath).toList());
        assertEquals(RelinkReason.SAME_CONTENT, candidates.get(0).reason());

        fileAssociationService.relink(new RelinkRequest(corpusIri, "S3/S3.wav", corpusIri, "Archive/Session three.wav"), false);
        assertEquals(AssociationState.ASSOCIATED, folderItemService.getItemDetails(corpusIri, "Archive/Session three.wav").item().associationState());
    }

    @Test
    void aRenamedFolderIsFoundByItsFiles() throws IOException {
        Files.move(corpus.resolve("S3"), corpus.resolve("Session 3"));
        Files.createDirectories(corpus.resolve("S4"));
        scanCorpus(corpusIri);
        List<RelinkCandidateDto> candidates = relinkCandidateService.findRelinkCandidates(corpusIri, "S3");
        assertEquals(List.of("Session 3"), candidates.stream().map(RelinkCandidateDto::relativePath).toList());
        assertEquals(RelinkReason.SAME_FOLDER_CONTENT, candidates.get(0).reason());
    }

    // ---- verification ----

    private FileVerificationDto verify() throws InterruptedException {
        fileVerificationService.startVerification(corpusIri);
        for (int attempt = 0; attempt < 500; attempt++) {
            FileVerificationDto verification = fileVerificationService.getVerification(corpusIri);
            if (verification.state() != FileVerificationState.RUNNING) return verification;
            Thread.sleep(10);
        }
        throw new AssertionError("the verification does not end");
    }

    @Test
    void theVerificationFindsAlteredAndMissingFiles() throws Exception {
        describe("S3/=S4, \"b\".wav");
        assertThrows(NotFoundException.class, () -> fileVerificationService.getVerification(corpusIri));
        FileVerificationDto firstVerification = verify();
        assertEquals(FileVerificationState.DONE, firstVerification.state());
        assertEquals(2, firstVerification.checkedFileCount());
        assertEquals(firstVerification.totalSizeInBytes(), firstVerification.readSizeInBytes());
        assertTrue(firstVerification.alteredRelativePaths().isEmpty());

        writeFile("S3/S3.wav", "SOUND of three"); // the same size: only the checksum tells
        Files.delete(corpus.resolve("S3/=S4, \"b\".wav"));
        FileVerificationDto secondVerification = verify();
        assertEquals(List.of("S3/S3.wav"), secondVerification.alteredRelativePaths());
        assertEquals(List.of("S3/=S4, \"b\".wav"), secondVerification.missingRelativePaths());
    }

    @Test
    void theFilesOfAnUnavailableFolderAreNotVerified() throws IOException {
        Files.move(corpus, corpus.resolveSibling("elsewhere"));
        assertThrows(ConflictException.class, () -> fileVerificationService.startVerification(corpusIri));
    }

    // ---- entities without file ----

    @Test
    void theInstantiationsWithoutFileExceptAnalogueOnes() {
        importTurtle("""
                ex:i1 a rico:Instantiation ; rico:name "Tale" ; rico:identifier "S3/=S4, \\"b\\".wav" ; rico:isOrWasInstantiationOf ex:r1 . ex:r1 a rico:Record ; rico:name "The tale" .
                ex:tape a rico:Instantiation ; rico:name "Tape 4" ; rico:isOrWasAnalogueInstantiationOf ex:r1 .
                ex:i2 a rico:Instantiation ; rico:name "S3.wav" .""");
        EntityWithoutFilePageDto page = entityWithoutFileService.listEntitiesWithoutFile(null, null, 0, 50);
        assertEquals(List.of("S3.wav", "Tale"), page.entities().stream().map(entity -> entity.entity().name()).toList());
        assertEquals(CandidateReason.SAME_FILE_NAME, page.entities().get(0).fileCandidates().get(0).reason());
        assertTrue(page.entities().get(0).fileCandidates().get(0).isAlreadyAssociated());
        assertEquals(CandidateReason.SAME_PATH, page.entities().get(1).fileCandidates().get(0).reason());
        assertEquals("The tale", page.entities().get(1).recordResources().get(0).name());
        assertEquals(1, entityWithoutFileService.listEntitiesWithoutFile("alpha_internal", "the TALE", 0, 50).totalCount());
        assertEquals(0, entityWithoutFileService.listEntitiesWithoutFile("other", null, 0, 50).totalCount());
    }

    // ---- report ----

    private static FolderItemQuery everyItemOf(String definedFolderIri) {
        return new FolderItemQuery(definedFolderIri, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    @Test
    void theReportHasOneLinePerFileAndNoAbsolutePath() throws IOException {
        importTurtle("ex:i1 a rico:Instantiation ; rico:name \"Tale\" .");
        String report = fileReportService.writeReport(everyItemOf(corpusIri), true);
        String[] lines = report.split("\r\n");
        assertTrue(lines[0].startsWith("\uFEFFDefined folder,Relative path"));
        assertEquals(4, lines.length);
        assertTrue(report.contains("MyCorpus,S3/S3.wav,S3.wav,"));
        assertTrue(report.contains("Record S3"));
        assertTrue(report.contains("\"S3/=S4, \"\"b\"\".wav\",\"'=S4, \"\"b\"\".wav\""), "quoted, and never a formula");
        assertTrue(lines[3].contains("without file") && lines[3].contains("Tale"));
        assertFalse(report.contains(corpus.toString()));
        assertFalse(report.contains("disk/corpus"));

        Files.delete(corpus.resolve("S3/S3.wav"));
        scanCorpus(corpusIri);
        assertTrue(fileReportService.writeReport(everyItemOf(corpusIri), false).lines().anyMatch(line -> line.contains("S3.wav") && line.contains(",missing,")));
    }

    // ---- settings ----

    @Test
    void theFilesSettingsAreKeptAndExtendTheTranscriptions() {
        FilesSettingsDto settings = filesSettingsStore.getFilesSettings();
        filesSettingsStore.saveFilesSettings(new FilesSettingsDto(settings.nameTemplates(), Set.of(), List.of(".ABC"), settings.subtitleExtensions(), List.of("Umschrift")));
        assertTrue(transcriptionService.currentVocabulary().transcriptionExtensions().contains("abc"));
        assertTrue(transcriptionService.currentVocabulary().isTranscriptionWord("umschrift"));
        assertTrue(transcriptionService.currentVocabulary().transcriptionExtensions().contains("eaf"));
        assertTrue(filesSettingsStore.getFilesSettings().technicalProperties().isEmpty());
    }
}
