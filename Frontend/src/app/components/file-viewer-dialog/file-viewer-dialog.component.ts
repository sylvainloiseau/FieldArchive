import { Component, inject } from '@angular/core';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatButtonModule } from '@angular/material/button';
import { ChosenFileType } from '../../../types/electron';
import { FilePreviewComponent, PREVIEWABLE_EXTENSIONS_BY_FILE_KIND } from '../../shared/ui/file-preview.component';

/** The file types the chooser offers: the previewable files first, then every file. */
const CHOSEN_FILE_TYPES: ChosenFileType[] = [
  { name: 'Previewable files', extensions: Object.values(PREVIEWABLE_EXTENSIONS_BY_FILE_KIND).flat() },
  { name: 'All files', extensions: ['*'] }
];

/** The data of the file viewer: the path of the file, "" to choose one. */
export interface FileViewerDialogData {
  path: string;
  /** Opened on a value the user cannot change (external source): no "Use this file". */
  readOnly?: boolean;
}

/** Previews a local file that a value of the entity editor names, and lets the user choose another one; closes with the path to use. */
@Component({
  selector: 'app-file-viewer-dialog',
  standalone: true,
  imports: [MatDialogModule, MatButtonModule, FilePreviewComponent],
  template: `
    <h2 mat-dialog-title>File</h2>
    <mat-dialog-content class="text-sm">
      @if (!canChooseFileWithElectron) {
        <p class="p-2 rounded bg-amber-50 border border-amber-200 text-amber-800 text-xs mb-2">⚠ Selecting a file needs the desktop application.</p>
      }
      @if (shownFilePath) {
        <div class="mb-2">
          <div class="section-label">Path</div>
          <div class="text-xs text-gray-500 break-all">{{ shownFilePath }}</div>
        </div>
      }
      <div class="rounded-xl border p-4 flex justify-center items-center min-h-[200px] bg-gray-50 border-gray-200">
        <app-file-preview [actualPath]="shownFilePath || null" maximumHeight="500px"></app-file-preview>
      </div>
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      @if (canChooseFileWithElectron && !fileViewerDialogData.readOnly) {
        <button mat-stroked-button type="button" (click)="chooseFile()">Select file…</button>
      }
      <span class="flex-1"></span>
      <button mat-button mat-dialog-close>Cancel</button>
      @if (!fileViewerDialogData.readOnly) {
        <button mat-flat-button color="primary" type="button" [disabled]="!shownFilePath" (click)="dialogRef.close(shownFilePath)">Use this file</button>
      }
    </mat-dialog-actions>
  `
})
export class FileViewerDialogComponent {
  readonly fileViewerDialogData = inject<FileViewerDialogData>(MAT_DIALOG_DATA);
  readonly dialogRef = inject<MatDialogRef<FileViewerDialogComponent, string>>(MatDialogRef);
  /** Choosing a file needs the Electron bridge (desktop application). */
  readonly canChooseFileWithElectron = !!window.electronAPI?.chooseFilePath;

  shownFilePath = this.fileViewerDialogData.path;

  constructor() {
    if (!this.shownFilePath) this.chooseFile();
  }

  async chooseFile(): Promise<void> {
    const chosenFilePath = await window.electronAPI?.chooseFilePath(CHOSEN_FILE_TYPES);
    if (chosenFilePath) this.shownFilePath = chosenFilePath;
  }
}
