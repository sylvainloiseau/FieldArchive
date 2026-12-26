import { Component, OnInit, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { AssociationProposal, DescriptionCandidate, FileAssociationRequest, ProposedFolderFile } from '../../../models/file-association.model';
import { DescribedEntity, EstimatedDate, FolderItem, FolderRole } from '../../../models/folder-item.model';
import { EntityEditorDialogService } from '../../../services/entity-editor-dialog.service';
import { FileAssociationActionsService } from '../../../services/file-association-actions.service';
import { FileHttpService } from '../../../services/file-http.service';
import { backendErrorMessageOf } from '../../../shared/utils/backend-error-message';
import { fileNameOf, parentPathOf } from '../../../shared/utils/file-paths';
import { LABEL_BY_DATE_ORIGIN, countText, sizeText, typeLabelOfEntity } from '../../../shared/utils/file-texts';
import { DescriptionCandidateListComponent } from '../description-candidate-list/description-candidate-list.component';
import {
  ACTIVITY_TYPE_IRI, DescribeItemChoices, EVENT_LINK_PROPERTIES, RECORD_RESOURCE_TYPES, choicesOfProposal, isChainOfInstantiationUsed, isEventAsked, isGroupOfRecords, missingChoiceOf,
  requestOfChoices, sentenceOfRequest
} from './describe-item-choices';

export interface DescribeItemDialogData {
  definedFolderName: string;
  item: FolderItem;
}

/**
 * "Create…": the chain Instantiation → Record → Activity of a file or folder, already filled in with what "Create all"
 * would write; every line can be changed. Closes with true when the association is written.
 */
@Component({
  selector: 'app-describe-item-dialog',
  standalone: true,
  imports: [FormsModule, MatButtonModule, MatDialogModule, MatProgressBarModule, DescriptionCandidateListComponent],
  templateUrl: './describe-item-dialog.component.html'
})
export class DescribeItemDialogComponent implements OnInit {
  readonly dialogData = inject<DescribeItemDialogData>(MAT_DIALOG_DATA);
  readonly dialogRef = inject<MatDialogRef<DescribeItemDialogComponent, boolean>>(MatDialogRef);
  private readonly fileHttpService = inject(FileHttpService);
  private readonly fileAssociationActionsService = inject(FileAssociationActionsService);
  private readonly entityEditorDialogService = inject(EntityEditorDialogService);

  readonly item = this.dialogData.item;
  readonly recordResourceTypes = RECORD_RESOURCE_TYPES;
  readonly labelByDateOrigin = LABEL_BY_DATE_ORIGIN;
  readonly isGroupOfRecords = isGroupOfRecords;
  readonly isChainOfInstantiationUsed = isChainOfInstantiationUsed;
  readonly isEventAsked = isEventAsked;
  readonly typeLabelOfEntity = typeLabelOfEntity;
  readonly fileNameOf = fileNameOf;
  readonly parentPathOf = parentPathOf;
  readonly sizeText = sizeText;
  readonly countText = countText;

  proposal: AssociationProposal | null = null;
  choices: DescribeItemChoices | null = null;
  areFilesOfFolderShown = false;
  /** The path of a file to add to the same instantiation. */
  isAnotherFileAsked = false;
  otherFiles: FolderItem[] = [];
  isLoading = false;
  isSaving = false;
  errorMessage: string | null = null;

  ngOnInit(): void {
    this.loadProposal([this.item.relativePath], null);
  }

  private loadProposal(relativePaths: string[], folderRole: FolderRole | null): void {
    this.isLoading = true;
    this.errorMessage = null;
    this.fileHttpService.getProposal(this.item.definedFolderIri, relativePaths, folderRole).subscribe({
      next: proposal => {
        this.proposal = proposal;
        this.choices = choicesOfProposal(proposal);
        this.isLoading = false;
      },
      error: httpError => {
        this.errorMessage = backendErrorMessageOf(httpError, 'The description could not be prepared.');
        this.isLoading = false;
      }
    });
  }

  useFolderRole(folderRole: FolderRole): void {
    if (this.choices?.folderRole !== folderRole) this.loadProposal([this.item.relativePath], folderRole);
  }

  // Files

  showOtherFiles(): void {
    this.isAnotherFileAsked = true;
    this.fileHttpService.getFolderItems({
      definedFolderIri: this.item.definedFolderIri, view: 'TREE', parentRelativePath: parentPathOf(this.item.relativePath), associationState: 'NOT_ASSOCIATED', itemKind: 'FILE'
    }).subscribe({
      next: page => this.otherFiles = page.items.filter(item => item.itemKind === 'FILE'),
      error: httpError => this.errorMessage = backendErrorMessageOf(httpError, 'The files of the folder could not be read.')
    });
  }

  /** The names of the proposal are those of the files together, unless the user has typed another one. */
  setFileIncluded(relativePath: string, isIncluded: boolean): void {
    if (!this.choices) return;
    const relativePaths = isIncluded ? [...this.choices.relativePaths, relativePath] : this.choices.relativePaths.filter(includedPath => includedPath !== relativePath);
    if (relativePaths.length) this.loadProposal(relativePaths, null);
  }

  get filesOfFolder(): ProposedFolderFile[] {
    return this.proposal?.filesOfFolder ?? [];
  }

  isFileLeftOut(relativePath: string): boolean {
    return this.choices?.excludedRelativePaths.includes(relativePath) ?? false;
  }

  setFileLeftOut(relativePath: string, isLeftOut: boolean): void {
    if (!this.choices) return;
    this.choices.excludedRelativePaths = isLeftOut ? [...this.choices.excludedRelativePaths, relativePath] : this.choices.excludedRelativePaths.filter(path => path !== relativePath);
  }

  get filesOfFolderText(): string {
    const keptFiles = this.filesOfFolder.filter(file => !this.isFileLeftOut(file.relativePath));
    return `${countText(keptFiles.length, 'file')} · ${sizeText(keptFiles.reduce((size, file) => size + (file.sizeInBytes ?? 0), 0))}`;
  }

  // Existing entities

  useInstantiation(candidate: DescriptionCandidate): void {
    if (this.choices) this.choices.existingInstantiation = candidate;
  }

  useRecordResource(candidate: DescriptionCandidate): void {
    if (!this.choices) return;
    this.choices.existingRecordResource = candidate.entity;
    this.choices.eventsOfExistingRecordResource = candidate.events;
  }

  useEvent(candidate: DescriptionCandidate): void {
    if (this.choices) this.choices.existingEvent = candidate.entity;
  }

  openEntityEditor(entity: DescribedEntity): void {
    if (entity.iri) this.entityEditorDialogService.loadOntologyCatalogThenOpenEntityEditor(entity.iri).subscribe();
  }

  get eventLinkProperties(): typeof EVENT_LINK_PROPERTIES {
    const isActivity = this.choices?.eventChoice === 'NEW' || !this.choices?.existingEvent || this.choices.existingEvent.typeIri === ACTIVITY_TYPE_IRI;
    return EVENT_LINK_PROPERTIES.filter(linkProperty => isActivity || !linkProperty.isForActivitiesOnly);
  }

  /** The other dates of the file, to use instead. */
  get otherEstimatedDates(): EstimatedDate[] {
    return (this.proposal?.estimatedDates ?? []).filter(estimatedDate => estimatedDate.date !== this.choices?.eventDate);
  }

  get originOfEventDate(): string | null {
    const estimatedDate = this.proposal?.estimatedDates.find(date => date.date === this.choices?.eventDate);
    return estimatedDate ? LABEL_BY_DATE_ORIGIN[estimatedDate.origin] : null;
  }

  // Writing

  get missingChoice(): string | null {
    return this.choices ? missingChoiceOf(this.choices) : null;
  }

  get sentence(): string {
    return this.choices && !this.missingChoice ? sentenceOfRequest(this.request, this.choices) : '';
  }

  private get request(): FileAssociationRequest {
    return requestOfChoices(this.proposal!.request, this.choices!);
  }

  create(): void {
    if (!this.choices || this.missingChoice) return;
    this.isSaving = true;
    this.fileAssociationActionsService.associate(this.request).subscribe({
      next: () => this.dialogRef.close(true),
      complete: () => this.isSaving = false
    });
  }
}
