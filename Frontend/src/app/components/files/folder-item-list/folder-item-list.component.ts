import { Component, EventEmitter, Input, OnChanges, OnDestroy, Output, SimpleChanges, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { CdkVirtualScrollViewport, ScrollingModule } from '@angular/cdk/scrolling';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTooltipModule } from '@angular/material/tooltip';
import { Observable, Subject, catchError, forkJoin, map, of, switchMap, takeUntil } from 'rxjs';
import { DescribedEntity, FolderItem, FolderItemPage, FolderItemQuery, FolderItemSortKey, ItemAssociation } from '../../../models/folder-item.model';
import { FileHttpService } from '../../../services/file-http.service';
import { backendErrorMessageOf } from '../../../shared/utils/backend-error-message';
import { parentPathOf } from '../../../shared/utils/file-paths';
import { GLYPH_BY_LEVEL, glyphOfItem, labelOfMediaKind, placeTextOfAssociation, sizeText, typeLabelOfEntity } from '../../../shared/utils/file-texts';

/** CREATE_ALL: the whole chain with the defaults; CREATE: with the dialog; SEARCH: an existing entity; RELINK: a missing item. */
export type FolderItemAction = 'CREATE_ALL' | 'CREATE' | 'SEARCH' | 'RELINK';

export interface FolderItemActionRequest {
  action: FolderItemAction;
  item: FolderItem;
}

interface FolderItemRow {
  item: FolderItem;
  depth: number;
  isExpanded: boolean;
}

const ROW_HEIGHT_IN_PIXELS = 44;
const LIST_PAGE_SIZE = 1000;
const FOLDER_CONTENT_LIMIT = 5000;

/**
 * The files and folders of a defined folder, as a tree whose folders are loaded when they are opened, or as a list. A
 * reload keeps the open folders, the focused row and the selection.
 */
@Component({
  selector: 'app-folder-item-list',
  standalone: true,
  imports: [CommonModule, ScrollingModule, MatProgressBarModule, MatTooltipModule],
  templateUrl: './folder-item-list.component.html',
  host: { class: 'flex flex-col min-h-0 flex-1' }
})
export class FolderItemListComponent implements OnChanges, OnDestroy {
  /** The filters, the view and the sort; another object reloads the list. */
  @Input({ required: true }) folderItemQuery!: FolderItemQuery;
  @Input({ required: true }) definedFolderName = '';
  @Output() pageLoaded = new EventEmitter<FolderItemPage>();
  /** null: nothing is left to focus. */
  @Output() itemFocused = new EventEmitter<FolderItem | null>();
  @Output() selectionChanged = new EventEmitter<FolderItem[]>();
  @Output() actionRequested = new EventEmitter<FolderItemActionRequest>();
  @Output() entityOpenRequested = new EventEmitter<DescribedEntity>();
  @Output() sortRequested = new EventEmitter<FolderItemSortKey>();
  @ViewChild(CdkVirtualScrollViewport) viewport?: CdkVirtualScrollViewport;

  rows: FolderItemRow[] = [];
  focusedRelativePath: string | null = null;
  isLoading = false;
  errorMessage: string | null = null;
  /** The items that match, which can be more than those shown. */
  totalCount = 0;
  readonly rowHeightInPixels = ROW_HEIGHT_IN_PIXELS;
  readonly glyphOfItem = glyphOfItem;
  readonly glyphByLevel = GLYPH_BY_LEVEL;
  readonly labelOfMediaKind = labelOfMediaKind;
  readonly placeTextOfAssociation = placeTextOfAssociation;
  readonly typeLabelOfEntity = typeLabelOfEntity;
  readonly sizeText = sizeText;
  readonly parentPathOf = parentPathOf;
  readonly sortableColumns: { sortKey: FolderItemSortKey; label: string }[] = [
    { sortKey: 'NAME', label: 'Name' }, { sortKey: 'DESCRIBED_BY', label: 'Described by' }, { sortKey: 'KIND', label: 'Kind' }, { sortKey: 'SIZE', label: 'Size' },
    { sortKey: 'MODIFIED', label: 'Modified' }
  ];

  private readonly itemsByFolderPath = new Map<string, FolderItem[]>();
  private readonly expandedFolderPaths = new Set<string>();
  private readonly selectedItemByRelativePath = new Map<string, FolderItem>();
  private readonly reloadRequested$ = new Subject<void>();
  private readonly destroy$ = new Subject<void>();

