import { Component, HostListener, OnDestroy, OnInit, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterModule } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatMenuModule } from '@angular/material/menu';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTooltipModule } from '@angular/material/tooltip';
import { Subject, Subscription, debounceTime, skip, switchMap, takeUntil, timer } from 'rxjs';
import { DefinedFolder } from '../../../models/defined-folder.model';
import { SureSuggestion } from '../../../models/file-association.model';
import { DescribedEntity, FolderItem, FolderItemCounts, FolderItemPage, FolderItemQuery, FolderItemSortKey, FolderScan } from '../../../models/folder-item.model';
import { DefinedFolderHttpService } from '../../../services/defined-folder-http.service';
import { EntityEditorDialogService } from '../../../services/entity-editor-dialog.service';
import { FileAssociationActionsService } from '../../../services/file-association-actions.service';
import { FileHttpService } from '../../../services/file-http.service';
import { backendErrorMessageOf } from '../../../shared/utils/backend-error-message';
import { MEDIA_KINDS, countText } from '../../../shared/utils/file-texts';
import { DescribeItemDialogComponent, DescribeItemDialogData } from '../describe-item-dialog/describe-item-dialog.component';
import { DescribeItemsDialogComponent, DescribeItemsDialogData } from '../describe-items-dialog/describe-items-dialog.component';
import { EntityWithoutFileListComponent } from '../entity-without-file-list/entity-without-file-list.component';
import { FileReportDialogComponent, FileReportDialogData } from '../file-report-dialog/file-report-dialog.component';
import { FileVerificationDialogComponent, FileVerificationDialogData } from '../file-verification-dialog/file-verification-dialog.component';
import { FolderItemActionRequest, FolderItemListComponent } from '../folder-item-list/folder-item-list.component';
import { FolderItemPanelComponent } from '../folder-item-panel/folder-item-panel.component';
import { RelinkDialogComponent, RelinkDialogData } from '../relink-dialog/relink-dialog.component';
import { SureSuggestionsDialogComponent, SureSuggestionsDialogData } from '../sure-suggestions-dialog/sure-suggestions-dialog.component';
import { DEFAULT_FILES_PAGE_STATE, FilesPageState, FilesPageTab, folderItemQueryOf, hasFilter, queryParametersOf, stateOfQueryParameters } from './files-page-state';

const SCAN_POLLING_INTERVAL_IN_MILLISECONDS = 600;

/**
 * The files and folders of a defined folder: those to associate, associated and missing, and the instantiations without
 * file. The defined folder, the tab, the view and the filters are kept in the URL.
 */
@Component({
  selector: 'app-files-page',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterModule, MatButtonModule, MatMenuModule, MatProgressBarModule, MatTooltipModule, EntityWithoutFileListComponent, FolderItemListComponent,
    FolderItemPanelComponent],
  templateUrl: './files-page.component.html'
})
export class FilesPageComponent implements OnInit, OnDestroy {
  @ViewChild(FolderItemListComponent) folderItemList?: FolderItemListComponent;
  @ViewChild(FolderItemPanelComponent) folderItemPanel?: FolderItemPanelComponent;

  state: FilesPageState = DEFAULT_FILES_PAGE_STATE;
  folderItemQuery: FolderItemQuery | null = null;
  definedFolders: DefinedFolder[] = [];
  areDefinedFoldersLoaded = false;
  loadErrorMessage: string | null = null;

  scan: FolderScan | null = null;
  counts: FolderItemCounts | null = null;
  entityWithoutFileCount: number | null = null;
  extensions: { extension: string; fileCount: number }[] = [];
  sureSuggestions: SureSuggestion[] = [];
  focusedItem: FolderItem | null = null;
  selectedItems: FolderItem[] = [];
  associationsChangeCount = 0;

