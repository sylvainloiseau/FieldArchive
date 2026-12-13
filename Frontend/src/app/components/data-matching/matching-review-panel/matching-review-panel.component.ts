import { Component, ElementRef, EventEmitter, Input, OnChanges, OnDestroy, OnInit, Output, SimpleChanges, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatSliderModule } from '@angular/material/slider';
import { MatTooltipModule } from '@angular/material/tooltip';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatDialog } from '@angular/material/dialog';
import { MatSnackBar } from '@angular/material/snack-bar';
import { Subject, debounceTime, takeUntil } from 'rxjs';
import { MatchingHttpService } from '../../../services/matching-http.service';
import { MatchingActionsService } from '../../../services/matching-actions.service';
import { EntityEditorDialogService } from '../../../services/entity-editor-dialog.service';
import { LinkAction, MatchLink, MatchStatus, SourcePairOverview } from '../../../models/matching.model';
import { LABEL_BY_STALE_REASON, displayNameOfEntityNode } from '../../../shared/utils/matching-texts';
import { MatchingEvidenceComponent } from '../matching-evidence/matching-evidence.component';
import { MatchingComparisonDialogComponent } from '../matching-comparison-dialog/matching-comparison-dialog.component';
import { ManualMatchDialogComponent } from '../manual-match-dialog/manual-match-dialog.component';
import { backendErrorMessageOf } from '../../../shared/utils/backend-error-message';

export type ReviewTab = 'toReview' | 'ACCEPTED' | 'MANUAL' | 'INFERRED' | 'REJECTED' | 'all';

