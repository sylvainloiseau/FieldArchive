import { Component, EventEmitter, Input, OnChanges, OnDestroy, OnInit, Output } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { Subject, catchError, debounceTime, merge, of, switchMap, takeUntil, tap } from 'rxjs';
import { DefinedFolder } from '../../../models/defined-folder.model';
import { EntityWithoutFile, EntityWithoutFilePage, FileAssociationRequest, FileCandidate } from '../../../models/file-association.model';
import { DescribedEntity } from '../../../models/folder-item.model';
import { DataSourceHttpService } from '../../../services/data-source-http.service';
import { FileAssociationActionsService } from '../../../services/file-association-actions.service';
import { FileHttpService } from '../../../services/file-http.service';
import { SourceBadgeComponent } from '../../../shared/ui/source-badge.component';
import { backendErrorMessageOf } from '../../../shared/utils/backend-error-message';
import { reasonText } from '../../../shared/utils/file-texts';
import { existingEntityChoice } from '../candidate-request';

const PAGE_SIZE = 50;

/** The Instantiations of the project without file, each with the files that may be its own. */
@Component({
  selector: 'app-entity-without-file-list',
  standalone: true,
  imports: [FormsModule, MatButtonModule, MatProgressBarModule, SourceBadgeComponent],
  template: `
    <div class="flex flex-wrap items-center gap-2 px-3 py-2 text-sm border-b border-gray-200">
      <select [(ngModel)]="dataSourceShortName" (ngModelChange)="reloadRequested$.next()" aria-label="Data source" class="px-2 py-1 border rounded border-gray-200 bg-white">
        <option [ngValue]="null">Every data source</option>
        @for (shortName of dataSourceShortNames; track shortName) { <option [ngValue]="shortName">{{ shortName }}</option> }
      </select>
      <input type="search" [(ngModel)]="searchText" (ngModelChange)="searchTextChanged$.next()" placeholder="Name…" aria-label="Name" class="px-2 py-1 border rounded border-gray-200">
      <span class="text-xs text-gray-500">Digital instantiations of the whole project that include no file and are not stored in a folder.</span>
    </div>
    @if (isLoading) { <mat-progress-bar mode="indeterminate"></mat-progress-bar> }
    @if (errorMessage) { <p class="m-3 p-2 rounded bg-red-50 border border-red-200 text-red-800 text-sm">{{ errorMessage }}</p> }
    <ul class="flex-1 min-h-0 overflow-y-auto divide-y divide-gray-100 text-sm">
      @for (entityWithoutFile of entitiesWithoutFile; track entityWithoutFile.entity.iri) {
        <li class="px-3 py-2">
          <div class="flex items-center gap-2 min-w-0">
            <span class="text-gray-400" aria-hidden="true">●</span>
            <button type="button" class="font-medium hover:underline cursor-pointer truncate" (click)="entityOpenRequested.emit(entityWithoutFile.entity)">{{ entityWithoutFile.entity.name }}</button>
            <app-source-badge [dataSourceKind]="entityWithoutFile.entity.dataSourceKind" [dataSourceShortName]="entityWithoutFile.entity.dataSourceShortName"></app-source-badge>
            <span class="text-xs text-gray-500 truncate">{{ chainTextOf(entityWithoutFile) }}</span>
          </div>
          <div class="pl-5 mt-1 space-y-1">
            @for (fileCandidate of entityWithoutFile.fileCandidates; track fileCandidate.definedFolderIri + fileCandidate.relativePath) {
              <div class="flex items-center gap-2 text-xs">
                <button mat-stroked-button type="button" class="text-xs!" [disabled]="isSaving || fileCandidate.isAlreadyAssociated" (click)="associate(entityWithoutFile, fileCandidate.definedFolderIri, fileCandidate.relativePath)">Associate</button>
                <span class="break-all">{{ fileCandidate.definedFolderName }}/{{ fileCandidate.relativePath }}</span>
                <span class="text-emerald-700 shrink-0">{{ reasonTextOf(fileCandidate) }}</span>
                @if (fileCandidate.isAlreadyAssociated) { <span class="text-amber-700 shrink-0">already associated</span> }
              </div>
            }
            @if (entityIriToGiveFile === entityWithoutFile.entity.iri) {
              <div class="flex flex-wrap items-center gap-2 text-xs">
                <select [(ngModel)]="definedFolderIriOfFile" aria-label="Defined folder" class="px-1 py-1 border rounded border-gray-200 bg-white">
                  @for (definedFolder of availableDefinedFolders; track definedFolder.iri) { <option [value]="definedFolder.iri">{{ definedFolder.name }}</option> }
                </select>
                <input type="text" [(ngModel)]="relativePathOfFile" placeholder="Sessions/S3/S3.wav" aria-label="Relative path of the file" class="w-72 px-2 py-1 border rounded border-gray-200">
                <button mat-stroked-button type="button" class="text-xs!" [disabled]="!relativePathOfFile.trim() || isSaving" (click)="associate(entityWithoutFile, definedFolderIriOfFile, relativePathOfFile.trim())">Associate</button>
                <button type="button" class="text-gray-500 hover:underline cursor-pointer" (click)="entityIriToGiveFile = null">Cancel</button>
              </div>
            } @else {
              <button type="button" class="text-xs text-blue-700 hover:underline cursor-pointer" (click)="chooseFile(entityWithoutFile)">Choose a file…</button>
            }
          </div>
        </li>
      } @empty { @if (!isLoading && !errorMessage) { <li class="p-6 text-center text-gray-500">Every digital instantiation has a file.</li> } }
      @if (totalCount > entitiesWithoutFile.length) {
        <li class="p-2 text-center text-xs text-gray-500">{{ entitiesWithoutFile.length }} of {{ totalCount }} shown ·
          <button type="button" class="text-blue-700 hover:underline cursor-pointer" (click)="showMore()">Show more</button></li>
      }
    </ul>
  `,
  host: { class: 'flex flex-col min-h-0 flex-1' }
})
export class EntityWithoutFileListComponent implements OnInit, OnChanges, OnDestroy {
  @Input({ required: true }) definedFolders: DefinedFolder[] = [];
  /** Another value reloads the list: an association changed. */
  @Input() reloadCount = 0;
  @Output() pageLoaded = new EventEmitter<EntityWithoutFilePage>();
  @Output() entityOpenRequested = new EventEmitter<DescribedEntity>();

