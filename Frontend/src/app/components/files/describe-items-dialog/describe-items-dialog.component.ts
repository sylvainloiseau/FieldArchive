import { Component, OnInit, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { Subject, catchError, debounceTime, of, switchMap, tap } from 'rxjs';
import { DescriptionCandidate, FileAssociationResult, GroupingOptions } from '../../../models/file-association.model';
import { DescribedEntity } from '../../../models/folder-item.model';
import { FileAssociationActionsService } from '../../../services/file-association-actions.service';
import { FileHttpService } from '../../../services/file-http.service';
import { backendErrorMessageOf } from '../../../shared/utils/backend-error-message';
import { parentPathOf } from '../../../shared/utils/file-paths';
import { countText } from '../../../shared/utils/file-texts';
import { AssociationOutcomeTreeComponent } from '../association-outcome-tree/association-outcome-tree.component';
import { DescriptionCandidateListComponent } from '../description-candidate-list/description-candidate-list.component';

export interface DescribeItemsDialogData {
  definedFolderIri: string;
  /** Files and folders; a folder means the files inside it. */
  relativePaths: string[];
  /** The selection is one folder: one instantiation for all its files is linked to the folder too. */
  isWholeFolder: boolean;
}

/** "Describe together…": how several files share instantiations, records and events, with the tree that results. Closes with true when written. */
@Component({
  selector: 'app-describe-items-dialog',
  standalone: true,
  imports: [FormsModule, MatButtonModule, MatDialogModule, MatProgressBarModule, AssociationOutcomeTreeComponent, DescriptionCandidateListComponent],
  template: `
    <h2 mat-dialog-title>Describe {{ countText(dialogData.relativePaths.length, 'item') }} together</h2>
    <mat-dialog-content class="text-sm space-y-3">
      <div class="grid grid-cols-[7rem_1fr] gap-x-3 gap-y-2 items-start">
        <span class="font-semibold pt-1">● Instantiations</span>
        <div class="space-y-1">
          <select [(ngModel)]="options.instantiationGrouping" (ngModelChange)="onInstantiationGroupingChanged()" aria-label="Instantiations" class="w-full px-2 py-1 border rounded border-gray-200 bg-white">
            <option value="ONE_PER_FILE">one per file</option>
            <option value="ONE_FOR_ALL">the same instantiation for all the files</option>
          </select>
          @if (options.instantiationGrouping === 'ONE_PER_FILE') {
            <label class="flex items-center gap-2 text-gray-600"><input type="checkbox" [(ngModel)]="options.areSplitRecordingsGrouped" (ngModelChange)="previewRequested$.next()"> except the parts of a recording that the camera cut: one for them all</label>
          } @else if (hasOneFolder) {
            <label class="flex items-center gap-2 text-gray-600"><input type="checkbox" [(ngModel)]="options.isFolderLinked" (ngModelChange)="previewRequested$.next()"> link the folder too</label>
          }
        </div>

        <span class="font-semibold pt-1">▤ Records</span>
        <div class="space-y-1">
          <select [(ngModel)]="options.recordGrouping" (ngModelChange)="previewRequested$.next()" [disabled]="options.instantiationGrouping === 'ONE_FOR_ALL'" aria-label="Records" class="w-full px-2 py-1 border rounded border-gray-200 bg-white">
            <option value="PER_BASE_NAME">one per base name (S3.wav and S3.mp4 share one)</option>
            <option value="PER_INSTANTIATION">one per instantiation</option>
            <option value="ONE_FOR_ALL">one for all</option>
          </select>
          @if (options.instantiationGrouping === 'ONE_PER_FILE') {
            <label class="flex items-center gap-2 text-gray-600"><input type="checkbox" [(ngModel)]="options.areTranscriptionsGrouped" (ngModelChange)="previewRequested$.next()"> the transcriptions of one recording share a record of their own</label>
          }
        </div>

        <span class="font-semibold pt-1">◷ Event</span>
        <div class="space-y-1">
          <select [(ngModel)]="options.eventGrouping" (ngModelChange)="previewRequested$.next()" aria-label="Event" class="w-full px-2 py-1 border rounded border-gray-200 bg-white">
            <option value="PER_FOLDER">one per folder</option>
            <option value="PER_RECORD">one per record</option>
            <option value="ONE_FOR_ALL">one for all</option>
            <option value="EXISTING">an existing one…</option>
            <option value="NONE">none</option>
          </select>
          @if (options.eventGrouping === 'EXISTING') {
            <app-description-candidate-list [definedFolderIri]="dialogData.definedFolderIri" [relativePath]="dialogData.relativePaths[0]" level="EVENT" [isChoice]="true"
                                            [chosenEntityIri]="options.existingEventIri" (candidateChosen)="useEvent($event)"></app-description-candidate-list>
            @if (chosenEvent) { <p class="text-gray-600">Chosen: <strong>{{ chosenEvent.name }}</strong></p> }
          }
        </div>
      </div>

      @if (isPreviewLoading) { <mat-progress-bar mode="indeterminate"></mat-progress-bar> }
      @if (errorMessage) { <p class="p-2 rounded bg-red-50 border border-red-200 text-red-800">{{ errorMessage }}</p> }
      <app-association-outcome-tree [result]="preview"></app-association-outcome-tree>
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button mat-dialog-close>Cancel</button>
      <button mat-flat-button color="primary" [disabled]="!preview || isPreviewLoading || isSaving" (click)="describe()">Describe {{ preview ? countText(preview.associatedFileCount, 'file') : '' }}</button>
    </mat-dialog-actions>
  `
})
export class DescribeItemsDialogComponent implements OnInit {
  readonly dialogData = inject<DescribeItemsDialogData>(MAT_DIALOG_DATA);
  readonly dialogRef = inject<MatDialogRef<DescribeItemsDialogComponent, boolean>>(MatDialogRef);
  private readonly fileHttpService = inject(FileHttpService);
  private readonly fileAssociationActionsService = inject(FileAssociationActionsService);

  options: GroupingOptions = {
    instantiationGrouping: 'ONE_PER_FILE', areSplitRecordingsGrouped: true, isFolderLinked: this.dialogData.isWholeFolder, recordGrouping: 'PER_BASE_NAME', areTranscriptionsGrouped: true,
    eventGrouping: 'PER_FOLDER', existingEventIri: null, eventLinkPropertyIri: null, areAlreadyIncludedFilesMoved: false
  };
  chosenEvent: DescribedEntity | null = null;
  preview: FileAssociationResult | null = null;
  isPreviewLoading = false;
  isSaving = false;
  errorMessage: string | null = null;
  readonly countText = countText;
  /** The files are in one folder, which can be linked to their instantiation. */
  readonly hasOneFolder = new Set(this.dialogData.relativePaths.map(relativePath => this.dialogData.isWholeFolder ? relativePath : parentPathOf(relativePath))).size === 1;
  readonly previewRequested$ = new Subject<void>();

  constructor() {
    this.previewRequested$.pipe(
      debounceTime(150),
      tap(() => {
        this.isPreviewLoading = true;
        this.errorMessage = null;
      }),
      switchMap(() => this.options.eventGrouping === 'EXISTING' && !this.options.existingEventIri ? of(null)
        : this.fileHttpService.describeTogether(this.request, true).pipe(catchError(httpError => {
          this.errorMessage = backendErrorMessageOf(httpError, 'The description could not be prepared.');
          return of(null);
        }))),
      takeUntilDestroyed()
    ).subscribe(preview => {
      this.preview = preview;
      this.isPreviewLoading = false;
    });
  }

  ngOnInit(): void {
    this.previewRequested$.next();
  }

  onInstantiationGroupingChanged(): void {
    this.options.recordGrouping = this.options.instantiationGrouping === 'ONE_FOR_ALL' ? 'ONE_FOR_ALL' : 'PER_BASE_NAME';
    this.previewRequested$.next();
  }

  useEvent(candidate: DescriptionCandidate): void {
    this.chosenEvent = candidate.entity;
    this.options.existingEventIri = candidate.entity.iri;
    this.previewRequested$.next();
  }

  describe(): void {
    this.isSaving = true;
    this.fileAssociationActionsService.describeTogether(this.request).subscribe({ next: () => this.dialogRef.close(true), complete: () => this.isSaving = false });
  }

  private get request() {
    return { definedFolderIri: this.dialogData.definedFolderIri, relativePaths: this.dialogData.relativePaths, options: this.options };
  }
}