/** The links of one pair of data sources: tabs by status, filters, evidence, actions, keyboard review. */
@Component({
  selector: 'app-matching-review-panel',
  standalone: true,
  imports: [CommonModule, FormsModule, MatButtonModule, MatFormFieldModule, MatInputModule, MatSelectModule,
    MatSliderModule, MatTooltipModule, MatProgressBarModule, MatchingEvidenceComponent],
  template: `
    <div class="flex flex-col h-full">
      <!-- header -->
      <div class="flex items-start gap-3 mb-3">
        <div class="flex-1">
          <h2 class="text-lg font-semibold">{{ sourcePair.dataSourceShortNameA }} <span class="text-gray-400">⇄</span> {{ sourcePair.dataSourceShortNameB }}</h2>
          <p class="text-xs text-gray-500" *ngIf="sourcePair.lastRun as lastRunSummary">
            Last run {{ lastRunSummary.startedAt | date:'short' }} · {{ lastRunSummary.proposalCount }} proposal(s) ·
            {{ lastRunSummary.comparedPairCount }} pair(s) compared in {{ lastRunSummary.durationInMilliseconds }} ms
            <span *ngIf="lastRunSummary.identicalIriCount"> · {{ lastRunSummary.identicalIriCount }} identical IRI(s)</span>
          </p>
          <p class="text-xs text-gray-500" *ngIf="!sourcePair.lastRun">Never run.</p>
          <p class="text-xs text-amber-700 mt-0.5" *ngIf="sourcePair.isStale && sourcePair.lastRun">
            ⚠ To rerun: {{ staleReasonsText }}
          </p>
        </div>
        <button mat-stroked-button *ngIf="sourcePair.orphanedLinkCount" (click)="removeOrphanedLinksOfSourcePair()"
                matTooltip="Links whose entity no longer exists in its source">
          Remove {{ sourcePair.orphanedLinkCount }} orphaned
        </button>
        <button mat-flat-button color="primary" [disabled]="isRunning" (click)="runSourcePair()">▶ Run matching</button>
      </div>
      <mat-progress-bar *ngIf="isRunning || isLoading" mode="indeterminate" class="mb-2"></mat-progress-bar>

      <!-- tabs -->
      <div class="flex flex-wrap gap-1 border-b border-gray-200 mb-2">
        <button *ngFor="let reviewTab of reviewTabs" type="button" (click)="showReviewTab(reviewTab.id)"
                class="px-3 py-1.5 text-sm -mb-px border-b-2"
                [ngClass]="activeReviewTab === reviewTab.id ? 'border-blue-600 text-blue-700 font-medium' : 'border-transparent text-gray-600 hover:text-gray-900'">
          {{ reviewTab.label }} <span class="text-xs text-gray-400" *ngIf="linkCountOfReviewTab(reviewTab.id) != null">{{ linkCountOfReviewTab(reviewTab.id) }}</span>
        </button>
      </div>

      <!-- filters -->
      <div class="flex flex-wrap items-center gap-3 mb-2">
        <mat-form-field appearance="outline" subscriptSizing="dynamic" class="w-56">
          <mat-label>Type group</mat-label>
          <mat-select [(ngModel)]="typeGroupIdFilter" (selectionChange)="reloadLinksOfActiveTab()">
            <mat-option [value]="null">All</mat-option>
            <mat-option *ngFor="let typeGroupIdAndLabel of typeGroupIdsAndLabels" [value]="typeGroupIdAndLabel.id">{{ typeGroupIdAndLabel.label }}</mat-option>
          </mat-select>
        </mat-form-field>
        <div class="flex items-center gap-2 text-sm" *ngIf="activeReviewTab === 'toReview' || activeReviewTab === 'all'">
          <span class="text-gray-600">Score ≥ {{ minimumScorePercentFilter }} %</span>
          <mat-slider min="0" max="100" step="5" class="w-40">
            <input matSliderThumb [(ngModel)]="minimumScorePercentFilter" (ngModelChange)="linkFilterChanged$.next()">
          </mat-slider>
        </div>
        <mat-form-field appearance="outline" subscriptSizing="dynamic" class="w-64">
          <mat-label>Search</mat-label>
          <input matInput [(ngModel)]="linkSearchText" (ngModelChange)="linkFilterChanged$.next()">
        </mat-form-field>
        <span class="flex-1"></span>
        <span class="text-xs text-gray-400" matTooltip="j/k or ↓/↑ move · a accept · r reject · u undo · space details · c compare · m manual link">⌨ keys</span>
      </div>

      <!-- list -->
      <div #linkList class="flex-1 overflow-y-auto border rounded-lg bg-white focus:outline-none focus:ring-2 focus:ring-blue-200 border-gray-200"
           tabindex="0" (keydown)="onReviewKeyboardShortcut($event)">
        <div class="grid grid-cols-[1fr_1fr_9rem_9rem] gap-2 px-3 py-2 text-xs font-medium text-gray-500 border-b sticky top-0 bg-white z-10 border-gray-200">
          <div>{{ sourcePair.dataSourceShortNameA }}</div><div>{{ sourcePair.dataSourceShortNameB }}</div><div>Score</div><div class="text-right">Actions</div>
        </div>
        <div *ngFor="let link of linksOfActiveTab; let i = index" [attr.data-row]="i"
             class="border-b border-gray-100" [ngClass]="i === keyboardFocusedLinkIndex ? 'bg-blue-50' : ''">
          <div class="grid grid-cols-[1fr_1fr_9rem_9rem] gap-2 px-3 py-2 items-center cursor-pointer" (click)="keyboardFocusedLinkIndex = i; toggleLinkEvidence(link)">
            <div class="min-w-0">
              <button type="button" class="font-medium text-left hover:underline truncate max-w-full" (click)="$event.stopPropagation(); openEntityEditor(link.entityA.iri)"
                      [ngClass]="link.isOrphanA ? 'text-gray-400 line-through' : ''">{{ displayNameOfEntityNode(link.entityA) }}</button>
              <div class="text-xs text-gray-400 truncate">{{ link.entityA.iri }}</div>
            </div>
            <div class="min-w-0">
              <button type="button" class="font-medium text-left hover:underline truncate max-w-full" (click)="$event.stopPropagation(); openEntityEditor(link.entityB.iri)"
                      [ngClass]="link.isOrphanB ? 'text-gray-400 line-through' : ''">{{ displayNameOfEntityNode(link.entityB) }}</button>
              <div class="text-xs text-gray-400 truncate">{{ link.entityB.iri }}</div>
            </div>
            <div>
              <div *ngIf="link.score != null" class="flex items-center gap-1">
                <div class="h-2 w-16 bg-gray-200 rounded">
                  <div class="h-2 rounded" [ngClass]="link.score >= 0.9 ? 'bg-emerald-500' : link.score >= 0.75 ? 'bg-amber-400' : 'bg-red-400'"
                       [style.width.%]="link.score * 100"></div>
                </div>
                <span class="text-xs">{{ link.score * 100 | number:'1.0-0' }} %</span>
              </div>
              <div class="flex flex-wrap gap-1 mt-0.5 text-[10px]">
                <span class="px-1 rounded" [ngClass]="matchStatusBadgeClass(link.status)">{{ link.status.toLowerCase() }}</span>
                <span *ngIf="link.typeGroupLabel" class="px-1 rounded bg-gray-100 text-gray-600">{{ link.typeGroupLabel }}</span>
                <span *ngIf="link.isSuperseded" class="px-1 rounded bg-gray-200 text-gray-600" matTooltip="One of these entities already has a counterpart, or accepting would contradict other links">superseded</span>
                <span *ngIf="link.hasTypeMismatch" class="px-1 rounded bg-amber-100 text-amber-700" matTooltip="The two entities share no type group">type mismatch</span>
                <span *ngIf="link.isOrphanA || link.isOrphanB" class="px-1 rounded bg-gray-200 text-gray-600" matTooltip="An entity no longer exists in its source">orphaned</span>
                <span *ngIf="link.isInConflict" class="px-1 rounded bg-red-100 text-red-700">conflict</span>
                <span *ngIf="link.note" class="px-1 rounded bg-yellow-100 text-yellow-800" [matTooltip]="link.note">note</span>
              </div>
            </div>
            <div class="flex justify-end gap-1" (click)="$event.stopPropagation()">
              <ng-container [ngSwitch]="link.status">
                <ng-container *ngSwitchCase="'PROPOSED'">
                  <button class="icon-action-button text-emerald-700" [disabled]="link.isSuperseded" matTooltip="Accept (a)" (click)="applyLinkActionIfAllowed(link, 'ACCEPT')">✓</button>
                  <button class="icon-action-button text-red-600" matTooltip="Reject (r)" (click)="applyLinkActionIfAllowed(link, 'REJECT')">✗</button>
                </ng-container>
                <ng-container *ngSwitchCase="'INFERRED'"></ng-container>
                <ng-container *ngSwitchDefault>
                  <button class="icon-action-button text-gray-600" matTooltip="Undo (u)" (click)="applyLinkActionIfAllowed(link, 'UNDO')">↺</button>
                  <button *ngIf="link.status !== 'REJECTED'" class="icon-action-button text-red-600" matTooltip="Reject (r)" (click)="applyLinkActionIfAllowed(link, 'REJECT')">✗</button>
                </ng-container>
              </ng-container>
              <button class="icon-action-button text-blue-700" matTooltip="Compare side by side (c)" (click)="openMatchingComparisonDialog(link)">⇆</button>
            </div>
          </div>

          <!-- details -->
          <div *ngIf="idsOfLinksWithEvidenceShown.has(link.id)" class="px-3 pb-3 pt-1 bg-gray-50">
            <ng-container *ngIf="link.status === 'INFERRED'; else evidenceTpl">
              <p class="text-xs text-gray-600 mb-1">Inferred from:</p>
              <div class="text-sm flex flex-wrap items-center gap-1">
                <ng-container *ngFor="let inferenceStep of link.inferenceSteps; let first = first">
                  <span *ngIf="first" class="px-1.5 py-0.5 rounded bg-white border border-gray-200">{{ displayNameOfEntityNode(inferenceStep.from) }} <span class="text-xs text-gray-500">{{ inferenceStep.from.dataSourceShortName }}</span></span>
                  <span class="text-xs text-gray-500">{{ inferenceStep.kind === 'IDENTICAL' ? '= same IRI' : '≡ ' + (inferenceStep.status || '').toLowerCase() }}</span>
                  <span class="px-1.5 py-0.5 rounded bg-white border border-gray-200">{{ displayNameOfEntityNode(inferenceStep.to) }} <span class="text-xs text-gray-500">{{ inferenceStep.to.dataSourceShortName }}</span></span>
                </ng-container>
              </div>
              <p class="text-xs text-gray-500 mt-1">To break it, undo one of these links.</p>
            </ng-container>
            <ng-template #evidenceTpl>
              <app-matching-evidence [evidence]="link.evidence" [entityALabel]="sourcePair.dataSourceShortNameA" [entityBLabel]="sourcePair.dataSourceShortNameB"></app-matching-evidence>
            </ng-template>
            <div class="flex items-center gap-2 mt-2">
              <input class="flex-1 text-sm px-2 py-1 border rounded border-gray-200" placeholder="Note" [(ngModel)]="noteDraftsByLinkId[link.id]"
                     (keydown)="$event.stopPropagation()" (keydown.enter)="saveLinkNote(link)">
              <button mat-stroked-button (click)="saveLinkNote(link)" [disabled]="(noteDraftsByLinkId[link.id] || '') === (link.note || '')">Save note</button>
              <button mat-stroked-button *ngIf="link.status === 'PROPOSED'" (click)="openManualMatchDialog(link)">None of these: link manually…</button>
            </div>
          </div>
        </div>
        <p *ngIf="!isLoading && !linksOfActiveTab.length" class="p-6 text-center text-sm text-gray-500">
          {{ activeReviewTab === 'toReview' ? (sourcePair.lastRun ? 'Nothing left to review.' : 'Run the matching to get proposals.') : 'No link.' }}
        </p>
        <p *ngIf="totalLinkCountOfActiveTab > linksOfActiveTab.length" class="p-2 text-center text-xs text-gray-500">
          {{ linksOfActiveTab.length }} of {{ totalLinkCountOfActiveTab }} shown — narrow the filters to see the others.
        </p>
      </div>

      <!-- footer -->
      <div class="flex items-center gap-2 mt-2">
        <button mat-stroked-button (click)="openManualMatchDialog(null)">+ Manual link</button>
        <span class="flex-1"></span>
        <ng-container *ngIf="activeReviewTab === 'toReview'">
          <span class="text-sm text-gray-600">Accept all ≥</span>
          <input type="number" min="50" max="100" step="1" class="w-16 px-2 py-1 border rounded text-sm border-gray-200" [(ngModel)]="bulkAcceptScorePercent">
          <span class="text-sm text-gray-600">%</span>
          <button mat-stroked-button color="primary" [disabled]="!proposedLinksAboveBulkAcceptScore.length" (click)="acceptProposedLinksAboveBulkAcceptScore()">
            Accept {{ proposedLinksAboveBulkAcceptScore.length }}
          </button>
        </ng-container>
      </div>
    </div>
  `
})
export class MatchingReviewPanelComponent implements OnInit, OnChanges, OnDestroy {
  @Input({ required: true }) sourcePair!: SourcePairOverview;
  @Input() typeGroupIdsAndLabels: { id: string; label: string }[] = [];
  @Input() initialReviewTab: ReviewTab = 'toReview';
  /** A run or a link change happened: the page refreshes the overview. */
  @Output() linksChanged = new EventEmitter<void>();
  @Output() reviewTabChanged = new EventEmitter<ReviewTab>();
  @ViewChild('linkList') linkListElement!: ElementRef<HTMLElement>;

