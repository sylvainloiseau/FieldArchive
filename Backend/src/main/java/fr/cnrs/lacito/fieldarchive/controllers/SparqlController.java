package fr.cnrs.lacito.fieldarchive.controllers;

import fr.cnrs.lacito.fieldarchive.dtos.DemoQueryDto;
import fr.cnrs.lacito.fieldarchive.dtos.PrefixDeclarationDto;
import fr.cnrs.lacito.fieldarchive.dtos.SparqlOperation;
import fr.cnrs.lacito.fieldarchive.dtos.SparqlRunRequest;
import fr.cnrs.lacito.fieldarchive.dtos.SparqlSelectResultDto;
import fr.cnrs.lacito.fieldarchive.services.SparqlService;
import fr.cnrs.lacito.fieldarchive.services.question.QuestionHistoryService;
import fr.cnrs.lacito.fieldarchive.services.sparql.DemoQueryService;
import fr.cnrs.lacito.fieldarchive.services.sparql.SavedQueryService;
import fr.cnrs.lacito.fieldarchive.services.sparql.SparqlPrefixService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/sparql")
public class SparqlController {

    private final SparqlService sparqlService;
    private final QuestionHistoryService questionHistoryService;
    private final SavedQueryService savedQueryService;
    private final DemoQueryService demoQueryService;
    private final SparqlPrefixService sparqlPrefixService;

    public SparqlController(SparqlService sparqlService, QuestionHistoryService questionHistoryService, SavedQueryService savedQueryService,
                            DemoQueryService demoQueryService, SparqlPrefixService sparqlPrefixService) {
        this.sparqlService = sparqlService;
        this.questionHistoryService = questionHistoryService;
        this.savedQueryService = savedQueryService;
        this.demoQueryService = demoQueryService;
        this.sparqlPrefixService = sparqlPrefixService;
    }

    /**
     * {@code questionContext} is present only when the SPARQL comes from a question: the run is then recorded in the history.
     * {@code savedQueryName}: the run counts for the saved query of that name, if any.
     */
    @PostMapping("/select")
    public SparqlSelectResultDto runSparqlSelect(@RequestBody SparqlRunRequest request) {
        SparqlSelectResultDto selectResult = sparqlService.runSparqlSelectForSparqlPage(request.sparql);
        if (request.questionContext != null) questionHistoryService.recordQuestionRun(request.questionContext, request.sparql, SparqlOperation.SELECT, selectResult.rows().size());
        savedQueryService.recordRunOfSavedQueryNamed(request.savedQueryName);
        return selectResult;
    }

    @PostMapping("/update")
    public ResponseEntity<Void> runSparqlUpdate(@RequestBody SparqlRunRequest request) {
        // Entity names as they were when the question was asked (a rename changes them).
        var mentionedEntitiesBeforeUpdate = request.questionContext != null ? questionHistoryService.entitiesMentionedIn(request.sparql) : null;
        sparqlService.runSparqlUpdate(request.sparql);
        if (request.questionContext != null) questionHistoryService.recordQuestionRun(request.questionContext, request.sparql, SparqlOperation.UPDATE, null, mentionedEntitiesBeforeUpdate);
        savedQueryService.recordRunOfSavedQueryNamed(request.savedQueryName);
        return ResponseEntity.noContent().build();
    }

    /** The demo queries shipped with the application; no project needed. */
    @GetMapping("/demo-queries")
    public List<DemoQueryDto> listDemoQueries() {
        return demoQueryService.listDemoQueries();
    }

    /** The prefixes the SPARQL page can declare, those of the project's data marked. */
    @GetMapping("/prefix-declarations")
    public List<PrefixDeclarationDto> listPrefixDeclarations() {
        return sparqlPrefixService.listPrefixDeclarations();
    }
}
