import { Component, Inject, OnDestroy, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatButtonModule } from '@angular/material/button';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { Subject, debounceTime, switchMap, takeUntil, catchError, of } from 'rxjs';
import { MatchingHttpService } from '../../../services/matching-http.service';
import { MatchingActionsService } from '../../../services/matching-actions.service';
import { EntityNode, MatchableEntity, PairComparison } from '../../../models/matching.model';
import { displayNameOfEntityNode } from '../../../shared/utils/matching-texts';
import { MatchingEvidenceComponent } from '../matching-evidence/matching-evidence.component';
import { backendErrorMessageOf } from '../../../shared/utils/backend-error-message';

export interface ManualMatchDialogData {
  dataSourceShortNameA: string;
  dataSourceShortNameB: string;
  typeGroupIdsAndLabels: { id: string; label: string }[];
  /** Pre-selects one side (from a row: "none of these, link manually"). */
  prefilledEntityNodeA?: EntityNode | null;
  prefilledEntityNodeB?: EntityNode | null;
}

/** One search column of the dialog: the entities of one data source. */
interface ManualMatchSide {
  dataSourceShortName: string;
  otherDataSourceShortName: string;
  searchText: string;
  matchableEntities: MatchableEntity[];
  selectedEntityNode: EntityNode | null;
  isLoading: boolean;
  searchTextChanged$: Subject<void>;
}

/** Links two entities by hand: one search column per source, the score of the chosen pair, then Link. */
@Component({
  selector: 'app-manual-match-dialog',
  standalone: true,
  imports: [CommonModule, FormsModule, MatDialogModule, MatButtonModule, MatCheckboxModule, MatFormFieldModule,
    MatInputModule, MatSelectModule, MatchingEvidenceComponent],
  template: `
    <h2 mat-dialog-title>Link two entities manually</h2>
    <mat-dialog-content class="text-sm">
      <div class="flex flex-wrap items-center gap-4 mb-2">
        <mat-form-field appearance="outline" subscriptSizing="dynamic" class="w-64">
          <mat-label>Type group</mat-label>
          <mat-select [(ngModel)]="typeGroupIdFilter" (selectionChange)="searchBothSides()">
            <mat-option [value]="null">All</mat-option>
            <mat-option *ngFor="let typeGroupIdAndLabel of manualMatchDialogData.typeGroupIdsAndLabels" [value]="typeGroupIdAndLabel.id">{{ typeGroupIdAndLabel.label }}</mat-option>
          </mat-select>
        </mat-form-field>
        <mat-checkbox [(ngModel)]="showOnlyUnmatchedEntities" (change)="searchBothSides()">Only entities without a counterpart in the other source</mat-checkbox>
      </div>
      <div class="grid grid-cols-2 gap-4">
        <div *ngFor="let side of manualMatchSides; let sideIndex = index" class="border rounded-lg p-2 flex flex-col border-gray-200">
          <div class="font-semibold mb-1">{{ side.dataSourceShortName }}</div>
          <mat-form-field appearance="outline" subscriptSizing="dynamic">
            <mat-label>Search by name or IRI</mat-label>
            <input matInput [(ngModel)]="side.searchText" (ngModelChange)="side.searchTextChanged$.next()">
          </mat-form-field>
          <div class="mt-2 h-64 overflow-y-auto">
            <div *ngIf="side.isLoading" class="text-xs text-gray-500 p-2">Searching…</div>
            <button *ngFor="let matchableEntity of side.matchableEntities" type="button"
                    class="w-full text-left px-2 py-1 rounded hover:bg-blue-50"
                    [ngClass]="side.selectedEntityNode?.iri === matchableEntity.node.iri ? 'bg-blue-100' : ''"
                    (click)="selectEntityNodeOnSide(sideIndex, matchableEntity.node)">
              <div class="font-medium">{{ displayNameOfEntityNode(matchableEntity.node) }}</div>
              <div class="text-xs text-gray-500">
                {{ matchableEntity.typeCuries.join(', ') }}
                <span *ngIf="matchableEntity.matchedWith.length" class="ml-1 text-emerald-700">· linked with {{ matchableEntity.matchedWith.length }}</span>
              </div>
            </button>
            <p *ngIf="!side.isLoading && !side.matchableEntities.length" class="text-xs text-gray-500 italic p-2">No entity.</p>
          </div>
        </div>
      </div>

      <div *ngIf="pairComparisonOfSelection as pairComparison" class="mt-3 p-3 rounded-lg bg-gray-50 border border-gray-200">
        <div class="mb-2">
          <span class="font-semibold">{{ pairComparison.score != null ? (pairComparison.score * 100 | number:'1.0-0') + ' %' : 'Not comparable' }}</span>
          <span class="text-gray-500 ml-2">{{ pairComparison.typeGroupLabel || 'no shared type group' }}</span>
        </div>
        <app-matching-evidence [evidence]="pairComparison.evidence" [entityALabel]="manualMatchSides[0].dataSourceShortName" [entityBLabel]="manualMatchSides[1].dataSourceShortName"></app-matching-evidence>
        <div *ngIf="pairComparison.blockingReasons.length" class="mt-2 p-2 rounded bg-amber-50 border border-amber-200 text-amber-800 text-xs">
          <p *ngFor="let blockingReason of pairComparison.blockingReasons">⚠ {{ blockingReason }}</p>
        </div>
        <mat-form-field appearance="outline" subscriptSizing="dynamic" class="w-full mt-2">
          <mat-label>Note (optional)</mat-label>
          <input matInput [(ngModel)]="manualLinkNote">
        </mat-form-field>
      </div>
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button (click)="dialogRef.close(hasCreatedLinks)">Close</button>
      <button mat-flat-button color="primary" [disabled]="!canCreateManualLink" (click)="createManualLink()">Link</button>
    </mat-dialog-actions>
  `
})
export class ManualMatchDialogComponent implements OnInit, OnDestroy {
  manualMatchSides: ManualMatchSide[];
  typeGroupIdFilter: string | null = null;
  showOnlyUnmatchedEntities = true;
  pairComparisonOfSelection: PairComparison | null = null;
  manualLinkNote = '';
  hasCreatedLinks = false;
  readonly displayNameOfEntityNode = displayNameOfEntityNode;
  private destroy$ = new Subject<void>();

