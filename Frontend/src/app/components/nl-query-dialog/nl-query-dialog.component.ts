import { Component, ChangeDetectorRef, ElementRef, Inject, OnDestroy, OnInit, Optional, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatSelectModule } from '@angular/material/select';
import { MatSnackBar, MatSnackBarModule } from '@angular/material/snack-bar';
import { Subscription } from 'rxjs';
import {
  EncodingOption, CandidateEntity, QuestionClarification, QuestionContext, QuestionHistoryEntry, QuestionProposal,
  NlQueryService, AgentStatus
} from '../../services/nl-query.service';
import { SparqlHttpService } from '../../services/sparql-http.service';
import { EntityHttpService } from '../../services/entity-http.service';
import { EntityEditorDialogService } from '../../services/entity-editor-dialog.service';
import { backendErrorMessageOf } from '../../shared/utils/backend-error-message';

export interface NlQueryDialogData {
  initialQuestion?: string;
}

/**
 * Ask a question in natural language; the selected agent (Claude, ChatGPT, a local model or the
 * built-in agent) turns it into SPARQL. Nothing runs until the user clicks Run / Apply changes.
 */
@Component({
  selector: 'app-nl-query-dialog',
  standalone: true,
  imports: [CommonModule, FormsModule, MatDialogModule, MatSelectModule, MatSnackBarModule],
  templateUrl: './nl-query-dialog.component.html',
})
export class NlQueryDialogComponent implements OnInit, OnDestroy {

  @ViewChild('questionTextarea') questionTextarea?: ElementRef<HTMLTextAreaElement>;

  agentStatuses: AgentStatus[] = [];
  selectedAgentId = '';
  question = '';
  clarifications: QuestionClarification[] = [];

  proposal: QuestionProposal | null = null;
  errorMessage: string | null = null;
  isTranslating = false;
  isApplyingProposal = false;
  secondsSinceTranslationStarted = 0;
  private translationSecondsTimer?: ReturnType<typeof setInterval>;
  private translationRequestId: string | null = null;
  private translationSubscription?: Subscription;

  areLookupsShown = false;
  isQuestionHistoryShown = false;
  questionHistoryEntries: QuestionHistoryEntry[] = [];
  historyEntryIdAwaitingSecondClick: string | null = null;

  agentIdWithApiKeyBeingEdited: string | null = null;
  typedApiKey = '';
  apiKeyErrorMessage: string | null = null;
  isSavingApiKey = false;
  areBuiltinAgentExamplesShown = false;

  readonly builtinAgentExampleQuestions = [
    'list all persons', 'liste des personnes', 'how many records', 'persons named Dupont',
    'records whose title contains chant', 'show Marie Dupont', 'create a person named Marie Dupont',
    'rename Marie Dupont to Marie Durand', 'set the description of Marie Dupont to …',
    "add the gender 'masculine' to Jean Dupond", 'delete Marie Dupont'
  ];

  constructor(
    private nlQueryService: NlQueryService,
    private sparqlHttpService: SparqlHttpService,
    private entityHttpService: EntityHttpService,
    private entityEditorDialogService: EntityEditorDialogService,
    private router: Router,
    private snackBar: MatSnackBar,
    private changeDetectorRef: ChangeDetectorRef,
    private dialogRef: MatDialogRef<NlQueryDialogComponent>,
    @Optional() @Inject(MAT_DIALOG_DATA) private nlQueryDialogData: NlQueryDialogData | null
  ) {}

  ngOnInit(): void {
    if (this.nlQueryDialogData?.initialQuestion) this.question = this.nlQueryDialogData.initialQuestion;
    this.loadAgentStatuses(() => {
      // Opened from the header field: the first proposal is computed straight away.
      if (this.nlQueryDialogData?.initialQuestion && this.selectedAgentId) this.translateQuestion();
    });
  }

  ngOnDestroy(): void {
    this.stopTranslationSecondsTimer();
    if (this.isTranslating && this.translationRequestId) this.nlQueryService.cancelTranslation(this.translationRequestId).subscribe({ error: () => {} });
    this.translationSubscription?.unsubscribe();
  }

