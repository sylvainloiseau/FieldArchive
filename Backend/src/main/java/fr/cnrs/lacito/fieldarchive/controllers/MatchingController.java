package fr.cnrs.lacito.fieldarchive.controllers;

import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchStatus;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingDtos.*;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingRunSummaryDto;
import fr.cnrs.lacito.fieldarchive.services.matching.MatchingService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Data matching: runs, review of the links, manual links, comparison, clusters. */
@RestController
@RequestMapping("/matching")
public class MatchingController {

    private final MatchingService matchingService;

    public MatchingController(MatchingService matchingService) {
        this.matchingService = matchingService;
    }

    @GetMapping("/overview")
    public MatchingOverviewDto getMatchingOverview() {
        return matchingService.getMatchingOverview();
    }

    @PostMapping("/runs")
    public List<MatchingRunSummaryDto> runMatching(@RequestBody MatchingRunRequest request) {
        return matchingService.runMatching(request);
    }

    @GetMapping("/links")
    public MatchLinkPageDto getLinks(@RequestParam(required = false) String dataSourceShortNameA,
                                     @RequestParam(required = false) String dataSourceShortNameB,
                                     @RequestParam(required = false) List<MatchStatus> status,
                                     @RequestParam(required = false) String typeGroupId,
                                     @RequestParam(required = false) Double minimumScore,
                                     @RequestParam(required = false) String searchText,
                                     @RequestParam(defaultValue = "false") boolean includeSuperseded,
                                     @RequestParam(defaultValue = "true") boolean includeOrphaned,
                                     @RequestParam(defaultValue = "0") int offset,
                                     @RequestParam(defaultValue = "200") int limit) {
        return matchingService.listLinks(dataSourceShortNameA, dataSourceShortNameB, status, typeGroupId, minimumScore, searchText,
                includeSuperseded, includeOrphaned, offset, limit);
    }

    @PostMapping("/links/{linkId}/actions")
    public LinkChangeResultDto applyLinkAction(@PathVariable String linkId, @RequestBody LinkActionRequest request,
                                      @RequestParam(defaultValue = "false") boolean dryRun) {
        return matchingService.applyLinkAction(linkId, request.action, request.note, dryRun);
    }

    @PostMapping("/links/actions")
    public LinkChangeResultDto applyLinkActionToLinks(@RequestBody BulkLinkActionRequest request,
                                          @RequestParam(defaultValue = "false") boolean dryRun) {
        return matchingService.applyLinkActionToLinks(request.linkIds, request.action, dryRun);
    }

    @PutMapping("/links/{linkId}/note")
    public LinkChangeResultDto updateLinkNote(@PathVariable String linkId, @RequestBody NoteRequest request) {
        return matchingService.updateLinkNote(linkId, request.note);
    }

    @PostMapping("/links")
    public LinkChangeResultDto createManualLink(@RequestBody CreateManualMatchRequest request,
                                            @RequestParam(defaultValue = "false") boolean dryRun) {
        return matchingService.createManualLink(request, dryRun);
    }

    @DeleteMapping("/links/orphaned")
    public LinkChangeResultDto removeOrphanedLinks(@RequestParam(required = false) String sourcePairKey,
                                                   @RequestParam(required = false) String dataSourceShortName,
                                                   @RequestParam(defaultValue = "false") boolean dryRun) {
        return matchingService.removeOrphanedLinks(sourcePairKey, dataSourceShortName, dryRun);
    }

    @GetMapping("/compare")
    public PairComparisonDto comparePair(@RequestParam String dataSourceShortNameA, @RequestParam String iriA,
                                         @RequestParam String dataSourceShortNameB, @RequestParam String iriB) {
        return matchingService.comparePair(dataSourceShortNameA, iriA, dataSourceShortNameB, iriB);
    }

    @GetMapping("/matchable-entities")
    public List<MatchableEntityDto> searchMatchableEntities(@RequestParam String dataSourceShortName,
                                                            @RequestParam(required = false) String searchText,
                                                            @RequestParam(required = false) String typeGroupId,
                                                            @RequestParam(required = false) String unmatchedWithDataSourceShortName,
                                                            @RequestParam(defaultValue = "50") int limit) {
        return matchingService.searchMatchableEntities(dataSourceShortName, searchText, typeGroupId, unmatchedWithDataSourceShortName, limit);
    }

    @GetMapping("/clusters")
    public List<MatchClusterDto> getClusters(@RequestParam(defaultValue = "3") int minimumClusterSize) {
        return matchingService.getClusters(minimumClusterSize);
    }
}
