import { Component, Input, OnChanges } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { Subscription } from 'rxjs';
import { MatchingSettingsHttpService } from '../../../services/matching-settings-http.service';
import { MatchingConfiguration, MatchingPreview, PreviewSample } from '../../../models/matching.model';
import { displayNameOfEntityNode } from '../../../shared/utils/matching-texts';
import { backendErrorMessageOf } from '../../../shared/utils/backend-error-message';

/**
 * Runs the unsaved configuration on one pair of sources (nothing is written) and compares the
 * result with the current proposals and with the decisions already taken.
 */
@Component({
  selector: 'app-matching-preview-panel',
  standalone: true,
  imports: [CommonModule, FormsModule, MatButtonModule, MatProgressBarModule],
  template: `
    <div class="flex flex-wrap items-center gap-3">
      <span class="text-sm font-medium">Preview on</span>
      <select class="border rounded px-2 py-1 text-sm border-gray-200" [(ngModel)]="selectedSourcePairKey">
        <option *ngFor="let sourcePair of sourcePairs" [value]="sourcePair.sourcePairKey">{{ sourcePair.dataSourceShortNameA }} ⇄ {{ sourcePair.dataSourceShortNameB }}</option>
      </select>
      <button mat-stroked-button color="primary" [disabled]="!selectedSourcePairKey || isRunning" (click)="runPreview()">▶ Preview</button>
      <button mat-button *ngIf="isRunning" (click)="ignorePreviewResult()">Cancel</button>
      <span class="text-xs text-gray-500">Runs the settings being edited; nothing is saved.</span>
    </div>
    <mat-progress-bar *ngIf="isRunning" mode="indeterminate" class="mt-2"></mat-progress-bar>
    <p *ngIf="errorMessage" class="mt-2 text-sm text-red-700">{{ errorMessage }}</p>

    <div *ngIf="matchingPreview as preview" class="mt-3 grid grid-cols-1 lg:grid-cols-3 gap-4 text-sm">
      <div>
        <div class="font-medium mb-1">Proposals</div>
        <p>{{ preview.summary.proposalCount }} proposal(s):
          <span class="text-emerald-700">+{{ preview.proposalDiff.addedCount }}</span>
          <span class="text-red-600 ml-1">−{{ preview.proposalDiff.removedCount }}</span>
          <span class="text-gray-500 ml-1">{{ preview.proposalDiff.unchangedCount }} unchanged</span>
        </p>
        <p class="text-xs text-gray-500">{{ preview.summary.comparedPairCount }} pair(s) compared ·
          {{ preview.summary.insufficientEvidenceCount }} without enough evidence · {{ preview.summary.belowThresholdCount }} below the threshold</p>
        <button *ngIf="preview.proposalDiff.samplesAdded.length || preview.proposalDiff.samplesRemoved.length" type="button"
                class="text-xs text-blue-700 mt-1" (click)="isDifferenceShown = !isDifferenceShown">
          {{ isDifferenceShown ? 'Hide' : 'Show' }} new / lost proposals
        </button>
        <div *ngIf="isDifferenceShown" class="mt-1 text-xs space-y-0.5">
          <div *ngFor="let previewSample of preview.proposalDiff.samplesAdded" class="text-emerald-700">+ {{ previewSampleText(previewSample) }}</div>
          <div *ngFor="let previewSample of preview.proposalDiff.samplesRemoved" class="text-red-600">− {{ previewSampleText(previewSample) }}</div>
        </div>
      </div>
      <div>
        <div class="font-medium mb-1">Your past decisions</div>
        <p>Confirmed links found again: <b>{{ preview.decisionAgreement.confirmedAboveThresholdCount }}</b>
          / {{ preview.decisionAgreement.confirmedAboveThresholdCount + preview.decisionAgreement.confirmedBelowThresholdCount }}</p>
        <p>Rejected pairs that would be proposed: <b [ngClass]="preview.decisionAgreement.rejectedAboveThresholdCount ? 'text-red-600' : ''">{{ preview.decisionAgreement.rejectedAboveThresholdCount }}</b>
          / {{ preview.decisionAgreement.rejectedAboveThresholdCount + preview.decisionAgreement.rejectedBelowThresholdCount }}</p>
        <div class="mt-1 text-xs space-y-0.5">
          <div *ngFor="let previewSample of preview.decisionAgreement.samples" class="text-gray-600">
            {{ previewSample.status === 'REJECTED' ? 'rejected, would be proposed:' : 'confirmed, not found:' }} {{ previewSampleText(previewSample) }}
          </div>
        </div>
      </div>
      <div>
        <div class="font-medium mb-1">Scores of the compared pairs</div>
        <div class="relative flex items-end gap-px h-20 border-b border-gray-300">
          <div *ngFor="let pairCountOfBin of preview.scoreHistogram; let i = index" class="flex-1 rounded-t"
               [ngClass]="i / 20 >= defaultThreshold ? 'bg-emerald-400' : 'bg-gray-300'"
               [style.height.%]="highestHistogramCount(preview) ? (pairCountOfBin / highestHistogramCount(preview)) * 100 : 0" [title]="(i * 5) + '–' + (i * 5 + 5) + ' %: ' + pairCountOfBin"></div>
          <div class="absolute top-0 bottom-0 border-l-2 border-dashed border-red-400" [style.left.%]="defaultThreshold * 100"></div>
        </div>
        <div class="flex justify-between text-[10px] text-gray-500"><span>0 %</span><span>threshold {{ defaultThreshold * 100 | number:'1.0-0' }} %</span><span>100 %</span></div>
      </div>
    </div>
  `
})
export class MatchingPreviewPanelComponent implements OnChanges {
  @Input({ required: true }) configurationToPreview!: MatchingConfiguration;
  @Input() dataSourceShortNames: string[] = [];