  readonly mediaKinds = MEDIA_KINDS;
  readonly countText = countText;
  readonly tabs: { tab: FilesPageTab; label: string; tooltip: string }[] = [
    { tab: 'toAssociate', label: 'To associate', tooltip: 'The files that no entity describes' },
    { tab: 'associated', label: 'Associated', tooltip: 'The files of an instantiation; the folders that a record resource or an instantiation describes' },
    { tab: 'missing', label: 'Missing', tooltip: 'Described files that are no longer on the disk' },
    { tab: 'withoutFile', label: 'Without file', tooltip: 'The digital instantiations of the project that have no file' },
    { tab: 'all', label: 'All', tooltip: 'Every file and folder' }
  ];

  readonly nameTextChanged$ = new Subject<void>();
  private readonly destroy$ = new Subject<void>();
  private scanPollingSubscription?: Subscription;
  private sureSuggestionsSubscription?: Subscription;
  /** The end of the scan that the list shows. */
  private shownScanFinishedAt: string | null = null;
  /** The state last written in the URL, to tell the links of other components from the page's own changes. */
  private navigatedStateJson = '';

  constructor(private activatedRoute: ActivatedRoute, private router: Router, private matDialog: MatDialog, private definedFolderHttpService: DefinedFolderHttpService,
              private fileHttpService: FileHttpService, private fileAssociationActionsService: FileAssociationActionsService, private entityEditorDialogService: EntityEditorDialogService) {}

  ngOnInit(): void {
    this.state = stateOfQueryParameters(this.activatedRoute.snapshot.queryParams);
    this.loadDefinedFolders();
    this.countEntitiesWithoutFile();
    // a link to this page while it is shown ("Show in Files" of the entity editor)
    this.activatedRoute.queryParams.pipe(skip(1), takeUntil(this.destroy$)).subscribe(queryParameters => {
      const askedState = stateOfQueryParameters(queryParameters);
      if (this.areDefinedFoldersLoaded && JSON.stringify(askedState) !== this.navigatedStateJson) this.showState(askedState);
    });
    this.nameTextChanged$.pipe(debounceTime(300), takeUntil(this.destroy$)).subscribe(() => this.showState({}));
    this.fileAssociationActionsService.associationsChanged$.pipe(takeUntil(this.destroy$)).subscribe(() => this.reloadAfterChange());
  }

  ngOnDestroy(): void {
    this.scanPollingSubscription?.unsubscribe();
    this.sureSuggestionsSubscription?.unsubscribe();
    this.destroy$.next();
    this.destroy$.complete();
  }

  // =========================
  //  Defined folders
  // =========================

  private loadDefinedFolders(): void {
    this.definedFolderHttpService.getDefinedFolders().pipe(takeUntil(this.destroy$)).subscribe({
      next: definedFolders => {
        this.definedFolders = definedFolders;
        const isFirstLoad = !this.areDefinedFoldersLoaded;
        this.areDefinedFoldersLoaded = true;
        if (!isFirstLoad) return;
        const shownDefinedFolder = this.definedFolder?.availability === 'AVAILABLE' ? this.definedFolder : definedFolders.find(definedFolder => definedFolder.availability === 'AVAILABLE');
        this.showState({ definedFolderIri: shownDefinedFolder?.iri ?? null });
      },
      error: httpError => {
        this.areDefinedFoldersLoaded = true;
        this.loadErrorMessage = backendErrorMessageOf(httpError, 'The defined folders could not be read.');
      }
    });
  }

  get definedFolder(): DefinedFolder | null {
    return this.definedFolders.find(definedFolder => definedFolder.iri === this.state.definedFolderIri) ?? null;
  }

  /** Those that need the user: named in the data without a path here, or whose disk is not connected. */
  get unavailableDefinedFolders(): DefinedFolder[] {
    return this.definedFolders.filter(definedFolder => definedFolder.availability !== 'AVAILABLE');
  }

  labelOfDefinedFolder(definedFolder: DefinedFolder): string {
    const isAvailable = definedFolder.availability === 'AVAILABLE';
    const countLabel = isAvailable && definedFolder.fileCountToAssociate !== null ? ` — ${definedFolder.fileCountToAssociate} to associate` : '';
    const sourceLabel = definedFolder.dataSourceKind === 'EXTERNAL' && definedFolder.dataSourceShortName ? ` (${definedFolder.dataSourceShortName})` : '';
    return `${isAvailable ? '' : '⚠ '}${definedFolder.name}${sourceLabel}${countLabel}`;
  }

