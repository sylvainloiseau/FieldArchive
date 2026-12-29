import { Component, OnInit, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { DefinedFolder } from '../../../models/defined-folder.model';
import { DefinedFolderHttpService } from '../../../services/defined-folder-http.service';
import { backendErrorMessageOf } from '../../../shared/utils/backend-error-message';
import { areSamePath, directoryNameOf } from '../../../shared/utils/file-paths';

export interface CreateDefinedFolderDialogData {
  /** The path to propose; null when it is to choose. */
  rootPath: string | null;
  /** The folders of the project: one that has the path already is proposed instead of a second one. */
  definedFolders: DefinedFolder[];
}

/** Creates a defined folder with the default settings, from its path and its name. Closes with the folder, new or existing. */
@Component({
  selector: 'app-create-defined-folder-dialog',
  standalone: true,
  imports: [FormsModule, MatButtonModule, MatDialogModule],
  template: `
    <h2 mat-dialog-title>Create a folder</h2>
    <mat-dialog-content class="text-sm space-y-3">
      <label class="block">
        <span class="section-label">Path on this computer</span>
        <span class="flex gap-2">
          <input type="text" [(ngModel)]="rootPath" (ngModelChange)="proposeName()" placeholder="/Volumes/Archive/Corpus" class="flex-1 px-2 py-1 border rounded border-gray-200">
          @if (canChooseDirectory) { <button mat-stroked-button type="button" (click)="chooseDirectory()">Choose…</button> }
        </span>
      </label>
      @if (definedFolderWithSamePath; as definedFolderWithSamePath) {
        <p class="p-2 rounded bg-blue-50 border border-blue-200 text-blue-800">This is already the path of the folder “{{ definedFolderWithSamePath.name }}”.</p>
      } @else {
        <label class="block">
          <span class="section-label">Name</span>
          <input type="text" [(ngModel)]="name" (ngModelChange)="isNameTyped = true" (keydown.enter)="createDefinedFolder()" class="w-full px-2 py-1 border rounded border-gray-200">
        </label>
      }
      <p class="text-xs text-gray-500">Only the name is written in the data of the project. The path stays on this computer. The folder is also shown in the Files page, where its settings can be changed.</p>
      @if (errorMessage) { <p class="p-2 rounded bg-red-50 border border-red-200 text-red-800">{{ errorMessage }}</p> }
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button mat-dialog-close>Cancel</button>
      @if (definedFolderWithSamePath; as definedFolderWithSamePath) {
        <button mat-flat-button color="primary" (click)="dialogRef.close(definedFolderWithSamePath)">Use “{{ definedFolderWithSamePath.name }}”</button>
      } @else {
        <button mat-flat-button color="primary" [disabled]="!rootPath.trim() || !name.trim() || isSaving" (click)="createDefinedFolder()">Create</button>
      }
    </mat-dialog-actions>
  `
})
export class CreateDefinedFolderDialogComponent implements OnInit {
  readonly dialogData = inject<CreateDefinedFolderDialogData>(MAT_DIALOG_DATA);
  readonly dialogRef = inject<MatDialogRef<CreateDefinedFolderDialogComponent, DefinedFolder>>(MatDialogRef);
  private readonly definedFolderHttpService = inject(DefinedFolderHttpService);

  readonly canChooseDirectory = !!window.electronAPI?.chooseDirectoryPath;
  rootPath = this.dialogData.rootPath ?? '';
  name = '';
  isNameTyped = false;
  isSaving = false;
  errorMessage: string | null = null;

  ngOnInit(): void {
    this.proposeName();
    if (this.canChooseDirectory && !this.rootPath) this.chooseDirectory();
  }

  get definedFolderWithSamePath(): DefinedFolder | undefined {
    return this.dialogData.definedFolders.find(definedFolder => areSamePath(definedFolder.rootPath, this.rootPath));
  }

  /** The name follows the path until one is typed. */
  proposeName(): void {
    if (!this.isNameTyped) this.name = directoryNameOf(this.rootPath.trim());
  }

  async chooseDirectory(): Promise<void> {
    const chosenDirectoryPath = await window.electronAPI?.chooseDirectoryPath?.();
    if (!chosenDirectoryPath) return;
    this.rootPath = chosenDirectoryPath;
    this.proposeName();
  }

  createDefinedFolder(): void {
    if (!this.rootPath.trim() || !this.name.trim() || this.isSaving) return;
    this.isSaving = true;
    this.errorMessage = null;
    this.definedFolderHttpService.createDefinedFolder({ name: this.name.trim(), rootPath: this.rootPath.trim(), settings: null }).subscribe({
      next: definedFolder => this.dialogRef.close(definedFolder),
      error: httpError => {
        this.isSaving = false;
        this.errorMessage = backendErrorMessageOf(httpError, 'The folder could not be created.');
      }
    });
  }
}