  // =========================
  //  Agents and keys
  // =========================

  private loadAgentStatuses(afterLoad?: () => void): void {
    this.nlQueryService.getAgentStatuses().subscribe({
      next: agentStatusesAnswer => {
        this.agentStatuses = agentStatusesAnswer;
        if (!this.selectedAgentStatus?.isAvailable) this.selectedAgentId = this.defaultAgentId();
        this.changeDetectorRef.detectChanges();
        afterLoad?.();
      },
      error: () => {
        this.errorMessage = 'Cannot reach the backend.';
        this.changeDetectorRef.detectChanges();
      }
    });
  }

  /** The last agent used if still available, else the first available one (Built-in always is). */
  private defaultAgentId(): string {
    const lastUsedAgentId = this.nlQueryService.lastUsedAgentId();
    if (lastUsedAgentId && this.agentStatuses.some(agentStatus => agentStatus.agentId === lastUsedAgentId && agentStatus.isAvailable)) return lastUsedAgentId;
    return this.agentStatuses.find(agentStatus => agentStatus.isAvailable)?.agentId ?? '';
  }

  get selectedAgentStatus(): AgentStatus | undefined {
    return this.agentStatuses.find(agentStatus => agentStatus.agentId === this.selectedAgentId);
  }

  get paidAgentStatuses(): AgentStatus[] {
    return this.agentStatuses.filter(agentStatus => agentStatus.agentId === 'claude' || agentStatus.agentId === 'openai');
  }

  get isNoPaidAgentAvailable(): boolean {
    return this.paidAgentStatuses.every(agentStatus => !agentStatus.isAvailable);
  }

  get otherAvailableAgentStatuses(): AgentStatus[] {
    return this.agentStatuses.filter(agentStatus => agentStatus.isAvailable && agentStatus.agentId !== this.selectedAgentId);
  }

  selectAgent(agentId: string): void {
    this.selectedAgentId = agentId;
    this.nlQueryService.rememberLastUsedAgentId(agentId);
    this.proposal = null;
    this.clarifications = [];
    this.errorMessage = null;
  }

  startEditingApiKey(agentId: string): void {
    this.agentIdWithApiKeyBeingEdited = agentId;
    this.typedApiKey = '';
    this.apiKeyErrorMessage = null;
  }

  saveTypedApiKey(): void {
    if (!this.agentIdWithApiKeyBeingEdited || !this.typedApiKey.trim()) return;
    const agentId = this.agentIdWithApiKeyBeingEdited;
    this.isSavingApiKey = true;
    this.apiKeyErrorMessage = null;
    this.nlQueryService.saveApiKey(agentId, this.typedApiKey.trim()).subscribe({
      next: () => {
        this.isSavingApiKey = false;
        this.agentIdWithApiKeyBeingEdited = null;
        this.typedApiKey = '';
        this.loadAgentStatuses(() => {
          if (this.agentStatuses.some(agentStatus => agentStatus.agentId === agentId && agentStatus.isAvailable)) this.selectAgent(agentId);
        });
      },
      error: httpError => {
        this.isSavingApiKey = false;
        this.apiKeyErrorMessage = this.errorMessageOf(httpError);
        this.changeDetectorRef.detectChanges();
      }
    });
  }

  deleteSavedApiKey(agentId: string): void {
    this.nlQueryService.deleteSavedApiKey(agentId).subscribe({ next: () => this.loadAgentStatuses(), error: httpError => this.errorMessage = this.errorMessageOf(httpError) });
  }

  // =========================
  //  Translation
  // =========================

  translateOnCtrlOrCmdEnter(keyboardEvent: KeyboardEvent): void {
    if (keyboardEvent.key === 'Enter' && (keyboardEvent.ctrlKey || keyboardEvent.metaKey)) {
      keyboardEvent.preventDefault();
      this.translateQuestion();
    }
  }

