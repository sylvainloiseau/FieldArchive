import { Component, ElementRef, EventEmitter, Input, OnChanges, OnInit, Output, SimpleChanges, ViewChild } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { EMPTY, switchMap } from 'rxjs';
import { DefinedFolder } from '../../../models/defined-folder.model';
import { DefinedFolderHttpService } from '../../../services/defined-folder-http.service';
import { backendErrorMessageOf } from '../../../shared/utils/backend-error-message';
import { areSamePath } from '../../../shared/utils/file-paths';
import { LocateFolderDialogComponent, LocateFolderDialogData } from '../../files-settings/locate-folder-dialog/locate-folder-dialog.component';
import { CreateDefinedFolderDialogComponent, CreateDefinedFolderDialogData } from '../create-defined-folder-dialog/create-defined-folder-dialog.component';

const CREATE_DEFINED_FOLDER_OPTION = 'create-defined-folder';

/**
 * The defined folder that an external data source is imported from: one of the project, or a new one. Folders come back
 * with a path on this computer: one to locate is asked for its path first.
 */
@Component({
  selector: 'app-defined-folder-input',
  standalone: true,
  imports: [MatButtonModule],
  template: `
    <select #definedFolderSelect (change)="chooseOption(definedFolderSelect.value)" aria-label="Folder of the project"
            class="w-full px-3 py-2.5 border border-gray-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-blue-500 focus:border-transparent text-sm bg-white">
      <option value="" disabled [selected]="!chosenDefinedFolder">Choose the folder…</option>
      @for (definedFolder of definedFolders; track definedFolder.iri) {
        <option [value]="definedFolder.iri" [selected]="definedFolder.iri === definedFolderIri" [disabled]="isUnavailable(definedFolder)">{{ optionTextOf(definedFolder) }}</option>
      }
      <option [value]="createDefinedFolderOption">Create a new folder…</option>
    </select>
    @if (chosenDefinedFolder; as chosenDefinedFolder) {
      @if (chosenDefinedFolder.availability !== 'AVAILABLE') {
        <div class="mt-2 p-3 rounded-lg bg-amber-50 border border-amber-200 text-sm text-amber-900 flex items-center gap-3">
          <span class="flex-1 break-all">⚠ {{ chosenDefinedFolder.name }}: {{ chosenDefinedFolder.availabilityMessage }}</span>
          <button mat-stroked-button type="button" class="shrink-0" (click)="locateThenChoose(chosenDefinedFolder)">Locate…</button>
        </div>
      }
    } @else if (recordedPath && !isLoading) {
      <div class="mt-2 p-3 rounded-lg bg-amber-50 border border-amber-200 text-sm text-amber-900">
        <p>This source was imported from a path that is not one of the folders of the project:</p>
        <p class="my-1 font-mono text-xs break-all">{{ recordedPath }}</p>
        <button mat-stroked-button type="button" (click)="createThenChoose(recordedPath)">Create a folder from this path…</button>
      </div>
    }
    @if (errorMessage) { <p class="mt-1 text-xs text-red-700">{{ errorMessage }}</p> }
  `
})
export class DefinedFolderInputComponent implements OnInit, OnChanges {
  @Input() definedFolderIri = '';
  /** The path of a source imported before it had a defined folder: the folder with this path is selected, else proposed. */
  @Input() recordedPath: string | null = null;

  /** The folder was chosen by the user, created or located. */
  @Output() definedFolderChosen = new EventEmitter<DefinedFolder>();
  /** The folder has the recorded path: selected without the user. */
  @Output() definedFolderRecognised = new EventEmitter<DefinedFolder>();

  @ViewChild('definedFolderSelect') private definedFolderSelect!: ElementRef<HTMLSelectElement>;

  readonly createDefinedFolderOption = CREATE_DEFINED_FOLDER_OPTION;
  /** Those of the user only: a folder of another data source would disappear with it. */
  definedFolders: DefinedFolder[] = [];
  isLoading = false;
  errorMessage: string | null = null;

  constructor(private definedFolderHttpService: DefinedFolderHttpService, private matDialog: MatDialog) {}

