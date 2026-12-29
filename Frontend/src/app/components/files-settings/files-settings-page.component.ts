import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, RouterModule } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSnackBar } from '@angular/material/snack-bar';
import { EMPTY, Observable, forkJoin, map, of, switchMap } from 'rxjs';
import { DefinedFolder, DefinedFolderDeletion, DefinedFolderSettings, FilesSettings, FilesSettingsAnswer } from '../../models/defined-folder.model';
import { DefinedFolderHttpService } from '../../services/defined-folder-http.service';
import { FileHttpService } from '../../services/file-http.service';
import { ConfirmDialogComponent, ConfirmDialogData } from '../../shared/ui/confirm-dialog.component';
import { SourceBadgeComponent } from '../../shared/ui/source-badge.component';
import { backendErrorMessageOf } from '../../shared/utils/backend-error-message';
import { directoryNameOf } from '../../shared/utils/file-paths';
import { countText } from '../../shared/utils/file-texts';
import { DefinedFolderDraft, DefinedFolderEditorComponent } from './defined-folder-editor/defined-folder-editor.component';
import { LocateFolderDialogComponent, LocateFolderDialogData } from './locate-folder-dialog/locate-folder-dialog.component';
import { ProjectFilesSettingsEditorComponent } from './project-files-settings-editor/project-files-settings-editor.component';

const DEFAULT_DEFINED_FOLDER_SETTINGS: DefinedFolderSettings = {
  isRecursive: true, includedMediaKinds: [], includedPatterns: [], excludedPatterns: [], areHiddenFilesIncluded: false, areSidecarFilesIncluded: false, fileNameDateFormat: null
};

