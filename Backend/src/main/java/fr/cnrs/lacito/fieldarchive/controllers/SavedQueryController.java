package fr.cnrs.lacito.fieldarchive.controllers;

import fr.cnrs.lacito.fieldarchive.dtos.SaveQueryRequest;
import fr.cnrs.lacito.fieldarchive.dtos.SavedQueryDto;
import fr.cnrs.lacito.fieldarchive.services.sparql.SavedQueryService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** The saved queries of the open project. A name already taken answers 409 with {@code existingSavedQueryId}. */
@RestController
@RequestMapping("/sparql/saved-queries")
public class SavedQueryController {

    private final SavedQueryService savedQueryService;

    public SavedQueryController(SavedQueryService savedQueryService) {
        this.savedQueryService = savedQueryService;
    }

    @GetMapping
    public List<SavedQueryDto> listSavedQueries() {
        return savedQueryService.listSavedQueries();
    }

    @PostMapping
    public SavedQueryDto createSavedQuery(@RequestBody SaveQueryRequest request,
                                          @RequestParam(value = "replaceExisting", required = false, defaultValue = "false") boolean replaceExisting) {
        return savedQueryService.createSavedQuery(request, replaceExisting);
    }

    @PutMapping("/{savedQueryId}")
    public SavedQueryDto updateSavedQuery(@PathVariable String savedQueryId, @RequestBody SaveQueryRequest request,
                                          @RequestParam(value = "replaceExisting", required = false, defaultValue = "false") boolean replaceExisting) {
        return savedQueryService.updateSavedQuery(savedQueryId, request, replaceExisting);
    }

    @DeleteMapping("/{savedQueryId}")
    public ResponseEntity<Void> deleteSavedQuery(@PathVariable String savedQueryId) {
        savedQueryService.deleteSavedQuery(savedQueryId);
        return ResponseEntity.noContent().build();
    }
}
