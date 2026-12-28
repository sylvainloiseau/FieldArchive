package fr.cnrs.lacito.fieldarchive.controllers;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.*;
import fr.cnrs.lacito.fieldarchive.services.files.DefinedFolderService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** The defined folders: the directories of this computer whose files the Files page lists. */
@RestController
@RequestMapping("/files/defined-folders")
public class DefinedFolderController {

    private final DefinedFolderService definedFolderService;

    public DefinedFolderController(DefinedFolderService definedFolderService) {
        this.definedFolderService = definedFolderService;
    }

    @GetMapping
    public List<DefinedFolderDto> listDefinedFolders() {
        return definedFolderService.listDefinedFolders();
    }

    @PostMapping
    public DefinedFolderDto createDefinedFolder(@RequestBody CreateDefinedFolderRequest request) {
        return definedFolderService.createDefinedFolder(request);
    }

    /** The name (internal folders only) and the settings; 409 while the folder is unavailable. */
    @PutMapping("/by-iri")
    public DefinedFolderDto updateDefinedFolder(@RequestParam("iri") String definedFolderIri, @RequestBody UpdateDefinedFolderRequest request) {
        return definedFolderService.updateDefinedFolder(definedFolderIri, request);
    }

    /** How many of the associated files exist under a new path, without changing anything. */
    @PostMapping("/by-iri/root-path-check")
    public RootPathCheckDto checkRootPath(@RequestParam("iri") String definedFolderIri, @RequestBody LocateDefinedFolderRequest request) {
        return definedFolderService.checkRootPath(definedFolderIri, request.rootPath());
    }

    /** Gives the folder its path on this computer: the only change accepted while it is unavailable. */
    @PutMapping("/by-iri/root-path")
    public DefinedFolderDto locateDefinedFolder(@RequestParam("iri") String definedFolderIri, @RequestBody LocateDefinedFolderRequest request) {
        return definedFolderService.locateDefinedFolder(definedFolderIri, request.rootPath());
    }

    /** Deletes the path and settings of the folder; with {@code dryRun}, only says what keeps a relative path in it. */
    @DeleteMapping("/by-iri")
    public DefinedFolderDeletionDto deleteDefinedFolder(@RequestParam("iri") String definedFolderIri,
                                                        @RequestParam(value = "dryRun", required = false, defaultValue = "false") boolean isDryRun) {
        return definedFolderService.deleteDefinedFolder(definedFolderIri, isDryRun);
    }

    @PostMapping("/filter-preview")
    public FolderFilterPreviewDto previewFilter(@RequestBody FolderFilterPreviewRequest request) {
        return definedFolderService.previewFilter(request);
    }
}
