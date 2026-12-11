package fr.cnrs.lacito.fieldarchive.controllers;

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

    private final SparqlService service;
    private final QuestionHistoryService historyService;

    public SparqlController(SparqlService service, QuestionHistoryService historyService) {
        this.service = service;
        this.historyService = historyService;
    }

    /** {@code questionContext} is present only when the SPARQL comes from a question: the run is then recorded in the history. */
    @PostMapping("/select")
    public List<Map<String, String>> runSparqlSelect(@RequestBody SparqlRunRequest request) {
        List<Map<String, String>> rows = service.select(request.sparql);
        if (request.questionContext != null) historyService.record(request.questionContext, request.sparql, "SELECT", rows.size());
        return rows;
    }

    @PostMapping("/update")
    public ResponseEntity<Void> runSparqlUpdate(@RequestBody SparqlRunRequest request) {
        // Entity names as they were when the question was asked (a rename changes them).
        var entitiesBefore = request.questionContext != null ? historyService.entitiesIn(request.sparql) : null;
        service.update(request.sparql);
        if (request.questionContext != null) historyService.record(request.questionContext, request.sparql, "UPDATE", null, entitiesBefore);
        return ResponseEntity.noContent().build();
    }
}