  translateQuestion(): void {
    if (!this.question.trim() || !this.selectedAgentId || this.isTranslating) return;
    this.errorMessage = null;
    this.proposal = null;
    this.areLookupsShown = false;
    this.isTranslating = true;
    this.translationRequestId = this.newTranslationRequestId();
    this.startTranslationSecondsTimer();
    this.nlQueryService.rememberLastUsedAgentId(this.selectedAgentId);
    this.translationSubscription = this.nlQueryService.translateQuestion(this.translationRequestId, this.selectedAgentId, this.question.trim(), this.clarifications).subscribe({
      next: proposal => {
        this.isTranslating = false;
        this.stopTranslationSecondsTimer();
        this.proposal = proposal;
        this.changeDetectorRef.detectChanges();
      },
      error: httpError => {
        this.isTranslating = false;
        this.stopTranslationSecondsTimer();
        this.errorMessage = this.errorMessageOf(httpError);
        this.changeDetectorRef.detectChanges();
      }
    });
  }

  cancelTranslation(): void {
    if (this.translationRequestId) this.nlQueryService.cancelTranslation(this.translationRequestId).subscribe({ error: () => {} });
    this.translationSubscription?.unsubscribe();
    this.isTranslating = false;
    this.stopTranslationSecondsTimer();
  }

  clarifyWithCandidateEntity(candidateEntity: CandidateEntity): void {
    this.clarifications = [...this.clarifications,
      { kind: 'ENTITY', entityIri: candidateEntity.iri, statement: `"${candidateEntity.label}" is the entity <${candidateEntity.iri}>.` }];
    this.translateQuestion();
  }

  clarifyWithEncodingOption(encodingOption: EncodingOption): void {
    this.clarifications = [...this.clarifications, { kind: 'ENCODING', encodingOptionId: encodingOption.id, statement: encodingOption.statement }];
    this.translateQuestion();
  }

  clearProposalToRephrase(): void {
    this.proposal = null;
    this.clarifications = [];
    setTimeout(() => this.questionTextarea?.nativeElement.focus());
  }

  useBuiltinAgentExample(exampleQuestion: string): void {
    this.question = exampleQuestion;
    this.proposal = null;
    this.clarifications = [];
    this.areBuiltinAgentExamplesShown = false;
  }

  switchToAgent(agentId: string): void {
    this.selectAgent(agentId);
  }

  // =========================
  //  Running
  // =========================

  private questionContextOfProposal(): QuestionContext {
    const proposal = this.proposal!;
    return {
      question: this.question.trim(),
      clarifications: this.clarifications,
      generatedSparql: proposal.sparql ?? '',
      targetEntityIri: proposal.targetEntityIri,
      createdEntityIris: proposal.createdEntityIris ?? [],
      agentId: proposal.agentId,
      model: proposal.model
    };
  }

  runOrApplyProposal(): void {
    const proposal = this.proposal;
    if (!proposal?.sparql) return;
    if (proposal.proposalKind === 'SELECT') {
      this.nlQueryService.sparqlHandOffToSparqlPage$.next({ sparql: proposal.sparql, operationKind: 'SELECT', runAtOnce: true, questionContext: this.questionContextOfProposal() });
      this.dialogRef.close();
      this.router.navigate(['/sparql']);
      return;
    }
    this.isApplyingProposal = true;
    this.errorMessage = null;
    this.sparqlHttpService.runSparqlUpdate(proposal.sparql, this.questionContextOfProposal()).subscribe({
      next: () => {
        this.isApplyingProposal = false;
        this.sparqlHttpService.sparqlUpdateApplied$.next();
        const targetEntityIri = proposal.targetEntityIri;
        if (!targetEntityIri) {
          this.showSnackbarAndClose('Update applied');
          return;
        }
        // Open the entity created or edited, if it still exists (a delete makes it disappear).
        this.entityHttpService.getEntity(targetEntityIri).subscribe({
          next: () => {
            this.dialogRef.close();
            this.entityEditorDialogService.openLoadingOntologyCatalog(targetEntityIri).subscribe();
          },
          error: () => this.showSnackbarAndClose('Update applied')
        });
      },
      error: httpError => {
        this.isApplyingProposal = false;
        this.errorMessage = this.errorMessageOf(httpError);
        this.changeDetectorRef.detectChanges();
      }
    });
  }

