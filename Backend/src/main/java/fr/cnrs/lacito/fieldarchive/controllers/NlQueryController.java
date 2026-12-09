package fr.cnrs.lacito.fieldarchive.controllers;

import fr.cnrs.lacito.fieldarchive.dtos.*;
import fr.cnrs.lacito.fieldarchive.services.nlquery.NlQueryHistoryService;
import fr.cnrs.lacito.fieldarchive.services.nlquery.NlQueryService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Questions in natural language translated into SPARQL by an agent (Claude, ChatGPT, local model, built-in). */
@RestController
@RequestMapping("/nl-query")
public class NlQueryController {

    private final NlQueryService service;
    private final NlQueryHistoryService historyService;

    public NlQueryController(NlQueryService service, NlQueryHistoryService historyService) {
        this.service = service;
        this.historyService = historyService;
    }

    /** The status of every agent: whether it can be used now, and why not. */
    @GetMapping("/agents")
    public List<AgentStatusDto> getAgentStatuses() {
        return service.getAgentStatuses();
    }

    @PostMapping("/translations")
    public QuestionProposalDto translateQuestion(@RequestBody QuestionTranslationRequest request) {
        return service.translate(request);
    }

    @PostMapping("/translations/{translationRequestId}/cancel")
    public ResponseEntity<Void> cancelTranslation(@PathVariable String translationRequestId) {
        service.cancel(translationRequestId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/history")
    public List<QuestionHistoryEntryDto> getQuestionHistory() {
        return historyService.list();
    }

    @DeleteMapping("/history/{historyEntryId}")
    public ResponseEntity<Void> deleteQuestionHistoryEntry(@PathVariable String historyEntryId) {
        historyService.delete(historyEntryId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/api-keys")
    public ResponseEntity<Void> saveApiKey(@RequestBody SaveApiKeyRequest request) {
        service.saveKey(request);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/api-keys/{agentId}")
    public ResponseEntity<Void> deleteSavedApiKey(@PathVariable String agentId) {
        service.deleteKey(agentId);
        return ResponseEntity.noContent().build();
    }
}