  // =========================
  //  State of the page
  // =========================

  showState(changedState: Partial<FilesPageState>): void {
    const isOtherFolder = changedState.definedFolderIri !== undefined && changedState.definedFolderIri !== this.folderItemQuery?.definedFolderIri;
    this.state = { ...this.state, ...changedState };
    this.folderItemQuery = folderItemQueryOf(this.state);
    if (isOtherFolder) {
      this.scan = null;
      this.counts = null;
      this.extensions = [];
      this.sureSuggestions = [];
      this.focusedItem = null;
      this.selectedItems = [];
      this.shownScanFinishedAt = null;
      this.scanPollingSubscription?.unsubscribe();
    }
    this.navigatedStateJson = JSON.stringify(this.state);
    this.router.navigate([], { relativeTo: this.activatedRoute, queryParams: queryParametersOf(this.state), replaceUrl: true });
  }

  showTab(tab: FilesPageTab): void {
    this.showState({ tab });
    if (tab === 'withoutFile') this.focusedItem = null;
  }

  sortBy(sortKey: FolderItemSortKey): void {
    this.showState({ sortBy: sortKey, isDescending: this.state.sortBy === sortKey ? !this.state.isDescending : sortKey === 'SIZE' || sortKey === 'MODIFIED' });
  }

  get hasFilter(): boolean {
    return hasFilter(this.state);
  }

  clearFilters(): void {
    this.showState({ itemKind: null, mediaKind: null, extension: null, dateFrom: null, dateTo: null, nameText: '' });
  }

  countOfTab(tab: FilesPageTab): number | null {
    switch (tab) {
      case 'toAssociate': return this.counts?.notAssociatedCount ?? null;
      case 'associated': return this.counts?.associatedCount ?? null;
      case 'missing': return this.counts?.missingCount ?? null;
      case 'withoutFile': return this.entityWithoutFileCount;
      case 'all': return this.counts?.totalCount ?? null;
    }
  }

  // =========================
  //  Scan
  // =========================

  onPageLoaded(page: FolderItemPage): void {
    this.counts = page.counts;
    this.extensions = Object.entries(page.fileCountByExtension).map(([extension, fileCount]) => ({ extension, fileCount }));
    this.shownScanFinishedAt = page.scan.finishedAt;
    this.showScan(page.scan);
    if (page.scan.state !== 'RUNNING') this.loadSureSuggestions();
  }

  private showScan(scan: FolderScan): void {
    this.scan = scan;
    if (scan.state === 'RUNNING') this.followScan(scan.definedFolderIri);
  }

  /** Polls the state of the scan until it ends, then reloads the list. */
  private followScan(definedFolderIri: string): void {
    if (this.scanPollingSubscription && !this.scanPollingSubscription.closed) return;
    this.scanPollingSubscription = timer(SCAN_POLLING_INTERVAL_IN_MILLISECONDS, SCAN_POLLING_INTERVAL_IN_MILLISECONDS)
      .pipe(switchMap(() => this.fileHttpService.getScan(definedFolderIri))).subscribe({
        next: scan => {
          this.scan = scan;
          if (scan.state === 'RUNNING') return;
          this.scanPollingSubscription?.unsubscribe();
          if (scan.finishedAt !== this.shownScanFinishedAt) this.folderItemList?.reload();
          this.loadDefinedFolders();
        },
        error: httpError => this.loadErrorMessage = backendErrorMessageOf(httpError, 'The scan of the folder failed.')
      });
  }

  rescan(): void {
    if (!this.state.definedFolderIri) return;
    this.loadErrorMessage = null;
    this.fileHttpService.startScan(this.state.definedFolderIri).subscribe({
      next: scan => this.showScan({ ...scan, state: 'RUNNING' }),
      error: httpError => this.loadErrorMessage = backendErrorMessageOf(httpError, 'The folder could not be scanned.')
    });
  }

  // =========================
  //  Associations
  // =========================