  ngOnInit(): void {
    this.isLoading = true;
    this.definedFolderHttpService.getDefinedFolders().subscribe({
      next: definedFolders => {
        this.isLoading = false;
        this.definedFolders = definedFolders.filter(definedFolder => definedFolder.dataSourceKind === 'INTERNAL');
        this.recogniseRecordedPath();
      },
      error: httpError => {
        this.isLoading = false;
        this.errorMessage = backendErrorMessageOf(httpError, 'The folders of the project could not be read.');
      }
    });
  }

  /** Another data source is edited while the form stays open. */
  ngOnChanges(changes: SimpleChanges): void {
    if (changes['recordedPath'] && !changes['recordedPath'].firstChange) queueMicrotask(() => this.recogniseRecordedPath());
  }

  get chosenDefinedFolder(): DefinedFolder | undefined {
    return this.definedFolders.find(definedFolder => definedFolder.iri === this.definedFolderIri);
  }

  /** It has a path that leads nowhere at the moment, for instance on a disk that is not connected. */
  isUnavailable(definedFolder: DefinedFolder): boolean {
    return definedFolder.availability === 'NOT_FOUND' || definedFolder.availability === 'NOT_READABLE';
  }

  optionTextOf(definedFolder: DefinedFolder): string {
    if (definedFolder.availability === 'NOT_LOCATED') return `${definedFolder.name} — to locate…`;
    return this.isUnavailable(definedFolder) ? `⚠ ${definedFolder.name} — not available` : `${definedFolder.name} — ${definedFolder.rootPath}`;
  }

  chooseOption(chosenOption: string): void {
    // until a dialog is confirmed, the list shows the folder of the source
    this.definedFolderSelect.nativeElement.value = this.chosenDefinedFolder?.iri ?? '';
    if (chosenOption === CREATE_DEFINED_FOLDER_OPTION) {
      this.createThenChoose(null);
      return;
    }
    const definedFolder = this.definedFolders.find(knownFolder => knownFolder.iri === chosenOption);
    if (!definedFolder) return;
    if (definedFolder.availability === 'NOT_LOCATED') this.locateThenChoose(definedFolder);
    else this.choose(definedFolder);
  }

  createThenChoose(rootPath: string | null): void {
    const createDefinedFolderDialogData: CreateDefinedFolderDialogData = { rootPath, definedFolders: this.definedFolders };
    this.matDialog.open<CreateDefinedFolderDialogComponent, CreateDefinedFolderDialogData, DefinedFolder>(CreateDefinedFolderDialogComponent,
      { width: '640px', maxWidth: '95vw', data: createDefinedFolderDialogData }).afterClosed().subscribe(definedFolder => {
        if (definedFolder) this.choose(definedFolder);
      });
  }

  locateThenChoose(definedFolder: DefinedFolder): void {
    this.errorMessage = null;
    this.matDialog.open<LocateFolderDialogComponent, LocateFolderDialogData, string>(LocateFolderDialogComponent, { width: '640px', maxWidth: '95vw', data: { definedFolder } }).afterClosed()
      .pipe(switchMap(rootPath => rootPath ? this.definedFolderHttpService.locateDefinedFolder(definedFolder.iri, rootPath) : EMPTY)).subscribe({
        next: locatedDefinedFolder => this.choose(locatedDefinedFolder),
        error: httpError => this.errorMessage = backendErrorMessageOf(httpError, 'The path could not be written.')
      });
  }

  private choose(definedFolder: DefinedFolder): void {
    const isKnown = this.definedFolders.some(knownFolder => knownFolder.iri === definedFolder.iri);
    this.definedFolders = isKnown ? this.definedFolders.map(knownFolder => knownFolder.iri === definedFolder.iri ? definedFolder : knownFolder) : [...this.definedFolders, definedFolder];
    this.definedFolderIri = definedFolder.iri;
    this.definedFolderChosen.emit(definedFolder);
  }

  private recogniseRecordedPath(): void {
    if (this.definedFolderIri || !this.recordedPath) return;
    const definedFolderWithRecordedPath = this.definedFolders.find(definedFolder => areSamePath(definedFolder.rootPath, this.recordedPath));
    if (!definedFolderWithRecordedPath) return;
    this.definedFolderIri = definedFolderWithRecordedPath.iri;
    this.definedFolderRecognised.emit(definedFolderWithRecordedPath);
  }
}