  selectedSourcePairKey = '';
  sourcePairs: { sourcePairKey: string; dataSourceShortNameA: string; dataSourceShortNameB: string }[] = [];
  isRunning = false;
  errorMessage: string | null = null;
  matchingPreview: MatchingPreview | null = null;
  isDifferenceShown = false;
  private previewSubscription: Subscription | null = null;

  constructor(private matchingSettingsHttpService: MatchingSettingsHttpService) {}

  ngOnChanges(): void {
    const sortedShortNames = [...this.dataSourceShortNames].sort();
    this.sourcePairs = [];
    for (let firstIndex = 0; firstIndex < sortedShortNames.length; firstIndex++) {
      for (let secondIndex = firstIndex + 1; secondIndex < sortedShortNames.length; secondIndex++) {
        this.sourcePairs.push({
          sourcePairKey: `${sortedShortNames[firstIndex]}⇄${sortedShortNames[secondIndex]}`,
          dataSourceShortNameA: sortedShortNames[firstIndex],
          dataSourceShortNameB: sortedShortNames[secondIndex]
        });
      }
    }
    if (!this.sourcePairs.some(sourcePair => sourcePair.sourcePairKey === this.selectedSourcePairKey)) {
      this.selectedSourcePairKey = this.sourcePairs[0]?.sourcePairKey ?? '';
    }
  }

  get defaultThreshold(): number {
    return this.configurationToPreview?.defaults?.threshold ?? 0.75;
  }

  highestHistogramCount(matchingPreview: MatchingPreview): number {
    return Math.max(...matchingPreview.scoreHistogram);
  }

  previewSampleText(previewSample: PreviewSample): string {
    return `${displayNameOfEntityNode(previewSample.entityA)} / ${displayNameOfEntityNode(previewSample.entityB)} (${Math.round(previewSample.score * 100)} %)`;
  }

  runPreview(): void {
    const sourcePair = this.sourcePairs.find(candidatePair => candidatePair.sourcePairKey === this.selectedSourcePairKey);
    if (!sourcePair) return;
    this.isRunning = true;
    this.errorMessage = null;
    this.previewSubscription = this.matchingSettingsHttpService.previewConfiguration(
      this.configurationToPreview, sourcePair.dataSourceShortNameA, sourcePair.dataSourceShortNameB).subscribe({
      next: matchingPreview => {
        this.matchingPreview = matchingPreview;
        this.isRunning = false;
      },
      error: err => {
        this.errorMessage = backendErrorMessageOf(err, 'Cannot compute the preview.');
        this.isRunning = false;
      }
    });
  }

  /** Ignores the result; the backend finishes the (read-only) computation anyway. */
  ignorePreviewResult(): void {
    this.previewSubscription?.unsubscribe();
    this.isRunning = false;
  }
}