/** The defined folders of the project and the files settings that hold for all of it. One of them is edited at a time. */
@Component({
  selector: 'app-files-settings-page',
  standalone: true,
  imports: [CommonModule, RouterModule, MatButtonModule, MatProgressBarModule, DefinedFolderEditorComponent, ProjectFilesSettingsEditorComponent, SourceBadgeComponent],
  template: `
    <div class="flex flex-col h-full bg-gray-50">
      <div class="px-6 pt-4 pb-2 flex flex-wrap items-center gap-2">
        <a mat-button routerLink="/files" [queryParams]="draft?.definedFolder ? { folder: draft?.definedFolder?.iri } : {}">← Files</a>
        <h1 class="text-xl font-semibold">Files settings</h1>
        @if (hasUnsavedChanges) { <span class="text-xs text-amber-700">● unsaved changes</span> }
        <span class="flex-1"></span>
        <button mat-flat-button color="primary" [disabled]="!hasUnsavedChanges || isSaving || !isDraftValid" (click)="save()">Save</button>
        <button mat-stroked-button [disabled]="!hasUnsavedChanges || isSaving" (click)="discardUnsavedChanges()">Discard</button>
      </div>
      @if (isLoading || isSaving) { <mat-progress-bar mode="indeterminate"></mat-progress-bar> }
      @if (errorMessage) { <p class="mx-6 mb-2 p-3 rounded bg-red-50 border border-red-200 text-red-800 text-sm">{{ errorMessage }}</p> }

      <div class="flex flex-1 min-h-0 gap-4 px-6 pb-4">
        <aside class="w-72 shrink-0 flex flex-col gap-4 overflow-y-auto">
          <div class="bg-white rounded-xl border p-3 text-sm border-gray-200">
            <div class="flex items-center mb-2"><div class="section-label flex-1">Defined folders</div><button type="button" class="text-blue-700 text-sm cursor-pointer" (click)="addDefinedFolder()">＋ Add folder</button></div>
            <ul class="space-y-1">
              @if (draft && !draft.definedFolder) { <li class="px-2 py-1.5 rounded border bg-blue-50 border-blue-300 truncate">{{ draft.name || 'New folder' }} <span class="text-xs text-gray-500">new</span></li> }
              @for (definedFolder of definedFolders; track definedFolder.iri) {
                <li>
                  <button type="button" class="w-full text-left px-2 py-1.5 rounded border cursor-pointer" [ngClass]="draft?.definedFolder?.iri === definedFolder.iri ? 'bg-blue-50 border-blue-300' : 'border-transparent hover:bg-gray-50'" (click)="showDefinedFolder(definedFolder)">
                    <span class="flex items-center gap-1 min-w-0" [class.text-gray-400]="definedFolder.availability !== 'AVAILABLE'">
                      @if (definedFolder.availability !== 'AVAILABLE') { <span class="text-amber-600" aria-hidden="true">⚠</span> }
                      <span class="truncate flex-1">{{ definedFolder.name }}</span>
                      <app-source-badge [dataSourceKind]="definedFolder.dataSourceKind" [dataSourceShortName]="definedFolder.dataSourceShortName"></app-source-badge>
                    </span>
                    <span class="text-xs text-gray-500">{{ countText(definedFolder.associatedFileCount, 'associated file') }}{{ definedFolder.availability === 'NOT_LOCATED' ? ' · to locate' : definedFolder.availability !== 'AVAILABLE' ? ' · not available' : '' }}</span>
                  </button>
                </li>
              } @empty { @if (!isLoading && !draft) { <li class="text-xs text-gray-500">No folder yet.</li> } }
            </ul>
          </div>
          <button type="button" class="bg-white rounded-xl border p-3 text-sm text-left cursor-pointer" [ngClass]="editedFilesSettings ? 'border-blue-300 bg-blue-50' : 'border-gray-200 hover:bg-gray-50'" (click)="showFilesSettings()">
            <span class="font-medium">For the whole project</span><br><span class="text-xs text-gray-500">names, technical properties, transcriptions</span>
          </button>
        </aside>

        <section class="flex-1 min-w-0 overflow-y-auto bg-white rounded-xl border p-4 border-gray-200">
          @if (draft; as draft) {
            <div class="flex items-center mb-3">
              <h2 class="text-lg font-semibold flex-1 truncate">{{ draft.name || 'New folder' }}</h2>
              @if (draft.definedFolder && draft.definedFolder.availability !== 'NOT_LOCATED') { <button mat-button color="warn" (click)="confirmAndDeleteDefinedFolder(draft.definedFolder)">Delete…</button> }
            </div>
            <app-defined-folder-editor [draft]="draft" (pathChangeRequested)="changePath()"></app-defined-folder-editor>
          } @else if (editedFilesSettings && filesSettingsAnswer) {
            <h2 class="text-lg font-semibold mb-3">For the whole project</h2>
            <app-project-files-settings-editor [settings]="editedFilesSettings" [defaultSettings]="filesSettingsAnswer.defaultSettings" [known]="filesSettingsAnswer.knownTranscriptionVocabulary"></app-project-files-settings-editor>
          } @else if (!isLoading) {
            <p class="text-sm text-gray-500">Add the folders of this computer that contain the files of the project. Only their name is written in the data; no file is ever moved, changed or deleted.</p>
          }
        </section>
      </div>
    </div>
  `
})
export class FilesSettingsPageComponent implements OnInit {
  definedFolders: DefinedFolder[] = [];
  filesSettingsAnswer: FilesSettingsAnswer | null = null;
  /** The defined folder being edited; null while the settings of the project are. */
  draft: DefinedFolderDraft | null = null;
  editedFilesSettings: FilesSettings | null = null;
  private savedJson = '';
  isLoading = false;
  isSaving = false;
  errorMessage: string | null = null;
  readonly countText = countText;

  constructor(private activatedRoute: ActivatedRoute, private definedFolderHttpService: DefinedFolderHttpService, private fileHttpService: FileHttpService, private matDialog: MatDialog,
              private snackBar: MatSnackBar) {}

  ngOnInit(): void {
    this.isLoading = true;
    forkJoin({ definedFolders: this.definedFolderHttpService.getDefinedFolders(), filesSettingsAnswer: this.fileHttpService.getFilesSettings() }).subscribe({
      next: ({ definedFolders, filesSettingsAnswer }) => {
        this.isLoading = false;
        this.definedFolders = this.withFoldersToLocateFirst(definedFolders);
        this.filesSettingsAnswer = filesSettingsAnswer;
        const askedDefinedFolderIri = this.activatedRoute.snapshot.queryParams['folder'];
        const shownDefinedFolder = this.definedFolders.find(definedFolder => definedFolder.iri === askedDefinedFolderIri) ?? this.definedFolders[0];
        if (shownDefinedFolder) this.edit(this.draftOf(shownDefinedFolder), null);
      },
      error: httpError => {
        this.isLoading = false;
        this.errorMessage = backendErrorMessageOf(httpError, 'The files settings could not be read.');
      }
    });
  }

  private withFoldersToLocateFirst(definedFolders: DefinedFolder[]): DefinedFolder[] {
    return [...definedFolders.filter(definedFolder => definedFolder.availability === 'NOT_LOCATED'), ...definedFolders.filter(definedFolder => definedFolder.availability !== 'NOT_LOCATED')];
  }

  // =========================
  //  What is edited
  // =========================