  readonly reviewTabs: { id: ReviewTab; label: string }[] = [
    { id: 'toReview', label: 'To review' },
    { id: 'ACCEPTED', label: 'Accepted' },
    { id: 'MANUAL', label: 'Manual' },
    { id: 'INFERRED', label: 'Inferred' },
    { id: 'REJECTED', label: 'Rejected' },
    { id: 'all', label: 'All' }
  ];

  activeReviewTab: ReviewTab = 'toReview';
  typeGroupIdFilter: string | null = null;
  minimumScorePercentFilter = 0;
  linkSearchText = '';
  linksOfActiveTab: MatchLink[] = [];
  totalLinkCountOfActiveTab = 0;
  keyboardFocusedLinkIndex = 0;
  isLoading = false;
  isRunning = false;
  idsOfLinksWithEvidenceShown = new Set<string>();
  noteDraftsByLinkId: Record<string, string> = {};
  bulkAcceptScorePercent = 95;
  readonly displayNameOfEntityNode = displayNameOfEntityNode;
  readonly linkFilterChanged$ = new Subject<void>();
  private destroy$ = new Subject<void>();

  constructor(private matchingHttpService: MatchingHttpService,
              private matchingActionsService: MatchingActionsService,
              private matDialog: MatDialog,
              private snackBar: MatSnackBar,
              private entityEditorDialogService: EntityEditorDialogService) {}

