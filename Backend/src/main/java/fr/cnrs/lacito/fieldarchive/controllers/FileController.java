package fr.cnrs.lacito.fieldarchive.controllers;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.*;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.*;
import fr.cnrs.lacito.fieldarchive.services.files.*;
import fr.cnrs.lacito.fieldarchive.services.files.transcription.TranscriptionVocabulary;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;

/** The files and folders of the defined folders: their scans, their list, their verification and the files settings. */
@RestController
@RequestMapping("/files")
public class FileController {

    private final FolderItemService folderItemService;
    private final FilesSettingsStore filesSettingsStore;
    private final EntityWithoutFileService entityWithoutFileService;
    private final FileVerificationService fileVerificationService;
    private final FileReportService fileReportService;

    public FileController(FolderItemService folderItemService, FilesSettingsStore filesSettingsStore, EntityWithoutFileService entityWithoutFileService,
                          FileVerificationService fileVerificationService, FileReportService fileReportService) {
        this.folderItemService = folderItemService;
        this.filesSettingsStore = filesSettingsStore;
        this.entityWithoutFileService = entityWithoutFileService;
        this.fileVerificationService = fileVerificationService;
        this.fileReportService = fileReportService;
    }

    /** Starts a scan of a defined folder in the background; the page then reads its state. */
    @PostMapping("/scans")
    public FolderScanDto startScan(@RequestParam("definedFolderIri") String definedFolderIri) {
        return folderItemService.startScan(definedFolderIri);
    }

    /** The state of the latest scan; a folder never scanned is scanned now. */
    @GetMapping("/scans")
    public FolderScanDto getScan(@RequestParam("definedFolderIri") String definedFolderIri) {
        return folderItemService.getOrStartScan(definedFolderIri);
    }

    /** One page of the items of a defined folder; the query parameters are the fields of {@link FolderItemQuery}. */
    @GetMapping("/items")
    public FolderItemPageDto listItems(@ModelAttribute FolderItemQuery folderItemQuery) {
        return folderItemService.listItems(folderItemQuery);
    }

    @GetMapping("/items/by-path")
    public FolderItemDetailsDto getItemDetails(@RequestParam("definedFolderIri") String definedFolderIri,
                                               @RequestParam(value = "relativePath", required = false, defaultValue = "") String relativePath) {
        return folderItemService.getItemDetails(definedFolderIri, relativePath);
    }

    /** The folders and files of an entity, for the entity editor. */
    @GetMapping("/items/of-entity")
    public EntityFilePageDto listFilesOfEntity(@RequestParam("iri") String entityIri,
                                               @RequestParam(value = "offset", required = false, defaultValue = "0") int offset,
                                               @RequestParam(value = "limit", required = false, defaultValue = "20") int limit) {
        return folderItemService.listFilesOfEntity(entityIri, offset, limit);
    }

    @GetMapping("/entities-without-file")
    public EntityWithoutFilePageDto listEntitiesWithoutFile(@RequestParam(value = "dataSourceShortName", required = false) String dataSourceShortName,
                                                            @RequestParam(value = "searchText", required = false) String searchText,
                                                            @RequestParam(value = "offset", required = false, defaultValue = "0") int offset,
                                                            @RequestParam(value = "limit", required = false, defaultValue = "50") int limit) {
        return entityWithoutFileService.listEntitiesWithoutFile(dataSourceShortName, searchText, offset, limit);
    }

    /** The settings that hold for the whole project: name templates, technical properties to write, transcription lists. */
    @GetMapping("/settings")
    public FilesSettingsAnswerDto getFilesSettings() {
        return toAnswer(filesSettingsStore.getFilesSettings());
    }

    @PutMapping("/settings")
    public FilesSettingsAnswerDto saveFilesSettings(@RequestBody FilesSettingsDto filesSettings) {
        return toAnswer(filesSettingsStore.saveFilesSettings(filesSettings));
    }

    private static FilesSettingsAnswerDto toAnswer(FilesSettingsDto filesSettings) {
        return new FilesSettingsAnswerDto(filesSettings, FilesSettingsDto.DEFAULT, TranscriptionVocabulary.KNOWN.toDto());
    }

    /** Compares the associated files with their recorded size and checksum, in the background. */
    @PostMapping("/verifications")
    public FileVerificationDto startVerification(@RequestParam("definedFolderIri") String definedFolderIri) {
        return fileVerificationService.startVerification(definedFolderIri);
    }

    @GetMapping("/verifications")
    public FileVerificationDto getVerification(@RequestParam("definedFolderIri") String definedFolderIri) {
        return fileVerificationService.getVerification(definedFolderIri);
    }

    @PostMapping("/verifications/cancel")
    public FileVerificationDto cancelVerification(@RequestParam("definedFolderIri") String definedFolderIri) {
        return fileVerificationService.cancelVerification(definedFolderIri);
    }

    /** The CSV report, with the filters of {@code /files/items}. */
    @GetMapping("/report")
    public ResponseEntity<byte[]> writeReport(@ModelAttribute FolderItemQuery folderItemQuery,
                                              @RequestParam(value = "areEntitiesWithoutFileIncluded", required = false, defaultValue = "false") boolean areEntitiesWithoutFileIncluded) {
        return ResponseEntity.ok().contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(fileReportService.writeReport(folderItemQuery, areEntitiesWithoutFileIncluded).getBytes(StandardCharsets.UTF_8));
    }
}