  private draftOf(definedFolder: DefinedFolder): DefinedFolderDraft {
    return { definedFolder, name: definedFolder.name, rootPath: definedFolder.rootPath, settings: structuredClone(definedFolder.settings) };
  }

  private edit(draft: DefinedFolderDraft | null, filesSettings: FilesSettings | null): void {
    this.draft = draft;
    this.editedFilesSettings = filesSettings;
    this.savedJson = this.editedJson;
    this.errorMessage = null;
  }

  private get editedJson(): string {
    return JSON.stringify(this.draft ? [this.draft.name, this.draft.rootPath, this.draft.settings] : this.editedFilesSettings);
  }

  /** A folder being added is not saved yet, whatever its form. */
  get hasUnsavedChanges(): boolean {
    return !!this.draft && !this.draft.definedFolder || this.editedJson !== this.savedJson;
  }

  get isDraftValid(): boolean {
    return !this.draft || !!this.draft.name.trim() && !!this.draft.rootPath;
  }

  /** Used by the route guard, and before another folder is shown. */
  canLeave(): Observable<boolean> {
    if (!this.hasUnsavedChanges) return of(true);
    return this.askConfirmation({ title: 'Leave without saving?', message: 'Your changes are not saved and will be lost.', confirmLabel: 'Leave', isDestructive: true });
  }

  private afterLeaving(): Observable<unknown> {
    return this.canLeave().pipe(switchMap(canLeave => canLeave ? of(null) : EMPTY));
  }

  showDefinedFolder(definedFolder: DefinedFolder): void {
    if (this.draft?.definedFolder?.iri === definedFolder.iri) return;
    this.afterLeaving().subscribe(() => this.edit(this.draftOf(definedFolder), null));
  }

  showFilesSettings(): void {
    if (this.editedFilesSettings || !this.filesSettingsAnswer) return;
    this.afterLeaving().subscribe(() => this.edit(null, structuredClone(this.filesSettingsAnswer!.settings)));
  }

  discardUnsavedChanges(): void {
    if (this.editedFilesSettings) this.edit(null, structuredClone(this.filesSettingsAnswer!.settings));
    else {
      const shownDefinedFolder = this.draft?.definedFolder ?? this.definedFolders[0];
      this.edit(shownDefinedFolder ? this.draftOf(shownDefinedFolder) : null, null);
    }
  }

  // =========================
  //  Defined folders
  // =========================

  private askPath(definedFolder: DefinedFolder | null): Observable<string> {
    const locateFolderDialogData: LocateFolderDialogData = { definedFolder };
    return this.matDialog.open<LocateFolderDialogComponent, LocateFolderDialogData, string>(LocateFolderDialogComponent, { width: '640px', maxWidth: '95vw', data: locateFolderDialogData }).afterClosed()
      .pipe(switchMap(rootPath => rootPath ? of(rootPath) : EMPTY));
  }

  addDefinedFolder(): void {
    this.afterLeaving().pipe(switchMap(() => this.askPath(null)))
      .subscribe(rootPath => this.edit({ definedFolder: null, name: directoryNameOf(rootPath), rootPath, settings: structuredClone(DEFAULT_DEFINED_FOLDER_SETTINGS) }, null));
  }

  /** The path of a known folder is written at once: its check has just been confirmed. The other changes of the form stay to save. */
  changePath(): void {
    const draft = this.draft;
    if (!draft) return;
    const definedFolder = draft.definedFolder;
    this.askPath(definedFolder).subscribe(rootPath => {
      if (!definedFolder) {
        draft.rootPath = rootPath;
        return;
      }
      this.isSaving = true;
      this.definedFolderHttpService.locateDefinedFolder(definedFolder.iri, rootPath).subscribe({
        next: locatedDefinedFolder => {
          this.isSaving = false;
          this.replaceDefinedFolder(locatedDefinedFolder);
          const editedName = draft.name;
          const editedSettings = draft.settings;
          const hasOtherChanges = this.hasUnsavedChanges;
          this.edit(this.draftOf(locatedDefinedFolder), null);
          if (hasOtherChanges && this.draft) {
            this.draft.name = editedName;
            this.draft.settings = editedSettings;
          }
          this.showSuccess(`${locatedDefinedFolder.name} is located.`);
        },
        error: httpError => this.showSaveError(httpError, 'The path could not be written.')
      });
    });
  }

