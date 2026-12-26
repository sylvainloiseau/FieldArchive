import { Component, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { DescriptionCandidate } from '../../../models/file-association.model';
import { countText } from '../../../shared/utils/file-texts';

export interface AddFileChoiceDialogData {
  fileName: string;
  candidate: DescriptionCandidate;
}

/** ANOTHER_PART: a File of the same Instantiation; ANOTHER_INSTANTIATION: a new Instantiation of the same Record. */
export type AddFileChoice = 'ANOTHER_PART' | 'ANOTHER_INSTANTIATION';

/** Asked before a file is added to an Instantiation that has files already: the next part of it, or another version of its record. */
@Component({
  selector: 'app-add-file-choice-dialog',
  standalone: true,
  imports: [FormsModule, MatButtonModule, MatDialogModule],
  template: `
    <h2 mat-dialog-title>What is {{ dialogData.fileName }}?</h2>
    <mat-dialog-content class="text-sm space-y-3">
      <p class="text-gray-600">"{{ dialogData.candidate.entity.name }}" already has {{ countText(dialogData.candidate.fileCount, 'file') }}.</p>
      <label class="flex items-start gap-2 cursor-pointer">
        <input type="radio" name="add-file-choice" class="mt-1" value="ANOTHER_PART" [(ngModel)]="addFileChoice">
        <span><strong>Another part of the same instantiation</strong><br><span class="text-gray-500">the next file of a recording cut in several files, another page…</span></span>
      </label>
      @if (record) {
        <label class="flex items-start gap-2 cursor-pointer">
          <input type="radio" name="add-file-choice" class="mt-1" value="ANOTHER_INSTANTIATION" [(ngModel)]="addFileChoice">
          <span><strong>Another instantiation of "{{ record.name }}"</strong><br><span class="text-gray-500">the same content in another format or quality</span></span>
        </label>
      }
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button mat-dialog-close>Cancel</button>
      <button mat-flat-button color="primary" (click)="dialogRef.close(addFileChoice)">Associate</button>
    </mat-dialog-actions>
  `
})
export class AddFileChoiceDialogComponent {
  readonly dialogData = inject<AddFileChoiceDialogData>(MAT_DIALOG_DATA);
  readonly dialogRef = inject<MatDialogRef<AddFileChoiceDialogComponent, AddFileChoice>>(MatDialogRef);
  readonly record = this.dialogData.candidate.recordResources[0] ?? null;
  readonly countText = countText;
  addFileChoice: AddFileChoice = 'ANOTHER_PART';
}