  constructor(private fileHttpService: FileHttpService) {
    this.reloadRequested$.pipe(switchMap(() => {
      this.isLoading = true;
      this.errorMessage = null;
      const folderPaths = this.isTree ? ['', ...this.visibleExpandedFolderPaths()] : [''];
      return forkJoin(folderPaths.map(folderPath => this.loadPage(folderPath).pipe(
        map(page => ({ folderPath, page })),
        // an open folder may be gone; the first level says why nothing can be read
        catchError(httpError => {
          if (folderPath === '') this.errorMessage = backendErrorMessageOf(httpError, 'The files could not be read.');
          return of({ folderPath, page: null });
        }))));
    }), takeUntil(this.destroy$)).subscribe(loadedPages => {
      this.isLoading = false;
      this.itemsByFolderPath.clear();
      for (const { folderPath, page } of loadedPages) if (page) this.itemsByFolderPath.set(folderPath, page.items);
      const firstPage = loadedPages[0].page;
      this.totalCount = firstPage?.totalCount ?? 0;
      this.showRows();
      this.focusAgain();
      this.forgetMissingSelection();
      if (firstPage) {
        this.pageLoaded.emit(firstPage);
        this.expandOnlyFolder('');
      }
    });
  }

  ngOnChanges(changes: SimpleChanges): void {
    if (!changes['folderItemQuery']) return;
    const previousQuery: FolderItemQuery | undefined = changes['folderItemQuery'].previousValue;
    if (previousQuery && previousQuery.definedFolderIri !== this.folderItemQuery.definedFolderIri) {
      this.expandedFolderPaths.clear();
      this.itemsByFolderPath.clear();
      this.rows = [];
      this.focus(null);
    }
    if (previousQuery && (previousQuery.definedFolderIri !== this.folderItemQuery.definedFolderIri || previousQuery.associationState !== this.folderItemQuery.associationState)) this.clearSelection();
    this.reload();
  }

  ngOnDestroy(): void {
    this.destroy$.next();
    this.destroy$.complete();
  }

  get isTree(): boolean {
    return this.folderItemQuery.view === 'TREE';
  }

  get isMissingTab(): boolean {
    return this.folderItemQuery.associationState === 'MISSING';
  }

  get hasFilter(): boolean {
    const query = this.folderItemQuery;
    return !!(query.associationState || query.itemKind || query.mediaKind?.length || query.extension?.length || query.nameText || query.createdFrom || query.createdTo || query.modifiedFrom || query.modifiedTo);
  }

  /** Reads the items again, those of the open folders included. */
  reload(): void {
    this.reloadRequested$.next();
  }

  private loadPage(folderPath: string, offset = 0): Observable<FolderItemPage> {
    return this.fileHttpService.getFolderItems({ ...this.folderItemQuery, parentRelativePath: this.isTree ? folderPath : undefined, offset, limit: this.isTree ? FOLDER_CONTENT_LIMIT : LIST_PAGE_SIZE });
  }

  // =========================
  //  Rows
  // =========================

  private visibleExpandedFolderPaths(): string[] {
    const isVisible = (folderPath: string): boolean => folderPath === '' || this.expandedFolderPaths.has(folderPath) && isVisible(parentPathOf(folderPath));
    return [...this.expandedFolderPaths].filter(isVisible);
  }

  private showRows(): void {
    const rows: FolderItemRow[] = [];
    const addRowsOfFolder = (folderPath: string, depth: number): void => {
      for (const item of this.itemsByFolderPath.get(folderPath) ?? []) {
        const isExpanded = this.isTree && item.itemKind === 'FOLDER' && this.expandedFolderPaths.has(item.relativePath);
        rows.push({ item, depth, isExpanded });
        if (isExpanded) addRowsOfFolder(item.relativePath, depth + 1);
      }
    };
    addRowsOfFolder('', 0);
    this.rows = rows;
  }

  identityOfRow = (rowIndex: number, row: FolderItemRow): string => row.item.relativePath;

  toggleFolder(item: FolderItem): void {
    if (this.expandedFolderPaths.has(item.relativePath)) {
      this.expandedFolderPaths.delete(item.relativePath);
      this.showRows();
    } else {
      this.expandFolder(item.relativePath);
    }
  }