  private replaceDefinedFolder(definedFolder: DefinedFolder): void {
    const isKnown = this.definedFolders.some(knownFolder => knownFolder.iri === definedFolder.iri);
    this.definedFolders = this.withFoldersToLocateFirst(isKnown ? this.definedFolders.map(knownFolder => knownFolder.iri === definedFolder.iri ? definedFolder : knownFolder) : [...this.definedFolders, definedFolder]);
  }

  save(): void {
    if (!this.isDraftValid) return;
    this.isSaving = true;
    this.errorMessage = null;
    if (this.editedFilesSettings) {
      this.fileHttpService.saveFilesSettings(this.editedFilesSettings).subscribe({
        next: filesSettingsAnswer => {
          this.isSaving = false;
          this.filesSettingsAnswer = filesSettingsAnswer;
          this.edit(null, structuredClone(filesSettingsAnswer.settings));
          this.showSuccess('Settings saved.');
        },
        error: httpError => this.showSaveError(httpError, 'The settings could not be saved.')
      });
      return;
    }
    const { definedFolder, name, rootPath, settings } = this.draft!;
    const saveRequest = definedFolder ? this.definedFolderHttpService.updateDefinedFolder(definedFolder.iri, { name: name.trim(), settings })
      : this.definedFolderHttpService.createDefinedFolder({ name: name.trim(), rootPath: rootPath!, settings });
    saveRequest.subscribe({
      next: savedDefinedFolder => {
        this.isSaving = false;
        this.replaceDefinedFolder(savedDefinedFolder);
        this.edit(this.draftOf(savedDefinedFolder), null);
        this.showSuccess(`${savedDefinedFolder.name} saved.`);
      },
      error: httpError => this.showSaveError(httpError, 'The folder could not be saved.')
    });
  }

  confirmAndDeleteDefinedFolder(definedFolder: DefinedFolder): void {
    this.definedFolderHttpService.deleteDefinedFolder(definedFolder.iri, true).pipe(
      switchMap(deletion => this.askConfirmation({ title: `Delete ${definedFolder.name}?`, message: this.deletionTextOf(definedFolder, deletion), confirmLabel: 'Delete', isDestructive: true })),
      switchMap(isConfirmed => isConfirmed ? this.definedFolderHttpService.deleteDefinedFolder(definedFolder.iri, false) : EMPTY),
      switchMap(() => this.definedFolderHttpService.getDefinedFolders())
    ).subscribe({
      next: definedFolders => {
        this.definedFolders = this.withFoldersToLocateFirst(definedFolders);
        const shownDefinedFolder = this.definedFolders.find(folder => folder.iri === definedFolder.iri) ?? this.definedFolders[0];
        this.edit(shownDefinedFolder ? this.draftOf(shownDefinedFolder) : null, null);
        this.showSuccess(`The path and the settings of ${definedFolder.name} are deleted.`);
      },
      error: httpError => this.showSaveError(httpError, 'The folder could not be deleted.')
    });
  }

  private deletionTextOf(definedFolder: DefinedFolder, deletion: DefinedFolderDeletion): string {
    const describedTexts = [
      deletion.fileCount ? `${countText(deletion.fileCount, 'file')} of ${countText(deletion.instantiationCount, 'instantiation')}` : '',
      deletion.recordSetCount ? countText(deletion.recordSetCount, 'record set') : '', deletion.recordCount ? countText(deletion.recordCount, 'record') : '',
      deletion.recordPartCount ? countText(deletion.recordPartCount, 'record part') : ''
    ].filter(text => text);
    const keptText = describedTexts.length ? `${describedTexts.join(', ')} will keep a relative path in a folder that is no longer located. ` : '';
    const importedText = deletion.importedDataSourceNames.length ? `${deletion.importedDataSourceNames.join(', ')} can no longer be synchronised until the folder has a path again. ` : '';
    const restoreText = deletion.isEntityDeleted ? '' : ` Choosing the path of ${definedFolder.name} again restores the links.`;
    return `The path and the settings of this folder are deleted. ${keptText}${importedText}No file and no entity is deleted.${restoreText}`;
  }

  private askConfirmation(confirmDialogData: ConfirmDialogData): Observable<boolean> {
    return this.matDialog.open(ConfirmDialogComponent, { width: '520px', data: confirmDialogData }).afterClosed().pipe(map(isConfirmed => !!isConfirmed));
  }

  private showSuccess(message: string): void {
    this.snackBar.open(message, 'Close', { duration: 4000, panelClass: ['snackbar-success'] });
  }

  private showSaveError(httpError: unknown, fallbackMessage: string): void {
    this.isSaving = false;
    this.errorMessage = backendErrorMessageOf(httpError as any, fallbackMessage);
  }
}