  openProposalInSparqlPage(): void {
    const proposal = this.proposal;
    if (!proposal?.sparql) return;
    this.nlQueryService.sparqlHandOffToSparqlPage$.next({
      sparql: proposal.sparql, operationKind: proposal.proposalKind === 'UPDATE' ? 'UPDATE' : 'SELECT', runAtOnce: false, questionContext: this.questionContextOfProposal()
    });
    this.dialogRef.close();
    this.router.navigate(['/sparql']);
  }

  copyProposalSparqlToClipboard(): void {
    if (this.proposal?.sparql && typeof navigator !== 'undefined' && navigator.clipboard) {
      navigator.clipboard.writeText(this.proposal.sparql).then(() => this.snackBar.open('Query copied', undefined, { duration: 1500 }));
    }
  }

  close(): void {
    this.dialogRef.close();
  }

  private showSnackbarAndClose(message: string): void {
    this.snackBar.open(message, undefined, { duration: 2500, panelClass: ['snackbar-success'] });
    this.dialogRef.close();
  }

  // =========================
  //  History
  // =========================

  toggleQuestionHistory(): void {
    this.isQuestionHistoryShown = !this.isQuestionHistoryShown;
    if (this.isQuestionHistoryShown) this.loadQuestionHistory();
  }

  private loadQuestionHistory(): void {
    this.nlQueryService.getQuestionHistory().subscribe({
      next: questionHistory => { this.questionHistoryEntries = questionHistory.slice(0, 30); this.changeDetectorRef.detectChanges(); },
      error: () => { this.questionHistoryEntries = []; }
    });
  }

  reuseHistoryQuestion(historyEntry: QuestionHistoryEntry): void {
    this.question = historyEntry.question;
    this.proposal = null;
    this.clarifications = [];
    setTimeout(() => this.questionTextarea?.nativeElement.focus());
  }

  deleteHistoryEntryOnSecondClick(historyEntry: QuestionHistoryEntry): void {
    if (this.historyEntryIdAwaitingSecondClick !== historyEntry.id) {
      this.historyEntryIdAwaitingSecondClick = historyEntry.id;
      return;
    }
    this.historyEntryIdAwaitingSecondClick = null;
    this.nlQueryService.deleteQuestionHistoryEntry(historyEntry.id).subscribe({ next: () => this.loadQuestionHistory() });
  }

  isHistoryEntryCorrected(historyEntry: QuestionHistoryEntry): boolean {
    return historyEntry.wasEditedBeforeRun || (historyEntry.clarifications ?? []).some(clarification => clarification.kind === 'ENCODING');
  }

  agentLabelOf(agentId: string | null | undefined): string {
    return this.agentStatuses.find(agentStatus => agentStatus.agentId === agentId)?.label ?? agentId ?? '';
  }

  // =========================
  //  Helpers
  // =========================

  get isErrorAboutApiKeyOrQuota(): boolean {
    return !!this.errorMessage && /refused|quota|rate limit|credit|unavailable|cannot reach/i.test(this.errorMessage);
  }

  private startTranslationSecondsTimer(): void {
    this.secondsSinceTranslationStarted = 0;
    this.stopTranslationSecondsTimer();
    this.translationSecondsTimer = setInterval(() => { this.secondsSinceTranslationStarted++; this.changeDetectorRef.detectChanges(); }, 1000);
  }

  private stopTranslationSecondsTimer(): void {
    if (this.translationSecondsTimer) clearInterval(this.translationSecondsTimer);
    this.translationSecondsTimer = undefined;
  }

  private newTranslationRequestId(): string {
    try {
      return crypto.randomUUID();
    } catch {
      return Math.random().toString(36).slice(2) + Date.now().toString(36);
    }
  }

  private errorMessageOf(httpError: any): string {
    return backendErrorMessageOf(httpError, 'Something went wrong.');
  }

  localNameOfIri(iri: string): string {
    const localNameStart = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
    return localNameStart >= 0 ? iri.substring(localNameStart + 1) : iri;
  }
}
