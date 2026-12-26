import { Component, ElementRef, HostListener, OnDestroy, OnInit, ViewChild } from '@angular/core';
import { AsyncPipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink, RouterLinkActive } from '@angular/router';
import { MatDialog } from '@angular/material/dialog';
import { MatAutocompleteModule, MatAutocompleteTrigger } from '@angular/material/autocomplete';
import { Subscription } from 'rxjs';
import { ProjectHttpService } from '../../services/project-http.service';
import { NlQueryService } from '../../services/nl-query.service';
import { QuestionHistoryEntry } from '../../models/question.model';
import { NlQueryDialogComponent } from '../nl-query-dialog/nl-query-dialog.component';
import { PreferencesDialogComponent } from '../preferences-dialog/preferences-dialog.component';
import { QuestionTextNormalizer } from './question-text-normalizer';

interface NavItem {
  label: string;
  path: string;
  needsProject: boolean;
}

@Component({
  selector: 'app-nav-bar',
  imports: [AsyncPipe, FormsModule, RouterLink, RouterLinkActive, MatAutocompleteModule],
  templateUrl: './nav-bar.component.html'
})
export class NavBarComponent implements OnInit, OnDestroy {

  readonly navItems: NavItem[] = [
    { label: 'Datasources', path: '/data-sources', needsProject: true },
    { label: 'Entities', path: '/entities', needsProject: true },
    { label: 'SPARQL', path: '/sparql', needsProject: true },
    { label: 'Files', path: '/files', needsProject: true },
  ];

  readonly activeProject$;

  @ViewChild('questionFieldInput') questionFieldInput?: ElementRef<HTMLInputElement>;
  @ViewChild(MatAutocompleteTrigger) questionFieldAutocompleteTrigger?: MatAutocompleteTrigger;

  /** The question typed in the header field. */
  questionFieldText = '';
  /** null = not loaded yet. */
  private recentQuestionHistoryEntries: QuestionHistoryEntry[] | null = null;
  private activeProjectSubscription?: Subscription;
  private isProjectOpen = false;
  readonly isMac = typeof navigator !== 'undefined' && /Mac/i.test(navigator.platform ?? '');

  constructor(private projectHttpService: ProjectHttpService, private router: Router,
              private matDialog: MatDialog, private nlQueryService: NlQueryService) {
    this.activeProject$ = this.projectHttpService.activeProject$;
  }

  ngOnInit(): void {
    // The backend (ProjectContext) is the source of truth, e.g. after a page reload.
    this.projectHttpService.reloadActiveProject().subscribe({ error: () => {} });
    // Recent questions belong to a project: forget them when it changes.
    this.activeProjectSubscription = this.activeProject$.subscribe((activeProject: any) => {
      this.isProjectOpen = !!activeProject?.name;
      this.recentQuestionHistoryEntries = null;
    });
  }

  ngOnDestroy(): void {
    this.activeProjectSubscription?.unsubscribe();
  }

  openPreferencesDialog(): void {
    this.matDialog.open(PreferencesDialogComponent, { width: '480px' });
  }

  closeActiveProject(): void {
    this.projectHttpService.closeProject().subscribe({
      next: () => this.router.navigate(['/projects']),
      error: () => {}
    });
  }

  // =========================
  //  Question field
  // =========================

  /** Ctrl/⌘+K focuses the question field from anywhere in the app. */
  @HostListener('document:keydown', ['$event'])
  focusQuestionFieldOnCtrlOrCmdK(keyboardEvent: KeyboardEvent): void {
    if ((keyboardEvent.ctrlKey || keyboardEvent.metaKey) && keyboardEvent.key.toLowerCase() === 'k' && this.isProjectOpen) {
      keyboardEvent.preventDefault();
      this.questionFieldInput?.nativeElement.focus();
    }
  }

  loadRecentQuestionsOnFirstFocus(): void {
    if (this.recentQuestionHistoryEntries === null) {
      this.recentQuestionHistoryEntries = [];
      this.nlQueryService.getQuestionHistory().subscribe({
        next: questionHistory => this.recentQuestionHistoryEntries = questionHistory,
        error: () => {}
      });
    }
  }

  /** Up to 5 recent questions containing the typed words. */
  get recentQuestionSuggestions(): string[] {
    const typedWords = QuestionTextNormalizer.accentFreeLowerCaseWords(this.questionFieldText);
    const questionsAlreadySuggested = new Set<string>();
    const suggestedQuestions: string[] = [];
    for (const historyEntry of this.recentQuestionHistoryEntries ?? []) {
      const normalizedHistoryQuestion = QuestionTextNormalizer.accentFreeLowerCaseWords(historyEntry.question).join(' ');
      if (typedWords.length && !typedWords.every(typedWord => normalizedHistoryQuestion.includes(typedWord))) continue;
      if (questionsAlreadySuggested.has(historyEntry.question) || historyEntry.question === this.questionFieldText) continue;
      questionsAlreadySuggested.add(historyEntry.question);
      suggestedQuestions.push(historyEntry.question);
      if (suggestedQuestions.length >= 5) break;
    }
    return suggestedQuestions;
  }

  onEnterInQuestionField(): void {
    // Enter on a highlighted suggestion only fills the field; the next Enter asks.
    if (this.questionFieldAutocompleteTrigger?.panelOpen && this.questionFieldAutocompleteTrigger.activeOption) return;
    this.openQuestionDialog();
  }

  clearAndLeaveQuestionField(): void {
    this.questionFieldAutocompleteTrigger?.closePanel();
    this.questionFieldText = '';
    // the autocomplete trigger also handles Escape: clear the element too, not only the model
    if (this.questionFieldInput) this.questionFieldInput.nativeElement.value = '';
    this.questionFieldInput?.nativeElement.blur();
  }

  /** Opens the question dialog; with text, it starts from a first proposal. */
  openQuestionDialog(): void {
    const trimmedQuestion = this.questionFieldText.trim();
    this.questionFieldAutocompleteTrigger?.closePanel();
    this.matDialog.open(NlQueryDialogComponent, {
      width: '760px',
      maxWidth: '95vw',
      restoreFocus: false, // focusing the field again would reopen its suggestions
      data: { initialQuestion: trimmedQuestion || undefined }
    });
    this.questionFieldText = '';
    this.recentQuestionHistoryEntries = null; // a new question may be recorded: reload on next focus
    this.questionFieldInput?.nativeElement.blur();
  }
}