  dataSourceShortName: string | null = null;
  dataSourceShortNames: string[] = [];
  searchText = '';
  entitiesWithoutFile: EntityWithoutFile[] = [];
  totalCount = 0;
  isLoading = false;
  isSaving = false;
  errorMessage: string | null = null;
  /** The entity whose file is being typed, in a browser without the desktop application. */
  entityIriToGiveFile: string | null = null;
  definedFolderIriOfFile = '';
  relativePathOfFile = '';
  readonly reloadRequested$ = new Subject<void>();
  readonly searchTextChanged$ = new Subject<void>();
  private shownEntityCount = PAGE_SIZE;
  private readonly destroy$ = new Subject<void>();

  constructor(private fileHttpService: FileHttpService, private fileAssociationActionsService: FileAssociationActionsService, private dataSourceHttpService: DataSourceHttpService) {
    merge(this.reloadRequested$, this.searchTextChanged$.pipe(debounceTime(300))).pipe(
      tap(() => {
        this.isLoading = true;
        this.errorMessage = null;
      }),
      switchMap(() => this.fileHttpService.getEntitiesWithoutFile(this.dataSourceShortName, this.searchText.trim(), 0, this.shownEntityCount).pipe(catchError(httpError => {
        this.errorMessage = backendErrorMessageOf(httpError, 'The entities could not be read.');
        return of({ entities: [], totalCount: 0 });
      }))),
      takeUntil(this.destroy$)
    ).subscribe(page => {
      this.isLoading = false;
      this.entitiesWithoutFile = page.entities;
      this.totalCount = page.totalCount;
      this.pageLoaded.emit(page);
    });
  }

  ngOnInit(): void {
    this.dataSourceHttpService.reloadDataSources().pipe(takeUntil(this.destroy$)).subscribe({
      next: dataSources => this.dataSourceShortNames = dataSources.map(dataSource => dataSource.shortName),
      error: () => this.dataSourceShortNames = []
    });
  }

  ngOnChanges(): void {
    this.reloadRequested$.next();
  }

  ngOnDestroy(): void {
    this.destroy$.next();
    this.destroy$.complete();
  }

  get availableDefinedFolders(): DefinedFolder[] {
    return this.definedFolders.filter(definedFolder => definedFolder.availability === 'AVAILABLE');
  }

  showMore(): void {
    this.shownEntityCount += PAGE_SIZE;
    this.reloadRequested$.next();
  }

  chainTextOf(entityWithoutFile: EntityWithoutFile): string {
    return [...entityWithoutFile.recordResources, ...entityWithoutFile.events].map(entity => `› ${entity.name}${entity.date ? ' · ' + entity.date : ''}`).join(' ');
  }

  reasonTextOf(fileCandidate: FileCandidate): string {
    return reasonText({ reason: fileCandidate.reason, detail: null });
  }

  /** The file chooser gives an absolute path: the file must be in a defined folder. */
  async chooseFile(entityWithoutFile: EntityWithoutFile): Promise<void> {
    this.errorMessage = null;
    this.definedFolderIriOfFile = this.availableDefinedFolders[0]?.iri ?? '';
    this.relativePathOfFile = '';
    if (!window.electronAPI?.chooseFilePath) {
      this.entityIriToGiveFile = entityWithoutFile.entity.iri;
      return;
    }
    const chosenFilePath = (await window.electronAPI.chooseFilePath([{ name: 'All files', extensions: ['*'] }]))?.replace(/\\/g, '/');
    if (!chosenFilePath) return;
    // the deepest folder, when one contains the other
    const rootPathOf = (definedFolder: DefinedFolder) => definedFolder.rootPath!.replace(/\\/g, '/').replace(/\/$/, '') + '/';
    const definedFolder = this.availableDefinedFolders.filter(folder => chosenFilePath.startsWith(rootPathOf(folder))).sort((folderA, folderB) => rootPathOf(folderB).length - rootPathOf(folderA).length)[0];
    if (!definedFolder) this.errorMessage = 'This file is in none of the defined folders. Add its folder in the files settings first.';
    else this.associate(entityWithoutFile, definedFolder.iri, chosenFilePath.substring(rootPathOf(definedFolder).length));
  }

  associate(entityWithoutFile: EntityWithoutFile, definedFolderIri: string, relativePath: string): void {
    const request: FileAssociationRequest = {
      definedFolderIri, relativePaths: [relativePath], folderRole: null, excludedRelativePaths: [], instantiation: existingEntityChoice(entityWithoutFile.entity.iri!), recordResource: null,
      includedInRecordSetIri: null, event: null, eventLinkPropertyIri: null, areAlreadyIncludedFilesMoved: false, isTranscription: false, transcribedRecordResourceIri: null, transcribedRecording: null
    };
    this.isSaving = true;
    this.fileAssociationActionsService.associate(request).subscribe({ next: () => this.entityIriToGiveFile = null, complete: () => this.isSaving = false });
  }
}