  constructor(public dialogRef: MatDialogRef<ManualMatchDialogComponent, boolean>,
              @Inject(MAT_DIALOG_DATA) public manualMatchDialogData: ManualMatchDialogData,
              private matchingHttpService: MatchingHttpService,
              private matchingActionsService: MatchingActionsService) {
    this.manualMatchSides = [
      this.newManualMatchSide(manualMatchDialogData.dataSourceShortNameA, manualMatchDialogData.dataSourceShortNameB, manualMatchDialogData.prefilledEntityNodeA ?? null),
      this.newManualMatchSide(manualMatchDialogData.dataSourceShortNameB, manualMatchDialogData.dataSourceShortNameA, manualMatchDialogData.prefilledEntityNodeB ?? null)
    ];
  }

  ngOnInit(): void {
    this.manualMatchSides.forEach(side => {
      side.searchTextChanged$.pipe(
        debounceTime(250),
        switchMap(() => {
          side.isLoading = true;
          return this.matchingHttpService.searchMatchableEntities(side.dataSourceShortName, side.searchText, this.typeGroupIdFilter,
            this.showOnlyUnmatchedEntities ? side.otherDataSourceShortName : null).pipe(catchError(() => of([] as MatchableEntity[])));
        }),
        takeUntil(this.destroy$)
      ).subscribe(matchableEntities => {
        side.matchableEntities = matchableEntities;
        side.isLoading = false;
      });
    });
    this.searchBothSides();
    this.compareSelectedEntityNodes();
  }

  ngOnDestroy(): void {
    this.destroy$.next();
    this.destroy$.complete();
  }

  get canCreateManualLink(): boolean {
    return !!this.manualMatchSides[0].selectedEntityNode && !!this.manualMatchSides[1].selectedEntityNode && !!this.pairComparisonOfSelection
      && this.pairComparisonOfSelection.blockingReasons.length === 0;
  }

  searchBothSides(): void {
    this.manualMatchSides.forEach(side => side.searchTextChanged$.next());
  }

  selectEntityNodeOnSide(sideIndex: number, entityNode: EntityNode): void {
    this.manualMatchSides[sideIndex].selectedEntityNode = entityNode;
    this.compareSelectedEntityNodes();
  }

  createManualLink(): void {
    const [entityNodeA, entityNodeB] = [this.manualMatchSides[0].selectedEntityNode!, this.manualMatchSides[1].selectedEntityNode!];
    this.matchingActionsService.createManualLink(
      { dataSourceShortName: entityNodeA.dataSourceShortName, iri: entityNodeA.iri },
      { dataSourceShortName: entityNodeB.dataSourceShortName, iri: entityNodeB.iri },
      this.manualLinkNote || null).subscribe(() => {
      this.hasCreatedLinks = true;
      this.manualMatchSides.forEach(side => side.selectedEntityNode = null);
      this.pairComparisonOfSelection = null;
      this.manualLinkNote = '';
      this.searchBothSides();
    });
  }

  private compareSelectedEntityNodes(): void {
    const [entityNodeA, entityNodeB] = [this.manualMatchSides[0].selectedEntityNode, this.manualMatchSides[1].selectedEntityNode];
    this.pairComparisonOfSelection = null;
    if (!entityNodeA || !entityNodeB) return;
    this.matchingHttpService.comparePair(entityNodeA.dataSourceShortName, entityNodeA.iri, entityNodeB.dataSourceShortName, entityNodeB.iri).subscribe({
      next: pairComparison => this.pairComparisonOfSelection = pairComparison,
      error: err => this.pairComparisonOfSelection = {
        entityA: { node: entityNodeA, propertyValues: [] }, entityB: { node: entityNodeB, propertyValues: [] }, typeGroupId: null, typeGroupLabel: null,
        score: null, comparedWeight: null, isProposable: false, outcome: null, evidence: [], predicateIrisOfAAndBByConcept: {},
        existingLink: null, blockingReasons: [backendErrorMessageOf(err, 'Cannot compare the two entities.')]
      }
    });
  }

  private newManualMatchSide(dataSourceShortName: string, otherDataSourceShortName: string,
                             prefilledEntityNode: EntityNode | null): ManualMatchSide {
    return {
      dataSourceShortName, otherDataSourceShortName, searchText: prefilledEntityNode?.displayName ?? '', matchableEntities: [],
      selectedEntityNode: prefilledEntityNode, isLoading: false, searchTextChanged$: new Subject<void>()
    };
  }
}
