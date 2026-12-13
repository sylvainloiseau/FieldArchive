import { Component, EventEmitter, Input, Output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { MatTooltipModule } from '@angular/material/tooltip';
import { SourcePairOverview } from '../../../models/matching.model';
import { LABEL_BY_STALE_REASON } from '../../../shared/utils/matching-texts';

/** Every unordered pair of data sources, with its counts and whether its proposals are out of date. */
@Component({
  selector: 'app-source-pair-list',
  standalone: true,
  imports: [CommonModule, MatTooltipModule],
  template: `
    <div class="flex flex-col gap-1">
      <button *ngFor="let sourcePair of sourcePairs" type="button"
              class="text-left px-3 py-2 rounded-lg border transition-colors"
              [ngClass]="sourcePair.sourcePairKey === selectedSourcePairKey ? 'bg-blue-50 border-blue-300' : 'bg-white border-gray-200 hover:bg-gray-50'"
              (click)="sourcePairSelected.emit(sourcePair)">
        <div class="flex items-center gap-1 text-sm font-medium">
          <span class="truncate">{{ sourcePair.dataSourceShortNameA }}</span>
          <span class="text-gray-400">⇄</span>
          <span class="truncate">{{ sourcePair.dataSourceShortNameB }}</span>
          <span class="flex-1"></span>
          <span *ngIf="sourcePair.isStale" class="text-amber-500" [matTooltip]="staleReasonsTooltip(sourcePair)">⟳</span>
        </div>
        <div class="flex flex-wrap gap-2 text-xs mt-0.5">
          <span *ngIf="!sourcePair.lastRun && !hasAnyLink(sourcePair)" class="text-gray-400">never run</span>
          <span *ngIf="sourcePair.toReviewLinkCount" class="text-blue-700" matTooltip="To review">▲ {{ sourcePair.toReviewLinkCount }}</span>
          <span *ngIf="confirmedLinkCount(sourcePair)" class="text-emerald-700" matTooltip="Accepted or manual">✓ {{ confirmedLinkCount(sourcePair) }}</span>
          <span *ngIf="sourcePair.linkCountByStatus['INFERRED']" class="text-sky-700" matTooltip="Inferred">≡ {{ sourcePair.linkCountByStatus['INFERRED'] }}</span>
          <span *ngIf="sourcePair.linkCountByStatus['REJECTED']" class="text-red-600" matTooltip="Rejected">✗ {{ sourcePair.linkCountByStatus['REJECTED'] }}</span>
          <span *ngIf="sourcePair.orphanedLinkCount" class="text-gray-500" matTooltip="Links to entities that no longer exist">⚠ {{ sourcePair.orphanedLinkCount }}</span>
        </div>
      </button>
      <p *ngIf="!sourcePairs.length" class="text-sm text-gray-500 italic p-2">At least two data sources are needed.</p>
    </div>
  `
})
export class SourcePairListComponent {
  @Input() sourcePairs: SourcePairOverview[] = [];
  @Input() selectedSourcePairKey: string | null = null;
  @Output() sourcePairSelected = new EventEmitter<SourcePairOverview>();

  confirmedLinkCount(sourcePair: SourcePairOverview): number {
    return (sourcePair.linkCountByStatus['ACCEPTED'] ?? 0) + (sourcePair.linkCountByStatus['MANUAL'] ?? 0);
  }

  hasAnyLink(sourcePair: SourcePairOverview): boolean {
    return Object.values(sourcePair.linkCountByStatus).some(linkCount => linkCount > 0);
  }

  staleReasonsTooltip(sourcePair: SourcePairOverview): string {
    return 'To rerun: ' + sourcePair.staleReasons.map(staleReason => LABEL_BY_STALE_REASON[staleReason]).join('; ');
  }
}
