import { Component, EventEmitter, Input, OnChanges, OnDestroy, Output, SimpleChanges, ViewChild } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTooltipModule } from '@angular/material/tooltip';
import { Subject, catchError, of, switchMap, takeUntil, tap } from 'rxjs';
import { DescriptionCandidate } from '../../../models/file-association.model';
import { DescribedEntity, FolderItem, FolderItemDetails, FolderRole, ItemAssociation } from '../../../models/folder-item.model';
import { FileAssociationActionsService } from '../../../services/file-association-actions.service';
import { FileHttpService } from '../../../services/file-http.service';
import { FilePreviewComponent } from '../../../shared/ui/file-preview.component';
import { SourceBadgeComponent } from '../../../shared/ui/source-badge.component';
import { backendErrorMessageOf } from '../../../shared/utils/backend-error-message';
import { GLYPH_BY_LEVEL, LABEL_BY_DATE_ORIGIN, countText, glyphOfItem, placeTextOfAssociation, sizeText, typeLabelOfEntity } from '../../../shared/utils/file-texts';
import { actionLabelOfCandidate, folderRoleWithCandidate } from '../candidate-request';
import { DescriptionCandidateListComponent } from '../description-candidate-list/description-candidate-list.component';
import { FolderItemAction, FolderItemActionRequest } from '../folder-item-list/folder-item-list.component';

/** The focused file or folder: its preview, its dates, the entities that describe it, the suggestions and the search. */
@Component({
  selector: 'app-folder-item-panel',
  standalone: true,
  imports: [MatButtonModule, MatProgressBarModule, MatTooltipModule, DescriptionCandidateListComponent, FilePreviewComponent, SourceBadgeComponent],
  templateUrl: './folder-item-panel.component.html'
})
export class FolderItemPanelComponent implements OnChanges, OnDestroy {
  @Input({ required: true }) item!: FolderItem;
  @Input({ required: true }) definedFolderName = '';
  @Output() closeRequested = new EventEmitter<void>();
  @Output() actionRequested = new EventEmitter<FolderItemActionRequest>();
  @Output() entityOpenRequested = new EventEmitter<DescribedEntity>();
  @ViewChild(DescriptionCandidateListComponent) descriptionCandidateList?: DescriptionCandidateListComponent;

  details: FolderItemDetails | null = null;
  isLoading = false;
  errorMessage: string | null = null;
  /** The candidates of an item already associated are asked for: to add an association, or to move the file. */
  areCandidatesOfAssociatedItemShown = false;
  /** The folder looks like one instantiation: its candidates then have the buttons of a file. */
  likelyFolderRole: FolderRole | null = null;
  /** The recording that a transcription not associated yet was made from. */
  transcribedRecordingName: string | null = null;
  isSaving = false;
  reloadCount = 0;
  readonly canShowInFileManager = !!window.electronAPI?.showItemInFileManager;
  readonly glyphByLevel = GLYPH_BY_LEVEL;
  readonly labelByDateOrigin = LABEL_BY_DATE_ORIGIN;
  readonly glyphOfItem = glyphOfItem;
  readonly typeLabelOfEntity = typeLabelOfEntity;
  readonly placeTextOfAssociation = placeTextOfAssociation;
  readonly sizeText = sizeText;
  readonly countText = countText;
  private readonly itemChanged$ = new Subject<FolderItem>();
  private readonly destroy$ = new Subject<void>();

  constructor(private fileHttpService: FileHttpService, private fileAssociationActionsService: FileAssociationActionsService) {
    this.itemChanged$.pipe(
      tap(() => {
        this.isLoading = true;
        this.errorMessage = null;
      }),
      switchMap(item => this.fileHttpService.getItemDetails(item.definedFolderIri, item.relativePath).pipe(catchError(httpError => {
        this.errorMessage = backendErrorMessageOf(httpError, 'The file could not be read.');
        return of(null);
      }))),
      takeUntil(this.destroy$)
    ).subscribe(details => {
      this.details = details;
      this.isLoading = false;
    });
    this.itemChanged$.pipe(
      switchMap(item => (item.itemKind === 'FOLDER' || item.isRecognisedTranscription) && item.associationState === 'NOT_ASSOCIATED'
        ? this.fileHttpService.getProposal(item.definedFolderIri, [item.relativePath]).pipe(catchError(() => of(null))) : of(null)),
      takeUntil(this.destroy$)
    ).subscribe(proposal => {
      this.likelyFolderRole = proposal?.request.folderRole ?? null;
      this.transcribedRecordingName = proposal?.transcribedRecordingName ?? null;
    });
  }

  ngOnChanges(changes: SimpleChanges): void {
    if (!changes['item']) return;
    const previousItem: FolderItem | undefined = changes['item'].previousValue;
    if (previousItem?.relativePath !== this.item.relativePath || previousItem.definedFolderIri !== this.item.definedFolderIri) {
      this.details = null;
      this.likelyFolderRole = null;
      this.transcribedRecordingName = null;
      this.areCandidatesOfAssociatedItemShown = false;
    } else if (previousItem !== this.item) {
      this.reloadCount++;
    }
    this.itemChanged$.next(this.item);
  }

  ngOnDestroy(): void {
    this.destroy$.next();
    this.destroy$.complete();
  }

  get areCandidatesShown(): boolean {
    return this.item.associationState === 'NOT_ASSOCIATED' || this.item.associationState === 'ASSOCIATED' && this.areCandidatesOfAssociatedItemShown;
  }

  /** The preview and the dates are known, or cannot be: nothing will push down what is below them. */
  get areDetailsReady(): boolean {
    return this.details !== null || this.errorMessage !== null;
  }

  get estimatedDate(): string | null {
    return this.details?.estimatedDates[0]?.date ?? null;
  }

  actionLabelOf = (candidate: DescriptionCandidate): string => actionLabelOfCandidate(candidate, folderRoleWithCandidate(this.item, candidate, this.likelyFolderRole));

  requestAction(action: FolderItemAction): void {
    this.actionRequested.emit({ action, item: this.item });
  }

  /** Focuses the search of an existing entity, shown first for an associated item. */
  focusSearch(): void {
    this.areCandidatesOfAssociatedItemShown = true;
    setTimeout(() => this.descriptionCandidateList?.focusSearch());
  }

  associateWithCandidate(candidate: DescriptionCandidate): void {
    this.isSaving = true;
    this.fileAssociationActionsService.associateWithCandidate(this.item, candidate, this.likelyFolderRole).subscribe({
      next: () => this.areCandidatesOfAssociatedItemShown = false,
      complete: () => this.isSaving = false,
      error: () => this.isSaving = false
    });
  }

  removeAssociation(association: ItemAssociation): void {
    this.fileAssociationActionsService.removeAssociation(this.item, association).subscribe();
  }

  updateTechnicalProperties(): void {
    this.fileAssociationActionsService.updateTechnicalProperties(this.item.definedFolderIri, [this.item.relativePath]).subscribe();
  }

  showInFileManager(): void {
    if (this.details?.actualPath) this.fileAssociationActionsService.showInFileManager(this.details.actualPath);
  }

  openFileEntity(fileIri: string): void {
    this.entityOpenRequested.emit({ iri: fileIri, name: this.item.name, level: 'INSTANTIATION', typeIri: '', date: null, dataSourceKind: 'INTERNAL', dataSourceShortName: null });
  }
}