  ngOnInit(): void {
    this.linkFilterChanged$.pipe(debounceTime(300), takeUntil(this.destroy$)).subscribe(() => this.reloadLinksOfActiveTab());
    this.matchingActionsService.linksChanged$.pipe(takeUntil(this.destroy$)).subscribe(() => {
      this.reloadLinksOfActiveTab();
      this.linksChanged.emit();
    });
  }

  ngOnChanges(changes: SimpleChanges): void {
    // runs before ngOnInit: the first load must already use the initial tab
    if (changes['initialReviewTab']?.firstChange) this.activeReviewTab = this.initialReviewTab;
    const previousSourcePair = changes['sourcePair']?.previousValue as SourcePairOverview | undefined;
    if (changes['sourcePair'] && (!previousSourcePair || previousSourcePair.sourcePairKey !== this.sourcePair.sourcePairKey)) {
      this.keyboardFocusedLinkIndex = 0;
      this.idsOfLinksWithEvidenceShown.clear();
      this.reloadLinksOfActiveTab();
    }
  }

  ngOnDestroy(): void {
    this.destroy$.next();
    this.destroy$.complete();
  }

  get staleReasonsText(): string {
    return this.sourcePair.staleReasons.map(staleReason => LABEL_BY_STALE_REASON[staleReason]).join('; ');
  }

