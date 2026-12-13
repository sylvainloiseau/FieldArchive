import { Component, Inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatButtonModule } from '@angular/material/button';

/** One label / value line describing what is confirmed (e.g. Name, IRI). */
export interface ConfirmDialogDetail {
  label: string;
  value: string | null | undefined;
  /** Shown in a monospace font (an IRI, a path). */
  isMonospace?: boolean;
}

export interface ConfirmDialogData {
  title: string;
  message?: string;
  details?: ConfirmDialogDetail[];
  confirmLabel: string;
  /** A destructive action: the confirm button is red. */
  isDestructive?: boolean;
}

/** A confirmation dialog; closes with true when confirmed. */
@Component({
  selector: 'app-confirm-dialog',
  standalone: true,
  imports: [CommonModule, MatDialogModule, MatButtonModule],
  template: `
    <h2 mat-dialog-title>{{ confirmDialogData.title }}</h2>
    <mat-dialog-content class="text-sm space-y-3">
      <p *ngIf="confirmDialogData.message" class="text-gray-600">{{ confirmDialogData.message }}</p>
      <div *ngFor="let confirmedDetail of confirmDialogData.details ?? []">
        <div class="section-label">{{ confirmedDetail.label }}</div>
        <div class="break-all" [ngClass]="confirmedDetail.isMonospace ? 'text-xs text-gray-500 font-mono' : 'text-gray-900'">{{ confirmedDetail.value || '—' }}</div>
      </div>
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button (click)="dialogRef.close(false)">Cancel</button>
      <button mat-flat-button [color]="confirmDialogData.isDestructive ? 'warn' : 'primary'" (click)="dialogRef.close(true)">{{ confirmDialogData.confirmLabel }}</button>
    </mat-dialog-actions>
  `
})
export class ConfirmDialogComponent {
  constructor(public dialogRef: MatDialogRef<ConfirmDialogComponent, boolean>,
              @Inject(MAT_DIALOG_DATA) public confirmDialogData: ConfirmDialogData) {}
}
