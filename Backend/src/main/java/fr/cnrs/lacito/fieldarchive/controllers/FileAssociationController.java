package fr.cnrs.lacito.fieldarchive.controllers;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.*;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.DescriptionLevel;
import fr.cnrs.lacito.fieldarchive.services.files.DescribeTogetherService;
import fr.cnrs.lacito.fieldarchive.services.files.AssociationPlanner;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationService;
import fr.cnrs.lacito.fieldarchive.services.files.RelinkCandidateService;
import fr.cnrs.lacito.fieldarchive.services.files.candidate.DescriptionCandidateService;
import fr.cnrs.lacito.fieldarchive.services.files.candidate.DescriptionCandidateService.CandidateQuery;
import fr.cnrs.lacito.fieldarchive.services.files.candidate.SureSuggestionService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/**
 * The associations of files and folders with the entities that describe them: suggestions, proposals, changes and undo.
 * Every change takes {@code ?dryRun=true}, which writes nothing.
 */
@RestController
@RequestMapping("/files")
public class FileAssociationController {

    private final FileAssociationService fileAssociationService;
    private final AssociationPlanner associationPlanner;
    private final DescribeTogetherService describeTogetherService;
    private final DescriptionCandidateService descriptionCandidateService;
    private final SureSuggestionService sureSuggestionService;
    private final RelinkCandidateService relinkCandidateService;

    public FileAssociationController(FileAssociationService fileAssociationService, AssociationPlanner associationPlanner, DescribeTogetherService describeTogetherService,
                                     DescriptionCandidateService descriptionCandidateService, SureSuggestionService sureSuggestionService, RelinkCandidateService relinkCandidateService) {
        this.fileAssociationService = fileAssociationService;
        this.associationPlanner = associationPlanner;
        this.describeTogetherService = describeTogetherService;
        this.descriptionCandidateService = descriptionCandidateService;
        this.sureSuggestionService = sureSuggestionService;
        this.relinkCandidateService = relinkCandidateService;
    }

    /** The entities proposed for an item, best first, with their reasons; a search when a text or a date is given. */
    @GetMapping("/candidates")
    public List<DescriptionCandidateDto> findCandidates(@RequestParam("definedFolderIri") String definedFolderIri,
                                                        @RequestParam(value = "relativePath", required = false) String relativePath,
                                                        @RequestParam(value = "level", required = false) DescriptionLevel level,
                                                        @RequestParam(value = "searchText", required = false) String searchText,
                                                        @RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                        @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                        @RequestParam(value = "limit", required = false) Integer limit) {
        return descriptionCandidateService.findCandidates(new CandidateQuery(definedFolderIri, relativePath, level, searchText, from, to, limit));
    }

    /** The request that creates the whole chain of an item with the default choices: sent as it is, or changed in the dialog. Writes nothing. */
    @PostMapping("/associations/proposal")
    public AssociationProposalDto getProposal(@RequestBody AssociationProposalRequest request) {
        return associationPlanner.proposalFor(request.definedFolderIri(), request.relativePaths(), request.folderRole());
    }

    @PostMapping("/associations")
    public FileAssociationResultDto associate(@RequestBody FileAssociationRequest request, @RequestParam(value = "dryRun", required = false, defaultValue = "false") boolean isDryRun) {
        return fileAssociationService.associate(request, isDryRun);
    }

    /** Several files at once; the dry run gives the tree that would be created. */
    @PostMapping("/associations/batch")
    public FileAssociationResultDto describeTogether(@RequestBody DescribeTogetherRequest request, @RequestParam(value = "dryRun", required = false, defaultValue = "false") boolean isDryRun) {
        return describeTogetherService.describeTogether(request, isDryRun);
    }

    @GetMapping("/associations/sure-suggestions")
    public List<SureSuggestionDto> listSureSuggestions(@RequestParam("definedFolderIri") String definedFolderIri) {
        return sureSuggestionService.listSureSuggestions(definedFolderIri);
    }

    @PostMapping("/associations/sure-suggestions")
    public FileAssociationResultDto acceptSureSuggestions(@RequestBody AcceptSureSuggestionsRequest request,
                                                          @RequestParam(value = "dryRun", required = false, defaultValue = "false") boolean isDryRun) {
        return sureSuggestionService.acceptSureSuggestions(request, isDryRun);
    }

    /** Where a missing file or folder may have gone. */
    @GetMapping("/associations/relink-candidates")
    public List<RelinkCandidateDto> findRelinkCandidates(@RequestParam("definedFolderIri") String definedFolderIri, @RequestParam("relativePath") String relativePath) {
        return relinkCandidateService.findRelinkCandidates(definedFolderIri, relativePath);
    }

    @PostMapping("/associations/relink")
    public RelinkResultDto relink(@RequestBody RelinkRequest request, @RequestParam(value = "dryRun", required = false, defaultValue = "false") boolean isDryRun) {
        return fileAssociationService.relink(request, isDryRun);
    }

    /** Removes one association, or every internal one when {@code entityIri} is absent; 409 for one of an external source. */
    @DeleteMapping("/associations")
    public AssociationRemovalResultDto removeAssociation(@RequestParam("definedFolderIri") String definedFolderIri,
                                                         @RequestParam(value = "relativePath", required = false, defaultValue = "") String relativePath,
                                                         @RequestParam(value = "entityIri", required = false) String entityIri,
                                                         @RequestParam(value = "areFilesKept", required = false, defaultValue = "false") boolean areFilesKept,
                                                         @RequestParam(value = "dryRun", required = false, defaultValue = "false") boolean isDryRun) {
        return fileAssociationService.removeAssociation(definedFolderIri, relativePath, entityIri, areFilesKept, isDryRun);
    }

    /** 409 when an entity that the change created has been edited since. */
    @PostMapping("/association-changes/{changeId}/undo")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void undoChange(@PathVariable("changeId") String changeId) {
        fileAssociationService.undoChange(changeId);
    }

    /** Writes the size, the format and the checksum of some files again, as they are now. */
    @PostMapping("/technical-properties")
    public TechnicalPropertiesUpdateDto updateTechnicalProperties(@RequestBody TechnicalPropertiesUpdateRequest request) {
        return fileAssociationService.updateTechnicalProperties(request);
    }
}
