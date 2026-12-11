package fr.cnrs.lacito.fieldarchive.controllers;

import fr.cnrs.lacito.fieldarchive.dtos.SparqlOperation;
import fr.cnrs.lacito.fieldarchive.dtos.SparqlRunRequest;
import fr.cnrs.lacito.fieldarchive.services.SparqlService;
import fr.cnrs.lacito.fieldarchive.services.question.QuestionHistoryService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/sparql")
public class SparqlController {

    private final SparqlService sparqlService;
    private final QuestionHistoryService questionHistoryService;

    public SparqlController(SparqlService sparqlService, QuestionHistoryService questionHistoryService) {
        this.sparqlService = sparqlService;
        this.questionHistoryService = questionHistoryService;
    }

    /** {@code questionContext} is present only when the SPARQL comes from a question: the run is then recorded in the history. */
    @PostMapping("/select")
    public List<Map<String, String>> runSparqlSelect(@RequestBody SparqlRunRequest request) {
        List<Map<String, String>> resultRows = sparqlService.runSparqlSelect(request.sparql);
        if (request.questionContext != null) questionHistoryService.recordQuestionRun(request.questionContext, request.sparql, SparqlOperation.SELECT, resultRows.size());
        return resultRows;
    }

    @PostMapping("/update")
    public ResponseEntity<Void> runSparqlUpdate(@RequestBody SparqlRunRequest request) {
        // Entity names as they were when the question was asked (a rename changes them).
        var mentionedEntitiesBeforeUpdate = request.questionContext != null ? questionHistoryService.entitiesMentionedIn(request.sparql) : null;
        sparqlService.runSparqlUpdate(request.sparql);
        if (request.questionContext != null) questionHistoryService.recordQuestionRun(request.questionContext, request.sparql, SparqlOperation.UPDATE, null, mentionedEntitiesBeforeUpdate);
        return ResponseEntity.noContent().build();
    }
}
