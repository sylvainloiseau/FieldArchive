import { Component, Inject, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { MatchingHttpService } from '../../../services/matching-http.service';
import { MatchingActionsService } from '../../../services/matching-actions.service';
import { EntityEditorDialogService } from '../../../services/entity-editor-dialog.service';
import { EntityNode, LinkAction, PairComparison, PropertyValues } from '../../../models/matching.model';
import { displayNameOfEntityNode } from '../../../shared/utils/matching-texts';
import { backendErrorMessageOf } from '../../../shared/utils/backend-error-message';

export interface MatchingComparisonDialogData {
  entityA: EntityNode;
  entityB: EntityNode;
}

/** One compared concept: its predicates and values on each side, and its score. */
interface ConceptComparisonRow {
  concept: string;
  predicatesA: string[];
  predicatesB: string[];
  valuesA: string[];
  valuesB: string[];
  score: number | null;
}

/**
 * Two entities side by side: the compared concepts aligned on one line each (e.g. foaf:name |
 * rico:name), then the other properties of each entity in its own graph. Closes with true when
 * a link changed.
 */
@Component({
  selector: 'app-matching-comparison-dialog',
  standalone: true,
  imports: [CommonModule, MatDialogModule, MatButtonModule, MatIconModule, MatProgressSpinnerModule],
  template: `
    <h2 mat-dialog-title>Compare</h2>
    <mat-dialog-content class="text-sm">
      <div *ngIf="isLoading" class="flex justify-center p-8"><mat-spinner diameter="32"></mat-spinner></div>
      <div *ngIf="errorMessage" class="p-3 rounded bg-red-50 text-red-700">{{ errorMessage }}</div>

      <ng-container *ngIf="pairComparison">
        <div class="grid grid-cols-[10rem_1fr_6rem_1fr] gap-2 items-start mb-3">
          <div></div>
          <div class="font-semibold">
            {{ displayNameOfEntityNode(pairComparison.entityA.node) }}
            <span class="ml-1 px-1.5 py-0.5 rounded bg-blue-50 text-blue-700 text-xs">{{ pairComparison.entityA.node.dataSourceShortName }}</span>
            <button class="ml-1 text-xs text-blue-600 underline" (click)="openEntityEditor(pairComparison.entityA.node.iri)">open</button>
            <div class="text-xs text-gray-400 break-all font-normal">{{ pairComparison.entityA.node.iri }}</div>
          </div>
          <div class="text-center">
            <div *ngIf="pairComparison.score != null" class="text-lg font-bold" [ngClass]="pairComparison.isProposable ? 'text-emerald-700' : 'text-gray-600'">
              {{ pairComparison.score * 100 | number:'1.0-0' }} %
            </div>
            <div class="text-xs text-gray-500">{{ pairComparison.typeGroupLabel || 'no shared type group' }}</div>
          </div>
          <div class="font-semibold">
            {{ displayNameOfEntityNode(pairComparison.entityB.node) }}
            <span class="ml-1 px-1.5 py-0.5 rounded bg-violet-50 text-violet-700 text-xs">{{ pairComparison.entityB.node.dataSourceShortName }}</span>
            <button class="ml-1 text-xs text-blue-600 underline" (click)="openEntityEditor(pairComparison.entityB.node.iri)">open</button>
            <div class="text-xs text-gray-400 break-all font-normal">{{ pairComparison.entityB.node.iri }}</div>
          </div>
        </div>

        <div *ngIf="comparisonOutcomeText" class="mb-2 text-xs text-gray-600">{{ comparisonOutcomeText }}</div>
        <div *ngIf="pairComparison.blockingReasons.length" class="mb-3 p-2 rounded bg-amber-50 border border-amber-200 text-amber-800 text-xs">
          <p *ngFor="let blockingReason of pairComparison.blockingReasons">⚠ {{ blockingReason }}</p>
        </div>
        <div *ngIf="pairComparison.existingLink" class="mb-3 text-xs">
          Current link: <span class="font-semibold">{{ pairComparison.existingLink.status }}</span>
          <span *ngIf="pairComparison.existingLink.note" class="text-gray-500"> — {{ pairComparison.existingLink.note }}</span>
        </div>

        <h3 class="text-xs uppercase tracking-wide text-gray-500 mb-1">Compared concepts</h3>
        <div *ngFor="let conceptRow of conceptRows" class="grid grid-cols-[10rem_1fr_6rem_1fr] gap-2 py-1 border-t border-gray-100">
          <div>
            <div class="font-medium">{{ conceptRow.concept }}</div>
          </div>
          <div>
            <div class="text-xs text-gray-400">{{ conceptRow.predicatesA.join(', ') || '—' }}</div>
            <div *ngFor="let value of conceptRow.valuesA" class="break-all">{{ value }}</div>
          </div>
          <div class="text-center text-xs" [ngClass]="conceptRow.score == null ? 'text-gray-400' : conceptRow.score >= 0.9 ? 'text-emerald-700' : conceptRow.score >= 0.6 ? 'text-amber-700' : 'text-red-600'">
            {{ conceptRow.score == null ? 'not compared' : (conceptRow.score * 100 | number:'1.0-0') + ' %' }}
          </div>
          <div>
            <div class="text-xs text-gray-400">{{ conceptRow.predicatesB.join(', ') || '—' }}</div>
            <div *ngFor="let value of conceptRow.valuesB" class="break-all">{{ value }}</div>
          </div>
        </div>
        <p *ngIf="!conceptRows.length" class="text-xs text-gray-500 italic">No concept of a shared type group.</p>

        <h3 class="text-xs uppercase tracking-wide text-gray-500 mt-4 mb-1">Other properties</h3>
        <div class="grid grid-cols-2 gap-4">
          <div>
            <div *ngFor="let propertyOfEntityA of otherPropertiesOfEntityA" class="py-0.5">
              <span class="text-xs text-gray-500">{{ propertyOfEntityA.curie }}</span>
              <div *ngFor="let value of propertyOfEntityA.values" class="break-all">{{ value }}</div>
            </div>
          </div>
          <div>
            <div *ngFor="let propertyOfEntityB of otherPropertiesOfEntityB" class="py-0.5">
              <span class="text-xs text-gray-500">{{ propertyOfEntityB.curie }}</span>
              <div *ngFor="let value of propertyOfEntityB.values" class="break-all">{{ value }}</div>
            </div>
          </div>
        </div>
      </ng-container>
    </mat-dialog-content>
    <mat-dialog-actions align="end" *ngIf="pairComparison">
      <button mat-button (click)="dialogRef.close(hasChangedLinks)">Close</button>
      <ng-container *ngIf="pairComparison.existingLink as existingLink">
        <ng-container [ngSwitch]="existingLink.status">
          <ng-container *ngSwitchCase="'PROPOSED'">
            <button mat-stroked-button color="warn" (click)="applyActionToExistingLink('REJECT')">Reject</button>
            <button mat-flat-button color="primary" [disabled]="existingLink.isSuperseded" (click)="applyActionToExistingLink('ACCEPT')">Accept</button>
          </ng-container>
          <ng-container *ngSwitchCase="'REJECTED'">
            <button mat-stroked-button (click)="applyActionToExistingLink('UNDO')">Undo rejection</button>
            <button mat-flat-button color="primary" [disabled]="pairComparison.blockingReasons.length > 0" (click)="createManualLink()">Link anyway</button>
          </ng-container>
          <ng-container *ngSwitchCase="'INFERRED'"></ng-container>
          <ng-container *ngSwitchDefault>
            <button mat-stroked-button color="warn" (click)="applyActionToExistingLink('REJECT')">Reject</button>
            <button mat-stroked-button (click)="applyActionToExistingLink('UNDO')">Undo</button>
          </ng-container>
        </ng-container>
      </ng-container>
      <button *ngIf="!pairComparison.existingLink" mat-flat-button color="primary"
              [disabled]="pairComparison.blockingReasons.length > 0" (click)="createManualLink()">Link</button>
    </mat-dialog-actions>
  `
})
export class MatchingComparisonDialogComponent implements OnInit {
  pairComparison: PairComparison | null = null;
  conceptRows: ConceptComparisonRow[] = [];
  otherPropertiesOfEntityA: PropertyValues[] = [];
  otherPropertiesOfEntityB: PropertyValues[] = [];
  isLoading = true;
  errorMessage: string | null = null;
  hasChangedLinks = false;
  readonly displayNameOfEntityNode = displayNameOfEntityNode;

  constructor(public dialogRef: MatDialogRef<MatchingComparisonDialogComponent, boolean>,
              @Inject(MAT_DIALOG_DATA) public matchingComparisonDialogData: MatchingComparisonDialogData,
              private matchingHttpService: MatchingHttpService,
              private matchingActionsService: MatchingActionsService,
              private entityEditorDialogService: EntityEditorDialogService) {}

  ngOnInit(): void {
    this.loadPairComparison();
  }

  get comparisonOutcomeText(): string | null {
    switch (this.pairComparison?.outcome) {
      case 'PROPOSABLE': return 'Above the threshold, with enough evidence: the algorithm proposes this pair.';
      case 'BELOW_THRESHOLD': return 'Below the threshold: the algorithm would not propose this pair.';
      case 'INSUFFICIENT_EVIDENCE': return 'Not enough comparable properties (or a required one is missing) to propose this pair.';
      case 'NO_SHARED_GROUP': return 'The two entities share no type group: the algorithm never compares them.';
      default: return null;
    }
  }

  private loadPairComparison(): void {
    this.isLoading = true;
    const { entityA, entityB } = this.matchingComparisonDialogData;
    this.matchingHttpService.comparePair(entityA.dataSourceShortName, entityA.iri, entityB.dataSourceShortName, entityB.iri).subscribe({
      next: pairComparison => {
        this.pairComparison = pairComparison;
        this.buildConceptRows(pairComparison);
        this.isLoading = false;
      },
      error: err => {
        this.errorMessage = backendErrorMessageOf(err, 'Cannot compare the two entities.');
        this.isLoading = false;
      }
    });
  }

  private buildConceptRows(pairComparison: PairComparison): void {
    const propertyOfEntityAByPredicate = new Map(pairComparison.entityA.propertyValues.map(property => [property.predicateIri, property]));
    const propertyOfEntityBByPredicate = new Map(pairComparison.entityB.propertyValues.map(property => [property.predicateIri, property]));
    const predicatesShownInConceptRows = new Set<string>();
    this.conceptRows = Object.entries(pairComparison.predicateIrisOfAAndBByConcept).map(([concept, [predicatesOfA, predicatesOfB]]) => {
      predicatesOfA.forEach(predicate => predicatesShownInConceptRows.add('A' + predicate));
      predicatesOfB.forEach(predicate => predicatesShownInConceptRows.add('B' + predicate));
      const conceptEvidence = pairComparison.evidence.find(evidence => evidence.conceptName === concept);
      return {
        concept,
        predicatesA: predicatesOfA.map(predicate => propertyOfEntityAByPredicate.get(predicate)?.curie ?? predicate),
        predicatesB: predicatesOfB.map(predicate => propertyOfEntityBByPredicate.get(predicate)?.curie ?? predicate),
        valuesA: predicatesOfA.flatMap(predicate => propertyOfEntityAByPredicate.get(predicate)?.values ?? []),
        valuesB: predicatesOfB.flatMap(predicate => propertyOfEntityBByPredicate.get(predicate)?.values ?? []),
        score: conceptEvidence ? conceptEvidence.score : null
      };
    });
    this.otherPropertiesOfEntityA = pairComparison.entityA.propertyValues.filter(property => !predicatesShownInConceptRows.has('A' + property.predicateIri));
    this.otherPropertiesOfEntityB = pairComparison.entityB.propertyValues.filter(property => !predicatesShownInConceptRows.has('B' + property.predicateIri));
  }

  applyActionToExistingLink(linkAction: LinkAction): void {
    const existingLink = this.pairComparison?.existingLink;
    if (!existingLink) return;
    this.matchingActionsService.applyLinkAction(existingLink, linkAction).subscribe(() => {
      this.hasChangedLinks = true;
      this.loadPairComparison();
    });
  }

  createManualLink(): void {
    this.matchingActionsService.createManualLink(this.matchingComparisonDialogData.entityA, this.matchingComparisonDialogData.entityB).subscribe(() => {
      this.hasChangedLinks = true;
      this.loadPairComparison();
    });
  }

  openEntityEditor(entityIri: string): void {
    this.entityEditorDialogService.loadOntologyCatalogThenOpenEntityEditor(entityIri).subscribe();
  }
}
