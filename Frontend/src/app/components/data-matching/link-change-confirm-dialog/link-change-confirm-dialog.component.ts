import { Component, Inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatButtonModule } from '@angular/material/button';
import { LinkChangeResult } from '../../../models/matching.model';
import { displayNameOfEntityNode } from '../../../shared/utils/matching-texts';

export interface LinkChangeConfirmDialogData {
  title: string;
  confirmLabel: string;
  result: LinkChangeResult;
}

/** Lists the side effects of a link change (computed by a dry run) before applying it. */
@Component({
  selector: 'app-link-change-confirm-dialog',
  standalone: true,
  imports: [CommonModule, MatDialogModule, MatButtonModule],
  template: `
    <h2 mat-dialog-title>{{ linkChangeConfirmDialogData.title }}</h2>
    <mat-dialog-content class="text-sm space-y-3">
      <div *ngIf="linkChangeConfirmDialogData.result.inferredAdded.length">
        <p class="font-medium text-emerald-700">{{ linkChangeConfirmDialogData.result.inferredAdded.length }} link(s) will be inferred:</p>
        <ul class="list-disc ml-5">
          <li *ngFor="let link of linkChangeConfirmDialogData.result.inferredAdded">
            {{ displayNameOfEntityNode(link.entityA) }} <span class="text-gray-500">({{ link.entityA.dataSourceShortName }})</span> ≡
            {{ displayNameOfEntityNode(link.entityB) }} <span class="text-gray-500">({{ link.entityB.dataSourceShortName }})</span>
          </li>
        </ul>
      </div>
      <div *ngIf="linkChangeConfirmDialogData.result.inferredRemoved.length">
        <p class="font-medium text-amber-700">{{ linkChangeConfirmDialogData.result.inferredRemoved.length }} inferred link(s) will be removed:</p>
        <ul class="list-disc ml-5">
          <li *ngFor="let link of linkChangeConfirmDialogData.result.inferredRemoved">
            {{ displayNameOfEntityNode(link.entityA) }} <span class="text-gray-500">({{ link.entityA.dataSourceShortName }})</span> ≡
            {{ displayNameOfEntityNode(link.entityB) }} <span class="text-gray-500">({{ link.entityB.dataSourceShortName }})</span>
          </li>
        </ul>
      </div>
      <div *ngIf="linkChangeConfirmDialogData.result.warnings.length" class="p-2 rounded bg-amber-50 border border-amber-200 text-amber-800">
        <p *ngFor="let warning of linkChangeConfirmDialogData.result.warnings">⚠ {{ warning }}</p>
      </div>
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button (click)="dialogRef.close(false)">Cancel</button>
      <button mat-flat-button color="primary" (click)="dialogRef.close(true)">{{ linkChangeConfirmDialogData.confirmLabel }}</button>
    </mat-dialog-actions>
  `
})
export class LinkChangeConfirmDialogComponent {
  readonly displayNameOfEntityNode = displayNameOfEntityNode;

  constructor(public dialogRef: MatDialogRef<LinkChangeConfirmDialogComponent, boolean>,
              @Inject(MAT_DIALOG_DATA) public linkChangeConfirmDialogData: LinkChangeConfirmDialogData) {}
}
