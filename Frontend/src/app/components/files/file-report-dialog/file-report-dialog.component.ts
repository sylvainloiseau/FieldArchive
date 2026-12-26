import { Component, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { FolderItemQuery } from '../../../models/folder-item.model';
import { FileHttpService } from '../../../services/file-http.service';
import { FileSaveService } from '../../../services/file-save.service';
import { backendErrorMessageOf } from '../../../shared/utils/backend-error-message';

export interface FileReportDialogData {
  definedFolderName: string;
  /** The filters of the page. */
  folderItemQuery: FolderItemQuery;
  hasFilter: boolean;
}

/** "Report…": saves the CSV report of a defined folder. */
@Component({
  selector: 'app-file-report-dialog',
  standalone: true,
  imports: [FormsModule, MatButtonModule, MatDialogModule],
  template: `
    <h2 mat-dialog-title>Report on {{ dialogData.definedFolderName }}</h2>
    <mat-dialog-content class="text-sm space-y-3">
      <p class="text-gray-600">A CSV file with one line per file: its relative path, size, format, checksum and state, with the instantiation, the record and the event that describe it. It contains no absolute path.</p>
      @if (dialogData.hasFilter) {
        <label class="flex items-center gap-2"><input type="checkbox" [(ngModel)]="isFilterKept"> Only the files of the current filter</label>
      }
      <label class="flex items-center gap-2"><input type="checkbox" [(ngModel)]="areEntitiesWithoutFileIncluded"> Add the instantiations without file</label>
      @if (errorMessage) { <p class="p-2 rounded bg-red-50 border border-red-200 text-red-800">{{ errorMessage }}</p> }
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button mat-dialog-close>Cancel</button>
      <button mat-flat-button color="primary" [disabled]="isSaving" (click)="save()">Save…</button>
    </mat-dialog-actions>
  `
})
export class FileReportDialogComponent {
  readonly dialogData = inject<FileReportDialogData>(MAT_DIALOG_DATA);
  private readonly dialogRef = inject<MatDialogRef<FileReportDialogComponent>>(MatDialogRef);
  private readonly fileHttpService = inject(FileHttpService);
  private readonly fileSaveService = inject(FileSaveService);

  isFilterKept = true;
  areEntitiesWithoutFileIncluded = false;
  isSaving = false;
  errorMessage: string | null = null;

  save(): void {
    this.isSaving = true;
    this.errorMessage = null;
    const query: FolderItemQuery = this.isFilterKept ? this.dialogData.folderItemQuery : { definedFolderIri: this.dialogData.folderItemQuery.definedFolderIri };
    this.fileHttpService.getReport(query, this.areEntitiesWithoutFileIncluded).subscribe({
      next: async reportText => {
        await this.fileSaveService.saveTextFile(reportText, `${this.dialogData.definedFolderName} files.csv`, { name: 'CSV', extensions: ['csv'] }, 'text/csv;charset=utf-8');
        this.dialogRef.close();
      },
      error: httpError => {
        this.isSaving = false;
        this.errorMessage = backendErrorMessageOf(httpError, 'The report could not be made.');
      }
    });
  }
}
