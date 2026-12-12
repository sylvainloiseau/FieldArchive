package fr.cnrs.lacito.fieldarchive.controllers;

import fr.cnrs.lacito.fieldarchive.dtos.*;
import fr.cnrs.lacito.fieldarchive.services.question.QuestionHistoryService;
import fr.cnrs.lacito.fieldarchive.services.question.QuestionTranslationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Questions in natural language translated into SPARQL by an agent (Claude, ChatGPT, local model, built-in). */
@RestController
@RequestMapping("/nl-query")
public class NlQueryController {

    private final QuestionTranslationService questionTranslationService;
    private final QuestionHistoryService questionHistoryService;

    public NlQueryController(QuestionTranslationService questionTranslationService, QuestionHistoryService questionHistoryService) {
        this.questionTranslationService = questionTranslationService;
        this.questionHistoryService = questionHistoryService;
    }

    /** The status of every agent: whether it can be used now, and why not. */
    @GetMapping("/agents")
    public List<AgentStatusDto> getAgentStatuses() {
        return questionTranslationService.getAgentStatuses();
    }

    @PostMapping("/translations")
    public QuestionProposalDto translateQuestion(@RequestBody QuestionTranslationRequest request) {
        return questionTranslationService.translateQuestion(request);
    }

    @PostMapping("/translations/{translationRequestId}/cancel")
    public ResponseEntity<Void> cancelTranslation(@PathVariable String translationRequestId) {
        questionTranslationService.cancelTranslation(translationRequestId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/history")
    public List<QuestionHistoryEntryDto> getQuestionHistory() {
        return questionHistoryService.listEntriesMostRecentFirst();
    }

    @DeleteMapping("/history/{historyEntryId}")
    public ResponseEntity<Void> deleteQuestionHistoryEntry(@PathVariable String historyEntryId) {
        questionHistoryService.deleteEntry(historyEntryId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/api-keys")
    public ResponseEntity<Void> saveApiKey(@RequestBody SaveApiKeyRequest request) {
        questionTranslationService.saveApiKey(request);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/api-keys/{agentId}")
    public ResponseEntity<Void> deleteSavedApiKey(@PathVariable String agentId) {
        questionTranslationService.deleteSavedApiKey(agentId);
        return ResponseEntity.noContent().build();
    }
}