  private reloadAfterChange(): void {
    this.associationsChangeCount++;
    this.folderItemList?.reload();
    this.countEntitiesWithoutFile();
    this.loadDefinedFolders();
    if (!this.folderItemList) this.loadSureSuggestions();
  }

  private countEntitiesWithoutFile(): void {
    if (this.state.tab === 'withoutFile') return; // its list gives the count
    this.fileHttpService.getEntitiesWithoutFile(null, '', 0, 1).pipe(takeUntil(this.destroy$)).subscribe({ next: page => this.entityWithoutFileCount = page.totalCount, error: () => this.entityWithoutFileCount = null });
  }

  /** They open the files that may be transcriptions: asked after the list, which does not wait for them. */
  private loadSureSuggestions(): void {
    const definedFolderIri = this.state.definedFolderIri;
    this.sureSuggestionsSubscription?.unsubscribe();
    if (!definedFolderIri) return;
    this.sureSuggestionsSubscription = this.fileHttpService.getSureSuggestions(definedFolderIri).subscribe({ next: sureSuggestions => this.sureSuggestions = sureSuggestions, error: () => this.sureSuggestions = [] });
  }

  /** "37 transcriptions recognised, 2 split recordings, 12 files in the folder of an instantiation". */
  get sureSuggestionsText(): string {
    const countOf = (kind: SureSuggestion['kind']) => this.sureSuggestions.filter(suggestion => suggestion.kind === kind).length;
    const fileCountOf = (kind: SureSuggestion['kind']) => this.sureSuggestions.filter(suggestion => suggestion.kind === kind).reduce((fileCount, suggestion) => fileCount + suggestion.relativePaths.length, 0);
    const texts: string[] = [];
    if (countOf('SAME_PATH')) texts.push(`${countText(fileCountOf('SAME_PATH'), 'file')} with the path of an instantiation`);
    if (countOf('SAME_LOCATION')) texts.push(`${countText(fileCountOf('SAME_LOCATION'), 'file')} in the folder of an instantiation`);
    if (countOf('SPLIT_RECORDING')) texts.push(countText(countOf('SPLIT_RECORDING'), 'recording') + ' cut in several files');
    if (countOf('TRANSCRIPTION')) texts.push(countText(countOf('TRANSCRIPTION'), 'transcription') + ' recognised');
    return texts.join(' · ');
  }

  openSureSuggestionsDialog(): void {
    const sureSuggestionsDialogData: SureSuggestionsDialogData = { definedFolderIri: this.state.definedFolderIri!, sureSuggestions: this.sureSuggestions };
    this.matDialog.open(SureSuggestionsDialogComponent, { width: '900px', maxWidth: '95vw', data: sureSuggestionsDialogData });
  }

  onActionRequested({ action, item }: FolderItemActionRequest): void {
    switch (action) {
      case 'CREATE_ALL':
        this.fileAssociationActionsService.describeWithDefaults(item.definedFolderIri, item.relativePath).subscribe();
        break;
      case 'CREATE': {
        const describeItemDialogData: DescribeItemDialogData = { definedFolderName: this.definedFolder?.name ?? '', item };
        this.matDialog.open(DescribeItemDialogComponent, { width: '900px', maxWidth: '95vw', data: describeItemDialogData });
        break;
      }
      case 'SEARCH':
        setTimeout(() => this.folderItemPanel?.focusSearch());
        break;
      case 'RELINK': {
        const relinkDialogData: RelinkDialogData = { item, definedFolders: this.definedFolders };
        this.matDialog.open(RelinkDialogComponent, { width: '760px', maxWidth: '95vw', data: relinkDialogData });
        break;
      }
    }
  }

  describeSelectionTogether(): void {
    const describeItemsDialogData: DescribeItemsDialogData = {
      definedFolderIri: this.state.definedFolderIri!, relativePaths: this.selectedItems.map(item => item.relativePath),
      isWholeFolder: this.selectedItems.length === 1 && this.selectedItems[0].itemKind === 'FOLDER'
    };
    this.matDialog.open(DescribeItemsDialogComponent, { width: '860px', maxWidth: '95vw', data: describeItemsDialogData }).afterClosed()
      .subscribe(isDescribed => { if (isDescribed) this.folderItemList?.clearSelection(); });
  }