  private expandFolder(folderPath: string): void {
    this.expandedFolderPaths.add(folderPath);
    this.isLoading = true;
    const queryOfLoading = this.folderItemQuery;
    this.loadPage(folderPath).pipe(takeUntil(this.destroy$)).subscribe({
      next: page => {
        this.isLoading = false;
        if (queryOfLoading !== this.folderItemQuery) return; // the filters have changed meanwhile: a reload reads the folder too
        this.itemsByFolderPath.set(folderPath, page.items);
        this.showRows();
        this.expandOnlyFolder(folderPath);
      },
      error: httpError => {
        this.isLoading = false;
        this.expandedFolderPaths.delete(folderPath);
        this.errorMessage = backendErrorMessageOf(httpError, 'The folder could not be read.');
      }
    });
  }

  /** A folder that contains one folder and nothing else: one click less. */
  private expandOnlyFolder(folderPath: string): void {
    const items = this.itemsByFolderPath.get(folderPath) ?? [];
    if (this.isTree && items.length === 1 && items[0].itemKind === 'FOLDER' && !this.itemsByFolderPath.has(items[0].relativePath)) this.expandFolder(items[0].relativePath);
  }

  get shownItemCount(): number {
    return this.itemsByFolderPath.get('')?.length ?? 0;
  }

  showMore(): void {
    const shownItems = this.itemsByFolderPath.get('') ?? [];
    const queryOfLoading = this.folderItemQuery;
    this.isLoading = true;
    this.loadPage('', shownItems.length).pipe(takeUntil(this.destroy$)).subscribe({
      next: page => {
        this.isLoading = false;
        if (queryOfLoading !== this.folderItemQuery) return;
        this.itemsByFolderPath.set('', [...shownItems, ...page.items]);
        this.showRows();
      },
      error: httpError => {
        this.isLoading = false;
        this.errorMessage = backendErrorMessageOf(httpError, 'The next files could not be read.');
      }
    });
  }

  // =========================
  //  Focused row
  // =========================

  focus(item: FolderItem | null): void {
    this.focusedRelativePath = item?.relativePath ?? null;
    this.itemFocused.emit(item);
  }

  /** After a reload: the same item with its new state, else the one that took its place (an item described leaves "To associate"). */
  private focusAgain(): void {
    if (this.focusedRelativePath === null) return;
    if (this.focusedRelativePath === '') return this.focusDefinedFolder();
    const rowIndex = this.rows.findIndex(row => row.item.relativePath === this.focusedRelativePath);
    this.focusedRowIndexBeforeReload = rowIndex >= 0 ? rowIndex : Math.min(this.focusedRowIndexBeforeReload, this.rows.length - 1);
    this.focus(this.rows[this.focusedRowIndexBeforeReload]?.item ?? null);
  }

  private focusedRowIndexBeforeReload = 0;

  /** The defined folder itself, which has no row: it can be associated like its subfolders. */
  focusDefinedFolder(): void {
    this.fileHttpService.getItemDetails(this.folderItemQuery.definedFolderIri, '').pipe(takeUntil(this.destroy$)).subscribe({
      next: details => this.focus(details.item),
      error: httpError => this.errorMessage = backendErrorMessageOf(httpError, 'The folder could not be read.')
    });
  }

  focusRow(rowIndex: number): void {
    this.focusedRowIndexBeforeReload = rowIndex;
    this.focus(this.rows[rowIndex].item);
  }

  get focusedItem(): FolderItem | null {
    return this.rows.find(row => row.item.relativePath === this.focusedRelativePath)?.item ?? null;
  }

  moveFocus(rowCount: number): void {
    if (!this.rows.length) return;
    const currentRowIndex = this.rows.findIndex(row => row.item.relativePath === this.focusedRelativePath);
    const rowIndex = currentRowIndex < 0 ? 0 : Math.min(this.rows.length - 1, Math.max(0, currentRowIndex + rowCount));
    this.focusRow(rowIndex);
    this.scrollToRow(rowIndex);
  }

