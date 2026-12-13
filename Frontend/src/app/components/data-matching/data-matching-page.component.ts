import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, Router, RouterModule } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatSnackBar } from '@angular/material/snack-bar';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatchingHttpService } from '../../services/matching-http.service';
import { MatchingSettingsHttpService } from '../../services/matching-settings-http.service';
import { MatchingOverview, SourcePairOverview } from '../../models/matching.model';
import { displayNameOfEntityNode } from '../../shared/utils/matching-texts';
import { SourcePairListComponent } from './source-pair-list/source-pair-list.component';
import { MatchingReviewPanelComponent, ReviewTab } from './matching-review-panel/matching-review-panel.component';
import { MatchingClustersDialogComponent } from './matching-clusters-dialog/matching-clusters-dialog.component';
import { backendErrorMessageOf } from '../../shared/utils/backend-error-message';

/**
 * The data matching page: the pairs of data sources on the left, the review of the selected
 * pair on the right. The selection is kept in the query parameters (?a=&b=&tab=).
 */
@Component({
  selector: 'app-data-matching-page',
  standalone: true,
  imports: [CommonModule, RouterModule, MatButtonModule, MatProgressBarModule, SourcePairListComponent,
    MatchingReviewPanelComponent],
  template: `
    <div class="flex flex-col h-full bg-gray-50">
      <div class="px-6 pt-4 pb-2 flex items-center gap-3">
        <button mat-button routerLink="/data-sources">← Data sources</button>
        <h1 class="text-xl font-semibold">Data matching</h1>
        <span class="flex-1"></span>
        <button mat-stroked-button (click)="openMatchingClustersDialog()">Linked across sources</button>
        <button mat-stroked-button routerLink="/data-matching/settings">⚙ Settings</button>
      </div>
      <mat-progress-bar *ngIf="isLoading" mode="indeterminate"></mat-progress-bar>

      <div class="px-6 space-y-2">
        <div *ngIf="overview?.configurationError" class="p-3 rounded-lg bg-red-50 border border-red-200 text-red-800 text-sm">
          {{ overview?.configurationError }} <a routerLink="/data-matching/settings" class="underline">Open the settings</a>
        </div>
        <div *ngIf="overview?.matchingFileWarning" class="p-3 rounded-lg bg-amber-50 border border-amber-200 text-amber-800 text-sm">
          ⚠ {{ overview?.matchingFileWarning }}
        </div>
        <div *ngIf="overview?.conflicts?.length" class="p-3 rounded-lg bg-red-50 border border-red-200 text-red-800 text-sm">
          <div class="font-medium">⚠ {{ overview!.conflicts.length }} conflict(s) between the links</div>
          <div *ngFor="let conflict of overview!.conflicts" class="mt-1">
            {{ conflict.message }}
            <span class="text-red-600">({{ conflictNodesText(conflict.nodes) }})</span>
          </div>
        </div>
      </div>

      <div class="flex flex-1 overflow-hidden gap-4 p-6 pt-3">
        <aside class="w-80 flex flex-col overflow-y-auto">
          <h2 class="text-xs uppercase tracking-wide text-gray-500 mb-2">Source pairs</h2>
          <app-source-pair-list [sourcePairs]="overview?.sourcePairs ?? []" [selectedSourcePairKey]="selectedSourcePair?.sourcePairKey ?? null"
                                  (sourcePairSelected)="selectSourcePair($event)"></app-source-pair-list>
          <button mat-flat-button color="primary" class="mt-3" [disabled]="isRunningAllSourcePairs || (overview?.sourcePairs?.length ?? 0) === 0"
                  (click)="runAllSourcePairs()">▶ Run all pairs</button>
          <p class="text-xs text-gray-500 mt-3">
            ▲ to review · ✓ confirmed · ≡ inferred · ✗ rejected · ⚠ orphaned · ⟳ to rerun
          </p>
        </aside>
        <section class="flex-1 overflow-hidden bg-white rounded-xl border p-4 border-gray-200">
          <app-matching-review-panel *ngIf="selectedSourcePair; else noSourcePairSelected" [sourcePair]="selectedSourcePair" [typeGroupIdsAndLabels]="typeGroupIdsAndLabels"
                                     [initialReviewTab]="initialReviewTab" (linksChanged)="reloadOverview()" (reviewTabChanged)="onReviewTabChanged($event)">
          </app-matching-review-panel>
          <ng-template #noSourcePairSelected>
            <p class="text-sm text-gray-500 p-6">Select a pair of data sources.</p>
          </ng-template>
        </section>
      </div>
    </div>
  `
})
export class DataMatchingPageComponent implements OnInit {
  overview: MatchingOverview | null = null;
  selectedSourcePair: SourcePairOverview | null = null;
  typeGroupIdsAndLabels: { id: string; label: string }[] = [];
  initialReviewTab: ReviewTab = 'toReview';
  isLoading = false;
  isRunningAllSourcePairs = false;