  get proposedLinksAboveBulkAcceptScore(): MatchLink[] {
    const bulkAcceptScore = this.bulkAcceptScorePercent / 100;
    return this.linksOfActiveTab.filter(link => link.status === 'PROPOSED' && !link.isSuperseded && (link.score ?? 0) >= bulkAcceptScore);
  }

  linkCountOfReviewTab(reviewTab: ReviewTab): number | null {
    switch (reviewTab) {
      case 'toReview': return this.sourcePair.toReviewLinkCount;
      case 'all': return null;
      default: return this.sourcePair.linkCountByStatus[reviewTab] ?? 0;
    }
  }

  showReviewTab(reviewTab: ReviewTab): void {
    this.activeReviewTab = reviewTab;
    this.keyboardFocusedLinkIndex = 0;
    this.reviewTabChanged.emit(reviewTab);
    this.reloadLinksOfActiveTab();
  }

  reloadLinksOfActiveTab(): void {
    if (!this.sourcePair) return;
    const statuses: MatchStatus[] = this.activeReviewTab === 'toReview' ? ['PROPOSED']
      : this.activeReviewTab === 'all' ? [] : [this.activeReviewTab];
    this.isLoading = true;
    this.matchingHttpService.getLinks({
      dataSourceShortNameA: this.sourcePair.dataSourceShortNameA,
      dataSourceShortNameB: this.sourcePair.dataSourceShortNameB,
      status: statuses,
      typeGroupId: this.typeGroupIdFilter,
      minimumScore: this.minimumScorePercentFilter > 0 ? this.minimumScorePercentFilter / 100 : null,
      searchText: this.linkSearchText,
      includeSuperseded: this.activeReviewTab === 'all',
      limit: 500
    }).subscribe({
      next: linkPage => {
        this.linksOfActiveTab = linkPage.links;
        this.totalLinkCountOfActiveTab = linkPage.totalCount;
        this.noteDraftsByLinkId = {};
        linkPage.links.forEach(link => this.noteDraftsByLinkId[link.id] = link.note ?? '');
        this.keyboardFocusedLinkIndex = Math.min(this.keyboardFocusedLinkIndex, Math.max(0, this.linksOfActiveTab.length - 1));
        this.isLoading = false;
      },
      error: err => {
        this.isLoading = false;
        this.snackBar.open(backendErrorMessageOf(err, 'Cannot load the links.'), 'Close', { duration: 6000 });
      }
    });
  }

  runSourcePair(): void {
    this.isRunning = true;
    this.matchingHttpService.runMatchingOfSourcePair(this.sourcePair.dataSourceShortNameA, this.sourcePair.dataSourceShortNameB).subscribe({
      next: ([summary]) => {
        this.isRunning = false;
        this.snackBar.open(`${summary.proposalCount} proposal(s), ${summary.comparedPairCount} pair(s) compared`, 'Close', { duration: 4000 });
        this.showReviewTab('toReview');
        this.linksChanged.emit();
      },
      error: err => {
        this.isRunning = false;
        this.snackBar.open(backendErrorMessageOf(err, 'The matching run failed.'), 'Close', { duration: 8000 });
      }
    });
  }

  applyLinkActionIfAllowed(link: MatchLink, linkAction: LinkAction): void {
    if (link.status === 'INFERRED') return;
    if (linkAction === 'ACCEPT' && (link.isSuperseded || link.status !== 'PROPOSED')) return;
    if (linkAction === 'UNDO' && link.status === 'PROPOSED') return;
    this.matchingActionsService.applyLinkAction(link, linkAction).subscribe();
  }

  acceptProposedLinksAboveBulkAcceptScore(): void {
    this.matchingActionsService.applyLinkActionToLinks(this.proposedLinksAboveBulkAcceptScore.map(link => link.id), 'ACCEPT').subscribe();
  }