  openFileVerificationDialog(): void {
    const fileVerificationDialogData: FileVerificationDialogData = { definedFolderIri: this.state.definedFolderIri!, definedFolderName: this.definedFolder?.name ?? '' };
    this.matDialog.open(FileVerificationDialogComponent, { width: '640px', maxWidth: '95vw', data: fileVerificationDialogData });
  }

  openFileReportDialog(): void {
    const fileReportDialogData: FileReportDialogData = {
      definedFolderName: this.definedFolder?.name ?? '', folderItemQuery: this.folderItemQuery!, hasFilter: this.hasFilter || this.folderItemQuery?.associationState !== null
    };
    this.matDialog.open(FileReportDialogComponent, { width: '560px', data: fileReportDialogData });
  }

  /** The entity may be changed there: the lists are read again when the editor closes. */
  openEntityEditor(entity: DescribedEntity): void {
    if (!entity.iri) return;
    this.entityEditorDialogService.loadOntologyCatalogThenOpenEntityEditor(entity.iri).pipe(switchMap(dialogRef => dialogRef.afterClosed()))
      .subscribe({ next: () => this.reloadAfterChange(), error: httpError => this.loadErrorMessage = backendErrorMessageOf(httpError, 'The entity could not be opened.') });
  }

  // =========================
  //  Keyboard
  // =========================

  @HostListener('document:keydown', ['$event'])
  onKeyboardShortcut(keyboardEvent: KeyboardEvent): void {
    const isTyping = keyboardEvent.target instanceof HTMLElement && !!keyboardEvent.target.closest('input:not([type=checkbox]):not([type=radio]), textarea, select, [contenteditable]');
    if (isTyping || keyboardEvent.metaKey || keyboardEvent.ctrlKey || keyboardEvent.altKey || this.matDialog.openDialogs.length || !this.folderItemList) return;
    const isOnButton = keyboardEvent.target instanceof HTMLElement && !!keyboardEvent.target.closest('button, a, input, audio, video');
    if (isOnButton && [' ', 'Enter', 'ArrowDown', 'ArrowUp', 'ArrowLeft', 'ArrowRight'].includes(keyboardEvent.key)) return;
    if (this.runKeyboardShortcut(keyboardEvent.key)) keyboardEvent.preventDefault();
  }

  /** @returns false for a key that is not a shortcut */
  private runKeyboardShortcut(key: string): boolean {
    const folderItemList = this.folderItemList!;
    const item = folderItemList.focusedItem;
    const canDescribe = item?.associationState === 'NOT_ASSOCIATED';
    switch (key) {
      case 'j': case 'ArrowDown': folderItemList.moveFocus(1); return true;
      case 'k': case 'ArrowUp': folderItemList.moveFocus(-1); return true;
      case 'ArrowRight': folderItemList.openOrCloseFocusedFolder(true); return true;
      case 'ArrowLeft': folderItemList.openOrCloseFocusedFolder(false); return true;
      case ' ': this.playOrPausePreview(); return true;
      case 'Enter': if (item?.associations[0]) this.openEntityEditor(item.associations[0].describedEntity); return true;
      case 'c': if (item && canDescribe) this.onActionRequested({ action: 'CREATE_ALL', item }); return true;
      case 'e': if (item && canDescribe) this.onActionRequested({ action: 'CREATE', item }); return true;
      case '/': this.folderItemPanel?.focusSearch(); return true;
      case 'x': if (item && item.associationState !== 'MISSING') folderItemList.toggleSelection(item); return true;
      default: return false;
    }
  }

  private playOrPausePreview(): void {
    const mediaElement = document.querySelector<HTMLMediaElement>('app-folder-item-panel audio, app-folder-item-panel video');
    if (!mediaElement) return;
    if (mediaElement.paused) mediaElement.play();
    else mediaElement.pause();
  }
}
