import { Component, EventEmitter, Input, OnChanges, OnDestroy, Output, SimpleChanges } from '@angular/core';
import { MatTooltipModule } from '@angular/material/tooltip';
import { Subject, Subscription, catchError, of, takeUntil } from 'rxjs';
import { EntityFile, EntityFilePage } from '../../../models/folder-item.model';
import { FileAssociationActionsService } from '../../../services/file-association-actions.service';
import { FileHttpService } from '../../../services/file-http.service';
import { FilePreviewComponent, previewableFileKindOf } from '../../../shared/ui/file-preview.component';
import { countText, glyphOfItem, sizeText } from '../../../shared/utils/file-texts';

const PAGE_SIZE = 20;

/**
 * The files of the displayed entity: the folder and the files of an Instantiation, the folder of a record resource and
 * the first files of its Instantiations, a File itself. Nothing is shown for the other entities.
 */
@Component({
  selector: 'app-entity-files-block',
  standalone: true,
  imports: [MatTooltipModule, FilePreviewComponent],
  template: `
    @if (entityFiles.length) {
      <div class="bg-white border-b border-gray-200 px-4 py-2 flex items-start gap-2 text-sm">
        <span class="section-label w-20 shrink-0 pt-0.5">Files</span>
        <ul class="flex-1 min-w-0 overflow-y-auto space-y-0.5" [class]="previewedFile ? 'max-h-80' : 'max-h-36'">
          @for (entityFile of entityFiles; track entityFile.itemKind + entityFile.fileIri + entityFile.definedFolderIri + entityFile.relativePath) {
            <li>
              <div class="flex items-center gap-2 min-w-0">
                <span class="w-4 shrink-0 text-center text-gray-400" aria-hidden="true">{{ glyphOfItem(entityFile) }}</span>
                @if (entityFile.fileIri && entityFile.fileIri !== entityIri) {
                  <button type="button" class="truncate hover:underline cursor-pointer text-blue-700" matTooltip="Open the file, to describe it" (click)="entityOpenRequested.emit(entityFile.fileIri!)">{{ entityFile.name }}</button>
                } @else { <span class="truncate">{{ entityFile.name }}</span> }
                <span class="text-xs text-gray-400 truncate" [title]="entityFile.actualPath ?? ''">{{ entityFile.definedFolderName }}{{ entityFile.relativePath ? '/' + entityFile.relativePath : '' }}</span>
                <span class="text-xs text-gray-500 shrink-0">{{ sizeText(entityFile.sizeInBytes) }}</span>
                @if (entityFile.instantiation; as instantiation) {
                  <button type="button" class="text-xs text-gray-500 hover:underline cursor-pointer truncate shrink-0 max-w-48" matTooltip="Its instantiation" (click)="entityOpenRequested.emit(instantiation.iri!)">● {{ instantiation.name }}</button>
                }
                <span class="flex-1"></span>
                @if (!entityFile.definedFolderIri) { <span class="text-xs text-amber-700 shrink-0">no location</span> }
                @else if (!entityFile.isFolderAvailable) { <span class="text-xs text-amber-700 shrink-0">folder not available</span> }
                @else if (!entityFile.isFound) { <span class="text-xs text-red-700 shrink-0">{{ entityFile.itemKind === 'FOLDER' ? 'folder' : 'file' }} not found</span> }
                @else {
                  @if (canBePreviewed(entityFile)) {
                    <button type="button" class="icon-action-button shrink-0" [matTooltip]="previewedFile === entityFile ? 'Hide the preview' : 'Preview'" [attr.aria-label]="'Preview ' + entityFile.name" [attr.aria-expanded]="previewedFile === entityFile"
                            (click)="previewedFile = previewedFile === entityFile ? null : entityFile">{{ previewedFile === entityFile ? '▾' : '▶' }}</button>
                  }
                  @if (canShowInFileManager) { <button type="button" class="icon-action-button shrink-0" matTooltip="Show in the file manager" [attr.aria-label]="'Show ' + entityFile.name + ' in the file manager'" (click)="showInFileManager(entityFile)">⌕</button> }
                  <button type="button" class="text-xs text-blue-700 hover:underline cursor-pointer shrink-0" (click)="filesPageRequested.emit(entityFile)">Show in Files</button>
                }
              </div>
              @if (previewedFile === entityFile) { <div class="my-1 p-2 rounded-lg border border-gray-200 bg-gray-50"><app-file-preview [actualPath]="entityFile.actualPath" maximumHeight="200px"></app-file-preview></div> }
            </li>
          }
          @if (fileCount > files.length) {
            <li class="text-xs text-gray-500 pl-6">{{ files.length }} of {{ countText(fileCount, 'file') }}
              @if (isPaged) { · <button type="button" class="text-blue-700 hover:underline cursor-pointer" [disabled]="isLoading" (click)="showMore()">Show more</button> }
              @else { · the others are in its instantiations }
            </li>
          }
        </ul>
      </div>
    }
  `
})
export class EntityFilesBlockComponent implements OnChanges, OnDestroy {
  @Input({ required: true }) entityIri!: string;
  /** The displayed entity; another object after a save reads its files again. */
  @Input() displayedEntity: unknown = null;
  @Output() entityOpenRequested = new EventEmitter<string>();
  @Output() filesPageRequested = new EventEmitter<EntityFile>();