  removeOrphanedLinksOfSourcePair(): void {
    this.matchingActionsService.removeOrphanedLinks(this.sourcePair.sourcePairKey, null).subscribe();
  }

  saveLinkNote(link: MatchLink): void {
    this.matchingHttpService.updateLinkNote(link.id, this.noteDraftsByLinkId[link.id] || null).subscribe({
      next: () => {
        link.note = this.noteDraftsByLinkId[link.id] || null;
        this.snackBar.open('Note saved.', 'Close', { duration: 2000 });
      },
      error: err => this.snackBar.open(backendErrorMessageOf(err, 'Cannot save the note.'), 'Close', { duration: 6000 })
    });
  }

  toggleLinkEvidence(link: MatchLink): void {
    if (this.idsOfLinksWithEvidenceShown.has(link.id)) this.idsOfLinksWithEvidenceShown.delete(link.id); else this.idsOfLinksWithEvidenceShown.add(link.id);
  }

  openMatchingComparisonDialog(link: MatchLink): void {
    this.matDialog.open(MatchingComparisonDialogComponent, {
      width: '1100px', maxWidth: '95vw', maxHeight: '90vh',
      data: { entityA: link.entityA, entityB: link.entityB }
    }).afterClosed().subscribe(hasChangedLinks => { if (hasChangedLinks) { this.reloadLinksOfActiveTab(); this.linksChanged.emit(); } });
  }

  openManualMatchDialog(linkToPrefillFrom: MatchLink | null): void {
    this.matDialog.open(ManualMatchDialogComponent, {
      width: '1000px', maxWidth: '95vw', maxHeight: '90vh',
      data: {
        dataSourceShortNameA: this.sourcePair.dataSourceShortNameA,
        dataSourceShortNameB: this.sourcePair.dataSourceShortNameB,
        typeGroupIdsAndLabels: this.typeGroupIdsAndLabels,
        prefilledEntityNodeA: linkToPrefillFrom?.entityA ?? null
      }
    }).afterClosed().subscribe(hasCreatedLinks => { if (hasCreatedLinks) { this.reloadLinksOfActiveTab(); this.linksChanged.emit(); } });
  }

  openEntityEditor(entityIri: string): void {
    this.entityEditorDialogService.loadOntologyCatalogThenOpenEntityEditor(entityIri).subscribe();
  }

  matchStatusBadgeClass(matchStatus: MatchStatus): string {
    switch (matchStatus) {
      case 'ACCEPTED': case 'MANUAL': return 'bg-emerald-100 text-emerald-700';
      case 'REJECTED': return 'bg-red-100 text-red-700';
      case 'INFERRED': return 'bg-sky-100 text-sky-700';
      default: return 'bg-blue-100 text-blue-700';
    }
  }

  /** Keyboard review, active while the list has the focus. */
  onReviewKeyboardShortcut(keyboardEvent: KeyboardEvent): void {
    if (keyboardEvent.ctrlKey || keyboardEvent.metaKey || keyboardEvent.altKey) return;
    const focusedLink = this.linksOfActiveTab[this.keyboardFocusedLinkIndex];
    switch (keyboardEvent.key) {
      case 'j': case 'ArrowDown': this.moveKeyboardFocus(1); break;
      case 'k': case 'ArrowUp': this.moveKeyboardFocus(-1); break;
      case ' ': if (focusedLink) this.toggleLinkEvidence(focusedLink); break;
      case 'a': if (focusedLink) this.applyLinkActionIfAllowed(focusedLink, 'ACCEPT'); break;
      case 'r': if (focusedLink) this.applyLinkActionIfAllowed(focusedLink, 'REJECT'); break;
      case 'u': if (focusedLink) this.applyLinkActionIfAllowed(focusedLink, 'UNDO'); break;
      case 'c': if (focusedLink) this.openMatchingComparisonDialog(focusedLink); break;
      case 'm': if (focusedLink) this.openManualMatchDialog(focusedLink); break;
      default: return;
    }
    keyboardEvent.preventDefault();
  }

  private moveKeyboardFocus(delta: number): void {
    if (!this.linksOfActiveTab.length) return;
    this.keyboardFocusedLinkIndex = Math.max(0, Math.min(this.linksOfActiveTab.length - 1, this.keyboardFocusedLinkIndex + delta));
    const focusedRow = this.linkListElement?.nativeElement.querySelector(`[data-row="${this.keyboardFocusedLinkIndex}"]`);
    focusedRow?.scrollIntoView({ block: 'nearest' });
  }
}
