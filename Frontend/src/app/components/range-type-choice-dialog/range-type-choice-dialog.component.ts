import { Component, Inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatButtonModule } from '@angular/material/button';

/** One range type offered by the "Choose a type" dialog. */
export interface RangeTypeChoice {
  iri: string;
  localName: string;
}

/** The data of the "Choose a type" dialog: the range types of an object property. */
export interface RangeTypeChoiceDialogData {
  rangeTypeChoices: RangeTypeChoice[];
}

/** Asks which type to create when a property accepts several ("Choose a type"). Closes with the chosen range type. */
@Component({
  selector: 'app-range-type-choice-dialog',
  standalone: true,
  imports: [
    CommonModule,
    MatDialogModule,
    MatButtonModule
  ],
  template: `
    <h2 mat-dialog-title>Choose a type</h2>
    <mat-dialog-content class="text-sm">
      <p class="text-gray-600 mb-2">This property accepts several types. Which one do you want to create?</p>
      <div class="border rounded-lg divide-y border-gray-200 divide-gray-200">
        <button
          *ngFor="let rangeTypeChoice of rangeTypeChoiceDialogData.rangeTypeChoices"
          type="button"
          (click)="closeWithChosenRangeType(rangeTypeChoice)"
          class="w-full text-left px-3 py-2 hover:bg-blue-50">
          <div class="font-medium text-gray-900">{{ rangeTypeChoice.localName }}</div>
          <div class="text-xs text-gray-400 break-all">{{ rangeTypeChoice.iri }}</div>
        </button>
      </div>
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button mat-dialog-close>Cancel</button>
    </mat-dialog-actions>
  `
})
export class RangeTypeChoiceDialogComponent {

  constructor(
    private dialogRef: MatDialogRef<RangeTypeChoiceDialogComponent>,
    @Inject(MAT_DIALOG_DATA) public rangeTypeChoiceDialogData: RangeTypeChoiceDialogData
  ) {}

  closeWithChosenRangeType(rangeTypeChoice: RangeTypeChoice): void {
    this.dialogRef.close(rangeTypeChoice);
  }
}
