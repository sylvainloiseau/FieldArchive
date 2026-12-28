import { Component, OnInit, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { DefinedFolder, RootPathCheck } from '../../../models/defined-folder.model';
import { DefinedFolderHttpService } from '../../../services/defined-folder-http.service';
import { backendErrorMessageOf } from '../../../shared/utils/backend-error-message';
import { countText } from '../../../shared/utils/file-texts';

export interface LocateFolderDialogData {
  /** null: a new folder, whose path is only asked for. */
  definedFolder: DefinedFolder | null;
}

/**
 * The path of a defined folder on this computer: chosen with the desktop application, typed elsewhere. For a folder that
 * exists, says how many of its files are under the new path before it is written. Closes with the path.
 */
@Component({
  selector: 'app-locate-folder-dialog',
  standalone: true,
  imports: [FormsModule, MatButtonModule, MatDialogModule, MatProgressBarModule],
  template: `
    <h2 mat-dialog-title>{{ definedFolder ? 'Where is ' + definedFolder.name + '?' : 'Add a folder' }}</h2>
    <mat-dialog-content class="text-sm space-y-3">
      <label class="block">
        <span class="section-label">Path on this computer</span>
        <span class="flex gap-2">
          <input type="text" [(ngModel)]="rootPath" (ngModelChange)="rootPathCheck = null" (keydown.enter)="confirm()" placeholder="/Volumes/Archive/Corpus" class="flex-1 px-2 py-1 border rounded border-gray-200">
          @if (canChooseDirectory) { <button mat-stroked-button type="button" (click)="chooseDirectory()">Choose…</button> }
        </span>
      </label>
      <p class="text-xs text-gray-500">The path stays on this computer: it is neither in the data of the project nor in its Turtle export.</p>
      @if (isLoading) { <mat-progress-bar mode="indeterminate"></mat-progress-bar> }
      @if (rootPathCheck; as rootPathCheck) {
        <p [class]="rootPathCheck.foundFileCount === rootPathCheck.associatedFileCount ? 'text-emerald-700' : 'text-amber-700'">{{ rootPathCheck.foundFileCount }} of {{ countText(rootPathCheck.associatedFileCount, 'associated file') }} found under this path.</p>
        @if (rootPathCheck.missingFileExamples.length) { <p class="text-xs text-gray-500 break-all">Not found, for example: {{ rootPathCheck.missingFileExamples.join(', ') }}</p> }
        @for (warning of rootPathCheck.warnings; track warning) { <p class="text-amber-700">⚠ {{ warning }}</p> }
      }
      @if (errorMessage) { <p class="p-2 rounded bg-red-50 border border-red-200 text-red-800">{{ errorMessage }}</p> }
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button mat-dialog-close>Cancel</button>
      <button mat-flat-button color="primary" [disabled]="!rootPath.trim() || isLoading" (click)="confirm()">{{ definedFolder && !rootPathCheck ? 'Check' : 'Use this path' }}</button>
    </mat-dialog-actions>
  `
})
export class LocateFolderDialogComponent implements OnInit {
  readonly dialogData = inject<LocateFolderDialogData>(MAT_DIALOG_DATA);
  private readonly dialogRef = inject<MatDialogRef<LocateFolderDialogComponent, string>>(MatDialogRef);
  private readonly definedFolderHttpService = inject(DefinedFolderHttpService);

  readonly definedFolder = this.dialogData.definedFolder;
  readonly canChooseDirectory = !!window.electronAPI?.chooseDirectoryPath;
  readonly countText = countText;
  rootPath = this.definedFolder?.rootPath ?? this.definedFolder?.suggestedRootPath ?? '';
  rootPathCheck: RootPathCheck | null = null;
  isLoading = false;
  errorMessage: string | null = null;

  ngOnInit(): void {
    if (this.canChooseDirectory && !this.rootPath) this.chooseDirectory();
  }

  async chooseDirectory(): Promise<void> {
    const chosenDirectoryPath = await window.electronAPI?.chooseDirectoryPath?.();
    if (!chosenDirectoryPath) return;
    this.rootPath = chosenDirectoryPath;
    this.rootPathCheck = null;
    if (this.definedFolder) this.check();
    else this.dialogRef.close(chosenDirectoryPath);
  }

  confirm(): void {
    if (!this.rootPath.trim()) return;
    if (this.definedFolder && !this.rootPathCheck) this.check();
    else this.dialogRef.close(this.rootPath.trim());
  }

  private check(): void {
    this.isLoading = true;
    this.errorMessage = null;
    this.definedFolderHttpService.checkRootPath(this.definedFolder!.iri, this.rootPath.trim()).subscribe({
      next: rootPathCheck => {
        this.rootPathCheck = rootPathCheck;
        this.isLoading = false;
      },
      error: httpError => {
        this.errorMessage = backendErrorMessageOf(httpError, 'The path could not be checked.');
        this.isLoading = false;
      }
    });
  }
}