  constructor(private matchingHttpService: MatchingHttpService,
              private matchingSettingsHttpService: MatchingSettingsHttpService,
              private route: ActivatedRoute,
              private router: Router,
              private matDialog: MatDialog,
              private snackBar: MatSnackBar) {}

  ngOnInit(): void {
    const params = this.route.snapshot.queryParamMap;
    const reviewTab = params.get('tab') as ReviewTab | null;
    if (reviewTab) this.initialReviewTab = reviewTab;
    this.reloadOverview(params.get('a'), params.get('b'));
    this.matchingSettingsHttpService.getConfiguration().subscribe({
      next: configurationEnvelope => this.typeGroupIdsAndLabels = configurationEnvelope.configuration.typeGroups.map(typeGroup => ({ id: typeGroup.id, label: typeGroup.label })),
      error: () => this.typeGroupIdsAndLabels = []
    });
  }

  reloadOverview(dataSourceAToSelect: string | null = null, dataSourceBToSelect: string | null = null): void {
    this.isLoading = true;
    this.matchingHttpService.getMatchingOverview().subscribe({
      next: overview => {
        this.overview = overview;
        this.isLoading = false;
        const dataSourceShortNameA = dataSourceAToSelect ?? this.selectedSourcePair?.dataSourceShortNameA;
        const dataSourceShortNameB = dataSourceBToSelect ?? this.selectedSourcePair?.dataSourceShortNameB;
        const sourcePairToSelect = overview.sourcePairs.find(sourcePair =>
          (sourcePair.dataSourceShortNameA === dataSourceShortNameA && sourcePair.dataSourceShortNameB === dataSourceShortNameB)
          || (sourcePair.dataSourceShortNameA === dataSourceShortNameB && sourcePair.dataSourceShortNameB === dataSourceShortNameA));
        // A pair no longer in the overview (a source deleted) is no longer selected.
        const wasSourcePairSelected = this.selectedSourcePair !== null;
        this.selectedSourcePair = sourcePairToSelect ?? null;
        if (wasSourcePairSelected && !sourcePairToSelect) {
          this.router.navigate([], { queryParams: { a: null, b: null }, queryParamsHandling: 'merge', replaceUrl: true });
        }
      },
      error: err => {
        this.isLoading = false;
        this.snackBar.open(backendErrorMessageOf(err, 'Cannot load the data matching overview.'), 'Close', { duration: 8000 });
      }
    });
  }

  selectSourcePair(sourcePair: SourcePairOverview): void {
    this.selectedSourcePair = sourcePair;
    this.router.navigate([], { queryParams: { a: sourcePair.dataSourceShortNameA, b: sourcePair.dataSourceShortNameB }, queryParamsHandling: 'merge', replaceUrl: true });
  }

  onReviewTabChanged(reviewTab: ReviewTab): void {
    this.router.navigate([], { queryParams: { tab: reviewTab }, queryParamsHandling: 'merge', replaceUrl: true });
  }

  runAllSourcePairs(): void {
    this.isRunningAllSourcePairs = true;
    this.matchingHttpService.runMatchingOfAllSourcePairs().subscribe({
      next: summaries => {
        this.isRunningAllSourcePairs = false;
        const total = summaries.reduce((proposalCountSoFar, summary) => proposalCountSoFar + summary.proposalCount, 0);
        this.snackBar.open(`${summaries.length} pair(s) run, ${total} proposal(s)`, 'Close', { duration: 5000 });
        this.reloadOverview();
      },
      error: err => {
        this.isRunningAllSourcePairs = false;
        this.snackBar.open(backendErrorMessageOf(err, 'The matching run failed.'), 'Close', { duration: 8000 });
      }
    });
  }

  openMatchingClustersDialog(): void {
    this.matDialog.open(MatchingClustersDialogComponent, { width: '800px', maxWidth: '95vw', maxHeight: '90vh' });
  }

  conflictNodesText(entityNodes: { dataSourceShortName: string; iri: string; label?: string | null }[]): string {
    return entityNodes.map(entityNode => `${entityNode.dataSourceShortName}: ${displayNameOfEntityNode(entityNode)}`).join(', ');
  }
}