  /** Arrow keys on a folder: right opens it, left closes it, or goes to the folder of the item. */
  openOrCloseFocusedFolder(isOpening: boolean): void {
    const row = this.rows.find(focusedRow => focusedRow.item.relativePath === this.focusedRelativePath);
    if (!row || !this.isTree) return;
    if (row.item.itemKind === 'FOLDER' && row.isExpanded !== isOpening) this.toggleFolder(row.item);
    else if (!isOpening) {
      const parentRowIndex = this.rows.findIndex(otherRow => otherRow.item.relativePath === parentPathOf(row.item.relativePath));
      if (parentRowIndex >= 0) this.moveFocus(parentRowIndex - this.rows.indexOf(row));
    }
  }

  private scrollToRow(rowIndex: number): void {
    if (!this.viewport) return;
    const rowTop = rowIndex * ROW_HEIGHT_IN_PIXELS;
    const viewportTop = this.viewport.measureScrollOffset();
    const viewportHeight = this.viewport.getViewportSize();
    if (rowTop < viewportTop) this.viewport.scrollToOffset(rowTop);
    else if (rowTop + ROW_HEIGHT_IN_PIXELS > viewportTop + viewportHeight) this.viewport.scrollToOffset(rowTop + ROW_HEIGHT_IN_PIXELS - viewportHeight);
  }

  // =========================
  //  Selection
  // =========================

  isSelected(item: FolderItem): boolean {
    return this.selectedItemByRelativePath.has(item.relativePath);
  }

  toggleSelection(item: FolderItem): void {
    if (!this.selectedItemByRelativePath.delete(item.relativePath)) this.selectedItemByRelativePath.set(item.relativePath, item);
    this.emitSelection();
  }

  /** The files shown; a folder is selected by itself only, since it stands for every file inside. */
  get areAllFilesSelected(): boolean {
    const files = this.rows.filter(row => row.item.itemKind === 'FILE');
    return files.length > 0 && files.every(row => this.isSelected(row.item));
  }

  toggleSelectionOfAllFiles(): void {
    const areAllSelected = this.areAllFilesSelected;
    for (const { item } of this.rows) {
      if (item.itemKind !== 'FILE') continue;
      if (areAllSelected) this.selectedItemByRelativePath.delete(item.relativePath);
      else this.selectedItemByRelativePath.set(item.relativePath, item);
    }
    this.emitSelection();
  }

  clearSelection(): void {
    if (!this.selectedItemByRelativePath.size) return;
    this.selectedItemByRelativePath.clear();
    this.emitSelection();
  }

  /** What was selected and is no longer in the tab (just described) is not selected anymore; a closed folder keeps its selection. */
  private forgetMissingSelection(): void {
    const shownItemByRelativePath = new Map(this.rows.map(row => [row.item.relativePath, row.item]));
    let isChanged = false;
    for (const relativePath of [...this.selectedItemByRelativePath.keys()]) {
      const isFolderShown = !this.isTree || this.itemsByFolderPath.has(parentPathOf(relativePath));
      if (isFolderShown && !shownItemByRelativePath.has(relativePath)) isChanged = this.selectedItemByRelativePath.delete(relativePath) || isChanged;
    }
    if (isChanged) this.emitSelection();
  }

  private emitSelection(): void {
    this.selectionChanged.emit([...this.selectedItemByRelativePath.values()]);
  }

  // =========================
  //  Texts
  // =========================

  /** The entities above the described one, each of them clickable. */
  chainAbove(association: ItemAssociation): DescribedEntity[] {
    return [...association.recordResources.slice(0, 1), ...association.events.slice(0, 1)];
  }

  countTextOfFolder(item: FolderItem): string {
    if (this.isMissingTab) return item.matchingFileCount ? `${item.matchingFileCount} missing` : '';
    if (this.hasFilter && this.folderItemQuery.associationState !== 'NOT_ASSOCIATED') return item.matchingFileCount ? `${item.matchingFileCount} ${item.matchingFileCount === 1 ? 'match' : 'matches'}` : '';
    return item.fileCountToAssociate ? `${item.fileCountToAssociate} to associate` : '';
  }

  get emptyText(): string {
    if (this.folderItemQuery.nameText || this.folderItemQuery.mediaKind?.length || this.folderItemQuery.extension?.length) return 'Nothing matches the filters.';
    switch (this.folderItemQuery.associationState) {
      case 'NOT_ASSOCIATED': return 'Every file is associated.';
      case 'ASSOCIATED': return 'No file is associated yet.';
      case 'MISSING': return 'No associated file is missing.';
      default: return 'This folder contains no file that its settings keep.';
    }
  }
}
