import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatButtonModule } from '@angular/material/button';
import { MatchingHttpService } from '../../../services/matching-http.service';
import { MatchCluster } from '../../../models/matching.model';
import { displayNameOfEntityNode } from '../../../shared/utils/matching-texts';
import { backendErrorMessageOf } from '../../../shared/utils/backend-error-message';

/** The entities linked across three or more data sources, conflicts first. */
@Component({
  selector: 'app-matching-clusters-dialog',
  standalone: true,
  imports: [CommonModule, MatDialogModule, MatButtonModule],
  template: `
    <h2 mat-dialog-title>Entities linked across several sources</h2>
    <mat-dialog-content class="text-sm">
      <p *ngIf="errorMessage" class="text-red-700">{{ errorMessage }}</p>
      <p *ngIf="clusters && !clusters.length" class="text-gray-500 italic">No entity is linked across three sources or more.</p>
      <div *ngFor="let cluster of clusters" class="mb-3 p-3 border rounded-lg" [ngClass]="cluster.hasConflict ? 'border-red-300 bg-red-50' : 'border-gray-200'">
        <div *ngIf="cluster.hasConflict" class="text-xs text-red-700 font-medium mb-1">⚠ Conflict in these links</div>
        <div class="flex flex-wrap gap-2 mb-2">
          <span *ngFor="let node of cluster.nodes" class="px-2 py-1 rounded bg-gray-100">
            {{ displayNameOfEntityNode(node) }} <span class="text-xs text-gray-500">({{ node.dataSourceShortName }})</span>
          </span>
        </div>
        <div class="text-xs text-gray-600">
          <div *ngFor="let link of cluster.links">
            {{ displayNameOfEntityNode(link.entityA) }} ≡ {{ displayNameOfEntityNode(link.entityB) }}
            <span class="ml-1 px-1 rounded" [ngClass]="matchStatusBadgeClass(link.status)">{{ link.status.toLowerCase() }}</span>
          </div>
        </div>
      </div>
    </mat-dialog-content>
    <mat-dialog-actions align="end"><button mat-button (click)="dialogRef.close()">Close</button></mat-dialog-actions>
  `
})
export class MatchingClustersDialogComponent implements OnInit {
  clusters: MatchCluster[] | null = null;
  errorMessage: string | null = null;
  readonly displayNameOfEntityNode = displayNameOfEntityNode;

  /** Clusters are shown from this many entities linked together. */
  readonly MINIMUM_CLUSTER_SIZE_SHOWN = 3;

  constructor(public dialogRef: MatDialogRef<MatchingClustersDialogComponent>, private matchingHttpService: MatchingHttpService) {}

  ngOnInit(): void {
    this.matchingHttpService.getClusters(this.MINIMUM_CLUSTER_SIZE_SHOWN).subscribe({
      next: clusters => this.clusters = clusters,
      error: err => this.errorMessage = backendErrorMessageOf(err, 'Cannot load the clusters.')
    });
  }

  matchStatusBadgeClass(matchStatus: string): string {
    return matchStatus === 'REJECTED' ? 'bg-red-100 text-red-700'
      : matchStatus === 'INFERRED' ? 'bg-sky-100 text-sky-700' : 'bg-emerald-100 text-emerald-700';
  }
}