  folders: EntityFile[] = [];
  files: EntityFile[] = [];
  fileCount = 0;
  previewedFile: EntityFile | null = null;
  isLoading = false;
  readonly canShowInFileManager = !!window.electronAPI?.showItemInFileManager;
  readonly glyphOfItem = glyphOfItem;
  readonly sizeText = sizeText;
  readonly countText = countText;
  private loadSubscription?: Subscription;
  private readonly destroy$ = new Subject<void>();

  constructor(private fileHttpService: FileHttpService, private fileAssociationActionsService: FileAssociationActionsService) {
    this.fileAssociationActionsService.associationsChanged$.pipe(takeUntil(this.destroy$)).subscribe(() => this.loadFirstPage());
  }

  ngOnChanges(changes: SimpleChanges): void {
    if (changes['entityIri']) {
      this.showPage({ folders: [], files: [], fileCount: 0 });
      this.previewedFile = null;
    }
    this.loadFirstPage();
  }

  ngOnDestroy(): void {
    this.loadSubscription?.unsubscribe();
    this.destroy$.next();
    this.destroy$.complete();
  }

  /** The editor stays usable when the files cannot be read: the block is then empty. */
  private loadFirstPage(): void {
    this.loadSubscription?.unsubscribe();
    this.isLoading = true;
    this.loadSubscription = this.fileHttpService.getFilesOfEntity(this.entityIri, 0, Math.max(PAGE_SIZE, this.files.length)).pipe(catchError(() => of(null))).subscribe(page => {
      this.isLoading = false;
      this.showPage(page ?? { folders: [], files: [], fileCount: 0 });
    });
  }

  private showPage(page: EntityFilePage): void {
    this.folders = page.folders;
    this.files = page.files;
    this.fileCount = page.fileCount;
    const previewedFile = this.previewedFile;
    if (previewedFile) this.previewedFile = page.files.find(file => file.fileIri === previewedFile.fileIri && file.actualPath === previewedFile.actualPath) ?? null;
  }

  get entityFiles(): EntityFile[] {
    return [...this.folders, ...this.files];
  }

  /** The files of a record resource name their instantiation, and are not paged. */
  get isPaged(): boolean {
    return !this.files.some(file => file.instantiation);
  }

  showMore(): void {
    this.isLoading = true;
    this.loadSubscription = this.fileHttpService.getFilesOfEntity(this.entityIri, this.files.length, PAGE_SIZE).pipe(catchError(() => of(null))).subscribe(page => {
      this.isLoading = false;
      if (page) this.files = [...this.files, ...page.files];
    });
  }

  canBePreviewed(entityFile: EntityFile): boolean {
    return entityFile.itemKind === 'FILE' && entityFile.actualPath !== null && previewableFileKindOf(entityFile.actualPath) !== null;
  }

  showInFileManager(entityFile: EntityFile): void {
    if (entityFile.actualPath) this.fileAssociationActionsService.showInFileManager(entityFile.actualPath);
  }
}
