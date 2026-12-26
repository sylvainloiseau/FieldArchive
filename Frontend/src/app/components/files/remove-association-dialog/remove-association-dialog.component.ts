import { Component, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { AssociationRemovalResult } from '../../../models/file-association.model';
import { ItemAssociation } from '../../../models/folder-item.model';
import { countText } from '../../../shared/utils/file-texts';

export interface RemoveAssociationDialogData {
  itemName: string;
  association: ItemAssociation;
  /** What removing the association with its files does. */
  dryRunResult: AssociationRemovalResult;
}

export interface RemoveAssociationChoice {
  /** A folder that is one instantiation: its files stay in the Instantiation. */
  areFilesKept: boolean;
}

/** Confirms the removal of an association; for a folder that is one instantiation, asks what its files become. */
@Component({
  selector: 'app-remove-association-dialog',
  standalone: true,
  imports: [FormsModule, MatButtonModule, MatDialogModule],
  template: `
    <h2 mat-dialog-title>Remove this association?</h2>
    <mat-dialog-content class="text-sm space-y-3">
      <p class="text-gray-600">"{{ dialogData.itemName }}" is no longer linked to "{{ dialogData.association.describedEntity.name }}". Neither the {{ isFolder ? 'folder' : 'file' }} nor the entity is deleted.</p>
      @if (isFolderOfOneInstantiation) {
        <label class="flex items-start gap-2 cursor-pointer">
          <input type="radio" name="files-kept" class="mt-1" [value]="false" [(ngModel)]="areFilesKept">
          <span>Remove the folder and its {{ countText(dialogData.dryRunResult.removedFileCount, 'file') }}</span>
        </label>
        <label class="flex items-start gap-2 cursor-pointer">
          <input type="radio" name="files-kept" class="mt-1" [value]="true" [(ngModel)]="areFilesKept">
          <span>Remove the folder only: its files stay in the instantiation</span>
        </label>
      }
      @if (dialogData.dryRunResult.keptDescribedFileCount) {
        <p class="text-gray-600">{{ countText(dialogData.dryRunResult.keptDescribedFileCount, 'file') }} that you described keep their description.</p>
      }
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button mat-dialog-close>Cancel</button>
      <button mat-flat-button color="warn" (click)="dialogRef.close({ areFilesKept })">Remove</button>
    </mat-dialog-actions>
  `
})
export class RemoveAssociationDialogComponent {
  readonly dialogData = inject<RemoveAssociationDialogData>(MAT_DIALOG_DATA);
  readonly dialogRef = inject<MatDialogRef<RemoveAssociationDialogComponent, RemoveAssociationChoice>>(MatDialogRef);
  readonly isFolder = this.dialogData.association.folderRole !== null;
  readonly isFolderOfOneInstantiation = this.dialogData.association.folderRole === 'INSTANTIATION' && this.dialogData.dryRunResult.removedFileCount > 0;
  readonly countText = countText;
  areFilesKept = false;
}
